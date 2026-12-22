package com.macrobase.app.core.di

import com.macrobase.app.feature.barcode.BarcodeViewModel
import com.macrobase.app.domain.usecase.FindFoodByBarcodeUseCase
import com.macrobase.app.domain.usecase.GetIntakeDaysUseCase
import com.macrobase.app.domain.usecase.rank.NoticeRankUpUseCase
import com.macrobase.app.core.util.RunningDeletes
import com.macrobase.app.domain.usecase.BackupReminderUseCase
import com.macrobase.app.feature.quickcalories.QuickCaloriesViewModel
import com.macrobase.app.domain.usecase.GetUsualFoodsUseCase
import com.macrobase.app.domain.usecase.GetLastPortionUseCase
import com.macrobase.app.feature.statistics.AveragesSectionUseCases
import com.macrobase.app.domain.usecase.GetMostLoggedFoodsUseCase
import com.macrobase.app.domain.usecase.GetNutrientHistoryUseCase
import com.macrobase.app.domain.usecase.GetCaloriesByMealUseCase
import com.macrobase.app.feature.weight.WEIGHT_HISTORY_END
import com.macrobase.app.feature.weight.WEIGHT_HISTORY_START
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import java.io.File
import com.macrobase.app.data.cache.SnapshotStore
import com.macrobase.app.data.cache.FiguresCache
import com.macrobase.app.data.cache.CachedStatisticsRepository
import com.macrobase.app.data.cache.CachedDiaryRepository
import com.macrobase.app.BuildConfig
import androidx.room.InvalidationTracker
import com.macrobase.app.core.util.CalculationLane
import com.macrobase.app.data.database.BuiltInDatabaseManager
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.provider.FoodDataProvider
import com.macrobase.app.data.provider.LocalFoodDatabaseProvider
import com.macrobase.app.data.repository.DiaryRepositoryImpl
import com.macrobase.app.data.repository.FoodRepositoryImpl
import com.macrobase.app.data.repository.GoalsRepositoryImpl
import com.macrobase.app.data.repository.PreferencesRepositoryImpl
import com.macrobase.app.data.repository.RecipeRepositoryImpl
import com.macrobase.app.data.repository.StatisticsRepositoryImpl
import com.macrobase.app.data.repository.WaterRepositoryImpl
import com.macrobase.app.data.repository.WeightRepositoryImpl
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.repository.RecipeRepository
import com.macrobase.app.domain.repository.StatisticsRepository
import com.macrobase.app.domain.repository.WaterRepository
import com.macrobase.app.domain.repository.WeightRepository
import com.macrobase.app.domain.usecase.AddWaterEntryUseCase
import com.macrobase.app.domain.usecase.AddWeightEntryUseCase
import com.macrobase.app.domain.usecase.CalculateNutritionForServingUseCase
import com.macrobase.app.domain.usecase.DeleteDiaryEntryUseCase
import com.macrobase.app.domain.usecase.MoveDiaryEntriesUseCase
import com.macrobase.app.domain.usecase.DeleteWaterEntryUseCase
import com.macrobase.app.domain.usecase.DeleteWeightEntryUseCase
import com.macrobase.app.domain.usecase.GetCalendarAdherenceUseCase
import com.macrobase.app.domain.usecase.GetDailyDiaryUseCase
import com.macrobase.app.domain.usecase.GetDailyNutritionSummaryUseCase
import com.macrobase.app.domain.usecase.GetDiaryEntryUseCase
import com.macrobase.app.domain.usecase.GetFoodDetailsUseCase
import com.macrobase.app.domain.usecase.GetFoodServingsUseCase
import com.macrobase.app.domain.usecase.GetGoalsUseCase
import com.macrobase.app.domain.usecase.GetStatisticsUseCase
import com.macrobase.app.domain.usecase.GetWaterEntriesUseCase
import com.macrobase.app.domain.usecase.GetWaterForDateUseCase
import com.macrobase.app.domain.usecase.GetWaterHistoryUseCase
import com.macrobase.app.domain.usecase.GetWeightForDateUseCase
import com.macrobase.app.domain.usecase.GetWeightHistoryUseCase
import com.macrobase.app.domain.usecase.LogFoodUseCase
import com.macrobase.app.domain.usecase.SearchFoodsUseCase
import com.macrobase.app.domain.usecase.UpdateDiaryEntryUseCase
import com.macrobase.app.domain.usecase.UpdateGoalsUseCase
import com.macrobase.app.domain.usecase.CancelScheduledGoalUseCase
import com.macrobase.app.domain.usecase.UpdateWaterEntryUseCase
import android.content.Context
import com.macrobase.app.data.repository.PortabilityRepositoryImpl
import com.macrobase.app.feature.widget.MacroBaseWidgetProvider
import com.macrobase.app.domain.repository.PortabilityRepository
import com.macrobase.app.domain.usecase.ExportUserDataUseCase
import com.macrobase.app.domain.usecase.ImportUserDataUseCase
import com.macrobase.app.domain.usecase.ValidateBackupUseCase
import com.macrobase.app.feature.calendar.CalendarViewModel
import com.macrobase.app.feature.customfoods.CustomFoodsViewModel
import com.macrobase.app.feature.dashboard.HomeViewModel
import com.macrobase.app.feature.detail.FoodDetailViewModel
import com.macrobase.app.feature.importexport.ImportExportViewModel
import com.macrobase.app.feature.preferences.PreferencesViewModel
import com.macrobase.app.feature.recipes.RecipesViewModel
import com.macrobase.app.feature.search.SearchViewModel
import com.macrobase.app.feature.scanner.ImagePreprocessor
import com.macrobase.app.feature.scanner.ImageQualityChecker
import com.macrobase.app.feature.scanner.NutritionLabelOcrEngine
import com.macrobase.app.feature.scanner.NutritionLabelParser
import com.macrobase.app.feature.scanner.NutritionLabelScannerViewModel
import com.macrobase.app.feature.statistics.StatisticsViewModel
import com.macrobase.app.feature.water.WaterViewModel
import com.macrobase.app.feature.weight.WeightViewModel
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.domain.usecase.basket.GetBasketItemsUseCase
import com.macrobase.app.domain.usecase.basket.RemoveBasketItemUseCase
import com.macrobase.app.domain.usecase.basket.UpdateBasketItemUseCase
import com.macrobase.app.domain.usecase.basket.UpdateAllBasketItemsUseCase
import com.macrobase.app.domain.usecase.basket.ClearBasketUseCase
import com.macrobase.app.domain.usecase.basket.CommitBasketUseCase
import com.macrobase.app.domain.usecase.basket.CommitSingleBasketItemUseCase
import com.macrobase.app.feature.basket.BasketViewModel
import com.macrobase.app.domain.repository.rank.RankRepository
import com.macrobase.app.data.repository.rank.RankRepositoryImpl
import com.macrobase.app.domain.usecase.rank.GetRankProfileUseCase
import com.macrobase.app.domain.usecase.rank.CalculateLifestyleScoreUseCase
import com.macrobase.app.domain.usecase.rank.DismissRankRulesNoticeUseCase
import com.macrobase.app.domain.usecase.rank.DismissRankSeasonNoticeUseCase
import com.macrobase.app.domain.usecase.rank.GetWeeklyReviewUseCase
import com.macrobase.app.feature.rank.RankViewModel
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.qualifier.named
import org.koin.dsl.module

/** The Koin name of the branded catalog's BuiltInDatabaseManager. */
const val BRANDED_CATALOG = "branded_catalog"

val databaseModule = module {
    single { UserDatabase.create(get()) }

    single { get<UserDatabase>().diaryDao() }
    single { get<UserDatabase>().customFoodDao() }
    single { get<UserDatabase>().recipeDao() }
    single { get<UserDatabase>().weightDao() }
    single { get<UserDatabase>().waterDao() }
    single { com.macrobase.app.data.repository.DiaryFoodLinkRepair(get()) }

    single { BuiltInDatabaseManager(get()) }
    // Open Food Facts products, in their own file under the Open Database Licence
    single(named(BRANDED_CATALOG)) { BuiltInDatabaseManager(get(), BuiltInDatabaseManager.Catalog.BRANDED) }
    single<FoodDataProvider> { LocalFoodDatabaseProvider(get(), get(named(BRANDED_CATALOG))) }
}

/** Logs a failure in background work instead of taking the app down: saved figures are only a shortcut. */
private fun loggingHandler(tag: String) = CoroutineExceptionHandler { _, e -> android.util.Log.w(tag, "Background figures failed: ${e.message}", e) }

val repositoryModule = module {
    // "Now" for every class that reads the date; tests pass a fixed clock instead
    single<java.time.Clock> { com.macrobase.app.core.util.DeviceClock }
    // One for the whole app: an export or a restore waits for the deletes other screens are still writing
    single { RunningDeletes() }
    single<PreferencesRepository> { PreferencesRepositoryImpl(get()) }
    single<GoalsRepository> { GoalsRepositoryImpl(get()) }

    // Saved figures (rank, statistics, calendar months): copies the app can always work out
    // again, so they live in no-backup storage, never in the diary database or a backup
    single {
        val context = get<Context>()
        // Every install or update of the app, including a test build with the same version
        // number, starts from fresh figures
        @Suppress("DEPRECATION")
        val installedAt = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        SnapshotStore(
            directory = File(context.noBackupFilesDir, "snapshots"),
            appVersion = (BuildConfig.VERSION_CODE.toLong() shl 44) xor installedAt
        )
    }
    single {
        val cacheScope = CoroutineScope(SupervisorJob() + CalculationLane.dispatcher + loggingHandler("FiguresCache"))
        FiguresCache(scope = cacheScope, store = get()).also { cache ->
            // Saved figures are dropped as soon as the data behind them changes, off Room's thread
            get<UserDatabase>().invalidationTracker.addObserver(
                object : InvalidationTracker.Observer(arrayOf("diary_entries", "weight_entries")) {
                    override fun onInvalidated(tables: Set<String>) {
                        cacheScope.launch {
                            if ("diary_entries" in tables) cache.onDiaryChanged()
                            if ("weight_entries" in tables) cache.onWeightChanged()
                        }
                    }
                }
            )
            val goals = get<GoalsRepository>()
            cacheScope.launch { goals.observeGoals().drop(1).collect { cache.onGoalsChanged() } }
            // The weight copies saved under the old key per range end go once, off the main thread
            cacheScope.launch { cache.dropOldWeightFigures(FiguresCache.weightKey(WEIGHT_HISTORY_START, WEIGHT_HISTORY_END)) }
        }
    }

    // Heavier calculations run on the shared calculation lane, off the main thread; calendar
    // months and statistics are kept ready by the figures cache
    single<DiaryRepository> {
        CachedDiaryRepository(
            inner = DiaryRepositoryImpl(get(), get(), get(), get(), calculationDispatcher = CalculationLane.dispatcher),
            cache = get()
        )
    }
    single<FoodRepository> { FoodRepositoryImpl(get(), get(), get(), calculationDispatcher = CalculationLane.dispatcher) }
    single<RecipeRepository> { RecipeRepositoryImpl(get()) }
    single<WeightRepository> { WeightRepositoryImpl(get()) }
    single<WaterRepository> { WaterRepositoryImpl(get()) }
    single<StatisticsRepository> {
        CachedStatisticsRepository(
            inner = StatisticsRepositoryImpl(get(), get(), get(), get(), calculationDispatcher = CalculationLane.dispatcher),
            cache = get()
        )
    }
    single<PortabilityRepository> {
        val context = get<Context>()
        val snapshots = get<SnapshotStore>()
        val figures = get<FiguresCache>()
        // An Overwrite empties the basket: its food ids name rows the restore replaced (audit BUG-003)
        PortabilityRepositoryImpl(get(), get(), get(), basketRepository = get(), onUserDataChanged = {
            // A restored backup replaces the data every saved figure was worked out from, on disk
            // and in memory (audit BUG-009)
            snapshots.clear()
            figures.clearAll()
            MacroBaseWidgetProvider.updateAllWidgets(context)
        })
    }
    // Saved to the app's private files so staged items survive the process being killed (BUG-015)
    single<com.macrobase.app.domain.repository.basket.BasketRepository> {
        com.macrobase.app.data.repository.basket.PersistentBasketRepository(
            file = java.io.File(get<android.content.Context>().filesDir, "basket.json"),
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
        )
    }
    single<RankRepository> {
        RankRepositoryImpl(
            goalsRepository = get(),
            diaryRepository = get(),
            foodRepository = get(),
            preferencesRepository = get(),
            clock = get(),
            dispatcher = CalculationLane.replay,
            snapshotStore = get(),
            // One replay for every screen, kept up to date in the background for the session
            cacheScope = CoroutineScope(SupervisorJob() + CalculationLane.replay + loggingHandler("RankRepository"))
        )
    }
}

val useCaseModule = module {
    singleOf(::SearchFoodsUseCase)
    singleOf(::GetFoodDetailsUseCase)
    singleOf(::GetFoodServingsUseCase)
    singleOf(::GetLastPortionUseCase)
    singleOf(::CalculateNutritionForServingUseCase)
    singleOf(::GetDailyDiaryUseCase)
    singleOf(::GetDailyNutritionSummaryUseCase)
    singleOf(::LogFoodUseCase)
    singleOf(::UpdateDiaryEntryUseCase)
    singleOf(::DeleteDiaryEntryUseCase)
    singleOf(::MoveDiaryEntriesUseCase)
    singleOf(::GetDiaryEntryUseCase)
    singleOf(::GetCalendarAdherenceUseCase)
    singleOf(::GetWeightHistoryUseCase)
    singleOf(::GetWeightForDateUseCase)
    singleOf(::AddWeightEntryUseCase)
    singleOf(::DeleteWeightEntryUseCase)
    singleOf(::GetWaterForDateUseCase)
    singleOf(::GetIntakeDaysUseCase)
    singleOf(::FindFoodByBarcodeUseCase)
    singleOf(::GetWaterEntriesUseCase)
    singleOf(::AddWaterEntryUseCase)
    singleOf(::UpdateWaterEntryUseCase)
    singleOf(::DeleteWaterEntryUseCase)
    singleOf(::GetWaterHistoryUseCase)
    singleOf(::GetGoalsUseCase)
    singleOf(::UpdateGoalsUseCase)
    singleOf(::CancelScheduledGoalUseCase)
    singleOf(::GetStatisticsUseCase)
    singleOf(::GetCaloriesByMealUseCase)
    singleOf(::GetNutrientHistoryUseCase)
    singleOf(::GetMostLoggedFoodsUseCase)
    singleOf(::GetUsualFoodsUseCase)
    singleOf(::BackupReminderUseCase)
    singleOf(::ExportUserDataUseCase)
    singleOf(::ValidateBackupUseCase)
    singleOf(::ImportUserDataUseCase)

    // Scanner & OCR
    singleOf(::ImageQualityChecker)
    singleOf(::ImagePreprocessor)
    singleOf(::NutritionLabelParser)
    
    // Basket
    singleOf(::AddFoodToBasketUseCase)
    singleOf(::GetBasketItemsUseCase)
    singleOf(::RemoveBasketItemUseCase)
    singleOf(::UpdateBasketItemUseCase)
    singleOf(::UpdateAllBasketItemsUseCase)
    singleOf(::ClearBasketUseCase)
    // With the food and recipe repositories, so a stale custom food or recipe is never logged (audit BUG-003)
    single { CommitBasketUseCase(get(), get(), get(), get()) }
    single { CommitSingleBasketItemUseCase(get(), get(), get(), get()) }

    // Rank
    singleOf(::GetRankProfileUseCase)
    singleOf(::DismissRankRulesNoticeUseCase)
    singleOf(::DismissRankSeasonNoticeUseCase)
    singleOf(::NoticeRankUpUseCase)
    singleOf(::GetWeeklyReviewUseCase)
    singleOf(::CalculateLifestyleScoreUseCase)
}

val viewModelModule = module {
    viewModelOf(::HomeViewModel)
    viewModelOf(::SearchViewModel)
    viewModelOf(::QuickCaloriesViewModel)
    viewModelOf(::BarcodeViewModel)
    viewModelOf(::FoodDetailViewModel)
    viewModel { CalendarViewModel(get(), get(), get()) }
    viewModel { WeightViewModel(get(), get(), get(), get(), get(), get(), calculationDispatcher = CalculationLane.dispatcher, runningDeletes = get()) }
    viewModelOf(::WaterViewModel)
    viewModel {
        StatisticsViewModel(
            get(), get(), get(), get(),
            calculationDispatcher = CalculationLane.dispatcher,
            averagesSectionUseCases = AveragesSectionUseCases(get(), get(), get(), get())
        )
    }
    viewModelOf(::CustomFoodsViewModel)
    viewModelOf(::RecipesViewModel)
    viewModelOf(::PreferencesViewModel)
    viewModelOf(::ImportExportViewModel)
    viewModel { NutritionLabelScannerViewModel(get()) }
    viewModelOf(::BasketViewModel)
    viewModelOf(::RankViewModel)
}

val appModules = listOf(
    databaseModule,
    repositoryModule,
    useCaseModule,
    viewModelModule
)
