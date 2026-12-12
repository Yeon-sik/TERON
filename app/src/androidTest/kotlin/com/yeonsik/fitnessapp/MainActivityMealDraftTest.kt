package com.yeonsik.fitnessapp

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.AnnotatedString
import com.yeonsik.fitnessapp.data.NutritionProfile
import com.yeonsik.fitnessapp.feature.meal.ui.MealCatalogCategory
import com.yeonsik.fitnessapp.feature.meal.ui.mealFoodConsumedQuantity
import com.yeonsik.fitnessapp.feature.meal.ui.mealFoodNutritionTotals
import com.yeonsik.fitnessapp.feature.nutrition.model.PortionInputMode
import com.yeonsik.fitnessapp.state.FitnessScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainActivityMealDraftTest : MealDraftComposeFixture() {
    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))

    private fun fill(label: String, value: String) {
        field(label).performScrollTo().performTextReplacement(value)
    }

    private fun assertBlank(label: String) {
        field(label).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }

    private fun visitWorkoutAndReturn() {
        compose.runOnIdle { navigation.navigate(FitnessScreen.WORKOUT) }
        compose.onNodeWithTag("meal-entry-find").assertDoesNotExist()
        compose.runOnIdle { navigation.navigate(FitnessScreen.MEALS) }
        compose.onNodeWithTag("meal-entry-find").assertExists()
    }

    private fun newRecipe() {
        compose.waitUntil(8_000) { model.nutritionEditor.uiState.value?.loading == false }
        click("내 요리 등록 · 레시피 저장")
    }

    @Test fun mealBuilderDraftSurvivesNavigationCloseReopenAndExplicitReset() {
        category(MealCatalogCategory.RECIPE)
        click("내 요리 만들기 · 저장한 구성")
        newRecipe()
        fill("요리 이름", "내 메뉴")
        visitWorkoutAndReturn()
        field("요리 이름").assertTextContains("내 메뉴")

        // The recipe editor is a second dialog above the meal draft.
        compose.runOnIdle { model.nutritionEditor.close() }
        field("요리 이름").assertDoesNotExist()
        click("내 요리 만들기 · 저장한 구성")
        field("요리 이름").assertTextContains("내 메뉴")

        click("내 식단 목록")
        newRecipe()
        assertBlank("요리 이름")
        assertEquals("", model.nutritionEditor.uiState.value?.name)
    }

    @Test fun directFoodAndFinishedProductDraftsSurviveNavigationAndReset() {
        category(MealCatalogCategory.INGREDIENT)
        click("재료 직접 등록")
        fill("식품명", "내 단일 식품")
        fill("칼로리 kcal", "123")
        visitWorkoutAndReturn()
        field("식품명").assertTextContains("내 단일 식품")
        field("칼로리 kcal").assertTextContains("123")

        category(MealCatalogCategory.PRODUCT)
        click("제품 직접 등록")
        fill("식품명", "내 완제품")
        visitWorkoutAndReturn()
        field("식품명").assertTextContains("내 완제품")
        click("직접 입력 닫기")
        field("식품명").assertDoesNotExist()
        click("제품 직접 등록")
        field("식품명").assertTextContains("내 완제품")

        // The current editor retains a draft on close. Choosing another date resets the draft.
        click("직접 입력 닫기")
        compose.onNodeWithText("닫기").performClick()
        compose.onNodeWithContentDescription("이전 날짜").performScrollTo().performClick()
        compose.waitUntil(8_000) { state.date == "2026-10-11" }
        click("식단 기록하기")
        category(MealCatalogCategory.PRODUCT)
        click("제품 직접 등록")
        assertBlank("식품명")
        assertBlank("칼로리 kcal")
    }

    @Test fun savedFinishedProductUsesServingPercentageAndScalesAtFiftyPercent() {
        category(MealCatalogCategory.PRODUCT)
        click("제품 직접 등록")
        fill("식품명", "즉시 추가 완제품")
        fill("제품 1개 용량 · g", "100")
        fill("칼로리 kcal", "200")
        click("나트륨·당류·포화지방·트랜스지방 입력 (선택)")
        fill("탄수화물 (총) g", "20")
        fill("단백질 g", "10")
        fill("지방 (총) g", "5")
        fill("당류 g (선택)", "4")
        fill("포화지방 g (선택)", "2")
        fill("나트륨 mg (선택)", "300")
        click("내 식품으로 등록")
        compose.waitUntil(8_000) { state.selectedFood != null || state.error != null }
        val food = checkNotNull(state.selectedFood) { state.error.orEmpty() }
        assertTrue(food.isPackagedFood())
        compose.onNodeWithTag("meal-entry-cart").performScrollTo().performClick()
        compose.onNodeWithContentDescription("즉시 추가 완제품 수정").performScrollTo().performClick()
        val percent = "meal-food-percent-${food.id}"
        compose.onNodeWithTag("$percent-toggle").performScrollTo().performClick()
        compose.onNodeWithTag("$percent-50").performScrollTo().performClick()
        compose.onNodeWithTag("meal-cart-calories").assertTextEquals("100 kcal")
        compose.onNodeWithText("실제 0.5 개", substring = true).assertExists()

        val item = state.foodItems.single()
        assertEquals(PortionInputMode.COUNT, item.amountMode)
        assertEquals("1", item.quantity)
        assertEquals("50", item.consumedPercent)
        assertEquals(50.0, checkNotNull(mealFoodConsumedQuantity(item)), 0.001)
        val totals = mealFoodNutritionTotals(listOf(item))
        val saved = checkNotNull(catalog.findFoodById(food.id))
        for ((key, half) in mapOf(
            NutritionProfile.CALORIES_KCAL to 100.0, NutritionProfile.CARBS_GRAMS to 10.0,
            NutritionProfile.PROTEIN_GRAMS to 5.0, NutritionProfile.FAT_GRAMS to 2.5,
            NutritionProfile.SUGARS_GRAMS to 2.0, NutritionProfile.SATURATED_FAT_GRAMS to 1.0,
            NutritionProfile.SODIUM_MG to 150.0
        )) {
            assertEquals(key, half, totals.total(key).knownSum(), 0.001)
            assertEquals(key, half * 2, checkNotNull(saved.profile.value(key)), 0.001)
        }
    }
}
