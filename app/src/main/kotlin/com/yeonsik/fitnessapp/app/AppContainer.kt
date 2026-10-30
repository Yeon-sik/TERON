package com.yeonsik.fitnessapp.app

import com.yeonsik.fitness.shared.core.account.AccountScope
import com.yeonsik.fitness.shared.feature.dailyworkout.DailyWorkoutRepository
import com.yeonsik.fitnessapp.feature.dailyworkout.AndroidDailyWorkoutStorage
import com.yeonsik.fitnessapp.feature.workout.data.WorkoutDailyReadRepository

import android.content.Context
import com.yeonsik.fitnessapp.feature.cardio.data.CardioRepository
import com.yeonsik.fitnessapp.config.NutritionSupabaseConfigStore
import com.yeonsik.fitnessapp.config.PriceTraceSupabaseConfigStore
import com.yeonsik.fitnessapp.config.SupabaseConfig
import com.yeonsik.fitnessapp.config.SupabaseConfigStore
import com.yeonsik.fitnessapp.config.MassUnitPreferences
import com.yeonsik.fitnessapp.config.ThemeModePreferences
import com.yeonsik.fitnessapp.core.account.AccountOwnershipService
import com.yeonsik.fitnessapp.core.database.FitnessRoomDatabase
import com.yeonsik.fitnessapp.core.database.FitnessRoomDatabaseProvider
import com.yeonsik.fitnessapp.core.database.RoomTransactionRunner
import com.yeonsik.fitnessapp.core.database.backup.RoomBackupDatabaseStorage
import com.yeonsik.fitnessapp.feature.body.data.BodyMetricsRepository
import com.yeonsik.fitnessapp.feature.nutrition.data.NutritionCatalogRepository
import com.yeonsik.fitnessapp.feature.nutrition.data.NutritionTemplateRepository
import com.yeonsik.fitnessapp.integration.pricetrace.ProductReadV1Client
import com.yeonsik.fitnessapp.integration.pricetrace.RestaurantMenuReadV1Client
import com.yeonsik.fitnessapp.feature.development.data.DevelopmentRepository
import com.yeonsik.fitnessapp.feature.recovery.data.RecoveryRepository
import com.yeonsik.fitnessapp.exercise.ExerciseMasterRepository
import com.yeonsik.fitness.shared.feature.cardio.api.CardioRepositoryApi
import com.yeonsik.fitnessapp.feature.cardio.application.CardioSessionApplicationService
import com.yeonsik.fitnessapp.feature.home.api.HomeRepositoryApi
import com.yeonsik.fitnessapp.feature.home.data.FeatureHomeReadSources
import com.yeonsik.fitnessapp.feature.home.data.HomeReadRepository
import com.yeonsik.fitnessapp.feature.home.api.HomeActivityHistoryApi
import com.yeonsik.fitnessapp.feature.home.data.HomeActivityHistoryRepository
import com.yeonsik.fitnessapp.feature.home.data.WorkoutHomeActivityReadSource
import com.yeonsik.fitnessapp.feature.home.data.BodyHomeActivityReadSource
import com.yeonsik.fitnessapp.feature.home.data.MealHomeActivityReadSource
import com.yeonsik.fitnessapp.feature.body.data.BodyMetricsReadRepository
import com.yeonsik.fitness.shared.feature.records.api.RecordsReadApi
import com.yeonsik.fitnessapp.feature.records.data.RecordsReadRepository
import com.yeonsik.fitnessapp.feature.statistics.api.StatisticsReadApi
import com.yeonsik.fitnessapp.feature.statistics.data.StatisticsReadRepository
import com.yeonsik.fitness.shared.feature.body.application.BodyMetricsApplicationService
import com.yeonsik.fitnessapp.feature.development.data.DevelopmentReadRepository
import com.yeonsik.fitnessapp.feature.development.api.DevelopmentReportApi
import com.yeonsik.fitnessapp.feature.development.application.DevelopmentApplicationService
import com.yeonsik.fitnessapp.feature.development.application.DevelopmentReportService
import com.yeonsik.fitnessapp.feature.exercise.api.ExerciseMasterRepositoryApi
import com.yeonsik.fitnessapp.feature.meal.data.MealRecordRepository
import com.yeonsik.fitnessapp.feature.meal.data.MealReadRepository
import com.yeonsik.fitnessapp.feature.meal.api.MealRecordRepositoryApi
import com.yeonsik.fitnessapp.feature.nutrition.api.NutritionCatalogRepositoryApi
import com.yeonsik.fitnessapp.feature.nutrition.api.NutritionTemplateRepositoryApi
import com.yeonsik.fitnessapp.feature.nutrition.analysis.api.NutritionAnalysisApi
import com.yeonsik.fitnessapp.feature.nutrition.analysis.application.NutritionAnalysisService
import com.yeonsik.fitnessapp.feature.recovery.api.RecoveryRepositoryApi
import com.yeonsik.fitness.shared.feature.routine.api.RoutineRepositoryApi
import com.yeonsik.fitnessapp.feature.supplement.api.SupplementRepositoryApi
import com.yeonsik.fitness.shared.feature.workout.api.WorkoutRepositoryApi
import com.yeonsik.fitness.shared.feature.workout.application.CompleteWorkout
import com.yeonsik.fitness.shared.feature.workout.application.InitializeWorkoutExercise
import com.yeonsik.fitnessapp.feature.workout.application.WorkoutSessionApplicationService
import com.yeonsik.fitnessapp.feature.workout.data.WorkoutRepositoryImplementation
import com.yeonsik.fitnessapp.feature.workout.data.WorkoutReadRepository
import com.yeonsik.fitnessapp.feature.workout.api.RestTimerAlarmScheduler
import com.yeonsik.fitnessapp.feature.workout.api.WorkoutSummaryApi
import com.yeonsik.fitnessapp.feature.workout.application.AndroidRestTimerAlarmScheduler
import com.yeonsik.fitnessapp.feature.workout.data.WorkoutSummaryRepository
import com.yeonsik.fitnessapp.integration.nutrition.NutritionIntegrationService
import com.yeonsik.fitnessapp.integration.sync.SyncApplicationService
import com.yeonsik.fitnessapp.integration.transfer.LocalDataTransferApplicationService
import com.yeonsik.fitnessapp.feature.workout.data.WorkoutInterchangeRepository
import com.yeonsik.fitnessapp.feature.routine.data.RoutineRepository
import com.yeonsik.fitnessapp.feature.supplement.data.SupplementRepository
import com.yeonsik.fitnessapp.feature.settings.application.SettingsSessionCoordinator
import com.yeonsik.fitnessapp.feature.settings.ui.SettingsConnection
import com.yeonsik.fitnessapp.sync.SupabaseAuthManager
import com.yeonsik.fitnessapp.integration.personalos.SupabaseSyncManager
import com.yeonsik.fitnessapp.integration.personalos.FitnessSummaryPublisher
import com.yeonsik.fitnessapp.integration.personalos.PreferencesSummaryPublicationStore
import com.yeonsik.fitnessapp.integration.personalos.LegacyFitnessSyncAdapter
import androidx.savedstate.SavedStateRegistryOwner
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Activity-scoped dependency composition root for the single :app module.
 *
 * Feature code receives the narrow API it needs from here. Activities coordinate lifecycle,
 * navigation and platform callbacks without constructing repositories or integration adapters.
 */
class AppContainer(context: Context) : SettingsSessionCoordinator {
    companion object {
        fun wearableWorkoutRepository(context: Context) =
            com.yeonsik.fitnessapp.integration.wearable.WearableWorkoutRepository(FitnessRoomDatabaseProvider.get(context))
    }

    private val appContext = context.applicationContext
    private val workoutWriteExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    val massUnitPreferences = MassUnitPreferences(appContext)
    val restTimerAlarmScheduler: RestTimerAlarmScheduler = AndroidRestTimerAlarmScheduler(appContext)
    val themeModePreferences = ThemeModePreferences(appContext)

    val configStore = SupabaseConfigStore(appContext)
    val nutritionConfigStore = NutritionSupabaseConfigStore(appContext)
    val priceTraceConfigStore = PriceTraceSupabaseConfigStore(appContext)
    val supabaseAuthManager = SupabaseAuthManager(configStore)
    val nutritionAuthManager = SupabaseAuthManager(nutritionConfigStore)
    val priceTraceAuthManager = SupabaseAuthManager(priceTraceConfigStore)

    var supabaseConfig: SupabaseConfig = configStore.load()
        private set
    var nutritionSupabaseConfig: SupabaseConfig = nutritionConfigStore.load()
        private set
    var priceTraceSupabaseConfig: SupabaseConfig = priceTraceConfigStore.load()
        private set

    val roomDatabase: FitnessRoomDatabase = FitnessRoomDatabaseProvider.get(appContext)
    val roomTransactionRunner = RoomTransactionRunner(roomDatabase)
    private val backupDatabaseStorage = RoomBackupDatabaseStorage(roomDatabase)

    private val accountOwnershipService = AccountOwnershipService(
        roomDatabase,
        roomTransactionRunner,
        supabaseConfig.effectiveUserId()
    )
    private val fitnessSummaryStore: WorkoutSummaryApi = WorkoutSummaryRepository(roomDatabase)
    private val workoutInterchangeStore = WorkoutInterchangeRepository(
        roomDatabase,
        appContext,
        roomTransactionRunner
    )
    private val bodyMetricsRepository = BodyMetricsRepository(
        roomDatabase,
        supabaseConfig.effectiveUserId()
    )
    private val nutritionCatalogRepository = NutritionCatalogRepository(
        roomDatabase,
        appContext,
        nutritionSupabaseConfig.effectiveUserId()
    )
    private val nutritionTemplateRepository = NutritionTemplateRepository(
        roomDatabase,
        nutritionCatalogRepository,
        nutritionSupabaseConfig.effectiveUserId()
    )
    private val mealRecordRepository = MealRecordRepository(
        roomDatabase,
        nutritionCatalogRepository,
        supabaseConfig.effectiveUserId()
    )
    private val cardioRepository = CardioRepository(
        roomDatabase,
        supabaseConfig.effectiveUserId(),
        roomTransactionRunner
    )
    private val exerciseMasterRepository = ExerciseMasterRepository(appContext)
    private val routineRepository = RoutineRepository(
        roomDatabase,
        appContext,
        supabaseConfig.effectiveUserId()
    )
    private val developmentRepository = DevelopmentRepository(
        roomDatabase,
        appContext,
        supabaseConfig.effectiveUserId()
    )
    private val recoveryRepository = RecoveryRepository(
        roomDatabase,
        supabaseConfig.effectiveUserId()
    )
    private val supplementRepository = SupplementRepository(
        roomDatabase,
        supabaseConfig.effectiveUserId(),
        appContext
    )

    private val workoutRepositoryImplementation = WorkoutRepositoryImplementation(
        roomDatabase,
        appContext,
        roomTransactionRunner
    )
    private val workoutReadRepository = WorkoutReadRepository(roomDatabase, appContext)
    private val mealReadRepository = MealReadRepository(roomDatabase)
    val mealReadApi: com.yeonsik.fitness.shared.feature.meal.api.MealReadApi = mealReadRepository
    private val bodyMetricsReadRepository = BodyMetricsReadRepository(roomDatabase)
    private val developmentReadRepository = DevelopmentReadRepository(roomDatabase)
    private val nutritionAnalysisService = NutritionAnalysisService(
        mealReadRepository,
        recoveryRepository
    )

    val workoutRepository: WorkoutRepositoryApi = workoutRepositoryImplementation
    val cardioRepositoryApi: CardioRepositoryApi = cardioRepository
    val exerciseMasterRepositoryApi: ExerciseMasterRepositoryApi = exerciseMasterRepository
    val developmentReportApi: DevelopmentReportApi = DevelopmentReportService(
        workoutReadRepository,
        mealReadRepository,
        bodyMetricsReadRepository,
        developmentReadRepository,
        nutritionAnalysisService
    )
    val developmentTrackingRepository =
        com.yeonsik.fitnessapp.feature.development.data.DevelopmentTrackingRepository(appContext)
    val supplementRepositoryApi: SupplementRepositoryApi =
        com.yeonsik.fitnessapp.integration.healthtrace.LegacyHealthSupplementReader(supplementRepository)
    val mealRecordRepositoryApi: MealRecordRepositoryApi = mealRecordRepository
    val nutritionCatalogRepositoryApi: NutritionCatalogRepositoryApi = nutritionCatalogRepository
    val nutritionTemplateRepositoryApi: NutritionTemplateRepositoryApi = nutritionTemplateRepository
    val nutritionAnalysisApi: NutritionAnalysisApi = nutritionAnalysisService
    val recoveryRepositoryApi: RecoveryRepositoryApi =
        com.yeonsik.fitnessapp.integration.healthtrace.FitnessActivityCheckInWriter(recoveryRepository)
    val routineRepositoryApi: RoutineRepositoryApi = routineRepository
    val homeRepository: HomeRepositoryApi = HomeReadRepository(
        FeatureHomeReadSources(
            workoutReadRepository,
            mealReadRepository,
            bodyMetricsReadRepository,
            developmentReadRepository
        ),
        routineRepositoryApi
    )
    val homeActivityHistory: HomeActivityHistoryApi = HomeActivityHistoryRepository(listOf(
        WorkoutHomeActivityReadSource(workoutReadRepository),
        BodyHomeActivityReadSource(bodyMetricsReadRepository),
        MealHomeActivityReadSource(mealReadRepository)
    ))
    val recordsRepository: RecordsReadApi = RecordsReadRepository(
        workoutReadRepository, bodyMetricsReadRepository, mealReadRepository
    )
    fun dailyWorkoutRepository(ownerId: String): DailyWorkoutRepository {
        check(ownerId == supabaseConfig.effectiveUserId())
        val account = AccountScope(ownerId)
        val records = WorkoutDailyReadRepository(roomDatabase, workoutRepository, cardioRepositoryApi, account)
        val storage = AndroidDailyWorkoutStorage(appContext, ownerId, supabaseConfig.supabaseUrl)
        return DailyWorkoutRepository(storage, records)
    }
    val statisticsRepository: StatisticsReadApi = StatisticsReadRepository(
        workoutReadRepository, bodyMetricsReadRepository, mealReadRepository
    )
    val initializeWorkoutExercise = InitializeWorkoutExercise(workoutRepository)
    val completeWorkout = CompleteWorkout(workoutRepository)

    private val syncManager = SupabaseSyncManager(
        LegacyFitnessSyncAdapter(roomDatabase),
        fitnessSummaryStore,
        FitnessSummaryPublisher(PreferencesSummaryPublicationStore(context))
    )
    private val productReadClient = ProductReadV1Client(priceTraceSupabaseConfig)
    private val restaurantMenuReadClient = RestaurantMenuReadV1Client(priceTraceSupabaseConfig)

    val bodyMetricsApplicationService = BodyMetricsApplicationService(
        bodyMetricsRepository,
        supabaseConfig.effectiveUserId()
    )
    val developmentApplicationService = DevelopmentApplicationService(
        developmentRepository,
        bodyMetricsApplicationService,
        supabaseConfig.effectiveUserId()
    )
    val cardioSessionApplicationService = CardioSessionApplicationService(
        cardioRepository,
        workoutRepository,
        roomTransactionRunner,
        supabaseConfig.effectiveUserId()
    )
    val workoutSessionApplicationService = WorkoutSessionApplicationService(
        workoutRepository,
        cardioSessionApplicationService,
        roomTransactionRunner
    )
    val nutritionIntegrationService = NutritionIntegrationService(
        nutritionCatalogRepository,
        nutritionCatalogRepository,
        productReadClient,
        restaurantMenuReadClient,
        nutritionAuthManager,
        priceTraceAuthManager,
        nutritionSupabaseConfig
    ).also { it.setPriceTraceConfig(priceTraceSupabaseConfig) }
    val diningProposalService = com.yeonsik.fitnessapp.integration.nutrition.DiningProposalService(
        nutritionCatalogRepository,
        nutritionIntegrationService,
        com.yeonsik.fitnessapp.core.database.RoomDiningProposalStore(roomDatabase.diningProposalRoomDao()),
        nutritionIntegrationService::loadRestaurant
    )
    val syncApplicationService = SyncApplicationService(
        supabaseAuthManager,
        syncManager,
        nutritionIntegrationService
    )
    val localDataTransferApplicationService = LocalDataTransferApplicationService(
        backupDatabaseStorage,
        nutritionCatalogRepository,
        workoutInterchangeStore,
        fitnessSummaryStore,
        exerciseMasterRepository
    )

    fun applyAuthenticatedSharedConfig(config: SupabaseConfig) {
        cancelRestAlarmIfOwnerChanges(config)
        supabaseConfig = config
        val ownerId = config.effectiveUserId()
        accountOwnershipService.claimLocalRows(ownerId)
        bodyMetricsRepository.setUserId(ownerId)
        bodyMetricsApplicationService.setOwnerId(ownerId)
        developmentApplicationService.setOwnerId(ownerId)
        cardioSessionApplicationService.setOwnerId(ownerId)
        cardioRepository.setUserId(ownerId)
        routineRepository.setUserId(ownerId)
        developmentRepository.normalizeLocalUserId(ownerId)
        recoveryRepository.setUserId(ownerId)
        supplementRepository.normalizeLocalUserId(ownerId)
        mealRecordRepository.setUserId(ownerId)
    }

    fun applySharedSessionConfig(config: SupabaseConfig) {
        cancelRestAlarmIfOwnerChanges(config)
        supabaseConfig = config
        val ownerId = config.effectiveUserId()
        accountOwnershipService.setOwnerId(ownerId)
        bodyMetricsRepository.setUserId(ownerId)
        bodyMetricsApplicationService.setOwnerId(ownerId)
        developmentApplicationService.setOwnerId(ownerId)
        cardioSessionApplicationService.setOwnerId(ownerId)
        cardioRepository.setUserId(ownerId)
        routineRepository.setUserId(ownerId)
        developmentRepository.setUserId(ownerId)
        recoveryRepository.setUserId(ownerId)
        supplementRepository.setUserId(ownerId)
        mealRecordRepository.setUserId(ownerId)
    }

    /** Sign-out or an account switch must not announce the previous owner's rest. */
    private fun cancelRestAlarmIfOwnerChanges(config: SupabaseConfig) {
        if (config.effectiveUserId() != supabaseConfig.effectiveUserId()) restTimerAlarmScheduler.cancel()
    }

    fun applyNutritionSessionConfig(config: SupabaseConfig) {
        nutritionSupabaseConfig = config
        nutritionIntegrationService.setNutritionConfig(config)
        nutritionCatalogRepository.setUserId(config.effectiveUserId())
        nutritionTemplateRepository.setUserId(config.effectiveUserId())
    }

    fun applyAuthenticatedNutritionConfig(config: SupabaseConfig) {
        nutritionSupabaseConfig = config
        nutritionIntegrationService.setNutritionConfig(config)
        val ownerId = config.effectiveUserId()
        nutritionCatalogRepository.normalizeLocalUserId(ownerId)
        nutritionTemplateRepository.setUserId(ownerId)
    }

    fun applyPriceTraceSessionConfig(config: SupabaseConfig) {
        priceTraceSupabaseConfig = config
        nutritionIntegrationService.setPriceTraceConfig(config)
        productReadClient.setConfig(config)
        restaurantMenuReadClient.setConfig(config)
    }

    fun getWorkoutWriteExecutor(): ExecutorService = workoutWriteExecutor

    fun getViewModelFactory(owner: SavedStateRegistryOwner): AppViewModelFactory =
        AppViewModelFactory(owner, this)

    fun shutdownWorkoutWriteExecutor() {
        workoutWriteExecutor.shutdownNow()
    }

    override fun apply(
        connection: SettingsConnection,
        config: SupabaseConfig,
        authenticated: Boolean
    ) {
        when (connection) {
            SettingsConnection.SHARED -> if (authenticated) {
                applyAuthenticatedSharedConfig(config)
            } else {
                applySharedSessionConfig(config)
            }
            SettingsConnection.NUTRITION -> if (authenticated) {
                applyAuthenticatedNutritionConfig(config)
            } else {
                applyNutritionSessionConfig(config)
            }
            SettingsConnection.PRICE_TRACE -> applyPriceTraceSessionConfig(config)
        }
    }

    override fun applySync(result: SyncApplicationService.Result) {
        applySharedSessionConfig(result.sharedConfig)
        result.nutritionConfig?.let { applyNutritionSessionConfig(it) }
    }
}
