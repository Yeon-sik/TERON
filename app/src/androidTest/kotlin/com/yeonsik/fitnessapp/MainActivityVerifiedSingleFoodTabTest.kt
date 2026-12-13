package com.yeonsik.fitnessapp

import androidx.compose.ui.test.*
import com.yeonsik.fitnessapp.data.VerifiedFoodCatalogSeed
import com.yeonsik.fitnessapp.feature.meal.ui.MealCatalogCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainActivityVerifiedSingleFoodTabTest : MealDraftComposeFixture(seedCatalog = true) {
    private fun searchIngredients(query: String) {
        category(MealCatalogCategory.INGREDIENT)
        compose.onNodeWithTag("meal-catalog-query").performScrollTo().performTextReplacement(query)
        compose.waitUntil(8_000) { state.query == query && state.searchCompleted }
        assertEquals(null, state.searchError)
        compose.onNodeWithTag("meal-food-results").performScrollTo()
    }

    private fun result(id: String, name: String): SemanticsNodeInteraction {
        val food = state.searchResults.single { it.id == id }
        assertTrue(VerifiedFoodCatalogSeed.isVerifiedSeedFood(food))
        val tag = "food-result-$id"
        compose.onNodeWithTag("meal-food-results").performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag).assertIsDisplayed()
            .assert(hasText(name)).assert(hasText("공식 DB · K-FIND", substring = true))
    }

    private fun confirmAndCheckCart(id: String, name: String) {
        compose.onNodeWithTag("meal-add-confirm").assertIsEnabled().performClick()
        compose.onNodeWithTag("meal-entry-cart").performScrollTo().performClick()
        compose.onNodeWithTag("meal-cart-food-$id").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(name).assertExists()
        assertEquals(id, state.foodItems.single().food.id)
    }

    @Test fun verifiedSingleFoodTabShowsBuiltInFoodAndAddsItToCurrentMealDraft() {
        val id = "kfind:R106-092000001-0000"
        searchIngredients("브로콜리")
        result(id, "브로콜리").performClick()
        confirmAndCheckCart(id, "브로콜리")
    }

    @Test fun verifiedSingleFoodSearchDistinguishesRawAndGrilledFish() {
        val raw = "kfind:R211-201174001-0000"
        val grilled = "kfind:R211-201174050-0000"
        searchIngredients("연어")
        result(raw, "연어회(홍연어·생것 기준)").assert(hasText("어류·해산물 · 생것", substring = true))
        result(grilled, "연어구이(홍연어)").assert(hasText("어류·해산물 · 구이", substring = true)).performClick()
        confirmAndCheckCart(grilled, "연어구이(홍연어)")
    }
}
