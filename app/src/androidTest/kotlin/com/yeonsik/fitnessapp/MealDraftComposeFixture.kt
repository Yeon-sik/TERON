package com.yeonsik.fitnessapp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.yeonsik.fitness.shared.core.account.AccountScope
import com.yeonsik.fitnessapp.app.navigation.AppNavigationViewModel
import com.yeonsik.fitnessapp.config.SupabaseConfig
import com.yeonsik.fitnessapp.core.database.FitnessRoomDatabase
import com.yeonsik.fitnessapp.core.ui.FitnessComposeTheme
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import com.yeonsik.fitnessapp.data.NutritionFood
import com.yeonsik.fitnessapp.data.VerifiedFoodCatalogSeed
import com.yeonsik.fitnessapp.feature.home.model.HomeSnapshot
import com.yeonsik.fitnessapp.feature.home.ui.HomeUiState
import com.yeonsik.fitnessapp.feature.meal.data.MealRecordRepository
import com.yeonsik.fitnessapp.feature.meal.ui.*
import com.yeonsik.fitnessapp.feature.nutrition.data.NutritionCatalogRepository
import com.yeonsik.fitnessapp.feature.nutrition.model.PortionInputMode
import com.yeonsik.fitnessapp.feature.nutrition.ui.NutritionEditorState
import com.yeonsik.fitnessapp.integration.nutrition.NutritionIntegrationService
import com.yeonsik.fitnessapp.integration.pricetrace.ProductReadV1Client
import com.yeonsik.fitnessapp.integration.pricetrace.RestaurantMenuReadV1Client
import com.yeonsik.fitnessapp.state.FitnessScreen
import com.yeonsik.fitnessapp.sync.SupabaseAuthManager
import org.junit.After
import org.junit.Before
import org.junit.Rule
import java.lang.reflect.Proxy
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Exercise the app's Meal route with production state holders and a fresh, offline Room. */
abstract class MealDraftComposeFixture(private val seedCatalog: Boolean = false) {
    @get:Rule val compose = createComposeRule()
    private val store = ViewModelStore()
    private val executor = Executors.newSingleThreadExecutor()
    private val scope = AccountScope("meal-draft-test")
    private lateinit var room: FitnessRoomDatabase
    protected lateinit var catalog: NutritionCatalogRepository
    protected lateinit var model: MealViewModel
    protected lateinit var navigation: AppNavigationViewModel
    protected val state get() = model.uiState.value as MealUiState.Ready

    @Before fun openMealDraft() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        room = Room.inMemoryDatabaseBuilder(context, FitnessRoomDatabase::class.java).build()
        if (seedCatalog) VerifiedFoodCatalogSeed.seedWithRoom(context, room)
        catalog = NutritionCatalogRepository(room, context, "nutrition-draft-test")
        val repository = MealRecordRepository(room, catalog, scope.ownerId)
        val integration = NutritionIntegrationService(catalog, catalog,
            ProductReadV1Client(SupabaseConfig.empty()), RestaurantMenuReadV1Client(SupabaseConfig.empty()),
            SupabaseAuthManager(null), SupabaseAuthManager(null))
        compose.runOnUiThread {
            navigation = AppNavigationViewModel(SavedStateHandle())
            store.put("navigation", navigation)
            navigation.openMealForDate("2026-10-12")
            model = MealViewModel(SavedStateHandle(), repository, catalog, integration,
                executor = executor, searchDelayMillis = 0)
            store.put("meal", model)
        }
        val actions = screenActions()
        compose.setContent {
            val route by navigation.uiState.observeAsState()
            if (route?.screen == FitnessScreen.MEALS) {
                val date = checkNotNull(route).selectedMealDate
                LaunchedEffect(date) { model.enter(scope, date) }
                val editor by model.uiState.observeAsState(MealUiState.Idle)
                val nutrition by model.nutritionEditor.uiState.observeAsState(NutritionEditorState())
                FitnessComposeTheme(false) {
                    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()
                        .verticalScroll(rememberScrollState()).padding(FitnessSpacing.page)) {
                        MealScreen(HomeUiState.Ready(HomeSnapshot(scope.ownerId, date, emptyList(), null,
                            emptyList(), emptyMap(), emptyMap(), null, emptyMap(), emptyMap(), emptyMap(),
                            null, null, emptyList(), emptyList())), editor, PriceTraceUiState.Idle,
                            NutritionPublicationUiState(), scope.ownerId, date, actions,
                            nutritionEditorState = nutrition, nutritionEditorActions = model.nutritionEditor)
                    }
                }
            }
        }
        click("식단 기록하기")
    }

    @After fun closeMealDraft() {
        compose.runOnUiThread { store.clear() }
        executor.shutdownNow()
        executor.awaitTermination(3, TimeUnit.SECONDS)
        if (::room.isInitialized) room.close()
    }

    protected fun click(text: String) {
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo().assertIsEnabled().performClick()
    }

    protected fun category(category: MealCatalogCategory) {
        compose.onNodeWithTag("meal-category-${category.name}").performScrollTo().performClick()
    }

    private fun screenActions() = Proxy.newProxyInstance(MealScreenActions::class.java.classLoader,
        arrayOf(MealScreenActions::class.java)) { proxy, method, args ->
        when (method.name) {
            "equals" -> proxy === args?.get(0)
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "Meal draft callbacks"
            "selectDate" -> navigation.selectMealDate(args!![0] as String)
            "startDraft" -> model.startDraft()
            "closeDraft" -> model.closeDraft()
            "chooseCategory" -> model.chooseCategory(args!![0] as MealCatalogCategory)
            "openNutritionEditor" -> model.nutritionEditor.open()
            "openManualFood" -> model.openManualFood()
            "closeManualFood" -> model.closeManualFood()
            "updateManualFood" -> model.updateManualFood(args!![0] as ManualFoodDraft)
            "saveManualFood" -> model.saveManualFood(scope)
            "updateFoodConsumedPercent" -> model.updateFoodConsumedPercent(args!![0] as String, args[1] as String)
            "searchFood" -> model.search(args!![0] as String)
            "selectFood" -> model.selectFood(args!![0] as NutritionFood, args[1] as String, args[2] as PortionInputMode)
            else -> error("Unexpected meal action ${method.name}")
        }
    } as MealScreenActions
}
