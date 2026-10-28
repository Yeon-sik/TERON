package com.yeonsik.fitnessapp.feature.meal.data;

import androidx.annotation.Nullable;

import com.yeonsik.fitness.shared.core.account.AccountScope;
import com.yeonsik.fitnessapp.core.database.FitnessRoomDatabase;
import com.yeonsik.fitnessapp.core.database.MealRecordItemNutrientsRoomEntity;
import com.yeonsik.fitnessapp.core.database.MealRecordItemComponentsRoomEntity;
import com.yeonsik.fitnessapp.core.database.MealRecordItemComponentNutrientsRoomEntity;
import com.yeonsik.fitnessapp.core.database.MealRecordItemConsumptionsRoomEntity;
import com.yeonsik.fitnessapp.core.database.MealRecordItemsRoomEntity;
import com.yeonsik.fitnessapp.core.database.MealRecordsRoomEntity;
import com.yeonsik.fitnessapp.core.database.MealRoomDao;
import com.yeonsik.fitnessapp.data.CompositionTemplate;
import com.yeonsik.fitnessapp.data.DiningOutConsumption;
import com.yeonsik.fitnessapp.data.DiningOutFulfillmentMode;
import com.yeonsik.fitnessapp.data.DiningOutIdentity;
import com.yeonsik.fitnessapp.data.DiningOutOption;
import com.yeonsik.fitnessapp.data.MealCompositionItem;
import com.yeonsik.fitnessapp.data.MealEntryPolicy;
import com.yeonsik.fitnessapp.data.MealItemSnapshot;
import com.yeonsik.fitnessapp.data.MealMenuSelection;
import com.yeonsik.fitnessapp.data.MealRecordKind;
import com.yeonsik.fitnessapp.data.NutritionFood;
import com.yeonsik.fitnessapp.data.NutritionCalculator;
import com.yeonsik.fitnessapp.data.NutritionProfile;
import com.yeonsik.fitnessapp.data.NutritionTotals;
import com.yeonsik.fitnessapp.data.NutritionUnit;
import com.yeonsik.fitnessapp.feature.meal.api.MealRecordRepositoryApi;
import com.yeonsik.fitnessapp.feature.meal.model.FoodPortionInput;
import com.yeonsik.fitnessapp.feature.meal.model.DiningOutMealInput;
import com.yeonsik.fitnessapp.feature.meal.model.DiningOutMenuIntake;
import com.yeonsik.fitnessapp.feature.meal.model.MealRecordEditSnapshot;
import com.yeonsik.fitnessapp.feature.meal.model.MealRecordEditRequest;
import com.yeonsik.fitnessapp.feature.nutrition.api.NutritionCatalogRepositoryApi;
import com.yeonsik.fitnessapp.feature.nutrition.model.NutritionConsistencyPolicy;

import org.json.JSONObject;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Owns account-scoped runtime meal-record writes for the meal feature. */
public final class MealRecordRepository implements MealRecordRepositoryApi {
    private static final String DEVICE_ID = "android-local";

    private final FitnessRoomDatabase roomDatabase;
    private final MealRoomDao mealDao;
    private final NutritionCatalogRepositoryApi nutritionCatalog;
    private final MealRecordEditingStorage editingStorage;
    private String userId;

    public MealRecordRepository(
            FitnessRoomDatabase roomDatabase,
            NutritionCatalogRepositoryApi nutritionCatalog,
            String userId
    ) {
        this.roomDatabase = roomDatabase;
        this.mealDao = roomDatabase.mealRoomDao();
        this.nutritionCatalog = nutritionCatalog;
        this.editingStorage = new MealRecordEditingStorage(roomDatabase);
        setUserId(userId);
    }

    @Override
    public void setUserId(String userId) {
        String normalized = userId == null ? "" : userId.trim();
        this.userId = normalized.isEmpty() ? "local-user" : normalized;
    }

    @Override
    public String savePhotoEstimate(AccountScope scope, String date, String mealTime,
            com.yeonsik.fitnessapp.feature.meal.model.PhotoEstimateMealInput input,
            String recordId, String expectedUpdatedAt) {
        return roomDatabase.runInTransaction(() -> {
            requireActiveOwner(scope);
            return new PhotoEstimateMealStorage(roomDatabase).save(scope, date, mealTime, input, recordId, expectedUpdatedAt);
        });
    }

    @Override
    public String saveFoodMeal(AccountScope scope, String date, String mealTime, String foodId, double quantity) {
        requireActiveOwner(scope);
        NutritionFood food = nutritionCatalog.findFoodById(foodId);
        if (food == null) {
            throw new IllegalArgumentException("선택한 식품을 찾지 못했습니다.");
        }
        MealCompositionItem item = MealCompositionItem.from(food, quantity, food.basisUnit);
        return saveFoodMealItems(scope, date, mealTime, Collections.singletonList(item));
    }

@Override
    public String saveFoodMealItems(
            AccountScope scope, String date, String mealTime, List<MealCompositionItem> items
    ) {
        String ownerId = requireActiveOwner(scope);
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("끼니에 먹은 음식을 하나 이상 담으세요.");
        }
        List<MealCompositionItem> consumedItems = new ArrayList<>(items);
        List<MealItemSnapshot> snapshots = prepareFoodSnapshots(consumedItems);
        NutritionTotals totals = NutritionCalculator.sum(consumedItems);
        if (!Double.isFinite(totals.calories()) || totals.calories() > Integer.MAX_VALUE
                || !Double.isFinite(totals.proteinGrams()) || !Double.isFinite(totals.carbsGrams())
                || !Double.isFinite(totals.fatGrams())) {
            throw new IllegalArgumentException("끼니의 영양정보 합계가 너무 큽니다. 먹은 양을 확인하세요.");
        }
        LocalDate today = LocalDate.now();
        LocalDate recordDate = MealEntryPolicy.requireRecordDate(date, today);
        String eatenAt = MealEntryPolicy.eatenAt(recordDate, mealTime, ZoneId.systemDefault());
        boolean backfilled = MealEntryPolicy.isBackfilled(recordDate, today);
        String now = now();
        String recordId = UUID.randomUUID().toString();
        int mealIndex = safeInt(mealDao.mealCountForDate(ownerId, recordDate.toString()));
        String mealLabel = MealEntryPolicy.labelForIndex(mealIndex);

        String metadata = foodMetadata(mealLabel, eatenAt, snapshots.size());
        MealRecordsRoomEntity record = new MealRecordsRoomEntity(
                recordId,
                ownerId,
                recordDate.toString(),
                MealEntryPolicy.previewTitle(consumedItems.get(0).food.displayName(), snapshots.size(), mealLabel + " 식사"),
                MealRecordKind.FOOD,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Math.round(totals.calories()),
                totals.proteinGrams(),
                totals.carbsGrams(),
                totals.fatGrams(),
                now,
                backfilled ? 1L : 0L,
                backfilled ? now : null,
                backfilled ? "manual past meal entry" : null,
                now,
                null,
                DEVICE_ID,
                "fitness",
                "fitness",
                metadata,
                1L
        );

        roomDatabase.runInTransaction(() -> {
            requireActiveOwner(scope);
            mealDao.insertRecord(record);
            for (MealItemSnapshot snapshot : snapshots) {
                insertItemSnapshot(recordId, snapshot, now, ownerId);
            }
        });
        return recordId;
    }

    @Override
    public String saveFoodComposition(
            AccountScope scope, String date, String mealTime, List<FoodPortionInput> portions
    ) {
        if (portions == null || portions.isEmpty()) {
            throw new IllegalArgumentException("식품을 하나 이상 추가하세요.");
        }
        List<MealCompositionItem> items = new ArrayList<>();
        for (FoodPortionInput portion : new ArrayList<>(portions)) {
            if (portion == null || !Double.isFinite(portion.getQuantity()) || portion.getQuantity() <= 0d) {
                throw new IllegalArgumentException("섭취량은 0보다 큰 숫자로 입력하세요.");
            }
            NutritionFood food = nutritionCatalog.findFoodById(portion.getFoodId());
            if (food == null) {
                throw new IllegalArgumentException("선택한 식품을 찾지 못했습니다. 다시 추가하세요.");
            }
            items.add(MealCompositionItem.from(food, portion.getQuantity(), food.basisUnit));
        }
        return saveFoodMealItems(scope, date, mealTime, items);
    }

    public String saveManualDiningOut(
            AccountScope scope,
            String date,
            String mealTime,
            String storeName,
            String branchName,
            String menuName,
            int calories,
            double proteinGrams,
            double carbsGrams,
            double fatGrams,
            double sodiumMg,
            double sugarsGrams,
            double saturatedFatGrams
    ) {
        return saveManualDiningOut(
                scope, date, mealTime, storeName, branchName, menuName,
                calories, proteinGrams, carbsGrams, fatGrams, sodiumMg,
                sugarsGrams, saturatedFatGrams, null, null, null, null
        );
    }

    @Override
    public String saveManualDiningOut(
            AccountScope scope,
            String date,
            String mealTime,
            String storeName,
            String branchName,
            String menuName,
            int calories,
            double proteinGrams,
            double carbsGrams,
            double fatGrams,
            Double sodiumMg,
            Double sugarsGrams,
            Double saturatedFatGrams,
            String restaurantId,
            String restaurantLocationId,
            String restaurantMenuId,
            String catalogProductId
    ) {
        return saveManualDiningOutPortion(scope, date, mealTime, storeName, branchName, menuName,
                calories, proteinGrams, carbsGrams, fatGrams, sodiumMg, sugarsGrams, saturatedFatGrams,
                restaurantId, restaurantLocationId, restaurantMenuId, catalogProductId, 1d, null);
    }

    @Override
    public String saveManualDiningOut(
            AccountScope scope, String date, String mealTime, String storeName, String branchName, String menuName,
            int calories, double proteinGrams, double carbsGrams, double fatGrams, Double sodiumMg, Double sugarsGrams,
            Double saturatedFatGrams, String restaurantId, String restaurantLocationId, String restaurantMenuId,
            String catalogProductId, Double transFatGrams
    ) {
        return saveManualDiningOutPortion(scope, date, mealTime, storeName, branchName, menuName,
                calories, proteinGrams, carbsGrams, fatGrams, sodiumMg, sugarsGrams, saturatedFatGrams,
                restaurantId, restaurantLocationId, restaurantMenuId, catalogProductId, 1d, transFatGrams);
    }

    @Override
    public String saveDiningOutPortion(AccountScope scope, String date, String mealTime, DiningOutMealInput input) {
        if (input == null) throw new IllegalArgumentException("외식 입력이 필요합니다.");
        return saveManualDiningOutPortion(scope, date, mealTime, input.getStoreName(), input.getBranchName(), input.getMenuName(),
                input.getCalories(), input.getProteinGrams(), input.getCarbsGrams(), input.getFatGrams(), input.getSodiumMg(),
                input.getSugarsGrams(), input.getSaturatedFatGrams(), input.getRestaurantId(), input.getRestaurantLocationId(),
                input.getRestaurantMenuId(), input.getCatalogProductId(), input.getQuantity(), input.getTransFatGrams());
    }

    private String saveManualDiningOutPortion(
            AccountScope scope, String date, String mealTime, String storeName, String branchName, String menuName,
            int calories, double proteinGrams, double carbsGrams, double fatGrams, Double sodiumMg, Double sugarsGrams,
            Double saturatedFatGrams, String restaurantId, String restaurantLocationId, String restaurantMenuId,
            String catalogProductId, double quantity, Double transFatGrams
    ) {
        String ownerId = requireActiveOwner(scope);
        if (!Double.isFinite(quantity) || quantity <= 0d || calories * quantity > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("먹은 양은 0보다 큰 숫자로 입력하세요.");
        }
        String store = MealEntryPolicy.requireDiningOutStoreName(storeName);
        String menu = MealEntryPolicy.requireDiningOutMenuName(menuName);
        MealEntryPolicy.requireDiningOutMenuNutrition(
                calories, proteinGrams, carbsGrams, fatGrams,
                sodiumMg, sugarsGrams, saturatedFatGrams, transFatGrams
        );
        NutritionProfile profile = NutritionProfile.builder()
                .value(NutritionProfile.CALORIES_KCAL, (double) calories)
                .value(NutritionProfile.PROTEIN_GRAMS, proteinGrams)
                .value(NutritionProfile.CARBS_GRAMS, carbsGrams)
                .value(NutritionProfile.FAT_GRAMS, fatGrams)
                .value(NutritionProfile.SODIUM_MG, sodiumMg)
                .value(NutritionProfile.SUGARS_GRAMS, sugarsGrams)
                .value(NutritionProfile.SATURATED_FAT_GRAMS, saturatedFatGrams)
                .value(NutritionProfile.TRANS_FAT_GRAMS, transFatGrams)
                .build();
        NutritionFood food = NutritionFood.builder()
                .id(null)
                .ownerId(ownerId)
                .name(menu)
                .brand(store)
                .kind(NutritionFood.KIND_EXTERNAL_MENU)
                .category(NutritionFood.CATEGORY_OTHER)
                .basis(1d, NutritionUnit.SERVING)
                .prepState(NutritionFood.PREP_AS_SERVED)
                .profile(profile)
                .source("manual_estimate", "dining_out")
                .dataVersion(NutritionFood.DATA_VERSION_REQUIRED_SEVEN)
                .build();
        MealCompositionItem item = MealCompositionItem.from(food, quantity);
        MealItemSnapshot snapshot = MealItemSnapshot.of(item, 0);
        return insertDiningOutRecord(
                ownerId, date, mealTime, store, optional(branchName), menu,
                (int) Math.round(item.calories), item.proteinGrams, item.carbsGrams, item.fatGrams, snapshot,
                restaurantId, restaurantLocationId, restaurantMenuId, catalogProductId
        );
    }

@Override
    public String saveDiningOutMenuItems(AccountScope scope, String date, String mealTime,
                                        List<DiningOutMenuIntake> inputs) {
        String ownerId = requireActiveOwner(scope);
        if (inputs == null || inputs.isEmpty()) throw new IllegalArgumentException("외식 메뉴를 하나 이상 추가하세요.");
        PreparedDining prepared = prepareDiningMenus(ownerId, inputs);
        NutritionTotals total = prepared.totals;
        DiningOutMealInput first = inputs.get(0).getInput();
        return insertComplexDiningOutRecord(ownerId, date, mealTime, first.getStoreName(), first.getBranchName(),
                null, null, prepared.menus, (int) Math.round(total.calories()), total.proteinGrams(), total.carbsGrams(),
                total.fatGrams(), null, null, first.getQuantity(), prepared.consumptions.get(0), prepared.consumptions);
    }

    @Override
    public String saveMealItems(AccountScope scope, String date, String mealTime,
                                List<MealCompositionItem> foods, List<DiningOutMenuIntake> inputs) {
        return saveMealItems(scope, date, mealTime, foods, inputs, null);
    }

    @Override
    public MealRecordEditSnapshot loadMealForEditing(AccountScope scope, String recordId) {
        requireActiveOwner(scope);
        return editingStorage.load(scope, recordId);
    }

    @Override
    public boolean updateMealItems(AccountScope scope, MealRecordEditRequest request, String mealTime,
                                   List<MealCompositionItem> foods, List<DiningOutMenuIntake> inputs) {
        requireActiveOwner(scope);
        return roomDatabase.runInTransaction(() -> {
            MealRecordsRoomEntity target = editingStorage.requireTarget(scope, request);
            if (request.getFoodItemIds().size() != foods.size() || request.getMenuItemIds().size() != inputs.size()) {
                throw new IllegalArgumentException("수정할 식단 구성을 다시 확인하세요.");
            }
            saveMealItems(scope, target.getDate(), mealTime, foods, inputs, request);
            return true;
        });
    }

    private String saveMealItems(AccountScope scope, String date, String mealTime,
                                 List<MealCompositionItem> foods, List<DiningOutMenuIntake> inputs,
                                 @Nullable MealRecordEditRequest edit) {
        if (foods == null || inputs == null) throw new IllegalArgumentException("식단 내용을 확인하세요.");
        if (foods.isEmpty() && inputs.isEmpty()) throw new IllegalArgumentException("음식을 하나 이상 담으세요.");
        if (edit == null && inputs.isEmpty()) return saveFoodMealItems(scope, date, mealTime, foods);
        if (edit == null && foods.isEmpty()) return saveDiningOutMenuItems(scope, date, mealTime, inputs);
        String ownerId = requireActiveOwner(scope);
        List<MealCompositionItem> consumedItems = new ArrayList<>(foods);
        List<MealItemSnapshot> snapshots = prepareFoodSnapshots(consumedItems);
        PreparedDining prepared = prepareDiningMenus(ownerId, new ArrayList<>(inputs));
        NutritionTotals.Builder combined = NutritionTotals.builder();
        for (MealCompositionItem item : consumedItems) combined.add(item.profile);
        for (int index = 0; index < prepared.menus.size(); index++) {
            combined.add(prepared.menus.get(index).menu.profile.scaled(prepared.consumptions.get(index).consumedFraction));
            for (DiningOutOption component : prepared.menus.get(index).diningOutOptions)
                combined.add(component.consumedProfile());
        }
        NutritionTotals totals = combined.build();
        if (!Double.isFinite(totals.calories()) || totals.calories() > Integer.MAX_VALUE
                || !Double.isFinite(totals.proteinGrams()) || !Double.isFinite(totals.carbsGrams())
                || !Double.isFinite(totals.fatGrams())) throw new IllegalArgumentException("식단 합계가 너무 큽니다.");
        LocalDate today = LocalDate.now();
        LocalDate recordDate = MealEntryPolicy.requireRecordDate(date, today);
        String eatenAt = MealEntryPolicy.eatenAt(recordDate, mealTime, ZoneId.systemDefault());
        boolean backfilled = MealEntryPolicy.isBackfilled(recordDate, today);
        String now = now();
        String recordId = edit == null ? UUID.randomUUID().toString() : edit.getRecordId();
        int mealIndex = safeInt(mealDao.mealCountForDate(ownerId, recordDate.toString()));
        String mealLabel = MealEntryPolicy.labelForIndex(mealIndex);

        String metadata;
        try {
            JSONObject entry = new JSONObject(foodMetadata(mealLabel, eatenAt, snapshots.size() + prepared.menus.size()));
            entry.put("entry_kind", inputs.isEmpty() ? "food" : foods.isEmpty() ? "dining_out" : "mixed");
            if (!inputs.isEmpty()) entry.put("consumption_scope", "per_menu");
            metadata = entry.toString();
        } catch (Exception error) {
            throw new IllegalStateException("식단 정보를 만들지 못했습니다.", error);
        }
        boolean diningOnly = foods.isEmpty();
        DiningOutMealInput firstMenu = inputs.isEmpty() ? null : inputs.get(0).getInput();
        String firstName = diningOnly ? firstMenu.getMenuName() : consumedItems.get(0).food.displayName();
        MealRecordsRoomEntity record = new MealRecordsRoomEntity(
                recordId,
                ownerId,
                recordDate.toString(),
                MealEntryPolicy.previewTitle(firstName, snapshots.size() + prepared.menus.size(), mealLabel + " 식사"),
                diningOnly ? MealRecordKind.DINING_OUT : MealRecordKind.FOOD,
                null,
                diningOnly ? firstMenu.getStoreName() : null,
                diningOnly ? firstMenu.getBranchName() : null,
                diningOnly ? firstName : null,
                diningOnly && inputs.size() == 1 ? firstMenu.getRestaurantId() : null,
                diningOnly && inputs.size() == 1 ? firstMenu.getRestaurantLocationId() : null,
                diningOnly && inputs.size() == 1 ? firstMenu.getRestaurantMenuId() : null,
                diningOnly && inputs.size() == 1 ? firstMenu.getCatalogProductId() : null,
                null,
                null,
                inputs.isEmpty() ? null : DiningOutConsumption.CONTRACT_VERSION,
                Math.round(totals.calories()),
                totals.proteinGrams(),
                totals.carbsGrams(),
                totals.fatGrams(),
                now,
                backfilled ? 1L : 0L,
                backfilled ? now : null,
                backfilled ? "manual past meal entry" : null,
                now,
                null,
                DEVICE_ID,
                "fitness",
                "fitness",
                metadata,
                1L
        );

        roomDatabase.runInTransaction(() -> {
            requireActiveOwner(scope);
            MealRecordEditingStorage.Replacement replacement = edit == null ? null
                    : editingStorage.beginReplacement(scope, edit, record);
            if (replacement == null) mealDao.insertRecord(record);
            for (int index = 0; index < snapshots.size(); index++) {
                String itemId = insertItemSnapshot(recordId, snapshots.get(index), now, ownerId, null, null, null, null);
                if (replacement != null) replacement.preserve(edit.getFoodItemIds().get(index), itemId, false);
            }
            for (int index = 0; index < prepared.menus.size(); index++) {
                MealMenuSelection menu = prepared.menus.get(index);
                String itemId = insertComplexMenuSnapshot(recordId, menu, snapshots.size() + index, now, ownerId,
                        null, null, menu.menu.quantity, menu.diningOutOptions);
                DiningOutConsumption consumption = prepared.consumptions.get(index);
                mealDao.insertConsumption(new MealRecordItemConsumptionsRoomEntity(
                        UUID.randomUUID().toString(), ownerId, recordId, itemId, DiningOutConsumption.CONTRACT_VERSION,
                        DiningOutConsumption.CONSUMER_SCOPE_SELF, (long) consumption.dinerCount, consumption.consumedFraction,
                        consumption.shareMethod, consumption.confidence, now, now, null, DEVICE_ID));
                if (replacement != null) replacement.preserve(edit.getMenuItemIds().get(index), itemId, true,
                        inputs.get(index).getComponents() != null);
            }
        });
        return recordId;
    }

    private List<MealItemSnapshot> prepareFoodSnapshots(List<MealCompositionItem> consumedItems) {
        List<MealItemSnapshot> snapshots = new ArrayList<>();
        for (int index = 0; index < consumedItems.size(); index++) {
            MealCompositionItem item = consumedItems.get(index);
            if (item == null || item.food == null || !Double.isFinite(item.quantity)
                    || item.quantity <= 0d || !Double.isFinite(item.food.basisAmount)
                    || item.food.basisAmount <= 0d) {
                throw new IllegalArgumentException("음식별 먹은 양을 확인하세요.");
            }
            if (item.food.isDiningOutMenu() || item.food.isDiningOutComponent()) {
                throw new IllegalArgumentException("외식 메뉴는 외식 입력에서 기록하세요.");
            }
            if (item.food.id != null && item.food.id.startsWith("meal-record:")
                    && (item.profile.value(NutritionProfile.CARBS_GRAMS) == null
                    || item.profile.value(NutritionProfile.FAT_GRAMS) == null)) {
                throw new IllegalArgumentException("요약만 남은 기록입니다. 해당 음식을 빼고 음식과 양을 다시 선택하세요.");
            }
            for (Double value : item.profile.asMap().values()) {
                if (value != null && (!Double.isFinite(value) || value < 0d)) {
                    throw new IllegalArgumentException("음식별 먹은 양이 너무 큽니다. 입력한 값을 확인하세요.");
                }
            }
            NutritionConsistencyPolicy.validate(item.profile);
            snapshots.add(MealItemSnapshot.of(item, index));
        }
        return snapshots;
    }

    private PreparedDining prepareDiningMenus(String ownerId, List<DiningOutMenuIntake> inputs) {
        List<MealMenuSelection> menus = new ArrayList<>();
        List<DiningOutConsumption> consumptions = new ArrayList<>();
        NutritionTotals.Builder totals = NutritionTotals.builder();
        for (DiningOutMenuIntake intake : inputs) {
            if (intake == null) throw new IllegalArgumentException("외식 메뉴에 빈 항목이 있습니다.");
            DiningOutMealInput input = intake.getInput();
            MealEntryPolicy.requireDiningOutStoreName(input.getStoreName());
            MealEntryPolicy.requireDiningOutMenuName(input.getMenuName());
            MealEntryPolicy.requireDiningOutMenuNutrition(intake.getCaloriesKcal(), input.getProteinGrams(),
                    input.getCarbsGrams(), input.getFatGrams(), input.getSodiumMg(),
                    input.getSugarsGrams(), input.getSaturatedFatGrams(), input.getTransFatGrams());
            double quantity = requireNominalServings(input.getQuantity());
            DiningOutConsumption consumption = intake.getConsumption() == null
                    ? DiningOutConsumption.manual(1, intake.getConsumedFraction())
                    : DiningOutConsumption.fromSnapshot(intake.getConsumption().dinerCount, intake.getConsumedFraction(),
                            intake.getConsumption().shareMethod, intake.getConsumption().confidence);
            NutritionProfile profile = NutritionProfile.builder()
                    .value(NutritionProfile.CALORIES_KCAL, intake.getCaloriesKcal())
                    .value(NutritionProfile.PROTEIN_GRAMS, input.getProteinGrams())
                    .value(NutritionProfile.CARBS_GRAMS, input.getCarbsGrams())
                    .value(NutritionProfile.FAT_GRAMS, input.getFatGrams())
                    .value(NutritionProfile.SODIUM_MG, input.getSodiumMg())
                    .value(NutritionProfile.SUGARS_GRAMS, input.getSugarsGrams())
                    .value(NutritionProfile.SATURATED_FAT_GRAMS, input.getSaturatedFatGrams())
                    .value(NutritionProfile.TRANS_FAT_GRAMS, input.getTransFatGrams()).build();
            JSONObject source;
            try {
                source = new JSONObject(intake.getSourceReference() == null ? "{}" : intake.getSourceReference());
                source.put("restaurant_name", input.getStoreName());
                source.put("branch_name", input.getBranchName());
                for (String key : new String[]{"restaurant_id", "restaurant_location_id", "restaurant_menu_id", "catalog_product_id"})
                    source.remove(key);
                putOptional(source, "restaurant_id", input.getRestaurantId());
                putOptional(source, "restaurant_location_id", input.getRestaurantLocationId());
                putOptional(source, "restaurant_menu_id", input.getRestaurantMenuId());
                putOptional(source, "catalog_product_id", input.getCatalogProductId());
            } catch (Exception error) {
                throw new IllegalArgumentException("메뉴 식별정보를 저장하지 못했습니다.", error);
            }
            NutritionFood food = NutritionFood.builder().id(intake.getNutritionFoodId()).ownerId(ownerId)
                    .name(input.getMenuName()).brand(input.getStoreName()).kind(NutritionFood.KIND_EXTERNAL_MENU)
                    .basis(1d, NutritionUnit.SERVING).prepState(NutritionFood.PREP_AS_SERVED).profile(profile)
                    .source("manual_estimate", source.toString()).dataVersion(NutritionFood.DATA_VERSION_REQUIRED_SEVEN).build();
            MealCompositionItem menu = MealCompositionItem.from(food, quantity);
            List<com.yeonsik.fitnessapp.data.DiningOutComponent> components = intake.getComponents() == null
                    ? Collections.emptyList() : new ArrayList<>(intake.getComponents());
            for (com.yeonsik.fitnessapp.data.DiningOutComponent component : components) {
                if (component == null) throw new IllegalArgumentException("외식 구성품을 확인하세요.");
                NutritionConsistencyPolicy.validate(component.profile);
                for (Double value : component.consumedProfile().asMap().values()) {
                    if (value != null && (!Double.isFinite(value) || value < 0d))
                        throw new IllegalArgumentException("구성품의 수량과 영양정보를 확인하세요.");
                }
                totals.add(component.consumedProfile());
            }
            menus.add(components.isEmpty() ? MealMenuSelection.standalone(menu)
                    : MealMenuSelection.diningOut(menu, ownerId, input.getStoreName(), components));
            consumptions.add(consumption);
            totals.add(menu.profile.scaled(consumption.consumedFraction));
        }
        NutritionTotals total = totals.build();
        if (!Double.isFinite(total.calories()) || total.calories() > Integer.MAX_VALUE
                || !Double.isFinite(total.proteinGrams()) || !Double.isFinite(total.carbsGrams())
                || !Double.isFinite(total.fatGrams())) {
            throw new IllegalArgumentException("메뉴 영양정보 합계가 너무 큽니다.");
        }
        return new PreparedDining(menus, consumptions, total);
    }

    private static final class PreparedDining {
        final List<MealMenuSelection> menus;
        final List<DiningOutConsumption> consumptions;
        final NutritionTotals totals;

        PreparedDining(List<MealMenuSelection> menus, List<DiningOutConsumption> consumptions, NutritionTotals totals) {
            this.menus = menus;
            this.consumptions = consumptions;
            this.totals = totals;
        }
    }


    @Override
    public String saveComplexDiningOutMeal(
            AccountScope scope,
            String date,
            String mealTime,
            String storeName,
            String branchName,
            DiningOutIdentity identity,
            String fulfillmentMode,
            java.util.List<MealMenuSelection> menuSelections,
            double nominalServings,
            DiningOutConsumption consumption
    ) {
        String ownerId = requireActiveOwner(scope);
        if (consumption == null) {
            throw new IllegalArgumentException("공유 외식 섭취 정보가 필요합니다.");
        }
        List<MealMenuSelection> menus = menuSelections == null
                ? Collections.emptyList()
                : new ArrayList<>(menuSelections);
        if (menus.isEmpty()) {
            throw new IllegalArgumentException("외식 메뉴를 하나 이상 추가하세요.");
        }
        double normalizedNominalServings = requireNominalServings(nominalServings);
        String normalizedStore = MealEntryPolicy.requireDiningOutStoreName(storeName);
        String normalizedBranch = identity == null
                ? optional(branchName)
                : identity.branchName;
        String normalizedFulfillment = fulfillmentMode == null
                ? null
                : DiningOutFulfillmentMode.require(fulfillmentMode);

        NutritionTotals.Builder totalBuilder = NutritionTotals.builder();
        for (MealMenuSelection menu : menus) {
            if (menu == null || menu.menu == null) {
                throw new IllegalArgumentException("외식 메뉴에 빈 항목이 있습니다.");
            }
            NutritionConsistencyPolicy.validate(menu.menu.profile);
            totalBuilder.add(menu.menu.profile.scaled(consumption.consumedFraction));
            for (DiningOutOption option : menu.diningOutOptions) {
                NutritionConsistencyPolicy.validate(option.profile);
                totalBuilder.add(option.consumedProfile());
            }
        }
        NutritionTotals total = totalBuilder.build();
        Double calories = total.total(NutritionProfile.CALORIES_KCAL).completeValue();
        Double protein = total.total(NutritionProfile.PROTEIN_GRAMS).completeValue();
        Double carbs = total.total(NutritionProfile.CARBS_GRAMS).completeValue();
        Double fat = total.total(NutritionProfile.FAT_GRAMS).completeValue();
        if (calories == null || protein == null || carbs == null || fat == null) {
            throw new IllegalArgumentException(
                    "복합 외식 메뉴의 칼로리·탄수화물·단백질·지방은 모두 확인되어야 합니다."
            );
        }

        String templateId = compositionTemplateId(menus);
        Integer templateRevision = compositionTemplateRevision(menus);
        return insertComplexDiningOutRecord(
                ownerId,
                date,
                mealTime,
                normalizedStore,
                normalizedBranch,
                identity,
                normalizedFulfillment,
                menus,
                (int) Math.round(calories),
                protein,
                carbs,
                fat,
                templateId,
                templateRevision,
                normalizedNominalServings,
                consumption,
                null
        );
    }

    private String insertComplexDiningOutRecord(
            String ownerId,
            String date,
            String mealTime,
            String storeName,
            String branchName,
            DiningOutIdentity identity,
            String fulfillmentMode,
            List<MealMenuSelection> menus,
            int calories,
            double protein,
            double carbs,
            double fat,
            String templateId,
            Integer templateRevision,
            double nominalServings,
            DiningOutConsumption consumption,
            @Nullable List<DiningOutConsumption> menuConsumptions
    ) {
        LocalDate today = LocalDate.now();
        LocalDate recordDate = MealEntryPolicy.requireRecordDate(date, today);
        String eatenAt = MealEntryPolicy.eatenAt(recordDate, mealTime, ZoneId.systemDefault());
        boolean backfilled = MealEntryPolicy.isBackfilled(recordDate, today);
        String now = now();
        String recordId = UUID.randomUUID().toString();
        int mealIndex = safeInt(mealDao.mealCountForDate(ownerId, recordDate.toString()));
        String menuName = menus.get(0).menu.food.name;
        List<DiningOutOption> options = diningOutOptions(menus);
        String metadata = complexDiningMetadata(
                mealIndex,
                eatenAt,
                storeName,
                branchName,
                menuName,
                identity,
                fulfillmentMode,
                menus.size(),
                options.size(),
                templateId,
                templateRevision,
                consumption
        );
        if (menuConsumptions != null) {
            try {
                JSONObject perMenu = new JSONObject(metadata);
                perMenu.remove("consumed_fraction");
                perMenu.remove("diner_count");
                perMenu.remove("share_method");
                perMenu.remove("confidence");
                perMenu.put("consumption_scope", "per_menu");
                metadata = perMenu.toString();
            } catch (Exception error) {
                throw new IllegalStateException("메뉴별 섭취정보를 만들지 못했습니다.", error);
            }
        }
        MealRecordsRoomEntity record = new MealRecordsRoomEntity(
                recordId,
                ownerId,
                recordDate.toString(),
                menuName,
                MealRecordKind.DINING_OUT,
                fulfillmentMode,
                storeName,
                branchName,
                menuName,
                identity == null ? null : identity.restaurantId,
                identity == null ? null : identity.restaurantLocationId,
                identity == null ? null : identity.restaurantMenuId,
                identity == null ? null : identity.catalogProductId,
                templateId,
                templateRevision == null ? null : templateRevision.longValue(),
                DiningOutConsumption.CONTRACT_VERSION,
                Math.round(calories),
                protein,
                carbs,
                fat,
                now,
                backfilled ? 1L : 0L,
                backfilled ? now : null,
                backfilled ? "manual past dining-out entry" : null,
                now,
                null,
                DEVICE_ID,
                "fitness",
                "fitness",
                metadata,
                1L
        );
        roomDatabase.runInTransaction(() -> {
            mealDao.insertRecord(record);
            List<String> menuItemIds = new ArrayList<>();
            for (int index = 0; index < menus.size(); index++) {
                MealMenuSelection menu = menus.get(index);
                if (menu == null) {
                    throw new IllegalArgumentException("외식 메뉴에 빈 항목이 있습니다.");
                }
                List<DiningOutOption> menuOptions = menu.diningOutOptions;
                String itemId = insertComplexMenuSnapshot(
                        recordId,
                        menu,
                        index,
                        now,
                        ownerId,
                        templateId,
                        templateRevision,
                        menuConsumptions == null ? nominalServings : menu.menu.quantity,
                        menuOptions
                );
                menuItemIds.add(itemId);
            }
            for (int index = 0; index < menuItemIds.size(); index++) {
                String itemId = menuItemIds.get(index);
                DiningOutConsumption itemConsumption = menuConsumptions == null ? consumption : menuConsumptions.get(index);
                mealDao.insertConsumption(new MealRecordItemConsumptionsRoomEntity(
                        UUID.randomUUID().toString(),
                        ownerId,
                        recordId,
                        itemId,
                        DiningOutConsumption.CONTRACT_VERSION,
                        DiningOutConsumption.CONSUMER_SCOPE_SELF,
                        (long) itemConsumption.dinerCount,
                        itemConsumption.consumedFraction,
                        itemConsumption.shareMethod,
                        itemConsumption.confidence,
                        now,
                        now,
                        null,
                        DEVICE_ID
                ));
            }
        });
        return recordId;
    }

    private String insertDiningOutRecord(
            String ownerId,
            String date,
            String mealTime,
            String store,
            String branch,
            String menu,
            int calories,
            double protein,
            double carbs,
            double fat,
            MealItemSnapshot snapshot,
            String restaurantId,
            String restaurantLocationId,
            String restaurantMenuId,
            String catalogProductId
    ) {
        LocalDate today = LocalDate.now();
        LocalDate recordDate = MealEntryPolicy.requireRecordDate(date, today);
        String eatenAt = MealEntryPolicy.eatenAt(recordDate, mealTime, ZoneId.systemDefault());
        boolean backfilled = MealEntryPolicy.isBackfilled(recordDate, today);
        String now = now();
        String recordId = UUID.randomUUID().toString();
        int mealIndex = safeInt(mealDao.mealCountForDate(ownerId, recordDate.toString()));

        MealRecordsRoomEntity record = new MealRecordsRoomEntity(
                recordId,
                ownerId,
                recordDate.toString(),
                menu,
                MealRecordKind.DINING_OUT,
                null,
                store,
                branch,
                menu,
                optional(restaurantId),
                optional(restaurantLocationId),
                optional(restaurantMenuId),
                optional(catalogProductId),
                null,
                null,
                null,
                calories,
                protein,
                carbs,
                fat,
                now,
                backfilled ? 1L : 0L,
                backfilled ? now : null,
                backfilled ? "manual past dining-out entry" : null,
                now,
                null,
                DEVICE_ID,
                "fitness",
                "fitness",
                diningMetadata(
                        mealIndex,
                        eatenAt,
                        store,
                        branch,
                        menu,
                        restaurantId,
                        restaurantLocationId,
                        restaurantMenuId,
                        catalogProductId
                ),
                1L
        );

        roomDatabase.runInTransaction(() -> {
            mealDao.insertRecord(record);
            insertItemSnapshot(recordId, snapshot, now, ownerId);
        });
        return recordId;
    }

    private String insertComplexMenuSnapshot(
            String recordId,
            MealMenuSelection menu,
            int menuIndex,
            String now,
            String ownerId,
            String templateId,
            Integer templateRevision,
            double nominalServings,
            List<DiningOutOption> options
    ) {
        String itemId = insertItemSnapshot(
                recordId,
                MealItemSnapshot.of(menu.menu, menuIndex),
                now,
                ownerId,
                templateId,
                templateRevision,
                "whole_menu",
                nominalServings
        );
        for (int index = 0; index < menu.components.size(); index++) {
            DiningOutOption option = options == null || index >= options.size()
                    ? null
                    : options.get(index);
            MealItemSnapshot component = option == null
                    ? MealItemSnapshot.of(menu.components.get(index), index)
                    : MealItemSnapshot.of(
                            menu.components.get(index),
                            index,
                            option.groupKey,
                            option.groupType,
                            option.role,
                            option.memberId
                    );
            insertComponentSnapshot(
                    recordId,
                    itemId,
                    component,
                    now,
                    ownerId,
                    option == null ? null : option.consumedFraction,
                    option == null ? null : option.provisionType
            );
        }
        return itemId;
    }

    private void insertItemSnapshot(String recordId, MealItemSnapshot snapshot, String now, String ownerId) {
        insertItemSnapshot(recordId, snapshot, now, ownerId, null, null, null, null);
    }

    private String insertItemSnapshot(
            String recordId,
            MealItemSnapshot snapshot,
            String now,
            String ownerId,
            String templateId,
            Integer templateRevision,
            String portionBasis,
            Double nominalServings
    ) {
        String itemId = UUID.randomUUID().toString();
        Map<String, Double> typed = snapshot.typedNutritionColumns();
        MealRecordItemsRoomEntity item = new MealRecordItemsRoomEntity(
                itemId,
                ownerId,
                recordId,
                null,
                null,
                optional(snapshot.foodId),
                snapshot.foodNameSnapshot,
                snapshot.brandSnapshot,
                snapshot.manufacturerNameSnapshot,
                snapshot.brandNameSnapshot,
                snapshot.subBrandNameSnapshot,
                snapshot.productNameSnapshot,
                snapshot.packageAmountSnapshot,
                snapshot.packageUnitSnapshot,
                snapshot.packageCountSnapshot == null ? null : snapshot.packageCountSnapshot.longValue(),
                snapshot.foodKindSnapshot,
                snapshot.quantity,
                snapshot.unit,
                snapshot.basisAmountSnapshot,
                snapshot.basisUnitSnapshot,
                portionBasis,
                nominalServings,
                snapshot.prepStateSnapshot,
                required(typed, NutritionProfile.CALORIES_KCAL),
                required(typed, NutritionProfile.PROTEIN_GRAMS),
                required(typed, NutritionProfile.CARBS_GRAMS),
                required(typed, NutritionProfile.FAT_GRAMS),
                typed.get(NutritionProfile.SODIUM_MG),
                typed.get(NutritionProfile.SATURATED_FAT_GRAMS),
                typed.get(NutritionProfile.SUGARS_GRAMS),
                typed.get(NutritionProfile.FIBER_GRAMS),
                typed.get(NutritionProfile.ADDED_SUGARS_GRAMS),
                typed.get(NutritionProfile.TRANS_FAT_GRAMS),
                typed.get(NutritionProfile.CHOLESTEROL_MG),
                snapshot.sourceTypeSnapshot,
                snapshot.sourceReferenceSnapshot,
                snapshot.sourceVersionSnapshot,
                (long) snapshot.foodDataVersionSnapshot,
                (long) snapshot.orderIndex,
                now,
                now,
                null,
                DEVICE_ID
        );
        mealDao.insertItem(item);

        for (MealItemSnapshot.MicronutrientRow row : snapshot.micronutrientRows()) {
            mealDao.insertNutrient(new MealRecordItemNutrientsRoomEntity(
                    UUID.randomUUID().toString(),
                    ownerId,
                    recordId,
                    itemId,
                    row.nutrientCode,
                    row.amount,
                    row.unit,
                    now,
                    now,
                    null,
                    DEVICE_ID
                ));
        }
        return itemId;
    }

    private void insertComponentSnapshot(
            String recordId,
            String itemId,
            MealItemSnapshot snapshot,
            String now,
            String ownerId,
            Double consumedFraction,
            String provisionType
    ) {
        Map<String, Double> typed = snapshot.typedNutritionColumns();
        String componentId = UUID.randomUUID().toString();
        mealDao.insertComponent(new MealRecordItemComponentsRoomEntity(
                componentId,
                ownerId,
                recordId,
                itemId,
                snapshot.compositionGroupKeySnapshot,
                snapshot.compositionGroupTypeSnapshot,
                provisionType,
                snapshot.compositionRoleSnapshot,
                snapshot.compositionMemberIdSnapshot,
                optional(snapshot.foodId),
                snapshot.foodNameSnapshot,
                snapshot.brandSnapshot,
                snapshot.foodKindSnapshot,
                snapshot.quantity,
                snapshot.unit,
                snapshot.basisAmountSnapshot,
                snapshot.basisUnitSnapshot,
                snapshot.prepStateSnapshot,
                consumedFraction,
                typed.get(NutritionProfile.CALORIES_KCAL),
                typed.get(NutritionProfile.PROTEIN_GRAMS),
                typed.get(NutritionProfile.CARBS_GRAMS),
                typed.get(NutritionProfile.FAT_GRAMS),
                typed.get(NutritionProfile.SODIUM_MG),
                typed.get(NutritionProfile.SATURATED_FAT_GRAMS),
                typed.get(NutritionProfile.SUGARS_GRAMS),
                typed.get(NutritionProfile.FIBER_GRAMS),
                typed.get(NutritionProfile.ADDED_SUGARS_GRAMS),
                typed.get(NutritionProfile.TRANS_FAT_GRAMS),
                typed.get(NutritionProfile.CHOLESTEROL_MG),
                snapshot.sourceTypeSnapshot,
                snapshot.sourceReferenceSnapshot,
                snapshot.sourceVersionSnapshot,
                (long) snapshot.foodDataVersionSnapshot,
                (long) snapshot.orderIndex,
                now,
                now,
                null,
                DEVICE_ID
        ));
        for (MealItemSnapshot.MicronutrientRow row : snapshot.micronutrientRows()) {
            mealDao.insertComponentNutrient(new MealRecordItemComponentNutrientsRoomEntity(
                    UUID.randomUUID().toString(),
                    ownerId,
                    recordId,
                    itemId,
                    componentId,
                    row.nutrientCode,
                    row.amount,
                    row.unit,
                    now,
                    now,
                    null,
                    DEVICE_ID
            ));
        }
    }

    private List<DiningOutOption> diningOutOptions(List<MealMenuSelection> menus) {
        List<DiningOutOption> options = new ArrayList<>();
        for (MealMenuSelection menu : menus) {
            if (menu != null) {
                options.addAll(menu.diningOutOptions);
            }
        }
        return options;
    }

    private String compositionTemplateId(List<MealMenuSelection> menus) {
        for (DiningOutOption option : diningOutOptions(menus)) {
            if (option == null || option.sourceReference == null) {
                continue;
            }
            try {
                String id = new JSONObject(option.sourceReference)
                        .optString("composition_template_id", "")
                        .trim();
                if (!id.isEmpty()) {
                    return id;
                }
            } catch (Exception ignored) {
                // Legacy source references may not contain a template identity.
            }
        }
        return null;
    }

    private Integer compositionTemplateRevision(List<MealMenuSelection> menus) {
        for (DiningOutOption option : diningOutOptions(menus)) {
            if (option == null || option.sourceReference == null) {
                continue;
            }
            try {
                JSONObject source = new JSONObject(option.sourceReference);
                if (!source.has("composition_template_revision")
                        || source.isNull("composition_template_revision")) {
                    continue;
                }
                int revision = source.optInt("composition_template_revision", 0);
                return revision <= 0 ? null : revision;
            } catch (Exception ignored) {
                // Legacy source references may not contain a template revision.
            }
        }
        return null;
    }

    private String complexDiningMetadata(
            int mealIndex,
            String eatenAt,
            String storeName,
            String branchName,
            String menuName,
            DiningOutIdentity identity,
            String fulfillmentMode,
            int menuCount,
            int optionCount,
            String templateId,
            Integer templateRevision,
            DiningOutConsumption consumption
    ) {
        try {
            JSONObject metadata = new JSONObject();
            metadata.put("item_type", "meal");
            metadata.put("meal_kind", MealRecordKind.DINING_OUT);
            metadata.put("meal_type", MealEntryPolicy.labelForIndex(mealIndex));
            metadata.put("eaten_at", eatenAt);
            metadata.put("store_name", storeName);
            putOptional(metadata, "branch_name", branchName);
            metadata.put("menu_name", menuName);
            metadata.put("nutrition_status", "estimated");
            metadata.put("nutrition_source", "catalog_snapshot");
            metadata.put("estimated", true);
            metadata.put("composition_version", "3");
            metadata.put("composition_contract", CompositionTemplate.CONTRACT_VERSION);
            metadata.put("composition_kind", templateId == null ? "ad_hoc_selection" : "template");
            metadata.put("item_count", menuCount);
            metadata.put("option_count", optionCount);
            metadata.put("diner_count", consumption.dinerCount);
            metadata.put("consumed_fraction", consumption.consumedFraction);
            metadata.put("share_method", consumption.shareMethod);
            metadata.put("confidence", consumption.confidence);
            putOptional(metadata, "fulfillment_mode", fulfillmentMode);
            putOptional(metadata, "composition_template_id", templateId);
            if (templateRevision == null) {
                metadata.put("composition_template_revision", JSONObject.NULL);
            } else {
                metadata.put("composition_template_revision", templateRevision);
            }
            if (identity != null) {
                metadata.put("identity_contract", DiningOutIdentity.CONTRACT_VERSION);
                metadata.put("identity_namespace", DiningOutIdentity.NAMESPACE);
                putOptional(metadata, "location_source_namespace", identity.locationSourceNamespace);
                metadata.put("restaurant_id", identity.restaurantId);
                metadata.put("restaurant_name", identity.restaurantName);
                metadata.put("restaurant_location_id", identity.restaurantLocationId);
                putOptional(metadata, "source_location_code", identity.sourceLocationCode);
                putOptional(metadata, "restaurant_menu_id", identity.restaurantMenuId);
                putOptional(metadata, "catalog_product_id", identity.catalogProductId);
            }
            return metadata.toString();
        } catch (Exception error) {
            throw new IllegalStateException("복합 외식 메타데이터를 만들지 못했습니다.", error);
        }
    }

    private static double requireNominalServings(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value <= 0d || value > 100d) {
            throw new IllegalArgumentException("메뉴 제공량은 0보다 크고 100 이하이어야 합니다.");
        }
        return value;
    }

    @Override
    public boolean updateMealTime(AccountScope scope, String recordId, String mealTime) {
        String ownerId = requireActiveOwner(scope);
        String normalizedId = optional(recordId);
        if (normalizedId == null) {
            return false;
        }
        return roomDatabase.runInTransaction(() -> {
            MealRoomDao.EditableMealRecord existing = mealDao.editableMealRecord(
                    normalizedId, ownerId, DEVICE_ID
            );
            return existing != null && updateMealDateTime(scope, normalizedId, existing.getDate(), mealTime);
        });
    }

    @Override
    public boolean updateMealDateTime(AccountScope scope, String recordId, String date, String mealTime) {
        String ownerId = requireActiveOwner(scope);
        String normalizedId = optional(recordId);
        if (normalizedId == null) {
            return false;
        }
        return roomDatabase.runInTransaction(() -> {
            MealRoomDao.EditableMealRecord existing = mealDao.editableMealRecord(
                    normalizedId, ownerId, DEVICE_ID
            );
            if (existing == null) {
                return false;
            }
            if (com.yeonsik.fitnessapp.feature.meal.model.PhotoEstimateMeal.isPhotoEstimate(existing.getMetadata())) {
                return new PhotoEstimateMealStorage(roomDatabase).move(scope, normalizedId, date, mealTime);
            }
            LocalDate recordDate = MealEntryPolicy.requireRecordDate(date, LocalDate.now());
            String time = MealEntryPolicy.requireMealTime(mealTime);
            String eatenAt = MealEntryPolicy.eatenAt(recordDate, time, ZoneId.systemDefault());
            String metadata = metadataWithEatenAt(existing.getMetadata(), eatenAt);
            return mealDao.updateMealDateTimeMetadata(
                    normalizedId, ownerId, DEVICE_ID, recordDate.toString(), metadata, now()
            ) > 0;
        });
    }

    @Override
    public boolean deleteMeal(AccountScope scope, String recordId) {
        String ownerId = requireActiveOwner(scope);
        String normalizedId = optional(recordId);
        if (normalizedId == null) {
            return false;
        }
        String timestamp = now();
        final int[] deleted = new int[]{0};
        roomDatabase.runInTransaction(() -> {
            deleted[0] = mealDao.tombstoneMealRecord(
                    normalizedId, ownerId, timestamp, timestamp
            );
            mealDao.tombstoneMealItems(normalizedId, ownerId, timestamp, timestamp);
            mealDao.tombstoneMealNutrients(normalizedId, ownerId, timestamp, timestamp);
            mealDao.tombstoneMealComponents(normalizedId, ownerId, timestamp, timestamp);
            mealDao.tombstoneMealConsumptions(normalizedId, ownerId, timestamp, timestamp);
            mealDao.tombstoneMealComponentNutrients(normalizedId, ownerId, timestamp, timestamp);
        });
        return deleted[0] > 0;
    }

    private static String metadataWithEatenAt(String metadata, String eatenAt) {
        try {
            JSONObject values = new JSONObject(metadata == null ? "{}" : metadata);
            values.put("eaten_at", eatenAt);
            return values.toString();
        } catch (Exception error) {
            throw new IllegalStateException("끼니 메타데이터를 수정하지 못했습니다.", error);
        }
    }

    private String foodMetadata(String mealLabel, String eatenAt, int itemCount) {
        try {
            JSONObject metadata = new JSONObject();
            metadata.put("item_type", "meal");
            metadata.put("meal_kind", MealRecordKind.FOOD);
            metadata.put("meal_type", mealLabel);
            metadata.put("eaten_at", eatenAt);
            metadata.put("estimated", "false");
            metadata.put("composition_version", "2");
            metadata.put("item_count", String.valueOf(itemCount));
            return metadata.toString();
        } catch (Exception error) {
            throw new IllegalStateException("식단 메타데이터를 만들지 못했습니다.", error);
        }
    }

    private String diningMetadata(
            int mealIndex,
            String eatenAt,
            String store,
            String branch,
            String menu,
            String restaurantId,
            String restaurantLocationId,
            String restaurantMenuId,
            String catalogProductId
    ) {
        try {
            JSONObject json = new JSONObject();
            json.put("item_type", "meal");
            json.put("meal_kind", MealRecordKind.DINING_OUT);
            json.put("meal_type", MealEntryPolicy.labelForIndex(mealIndex));
            json.put("eaten_at", eatenAt);
            json.put("store_name", store);
            if (branch != null) json.put("branch_name", branch);
            json.put("menu_name", menu);
            json.put("nutrition_status", "estimated");
            json.put("nutrition_source", "manual_estimate");
            json.put("estimated", "true");
            putOptional(json, "restaurant_id", restaurantId);
            putOptional(json, "restaurant_location_id", restaurantLocationId);
            putOptional(json, "restaurant_menu_id", restaurantMenuId);
            putOptional(json, "catalog_product_id", catalogProductId);
            json.put("composition_version", "3");
            json.put("composition_contract", CompositionTemplate.CONTRACT_VERSION);
            json.put("composition_kind", "standalone");
            json.put("item_count", "1");
            json.put("option_count", "0");
            return json.toString();
        } catch (Exception error) {
            throw new IllegalStateException("외식 메타데이터를 만들지 못했습니다.", error);
        }
    }

    private String requireActiveOwner(AccountScope scope) {
        String requested = scope == null ? "" : scope.getOwnerId().trim();
        if (requested.isEmpty() || !requested.equals(userId)) {
            throw new IllegalStateException("계정이 전환되어 식단 저장을 취소했습니다.");
        }
        return requested;
    }

    private static Double required(Map<String, Double> values, String key) {
        Double value = values.get(key);
        if (value == null) {
            throw new IllegalStateException("필수 영양소가 없습니다: " + key);
        }
        return value;
    }

    private static String now() {
        return DateTimeFormatter.ISO_INSTANT.format(OffsetDateTime.now(ZoneOffset.UTC));
    }

    private static int safeInt(long value) {
        return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) value;
    }

    private static String optional(String value) {
        String normalized = value == null ? "" : value.trim();
        return normalized.isEmpty() ? null : normalized;
    }

    private static void putOptional(JSONObject values, String key, String value) throws Exception {
        String normalized = optional(value);
        if (normalized != null) values.put(key, normalized);
    }
}
