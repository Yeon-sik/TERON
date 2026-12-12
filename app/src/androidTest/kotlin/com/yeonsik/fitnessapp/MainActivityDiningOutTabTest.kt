package com.yeonsik.fitnessapp

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.yeonsik.fitness.shared.core.account.AccountScope
import com.yeonsik.fitnessapp.config.SupabaseConfig
import com.yeonsik.fitnessapp.core.database.FitnessDatabaseContract
import com.yeonsik.fitnessapp.core.database.FitnessRoomDatabase
import com.yeonsik.fitnessapp.core.database.FitnessRoomMigrations
import com.yeonsik.fitnessapp.core.ui.FitnessComposeTheme
import com.yeonsik.fitnessapp.data.*
import com.yeonsik.fitnessapp.feature.meal.data.MealReadRepository
import com.yeonsik.fitnessapp.feature.meal.data.MealRecordRepository
import com.yeonsik.fitnessapp.feature.meal.ui.*
import com.yeonsik.fitnessapp.feature.nutrition.data.NutritionCatalogRepository
import com.yeonsik.fitnessapp.feature.nutrition.data.NutritionTemplateRepository
import com.yeonsik.fitnessapp.feature.nutrition.model.PortionInputMode
import com.yeonsik.fitnessapp.integration.nutrition.NutritionIntegrationService
import com.yeonsik.fitnessapp.integration.pricetrace.ProductReadV1Client
import com.yeonsik.fitnessapp.integration.pricetrace.RestaurantMenuReadV1Client
import com.yeonsik.fitnessapp.sync.SupabaseAuthManager
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.UUID

/** Exercise the actual Compose editor, its ViewModel and Room using only synthetic local records. */
class MainActivityDiningOutTabTest {
    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = AccountScope("compose-meal-owner")
    private val date = "2026-10-12"
    private val models = ViewModelStore()
    private val onMealRoute = mutableStateOf(true)
    private var migrationFile: String? = null
    private val database = lazy {
        migrationFile?.let { file ->
            Room.databaseBuilder(context, FitnessRoomDatabase::class.java, file)
                .addMigrations(FitnessRoomMigrations.V61_TO_V62).build()
        } ?: Room.inMemoryDatabaseBuilder(context, FitnessRoomDatabase::class.java).build()
    }
    private val catalog by lazy { NutritionCatalogRepository(database.value, "compose-nutrition-owner") }
    private val templates by lazy { NutritionTemplateRepository(database.value, catalog, catalog.currentOwnerId()) }
    private lateinit var vm: MealViewModel
    private val state get() = vm.uiState.value as MealUiState.Ready

    @After fun close() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { models.clear() }
        if (database.isInitialized()) database.value.close()
        migrationFile?.let { context.deleteDatabase(it) }
    }

    @Test fun diningOutEntryOpensAfterDatabaseMigration() {
        // Use a private copy of the exported schema. Never open or replace the installed app's DB.
        val name = "meal-entry-${UUID.randomUUID()}.db"
        migrationFile = name
        val asset = "com.yeonsik.fitnessapp.core.database.FitnessRoomDatabase/61.json"
        val schema = InstrumentationRegistry.getInstrumentation().context.assets.open(asset).bufferedReader()
            .use { JSONObject(it.readText()).getJSONObject("database") }
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (index in 0 until entities.length()) {
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                fun create(row: JSONObject) = db.execSQL(row.getString("createSql").replace("\${TABLE_NAME}", table))
                create(entity)
                entity.optJSONArray("indices")?.let { indices ->
                    for (i in 0 until indices.length()) create(indices.getJSONObject(i))
                }
            }
            val queries = schema.getJSONArray("setupQueries")
            for (i in 0 until queries.length()) db.execSQL(queries.getString(i))
            db.version = 61
        }
        assertEquals(FitnessDatabaseContract.ROOM_VERSION, database.value.openHelper.writableDatabase.version)
        open()
        field("상호명 (필수)").performScrollTo().assertIsDisplayed()
        tag("meal-dining-menu-name").performScrollTo().assertIsDisplayed()
        assertNull(state.searchError)
    }

    @Test fun diningOutDraftSurvivesNavigationWithMenuOptionAndConsumedPercent() {
        open()
        field("상호명 (필수)").replace("보존 식당")
        field("지점명 (선택)").replace("본점")
        tag("meal-dining-menu-name").replace("비빔밥")
        val id = addComponent("김치")
        tag("meal-component-percent-$id").replace("60")
        reenterMealRoute()
        field("상호명 (필수)").assertTextContains("보존 식당")
        field("지점명 (선택)").assertTextContains("본점")
        tag("meal-dining-menu-name").assertTextContains("비빔밥")
        click("meal-component-edit-$id")
        tag("meal-component-name-$id").assertTextContains("김치")
        tag("meal-component-percent-$id").assertTextContains("60")
    }

    @Test fun diningOutMenuAndOptionUseSharedNutrientRows() {
        open()
        expandNutrients()
        val fields = mapOf(
            "칼로리 kcal" to NutritionProfile.CALORIES_KCAL,
            "탄수화물 (총) g" to NutritionProfile.CARBS_GRAMS,
            "단백질 g" to NutritionProfile.PROTEIN_GRAMS,
            "지방 (총) g" to NutritionProfile.FAT_GRAMS,
            "당류 g (선택)" to NutritionProfile.SUGARS_GRAMS,
            "포화지방 g (선택)" to NutritionProfile.SATURATED_FAT_GRAMS,
            "트랜스지방 g (선택)" to NutritionProfile.TRANS_FAT_GRAMS,
            "나트륨 mg (선택)" to NutritionProfile.SODIUM_MG
        )
        fields.keys.forEach { field(it).assertIsEnabled() }
        val id = addComponent("곁들임")
        fields.values.forEach { tag("meal-component-$it-$id").assert(hasSetTextAction()).assertIsEnabled() }
    }

    @Test fun diningOutValidationShowsInlineErrorAndClearsAfterFieldEdit() {
        open()
        field("상호명 (필수)").replace("검증 식당")
        val missingMenu = compose.onNodeWithText("먹은 메뉴를 입력하세요.")
        missingMenu.performScrollTo().assertIsDisplayed()
        tag("meal-dining-add").assertIsNotEnabled()
        tag("meal-dining-menu-name").replace("비빔밥")
        missingMenu.assertDoesNotExist()
        // Naming the item clears only the name error, not the required nutrition checks.
        tag("meal-dining-add").assertIsNotEnabled()
        enterMacros()
        tag("meal-dining-add").assertIsEnabled()
    }

    @Test fun diningOutTabSeparatesStoreAndMenuAndSavesTheEntry() {
        open()
        field("상호명 (필수)").replace("저장 식당")
        field("지점명 (선택)").replace("본점")
        tag("meal-dining-menu-name").replace("저장 메뉴")
        enterMacros()
        expandNutrients()
        field("나트륨 mg (선택)").replace("900")
        field("당류 g (선택)").replace("12")
        field("포화지방 g (선택)").replace("8")
        compose.onNodeWithText("다음에도 쓸 메뉴로 저장").performScrollTo().assertIsEnabled().performClick()
        awaitIdle()
        assertNull(state.error)
        assertEquals("저장 메뉴", state.selectedFood?.name)
        val saved = catalog.savedDiningOutMenus().single()
        assertEquals("저장 식당", saved.brand)
        assertEquals("저장 메뉴", saved.name)
        assertEquals(0, MealReadRepository(database.value).mealCount(scope, date))
        tag("meal-entry-save").revealMealFooter().assertIsEnabled().performClick()
        awaitIdle()
        assertNull(state.error)
        assertFalse(state.editing)
        val item = MealReadRepository(database.value).mealSnapshots(scope, date, date).single().items.single()
        assertEquals("저장 메뉴", item.foodName)
        val source = JSONObject(requireNotNull(item.sourceReference))
        assertEquals("저장 식당", source.getString("restaurant_name"))
        assertEquals("본점", source.getString("branch_name"))
        assertEquals(620.0, item.nutrition.calories!!, 0.001)
        assertEquals(900.0, item.nutrition.sodiumMg!!, 0.001)
        assertEquals(12.0, item.nutrition.sugarsGrams!!, 0.001)
        assertEquals(8.0, item.nutrition.saturatedFatGrams!!, 0.001)
    }

    @Test fun selectingRestaurantMenuFromMealCatalogOpensDiningOutEditor() {
        val food = saveMenu("카탈로그")
        open()
        pickSaved(food)
        field("상호명 (필수)").assertTextContains("카탈로그 식당")
        field("지점명 (선택)").assertTextContains("카탈로그 본점")
        tag("meal-dining-menu-name").assertTextContains("카탈로그 메뉴")
        field("칼로리 kcal").assertTextContains("620")
        assertEquals(food.id, state.selectedFood?.id)
    }

    @Test fun failedCatalogDiningOutMenuApplicationKeepsExistingMealEditorState() {
        val first = saveMenu("기존")
        val other = saveMenu("충돌")
        open()
        pickSaved(first)
        click("meal-dining-add")
        click("meal-category-ALL")
        searchResult(other, "meal-food-results").performClick()
        tag("meal-add-confirm").performClick()
        tag("meal-entry-error").assertTextContains("다른 식당", substring = true)
        tag("meal-catalog-query").assertTextContains(other.name)
        tag("meal-dining-menu-name").assertDoesNotExist()
        assertEquals(first.id, state.diningMenus.single().nutritionFoodId)
        assertEquals(MealCatalogCategory.ALL, state.category)
        assertTrue(state.foodItems.isEmpty())
    }

    @Test fun diningOutMenuAddCreatesAnotherTopLevelMenu() {
        open()
        field("상호명 (필수)").replace("공통 식당")
        listOf("주문 하나", "주문 둘", "주문 셋").forEachIndexed { index, name ->
            tag("meal-dining-menu-name").replace(name)
            enterMacros()
            click("meal-dining-add")
            compose.runOnIdle {
                assertEquals(index + 1, state.diningMenus.size)
                assertEquals("", state.draft.menu)
            }
        }
        click("meal-entry-cart")
        state.diningMenus.forEach { tag("meal-cart-dining-${it.id}").assertExists() }
        assertEquals(listOf("주문 하나", "주문 둘", "주문 셋"), state.diningMenus.map { it.draft.menu })
    }

    @Test fun switchingDiningOutMenusKeepsOptionsIsolatedAfterRerender() {
        val first = saveMenu("첫째")
        val second = saveMenu("둘째", linked = false)
        open()
        pickSaved(first)
        val a = addComponent("첫 반찬")
        click("meal-dining-add")
        pickSaved(second, pickerOpen = true)
        val b = addComponent("두번째 반찬")
        click("meal-dining-add")
        click("meal-entry-cart")
        compose.onNodeWithContentDescription("첫째 메뉴 수정").performScrollTo().performClick()
        tag("meal-component-edit-$a").assertTextContains("첫 반찬", substring = true)
        tag("meal-component-edit-$b").assertDoesNotExist()
        compose.onNodeWithContentDescription("둘째 메뉴 수정").performScrollTo().performClick()
        tag("meal-component-edit-$b").assertTextContains("두번째 반찬", substring = true)
        tag("meal-component-edit-$a").assertDoesNotExist()
    }

    @Test fun deletingDiningOutOptionDoesNotResurrectAfterRerender() {
        open()
        tag("meal-dining-menu-name").replace("메뉴 유지")
        val id = addComponent("삭제 반찬")
        click("meal-component-remove-$id")
        reenterMealRoute()
        tag("meal-component-edit-$id").assertDoesNotExist()
        tag("meal-component-add-current-menu").assertExists()
        tag("meal-dining-menu-name").assertTextContains("메뉴 유지")
        assertTrue(state.diningComponents.isEmpty())
    }

    @Test fun applyingDiningOutTemplateKeepsTheAppliedDraftAfterRerender() {
        val food = saveMenu("구성")
        saveTemplate(food.id)
        open()
        pickSaved(food)
        click("meal-component-saved-current-menu")
        awaitIdle()
        assertNull(state.componentChoicesError)
        val index = state.componentChoices.indexOfFirst { it.memberId == "kimchi-member" }
        assertTrue(index >= 0)
        click("meal-component-choice-current-menu-$index")
        reenterMealRoute()
        val selected = state.diningComponents.single()
        tag("meal-component-edit-${selected.id}").assertTextContains("김치", substring = true)
        assertEquals("kimchi-member", selected.memberId)
        assertEquals("구성 식당", state.draft.store)
        assertEquals("구성 메뉴", state.draft.menu)
        assertTrue(state.foodItems.isEmpty())
        assertEquals(food.id, state.selectedFood?.id)
    }

    @Test fun identityLessSavedMenuDoesNotOverrideExistingRestaurantScope() {
        val first = saveMenu("기존")
        val second = saveMenu("미연결", linked = false)
        open()
        pickSaved(first)
        click("meal-dining-add")
        pickSaved(second, pickerOpen = true)
        field("상호명 (필수)").assertTextContains("기존 식당")
        field("지점명 (선택)").assertTextContains("기존 본점")
        tag("meal-dining-menu-name").assertTextContains("미연결 메뉴")
        assertTrue(state.diningMenus.single().draft.restaurantId.isNotBlank())
        assertTrue(state.draft.restaurantMenuId.isBlank())
        assertTrue(state.draft.catalogProductId.isBlank())
    }

    @Test fun identityLessLegacyTemplateDoesNotOverrideExistingRestaurantScope() {
        val first = saveMenu("원래")
        saveTemplate(null)
        open()
        pickSaved(first)
        val original = state.draft
        click("meal-component-saved-current-menu")
        awaitIdle()
        // Current UI only offers templates linked to this menu. A rootless legacy template is excluded.
        assertNull(state.componentChoicesError)
        assertTrue(templates.listTemplates(CompositionTemplate.KIND_DINING_OUT).single().groups.isNotEmpty())
        assertTrue(state.componentChoices.none { it.memberId == "kimchi-member" })
        compose.onNodeWithText("저장된 구성이 없습니다.").assertExists()
        assertEquals(original, state.draft)
        assertTrue(state.draft.restaurantId.isNotBlank())
    }

    @Test fun differentPriceTraceRestaurantCannotBeLoadedIntoTheSameRecord() {
        val first = saveMenu("첫")
        val other = saveMenu("다른")
        open()
        pickSaved(first)
        click("meal-dining-add")
        val existing = state.diningMenus.single()
        pickSaved(other, pickerOpen = true)
        tag("meal-entry-error").assertTextContains("다른 식당", substring = true)
        assertEquals(existing, state.diningMenus.single())
        assertEquals(existing.draft.restaurantId, state.draft.restaurantId)
        assertEquals("", state.draft.menu)
        compose.runOnIdle {
            vm.applyPriceTraceSelection("another", "식당", "branch", "지점", "other", "메뉴", "product")
            assertTrue(state.error.orEmpty().contains("다른 식당"))
            assertEquals("", state.draft.menu)
            vm.applyPriceTraceSelection(existing.draft.restaurantId, existing.draft.store,
                existing.draft.restaurantLocationId, existing.draft.branch, "new-menu", "다음 메뉴", "new-product")
            assertNull(state.error)
            assertEquals("다음 메뉴", state.draft.menu)
            vm.clearCurrentDiningMenu()
            vm.removeDiningMenu(existing.id)
            vm.useDiningOutFood(other)
            assertEquals("다른 메뉴", state.draft.menu)
        }
    }

    private fun saveMenu(name: String, linked: Boolean = true): NutritionFood {
        fun id() = UUID.randomUUID().toString()
        val identity = if (linked) DiningOutIdentity.fromPriceTrace(id(), "$name 식당", id(),
            "$name 본점", id(), "$name 메뉴", id()) else null
        return checkNotNull(catalog.saveDiningOutMenuWithNutrition(
            "$name 식당", "$name 메뉴", 620, 40.0, 70.0, 20.0, null, null, null, "$name 본점", identity, null
        )) { "Failed to store the synthetic menu $name" }
    }

    private fun saveTemplate(rootId: String?) {
        val member = CompositionMember("kimchi-member", null, "김치", null, 1.0, NutritionUnit.SERVING,
            true, 0, null, NutritionProfile.empty())
        val group = CompositionGroup("group", "banchan", "banchan", "반찬",
            CompositionGroup.MODE_EXACTLY_ONE, 1, 1, 0, listOf(member))
        templates.saveTemplate(CompositionTemplate("template", catalog.currentOwnerId(), "예전 식당 · 예전 메뉴",
            CompositionTemplate.KIND_DINING_OUT, rootId, null, 1, listOf(group)))
    }

    private fun open() {
        val config = SupabaseConfig.empty()
        val integration = NutritionIntegrationService(catalog, catalog, ProductReadV1Client(config),
            RestaurantMenuReadV1Client(config), SupabaseAuthManager(null), SupabaseAuthManager(null), config)
        val meals = MealRecordRepository(database.value, catalog, scope.ownerId)
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                MealViewModel(SavedStateHandle(), meals, catalog, integration, searchDelayMillis = 0,
                    nutritionTemplates = templates) as T
        }
        compose.runOnIdle {
            vm = ViewModelProvider(models, factory)[MealViewModel::class.java]
            vm.enter(scope, date)
            vm.startDraft()
        }
        val actions = actions()
        compose.setContent {
            val editor by vm.uiState.observeAsState()
            val ready = editor as? MealUiState.Ready
            if (onMealRoute.value && ready != null && ready.editing) {
                FitnessComposeTheme(false) { MealEntryDialog(actions, ready, PriceTraceUiState.Idle, "식단") }
            }
        }
        click("meal-category-DINING_OUT")
        awaitIdle()
    }

    private fun reenterMealRoute() {
        compose.runOnIdle { onMealRoute.value = false }
        tag("meal-dining-menu-name").assertDoesNotExist()
        compose.runOnIdle {
            vm.enter(scope, date)
            onMealRoute.value = true
        }
        awaitIdle()
    }

    private fun awaitIdle() {
        compose.waitForIdle()
        compose.waitUntil(8_000) {
            !state.saving && !state.searchLoading && !state.componentChoicesLoading && !state.draftLoading
        }
        compose.waitForIdle()
    }

    private fun pickSaved(food: NutritionFood, pickerOpen: Boolean = false) {
        if (!pickerOpen) compose.onNodeWithText("저장된 메뉴에서 선택").performScrollTo().performClick()
        searchResult(food, "meal-dining-results").performClick()
        awaitIdle()
    }

    private fun searchResult(food: NutritionFood, list: String): SemanticsNodeInteraction {
        tag("meal-catalog-query").replace(food.name)
        awaitIdle()
        assertNull(state.searchError)
        tag(list).performScrollTo()
        return tag("food-result-${food.id}")
    }

    private fun addComponent(label: String): String {
        click("meal-component-add-current-menu")
        val id = compose.runOnIdle { state.diningComponents.single().id }
        tag("meal-component-name-$id").replace(label)
        return id
    }

    private fun enterMacros() {
        field("칼로리 kcal").replace("620")
        field("탄수화물 (총) g").replace("70")
        field("단백질 g").replace("40")
        field("지방 (총) g").replace("20")
    }

    private fun expandNutrients() {
        compose.onNodeWithText("나트륨·당류·포화지방·트랜스지방 입력 (선택)").performScrollTo().performClick()
    }

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))
    private fun tag(value: String) = compose.onNodeWithTag(value)
    private fun click(value: String) { tag(value).performScrollTo().assertIsEnabled().performClick() }
    private fun SemanticsNodeInteraction.replace(value: String) { performScrollTo().performTextReplacement(value) }

    /** Bind exercised UI callbacks to the same ViewModel operations as the app's navigation host. */
    private fun actions(): MealScreenActions = Proxy.newProxyInstance(
        MealScreenActions::class.java.classLoader, arrayOf(MealScreenActions::class.java)
    ) { proxy, method, args ->
        fun text() = args!![0] as String
        when (method.name) {
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "DiningEditorActions"
            "chooseCategory" -> vm.chooseCategory(args!![0] as MealCatalogCategory)
            "searchFood" -> vm.search(text())
            "selectFood" -> vm.selectFood(args!![0] as NutritionFood, args[1] as String, args[2] as PortionInputMode)
            "useDiningOutFood" -> vm.useDiningOutFood(args!![0] as NutritionFood)
            "updateDiningMenu" -> vm.updateDiningMenu(args!![0] as MealDiningDraftItem)
            "loadDiningComponentChoices" -> vm.loadDiningComponentChoices(text())
            "addDiningMenu" -> vm.addDiningMenu()
            "updateStore" -> vm.updateStore(text())
            "updateBranch" -> vm.updateBranch(text())
            "updateMenu" -> vm.updateMenu(text())
            "updateCalories" -> vm.updateCalories(text())
            "updateCarbs" -> vm.updateCarbs(text())
            "updateProtein" -> vm.updateProtein(text())
            "updateFat" -> vm.updateFat(text())
            "updateSodium" -> vm.updateSodium(text())
            "updateSugars" -> vm.updateSugars(text())
            "updateSaturatedFat" -> vm.updateSaturatedFat(text())
            "saveReusableDiningOutMenu" -> vm.saveReusableDiningOutMenu(scope)
            "saveFood" -> vm.saveFood(scope) {}
            else -> error("Unexpected meal action: ${method.name}")
        }
    } as MealScreenActions
}
