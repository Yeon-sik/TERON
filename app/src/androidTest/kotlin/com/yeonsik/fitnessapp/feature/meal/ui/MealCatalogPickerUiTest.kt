package com.yeonsik.fitnessapp.feature.meal.ui

import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.yeonsik.fitnessapp.core.ui.FitnessComposeTheme
import com.yeonsik.fitnessapp.data.*
import com.yeonsik.fitnessapp.feature.nutrition.model.FoodPortionDraft
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

class MealCatalogPickerUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun ordinaryFoodSearchTogglesAddCancelAndAddWithoutResettingQueryOrResults() {
        val food = foods(1).single()
        var state by mutableStateOf(foodState().copy(query = "식품", searchResults = listOf(food), foodPortions = emptyList()))
        compose.setContent { FitnessComposeTheme(false) { MealCatalogSearch(actions { name, args ->
            when (name) {
                "selectFood" -> state = state.copy(foodPortions = state.foodPortions + FoodPortionDraft(args!![0] as NutritionFood, "100"))
                "removeFood" -> state = state.copy(foodPortions = state.foodPortions.filterNot { it.food.id == args!![0] })
            }
        }, state) } }
        compose.onNodeWithText("담기").assertExists()
        compose.onNodeWithTag("food-result-${food.id}").performClick()
        compose.runOnIdle { assertTrue(mealFoodItems(state).isEmpty()) }
        compose.onNodeWithTag("meal-add-confirm").performClick()
        compose.onNodeWithText("담기 취소").assertExists()
        compose.runOnIdle { assertEquals(1, mealFoodItems(state).size) }
        compose.onNodeWithTag("food-result-${food.id}").performClick()
        compose.onNodeWithText("담기").assertExists()
        compose.runOnIdle {
            assertTrue(mealFoodItems(state).isEmpty())
            assertEquals("식품", state.query)
            assertEquals(listOf(food), state.searchResults)
        }
        compose.onNodeWithTag("food-result-${food.id}").performClick()
        compose.onNodeWithTag("meal-add-confirm").performClick()
        compose.onNodeWithText("담기 취소").assertExists()
        compose.runOnIdle { assertEquals(1, mealFoodItems(state).size) }
    }

    @Test fun includedDiningMenuStillReviewsInsteadOfCancelling() {
        val menu = foods(1, dining = true).single()
        var reviewed: String? = null
        var removed = false
        compose.setContent { FitnessComposeTheme(false) {
            MealCatalogSearch(actions { name, _ -> if (name == "removeFood") removed = true },
                diningState().copy(searchResults = listOf(menu), selectedFood = menu),
                onReviewFood = { reviewed = it.id })
        } }
        compose.onNodeWithText("담김 · 수정").assertExists()
        compose.onNodeWithText("담기 취소").assertDoesNotExist()
        compose.onNodeWithTag("food-result-${menu.id}").performClick()
        compose.runOnIdle { assertEquals(menu.id, reviewed); assertFalse(removed) }
    }

    @Test fun allFoodResultsStayInABoundedListAndTheHundredthCanBeAdded() {
        var state by mutableStateOf(foodState())
        var addedId: String? = null
        compose.setContent { FitnessComposeTheme(false) { MealEntryDialog(actions { name, args ->
            if (name == "selectFood") {
                val food = args!![0] as NutritionFood
                addedId = food.id
                state = state.copy(foodPortions = state.foodPortions + FoodPortionDraft(food, "100"))
            }
        }, state, PriceTraceUiState.Idle, "6끼") } }
        val list = compose.onNodeWithTag("meal-food-results").performScrollTo()
        assertBounded("meal-food-results", 288f)
        compose.onNodeWithText("음식 100개 · 목록 안에서 스크롤").assertExists()
        list.performScrollToIndex(99)
        compose.onNodeWithTag("food-result-food-99").assertIsDisplayed().performClick()
        compose.onNodeWithTag("meal-add-confirm").performClick()
        compose.runOnIdle { assertEquals("food-99", addedId) }
        compose.onNodeWithTag("meal-entry-save").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("담은 음식 2개 보기").assertIsDisplayed()
        list.performScrollTo().performScrollToIndex(0)
        savePreview("meal-food-scroll-list.png", "6끼 기록")
    }

    @Test fun quantityIsConfirmedBeforeAddingAndSurvivesRecreation() {
        val product = NutritionFood.builder().id("product").ownerId("nutrition-owner").name("음료")
            .kind(NutritionFood.KIND_EXTERNAL_MENU).basis(100.0, NutritionUnit.MILLILITER)
            .packageAmount(250.0).packageUnit(NutritionUnit.MILLILITER)
            .profile(NutritionProfile.ofMacros(40.0, 0.0, 10.0, 0.0)).build()
        var selected: FoodPortionDraft? = null
        val restoration = StateRestorationTester(compose)
        restoration.setContent { FitnessComposeTheme(false) {
            MealCatalogSearch(actions { name, args ->
                if (name == "selectFood") selected = FoodPortionDraft(args!![0] as NutritionFood,
                    args[1] as String, args[2] as com.yeonsik.fitnessapp.feature.nutrition.model.PortionInputMode)
            }, foodState().copy(searchResults = listOf(product), foodPortions = emptyList()))
        } }
        compose.onNodeWithTag("food-result-product").performClick()
        compose.runOnIdle { assertNull(selected) }
        compose.onNodeWithTag("meal-add-quantity").performTextReplacement("2.5")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("meal-add-quantity").assertTextContains("2.5")
        compose.onNodeWithTag("meal-add-mode-BASIS").performClick()
        compose.onNodeWithTag("meal-add-quantity").assertTextContains("625")
        compose.onNodeWithTag("meal-add-quantity").performTextReplacement("0")
        compose.onNodeWithTag("meal-add-confirm").assertIsNotEnabled()
        compose.onNodeWithTag("meal-add-quantity").performTextReplacement("300")
        compose.onNodeWithTag("meal-add-confirm").performClick()
        compose.runOnIdle {
            assertEquals("300", selected!!.quantity)
            assertEquals(300.0, selected!!.amount!!, 0.0)
        }
        compose.onNodeWithTag("meal-add-quantity").assertDoesNotExist()
    }

    @Test fun cancellingQuantityDoesNotAddFood() {
        var added = false
        compose.setContent { FitnessComposeTheme(false) {
            MealCatalogSearch(actions { name, _ -> if (name == "selectFood") added = true },
                foodState().copy(foodPortions = emptyList()))
        } }
        compose.onNodeWithTag("food-result-food-0").performClick()
        compose.onNodeWithTag("meal-add-cancel").performClick()
        compose.runOnIdle { assertFalse(added) }
        compose.onNodeWithTag("meal-add-quantity").assertDoesNotExist()
    }

    @Test fun aLongSelectedCompositionCanEditOneRowWithSaveVisible() {
        var state by mutableStateOf(foodState().copy(foodPortions = foods(40).map { FoodPortionDraft(it, "100") }))
        compose.setContent { FitnessComposeTheme(false) { MealEntryDialog(actions { name, args ->
            if (name == "updateFoodQuantity") state = state.copy(foodPortions = state.foodPortions.map {
                if (it.food.id == args!![0]) it.copy(quantity = args[1] as String) else it
            })
        }, state, PriceTraceUiState.Idle, "6끼") } }
        compose.onNodeWithTag("meal-cart-review").performClick()
        compose.onNodeWithContentDescription("식품 39 수정").performScrollTo().performClick()
        compose.onNodeWithContentDescription("식품 39 전체 양 늘리기").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("125", state.foodPortions.last().quantity) }
        compose.onNodeWithTag("meal-entry-save").assertIsDisplayed()
    }

    @Test fun loadingAndReadFailureHaveDistinctMessagesAndRetryTheCurrentQuery() {
        var state by mutableStateOf(foodState().copy(query = "밥", searchResults = emptyList(), searchLoading = true))
        var retriedQuery: String? = null
        compose.setContent { FitnessComposeTheme(false) { MealEntryDialog(actions { name, args ->
            if (name == "searchFood") retriedQuery = args!![0] as String
        }, state, PriceTraceUiState.Idle, "6끼") } }
        compose.onNodeWithText("음식 목록을 불러오는 중").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("‘밥’에 맞는 음식이 없어요.").assertDoesNotExist()
        compose.runOnIdle { state = state.copy(searchLoading = false, searchError = "목록을 불러오지 못했어요.") }
        compose.onNodeWithText("목록 다시 불러오기").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("밥", retriedQuery) }
        compose.onNodeWithTag("meal-food-results").assertDoesNotExist()
    }

    @Test fun noFoodMatchesOfferSearchResetAndFoodRegistration() {
        var cleared = false
        var opened = false
        compose.setContent { FitnessComposeTheme(false) { MealEntryDialog(actions { name, args ->
            if (name == "searchFood") cleared = args!![0] == ""
            if (name == "openNutritionEditor") opened = true
        }, foodState().copy(query = "없는 이름", searchResults = emptyList()), PriceTraceUiState.Idle, "6끼") } }
        compose.onNodeWithText("‘없는 이름’에 맞는 음식이 없어요.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("식품 등록 · 관리").performScrollTo().performClick()
        compose.onNodeWithText("검색 지우기").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(cleared); assertTrue(opened) }
    }

    @Test fun savedDiningMenusAreBoundedAndLoadTheExactSelectedFood() {
        val menus = foods(100, dining = true)
        var selectedId: String? = null
        compose.setContent { FitnessComposeTheme(false) { MealEntryDialog(actions { name, args ->
            if (name == "useDiningOutFood") selectedId = (args!![0] as NutritionFood).id
        }, diningState().copy(searchResults = menus, selectedFood = menus.first()), PriceTraceUiState.Idle, "7끼") } }
        compose.onNodeWithText("저장된 메뉴에서 선택").performScrollTo().performClick()
        compose.onNodeWithTag("meal-dining-results").performScrollTo()
        compose.onNodeWithTag("food-result-food-0").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "담김"))
        assertBounded("meal-dining-results", 288f)
        compose.onNodeWithTag("meal-dining-results").performScrollToIndex(99)
        compose.onNodeWithTag("food-result-food-99").performClick()
        compose.runOnIdle { assertEquals("food-99", selectedId) }
        compose.onNodeWithTag("meal-entry-save").assertIsDisplayed()
    }

    @Test fun diningSearchInputIsAlwaysVisibleAndTypingDispatchesTheSameQuery() {
        var query: String? = null
        compose.setContent { FitnessComposeTheme(false) { MealEntryDialog(actions { name, args ->
            if (name == "updateDiningSearchQuery") query = args!![0] as String
        }, diningState(), PriceTraceUiState.Idle, "7끼") } }
        compose.onNodeWithTag("meal-dining-query").performScrollTo().assertIsDisplayed().performTextInput("빅맥")
        compose.runOnIdle { assertEquals("빅맥", query) }
        compose.onNodeWithText("식당 · 메뉴 검색").assertDoesNotExist()
        compose.onNodeWithText("식당 검색", substring = false).assertDoesNotExist()
        compose.onNodeWithText("메뉴 이름으로 좁히기").assertDoesNotExist()
        compose.onNodeWithText("이 메뉴 불러오기").assertDoesNotExist()
    }

    @Test fun exactMenuResultsAreBoundedAndTappingDispatchesTheCompleteTarget() {
        val targets = (0 until 100).map { diningTarget(it) }
        var selected: com.yeonsik.fitnessapp.feature.meal.model.PriceTraceDiningTarget? = null
        compose.setContent { FitnessComposeTheme(false) { MealEntryDialog(actions { name, args ->
            if (name == "selectDiningTarget") selected = args!![0] as com.yeonsik.fitnessapp.feature.meal.model.PriceTraceDiningTarget
        }, diningState().copy(diningSearch = MealDiningSearchState("메뉴", targets, searched = true)), PriceTraceUiState.Idle, "7끼") } }
        compose.onNodeWithTag("meal-dining-targets").performScrollTo().performScrollToIndex(99)
        assertBounded("meal-dining-targets", 240f)
        compose.onNodeWithText("메뉴 99").performClick()
        compose.runOnIdle {
            assertEquals(targets.last(), selected)
            assertEquals("menu-99", selected!!.restaurantMenuId)
            assertEquals("product-99", selected!!.catalogProductId)
        }
        compose.onNodeWithTag("meal-dining-branches").assertDoesNotExist()
        compose.onNodeWithText("이 메뉴 불러오기").assertDoesNotExist()
        compose.onNodeWithTag("meal-entry-save").assertIsDisplayed()
    }

    @Test fun branchChooserAppearsForTheTappedMultiLocationMenuAndDispatchesItsExactLocation() {
        val target = diningTarget(1).copy(locations = listOf(
            com.yeonsik.fitnessapp.feature.meal.model.PriceTraceDiningLocation("branch-1", "본점"),
            com.yeonsik.fitnessapp.feature.meal.model.PriceTraceDiningLocation("branch-2", "강남점")))
        var state by mutableStateOf(diningState().copy(diningSearch = MealDiningSearchState("메뉴", listOf(target), searched = true)))
        var location: String? = null
        compose.setContent { FitnessComposeTheme(false) { MealEntryDialog(actions { name, args ->
            when (name) {
                "selectDiningTarget" -> state = state.copy(diningSearch = state.diningSearch.copy(pendingTarget = target))
                "selectDiningBranch" -> location = args!![0] as String
            }
        }, state, PriceTraceUiState.Idle, "7끼") } }
        compose.onNodeWithTag("meal-dining-branches").assertDoesNotExist()
        compose.onNodeWithTag("meal-dining-targets").performScrollTo()
        compose.onNodeWithText("메뉴 1").performClick()
        compose.onNodeWithTag("meal-dining-branches").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("meal-dining-branch-branch-2").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("branch-2", location) }
        compose.onNodeWithText("이 메뉴 불러오기").assertDoesNotExist()
    }

    @Test fun diningLoadingErrorAndNoResultAreVisibleAndRetryDoesNotRequireRestaurantSelection() {
        var state by mutableStateOf(diningState().copy(diningSearch = MealDiningSearchState(query = "빅맥", loading = true)))
        var retries = 0
        compose.setContent { FitnessComposeTheme(false) { MealEntryDialog(actions { name, _ ->
            if (name == "searchDiningTargets") retries++
        }, state, PriceTraceUiState.Idle, "7끼") } }
        compose.onNodeWithText("식당·메뉴 검색 중").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { state = state.copy(diningSearch = state.diningSearch.copy(loading = false, searched = true, error = "offline")) }
        compose.onNodeWithText("offline").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("메뉴 검색 다시 시도").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            state = state.copy(diningSearch = state.diningSearch.copy(error = null))
        }
        compose.onNodeWithText("검색 결과가 없습니다. 다른 식당·메뉴 이름을 검색하거나 아래에서 직접 입력하세요.")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("meal-entry-save").assertIsEnabled()
    }

    @Test fun missingVerifiedLocationShowsFeedbackAndKeepsManualDiningFieldsAvailable() {
        val target = diningTarget(1).copy(locations = emptyList())
        var selected: com.yeonsik.fitnessapp.feature.meal.model.PriceTraceDiningTarget? = null
        compose.setContent { FitnessComposeTheme(false) { MealEntryDialog(actions { name, args ->
            if (name == "selectDiningTarget") selected = args!![0] as com.yeonsik.fitnessapp.feature.meal.model.PriceTraceDiningTarget
        }, diningState().copy(diningSearch = MealDiningSearchState("메뉴", listOf(target), searched = true,
            error = "PriceTrace에서 확인된 지점이 없습니다. 아래에서 직접 입력할 수 있습니다.")), PriceTraceUiState.Idle, "7끼") } }
        compose.onNodeWithText("PriceTrace에서 확인된 지점이 없습니다. 아래에서 직접 입력할 수 있습니다.")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("meal-dining-targets").performScrollTo()
        compose.onNodeWithText("메뉴 1").performClick()
        compose.runOnIdle { assertTrue(selected!!.locations.isEmpty()) }
        compose.onNodeWithTag("meal-dining-branches").assertDoesNotExist()
        compose.onNode(hasSetTextAction() and hasText("상호명 (필수)")).performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("meal-dining-menu-name").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("meal-entry-save").assertIsEnabled()
    }

    private fun diningTarget(index: Int) = com.yeonsik.fitnessapp.feature.meal.model.PriceTraceDiningTarget(
        "restaurant-1", "식당", listOf(com.yeonsik.fitnessapp.feature.meal.model.PriceTraceDiningLocation("branch-1", "본점")),
        "menu-$index", "메뉴 $index", "product-$index")


    @Test fun largeTextAndDarkAppearanceKeepTheCompleteSaveButtonVisible() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                FitnessComposeTheme(true) { MealEntryDialog(actions(), foodState(), PriceTraceUiState.Idle, "12끼") }
            }
        }
        compose.onNodeWithTag("meal-food-results").performScrollTo()
        assertBounded("meal-food-results", 288f)
        val form = compose.onNodeWithTag("nutrition-entry-scroll").fetchSemanticsNode()
        val dialog = compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "12끼 기록")).fetchSemanticsNode()
        assertTrue("The list needs at least half of a portrait dialog",
            dialog.size.width >= dialog.size.height || form.boundsInRoot.height >= dialog.size.height * 0.5f)
        compose.onNodeWithTag("meal-cart-macro-탄수").assertDoesNotExist()
        compose.onNodeWithTag("meal-entry-save").revealMealFooter()
        val button = compose.onNodeWithTag("meal-entry-save").fetchSemanticsNode()
        assertEquals(button.size.height.toFloat(), button.boundsInRoot.height, 1f)
        val label = compose.onNodeWithText("12끼 기록하기", useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(label.size.height.toFloat(), label.boundsInRoot.height, 1f)
        savePreview("meal-food-scroll-dark-large-text.png", "12끼 기록")
    }

    private fun foods(count: Int, dining: Boolean = false) = (0 until count).map {
        NutritionFood.builder().id("food-$it").ownerId("nutrition-owner").name(if (dining) "외식 메뉴 $it" else "식품 $it")
            .kind(if (dining) NutritionFood.KIND_EXTERNAL_MENU else NutritionFood.KIND_INGREDIENT)
            .source("manual_estimate", null).basis(if (dining) 1.0 else 100.0, if (dining) NutritionUnit.SERVING else NutritionUnit.GRAM)
            .profile(NutritionProfile.ofMacros(150.0, 3.0, 33.0, 1.0)).build()
    }

    private fun foodState() = MealUiState.Ready("fitness-owner", "2026-10-04", true, false, "", foods(100), DiningOutDraft(time = "12:30"),
        foodPortions = listOf(FoodPortionDraft(foods(1).first(), "100")))

    private fun diningState() = MealUiState.Ready("fitness-owner", "2026-10-04", true, true, "", emptyList(),
        DiningOutDraft(store = "식당", menu = "비빔밥", calories = "600", protein = "40", carbs = "80", fat = "20"), category = MealCatalogCategory.DINING_OUT)

    private fun actions(onAction: (String, Array<out Any?>?) -> Unit = { _, _ -> }): MealScreenActions =
        Proxy.newProxyInstance(MealScreenActions::class.java.classLoader, arrayOf(MealScreenActions::class.java)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "MealCatalogActions"
                else -> { onAction(method.name, args); null }
            }
        } as MealScreenActions

    private fun assertBounded(tag: String, maxDp: Float) {
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        assertTrue("$tag must stay within $maxDp dp", compose.onNodeWithTag(tag).fetchSemanticsNode().size.height <= maxDp * density + 1f)
    }

    private fun savePreview(name: String, title: String) {
        val folder = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("codex-meal-review")!!
        folder.mkdirs()
        val bitmap = compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)).captureToImage().asAndroidBitmap()
        File(folder, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
