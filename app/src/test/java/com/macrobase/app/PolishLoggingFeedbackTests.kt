package com.macrobase.app

import androidx.compose.ui.unit.dp
import com.macrobase.app.core.navigation.ScaffoldChrome
import com.macrobase.app.core.navigation.messageBottomInset
import com.macrobase.app.data.repository.basket.InMemoryBasketRepository
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.basket.BasketItem
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.usecase.GetDailyDiaryUseCase
import com.macrobase.app.feature.dashboard.HomeViewModel
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import com.macrobase.app.domain.usecase.CalculateNutritionForServingUseCase
import com.macrobase.app.domain.usecase.DeleteDiaryEntryUseCase
import com.macrobase.app.domain.usecase.GetDiaryEntryUseCase
import com.macrobase.app.domain.usecase.GetFoodDetailsUseCase
import com.macrobase.app.domain.usecase.UpdateDiaryEntryUseCase
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.domain.usecase.basket.ClearBasketUseCase
import com.macrobase.app.domain.usecase.basket.CommitBasketUseCase
import com.macrobase.app.domain.usecase.basket.CommitSingleBasketItemUseCase
import com.macrobase.app.domain.usecase.basket.GetBasketItemsUseCase
import com.macrobase.app.domain.usecase.basket.RemoveBasketItemUseCase
import com.macrobase.app.domain.usecase.basket.UpdateAllBasketItemsUseCase
import com.macrobase.app.domain.usecase.basket.UpdateBasketItemUseCase
import com.macrobase.app.feature.basket.BasketViewModel
import com.macrobase.app.feature.basket.basketLoggedMessage
import com.macrobase.app.feature.detail.FoodDetailDone
import com.macrobase.app.feature.detail.FoodDetailViewModel
import com.macrobase.app.feature.detail.foodDetailDoneActionLabel
import com.macrobase.app.feature.detail.foodDetailDoneMessage
import com.macrobase.app.feature.detail.loggedToMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Polish phase 4: logging says what it did. The words of each confirmation, what Food Detail
 * hands back when an action is done, and where the message sits over a screen's pinned buttons.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PolishLoggingFeedbackTests {

    private val testDispatcher = StandardTestDispatcher()
    private val today = LocalDate.of(2026, 12, 11)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ---------------------------------------------------------------------------------------
    // The words
    // ---------------------------------------------------------------------------------------

    @Test
    fun aFoodLoggedTodayNamesOnlyItsMealInSentenceCase() {
        assertEquals("Logged to Breakfast", loggedToMessage(MealType.BREAKFAST, today, today))
        assertEquals("Logged to Lunch", loggedToMessage(MealType.LUNCH, today, today))
        assertEquals("Logged to Dinner", loggedToMessage(MealType.DINNER, today, today))
        assertEquals("Logged to AM snack", loggedToMessage(MealType.AM_SNACK, today, today))
        assertEquals("Logged to PM snack", loggedToMessage(MealType.PM_SNACK, today, today))
        assertEquals("Logged to Late snack", loggedToMessage(MealType.SNACK, today, today))
    }

    @Test
    fun aFoodLoggedToYesterdaySaysSo() {
        assertEquals("Logged to Breakfast, Yesterday", loggedToMessage(MealType.BREAKFAST, today.minusDays(1), today))
    }

    @Test
    fun aFoodLoggedToAnotherDayNamesTheDayAsTheBasketDoes() {
        assertEquals("Logged to Dinner, Tue, 8 Dec", loggedToMessage(MealType.DINNER, LocalDate.of(2026, 12, 8), today))
        assertEquals("Logged to Lunch, Sat, 12 Dec", loggedToMessage(MealType.LUNCH, today.plusDays(1), today))
        assertEquals("Logged to Lunch, Wed, 31 Dec 2025", loggedToMessage(MealType.LUNCH, LocalDate.of(2025, 12, 31), today))
    }

    @Test
    fun eachFinishedActionHasItsOwnConfirmation() {
        assertEquals("Logged to PM snack, Yesterday", foodDetailDoneMessage(FoodDetailDone.Logged(MealType.PM_SNACK, today.minusDays(1), today)))
        assertEquals("Added to basket", foodDetailDoneMessage(FoodDetailDone.AddedToBasket))
        assertEquals("Basket updated", foodDetailDoneMessage(FoodDetailDone.BasketUpdated))
        assertEquals("Changes saved", foodDetailDoneMessage(FoodDetailDone.ChangesSaved))
    }

    @Test
    fun onlyAddedToBasketOffersToOpenTheBasket() {
        assertEquals("View", foodDetailDoneActionLabel(FoodDetailDone.AddedToBasket))
        assertNull(foodDetailDoneActionLabel(FoodDetailDone.Logged(MealType.LUNCH, today, today)))
        assertNull(foodDetailDoneActionLabel(FoodDetailDone.BasketUpdated))
        assertNull(foodDetailDoneActionLabel(FoodDetailDone.ChangesSaved))
    }

    // ---------------------------------------------------------------------------------------
    // What Food Detail hands back
    // ---------------------------------------------------------------------------------------

    @Test
    fun loggingANewFoodHandsBackTheMealAndDayItWentTo() = runTest(testDispatcher) {
        val env = FoodDetailEnv()
        env.viewModel.loadFood(RICE_ID, MealType.LUNCH, today.minusDays(1))
        advanceUntilIdle()

        val done = mutableListOf<FoodDetailDone>()
        env.viewModel.logFood { done += it }
        advanceUntilIdle()

        assertEquals(listOf<FoodDetailDone>(FoodDetailDone.Logged(MealType.LUNCH, today.minusDays(1), today)), done)
        assertEquals(1, env.diary.entries.size)
    }

    // BUG-040: a food opened without a day logs to the new day, and the message must not call that day "Yesterday"
    @Test
    fun aFoodLoggedAfterMidnightIsConfirmedForTheNewDay() = runTest(testDispatcher) {
        val env = FoodDetailEnv()
        env.viewModel.loadFood(RICE_ID, MealType.DINNER)
        advanceUntilIdle()
        env.clock.now = Instant.parse("2026-12-12T00:05:00Z")

        val done = mutableListOf<FoodDetailDone>()
        env.viewModel.logFood { done += it }
        advanceUntilIdle()

        val tomorrow = today.plusDays(1)
        assertEquals(listOf<FoodDetailDone>(FoodDetailDone.Logged(MealType.DINNER, tomorrow, tomorrow)), done)
        assertEquals("Logged to Dinner", foodDetailDoneMessage(done.single()))
        assertEquals(tomorrow, env.diary.entries.single().date)
    }

    @Test
    fun aSecondTapOnLogConfirmsOnce() = runTest(testDispatcher) {
        val env = FoodDetailEnv()
        env.viewModel.loadFood(RICE_ID, MealType.LUNCH, today)
        advanceUntilIdle()

        val done = mutableListOf<FoodDetailDone>()
        env.viewModel.logFood { done += it }
        env.viewModel.logFood { done += it }
        advanceUntilIdle()

        assertEquals(1, done.size)
    }

    @Test
    fun addingANewFoodToTheBasketSaysAdded() = runTest(testDispatcher) {
        val env = FoodDetailEnv()
        env.viewModel.loadFood(RICE_ID, MealType.LUNCH, today)
        advanceUntilIdle()

        val done = mutableListOf<FoodDetailDone>()
        env.viewModel.keepInBasket { done += it }

        assertEquals(listOf<FoodDetailDone>(FoodDetailDone.AddedToBasket), done)
        assertEquals(1, env.basket.items.value.size)
    }

    @Test
    fun keepingAFoodThatIsAlreadyInTheBasketSaysUpdated() = runTest(testDispatcher) {
        val env = FoodDetailEnv()
        val item = env.basketItem(MealType.BREAKFAST, today)
        env.viewModel.loadFood(RICE_ID, basketItemId = item.id)
        advanceUntilIdle()

        val done = mutableListOf<FoodDetailDone>()
        env.viewModel.keepInBasket { done += it }

        assertEquals(listOf<FoodDetailDone>(FoodDetailDone.BasketUpdated), done)
    }

    @Test
    fun loggingAFoodFromTheBasketHandsBackItsOwnMealAndDay() = runTest(testDispatcher) {
        val env = FoodDetailEnv()
        val item = env.basketItem(MealType.AM_SNACK, today.minusDays(3))
        env.viewModel.loadFood(RICE_ID, basketItemId = item.id)
        advanceUntilIdle()

        val done = mutableListOf<FoodDetailDone>()
        env.viewModel.logFood { done += it }
        advanceUntilIdle()

        assertEquals(listOf<FoodDetailDone>(FoodDetailDone.Logged(MealType.AM_SNACK, today.minusDays(3), today)), done)
    }

    @Test
    fun savingADiaryEntrySaysChangesSaved() = runTest(testDispatcher) {
        val env = FoodDetailEnv()
        val entryId = env.diary.addEntry(
            DiaryEntry(
                uuid = "logged-rice",
                date = today,
                mealType = MealType.LUNCH,
                food = rice,
                serving = rice.servings[0],
                quantity = 1.0,
                calculatedNutrition = rice.nutrition
            )
        )
        env.viewModel.loadFood(RICE_ID, entryId = entryId)
        advanceUntilIdle()

        val done = mutableListOf<FoodDetailDone>()
        env.viewModel.logFood { done += it }
        advanceUntilIdle()

        assertEquals(listOf<FoodDetailDone>(FoodDetailDone.ChangesSaved), done)
    }

    @Test
    fun aFailedLogConfirmsNothingAndIsReportedOnce() = runTest(testDispatcher) {
        val env = FoodDetailEnv()
        env.diary.failNextInserts = 1
        env.viewModel.loadFood(RICE_ID, MealType.LUNCH, today)
        advanceUntilIdle()
        var failures = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            env.viewModel.actionFailures.collect { failures++ }
        }

        val done = mutableListOf<FoodDetailDone>()
        env.viewModel.logFood { done += it }
        advanceUntilIdle()

        assertTrue(done.isEmpty())
        assertEquals(1, failures)

        // The retry works, and a success is never reported as a failure
        env.viewModel.logFood { done += it }
        advanceUntilIdle()
        assertEquals(1, done.size)
        assertEquals(1, failures)
    }

    @Test
    fun keepingAnItemThatLeftTheBasketIsReportedAsAFailure() = runTest(testDispatcher) {
        val env = FoodDetailEnv()
        val item = env.basketItem(MealType.BREAKFAST, today)
        env.viewModel.loadFood(RICE_ID, basketItemId = item.id)
        advanceUntilIdle()
        env.basket.removeItem(item.id)
        var failures = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            env.viewModel.actionFailures.collect { failures++ }
        }

        val done = mutableListOf<FoodDetailDone>()
        env.viewModel.keepInBasket { done += it }
        env.viewModel.keepInBasket { done += it }

        assertTrue(done.isEmpty())
        // The same failure twice is felt twice, though its text does not change
        assertEquals(2, failures)
    }

    // ---------------------------------------------------------------------------------------
    // The basket's "Log N foods"
    // ---------------------------------------------------------------------------------------

    @Test
    fun theBasketsConfirmationCountsItsFoods() {
        assertEquals("Logged 1 food to your diary", basketLoggedMessage(1))
        assertEquals("Logged 3 foods to your diary", basketLoggedMessage(3))
        assertEquals("Logged 12 foods to your diary", basketLoggedMessage(12))
    }

    @Test
    fun loggingTheBasketHandsBackHowManyFoodsWentIn() = runTest(testDispatcher) {
        val env = BasketEnv()
        env.add(MealType.BREAKFAST)
        env.add(MealType.LUNCH)
        env.add(MealType.DINNER)

        val logged = mutableListOf<Int>()
        var errors = 0
        env.viewModel.submitBasket(onSuccess = { logged += it }, onError = { errors++ })
        // A second tap while the first is still logging
        env.viewModel.submitBasket(onSuccess = { logged += it }, onError = { errors++ })
        advanceUntilIdle()

        assertEquals(listOf(3), logged)
        assertEquals(0, errors)
        assertEquals(3, env.diary.entries.size)
    }

    @Test
    fun aBasketThatFailsToLogConfirmsNothingAndReportsTheFailureOnce() = runTest(testDispatcher) {
        val env = BasketEnv()
        env.add(MealType.BREAKFAST)
        env.diary.failNextInserts = 1

        val logged = mutableListOf<Int>()
        var errors = 0
        env.viewModel.submitBasket(onSuccess = { logged += it }, onError = { errors++ })
        advanceUntilIdle()

        assertTrue(logged.isEmpty())
        assertEquals(1, errors)
        assertEquals(1, env.basket.items.value.size)
    }

    // ---------------------------------------------------------------------------------------
    // Home: what is felt, and only once it is saved
    // ---------------------------------------------------------------------------------------

    @Test
    fun anEntryDeletedOnHomeIsConfirmedOnceItIsGone() = runTest(testDispatcher) {
        val diary = RecordingDiary()
        val vm = home(diary)
        var deleted = 0

        vm.deleteEntry(5L) { deleted++ }
        assertEquals(0, deleted)
        advanceUntilIdle()

        assertEquals(1, deleted)
    }

    @Test
    fun anEntryThatCouldNotBeDeletedIsNotConfirmed() = runTest(testDispatcher) {
        val diary = RecordingDiary().apply { failDeletes = true }
        val vm = home(diary)
        var deleted = 0

        vm.deleteEntry(5L) { deleted++ }
        advanceUntilIdle()

        assertEquals(0, deleted)
        assertTrue(vm.writes.error.value != null)
    }

    @Test
    fun markingADayDoneIsReportedOnceAndTakingTheMarkOffIsNot() = runTest(testDispatcher) {
        val prefs = FinishedDaysPrefs()
        val vm = home(RecordingDiary(), prefs)
        var marked = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.dayMarkedDone.collect { marked++ } }

        vm.onToggleDayFinished()
        advanceUntilIdle()
        assertEquals(setOf(today), prefs.days.value)
        assertEquals(1, marked)

        // "Undo" takes the mark off: nothing was done, so nothing is felt
        vm.onToggleDayFinished()
        advanceUntilIdle()
        assertTrue(prefs.days.value.isEmpty())
        assertEquals(1, marked)
    }

    @Test
    fun aMarkThatCouldNotBeSavedIsNotReported() = runTest(testDispatcher) {
        val vm = home(RecordingDiary(), FailingPrefs())
        var marked = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.dayMarkedDone.collect { marked++ } }

        vm.onToggleDayFinished()
        advanceUntilIdle()

        assertEquals(0, marked)
        assertTrue(vm.writes.error.value != null)
    }

    @Test
    fun steppingToADayThatIsAlreadyDoneReportsNothing() = runTest(testDispatcher) {
        val prefs = FinishedDaysPrefs(days = setOf(today.minusDays(1)))
        val vm = home(RecordingDiary(), prefs)
        var marked = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.dayMarkedDone.collect { marked++ } }

        vm.onPreviousDay()
        advanceUntilIdle()

        assertEquals(0, marked)
    }

    // ---------------------------------------------------------------------------------------
    // Where the message sits
    // ---------------------------------------------------------------------------------------

    @Test
    fun aMessageSitsAboveAPushedScreensPinnedButtons() {
        // Food Detail and the Basket: 16 dp of fade, a 48 dp button, 12 dp under it
        assertEquals(24.dp + 76.dp, messageBottomInset(imeVisible = false, isTabRoot = false, dockInset = 0.dp, navBarBottom = 24.dp, pinnedBar = 76.dp))
        // Taller with an error line above the buttons
        assertEquals(24.dp + 104.dp, messageBottomInset(imeVisible = false, isTabRoot = false, dockInset = 0.dp, navBarBottom = 24.dp, pinnedBar = 104.dp))
    }

    @Test
    fun aMessageKeepsItsPlaceWhereNothingIsPinned() {
        assertEquals(40.dp, messageBottomInset(imeVisible = false, isTabRoot = false, dockInset = 0.dp, navBarBottom = 24.dp, pinnedBar = 0.dp))
        assertEquals(192.dp, messageBottomInset(imeVisible = false, isTabRoot = true, dockInset = 192.dp, navBarBottom = 24.dp, pinnedBar = 0.dp))
    }

    // The keyboard covers the pinned buttons, so the message sits just above the keyboard
    @Test
    fun theKeyboardComesBeforeThePinnedButtons() {
        assertEquals(16.dp, messageBottomInset(imeVisible = true, isTabRoot = false, dockInset = 0.dp, navBarBottom = 24.dp, pinnedBar = 76.dp))
        assertEquals(16.dp, messageBottomInset(imeVisible = true, isTabRoot = true, dockInset = 192.dp, navBarBottom = 24.dp, pinnedBar = 0.dp))
    }

    @Test
    fun thePinnedBarCountsOnlyWhileItsScreenIsTheCurrentOne() {
        val chrome = ScaffoldChrome()
        val foodDetail = Any()
        assertEquals(0.dp, chrome.pinnedBottomBarFor("detail-entry"))

        chrome.setPinnedBottomBar(foodDetail, "detail-entry", 76.dp)
        assertEquals(76.dp, chrome.pinnedBottomBarFor("detail-entry"))
        // Search is the current screen while Food Detail is still on its way out
        assertEquals(0.dp, chrome.pinnedBottomBarFor("search-entry"))

        // An error line makes the bar taller
        chrome.setPinnedBottomBar(foodDetail, "detail-entry", 104.dp)
        assertEquals(104.dp, chrome.pinnedBottomBarFor("detail-entry"))

        chrome.clear(foodDetail)
        assertEquals(0.dp, chrome.pinnedBottomBarFor("detail-entry"))
    }

    @Test
    fun aBarNotMeasuredYetLiftsNothing() {
        val chrome = ScaffoldChrome()
        val basket = Any()
        chrome.setPinnedBottomBar(basket, "basket-entry", 76.dp)
        chrome.setPinnedBottomBar(basket, "basket-entry", 0.dp)

        assertEquals(0.dp, chrome.pinnedBottomBarFor("basket-entry"))
    }

    // ---------------------------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------------------------

    private val rice = Food(
        id = RICE_ID,
        uuid = "rice",
        name = "Rice",
        nutrition = Nutrition(calories = 130.0, proteinGrams = 2.7, carbsGrams = 28.0, fatGrams = 0.3),
        servings = listOf(Serving(id = 1, description = "100 g", quantity = 1.0, gramWeight = 100.0, isDefault = true))
    )

    private inner class FoodDetailEnv {
        val clock = SettableClock(Instant.parse("2026-12-11T19:30:00Z"))
        val basket = InMemoryBasketRepository()
        val diary = RecordingDiary()
        val viewModel = FoodDetailViewModel(
            GetFoodDetailsUseCase(SingleFood(rice)),
            CalculateNutritionForServingUseCase(),
            AddFoodToBasketUseCase(basket),
            GetBasketItemsUseCase(basket),
            UpdateBasketItemUseCase(basket),
            RemoveBasketItemUseCase(basket),
            CommitSingleBasketItemUseCase(basket, diary),
            UpdateDiaryEntryUseCase(diary),
            DeleteDiaryEntryUseCase(diary),
            GetDiaryEntryUseCase(diary),
            clock = clock
        )

        fun basketItem(meal: MealType, date: LocalDate): BasketItem =
            BasketItem.create(rice, rice.servings[0], 1.0, rice.nutrition, date, meal).also { basket.addItem(it) }
    }

    private fun home(diary: RecordingDiary, prefs: PreferencesRepository? = null) = HomeViewModel(
        getDailyDiaryUseCase = GetDailyDiaryUseCase(diary),
        deleteDiaryEntryUseCase = DeleteDiaryEntryUseCase(diary),
        addFoodToBasketUseCase = AddFoodToBasketUseCase(InMemoryBasketRepository()),
        clock = MutableTestClock(today),
        preferencesRepository = prefs
    )

    /** Marks that cannot be read or saved, as when the disk is full. */
    private class FailingPrefs : PreferencesRepository {
        override suspend fun getPreferences() = UserPreferences()
        override fun observePreferences(): Flow<UserPreferences> = MutableStateFlow(UserPreferences())
        override suspend fun updatePreferences(preferences: UserPreferences) {}
        override fun observeFinishedDays(): Flow<Set<LocalDate>> = flowOf(emptySet())
        override suspend fun setDayFinished(date: LocalDate, finished: Boolean): Boolean =
            throw IllegalStateException("disk is full")
    }

    private inner class BasketEnv {
        val basket = InMemoryBasketRepository()
        val diary = RecordingDiary()
        val viewModel = BasketViewModel(
            getBasketItemsUseCase = GetBasketItemsUseCase(basket),
            removeBasketItemUseCase = RemoveBasketItemUseCase(basket),
            updateBasketItemUseCase = UpdateBasketItemUseCase(basket),
            updateAllBasketItemsUseCase = UpdateAllBasketItemsUseCase(basket),
            clearBasketUseCase = ClearBasketUseCase(basket),
            commitBasketUseCase = CommitBasketUseCase(basket, diary),
            calculateNutritionForServingUseCase = CalculateNutritionForServingUseCase()
        )

        fun add(meal: MealType) {
            basket.addItem(BasketItem.create(rice, rice.servings[0], 1.0, rice.nutrition, today, meal))
        }
    }

    private class SettableClock(var now: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = now
    }

    private class RecordingDiary : DiaryRepository {
        val entries = mutableListOf<DiaryEntry>()
        var failNextInserts = 0
        var failDeletes = false

        override suspend fun addEntries(entries: List<DiaryEntry>) {
            if (failNextInserts > 0) {
                failNextInserts--
                throw IllegalStateException("database is full")
            }
            entries.forEach { this.entries.add(it.copy(id = this.entries.size + 1L)) }
        }

        override suspend fun addEntry(entry: DiaryEntry): Long {
            addEntries(listOf(entry))
            return entries.last().id
        }

        override suspend fun getDiaryForDate(date: LocalDate) = DailyNutritionSummary(date = date)
        override fun observeDiaryForDate(date: LocalDate) = flowOf(DailyNutritionSummary(date = date))
        override suspend fun getEntryById(entryId: Long) = entries.firstOrNull { it.id == entryId }
        override suspend fun updateEntry(entry: DiaryEntry) {}
        override suspend fun deleteEntry(entryId: Long) {
            if (failDeletes) throw IllegalStateException("database is full")
            entries.removeAll { it.id == entryId }
        }
        override suspend fun getMonthlyAdherence(year: Int, month: Int) = emptyList<CalendarDaySummary>()
        override fun observeMonthlyAdherence(year: Int, month: Int) = flowOf(emptyList<CalendarDaySummary>())
        override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = flowOf(emptyList<DailyMacroAggregation>())
        override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = emptyList<DailyMacroAggregation>()
    }

    private class SingleFood(private val food: Food) : FoodRepository {
        override suspend fun searchFoods(query: String, limit: Int) = listOf(food)
        override suspend fun getFoodById(id: Long) = food.takeIf { it.id == id }
        override suspend fun getFoodByBarcode(barcode: String): Food? = null
        override suspend fun getFoodServings(foodId: Long) = food.servings
        override suspend fun getRecentFoods(limit: Int) = emptyList<Food>()
        override suspend fun getFavoriteFoods() = emptyList<Food>()
        override fun observeCustomFoods() = flowOf(emptyList<Food>())
        override suspend fun getCustomFoods() = emptyList<Food>()
        override suspend fun saveCustomFood(food: CustomFood) = 0L
        override suspend fun deleteCustomFood(id: Long) {}
    }

    private companion object {
        const val RICE_ID = 2_345_678_901_234_567L
    }
}
