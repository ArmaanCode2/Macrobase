package com.macrobase.app

import androidx.compose.ui.unit.dp
import com.macrobase.app.core.navigation.BasketOpening
import com.macrobase.app.core.navigation.ScaffoldChrome
import com.macrobase.app.core.navigation.basketOpening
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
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
        assertEquals("Logged to Breakfast, yesterday", loggedToMessage(MealType.BREAKFAST, today.minusDays(1), today))
    }

    @Test
    fun aFoodLoggedToAnotherDayNamesTheDayAsTheBasketDoes() {
        assertEquals("Logged to Dinner, Tue, 8 Dec", loggedToMessage(MealType.DINNER, LocalDate.of(2026, 12, 8), today))
        assertEquals("Logged to Lunch, Sat, 12 Dec", loggedToMessage(MealType.LUNCH, today.plusDays(1), today))
        assertEquals("Logged to Lunch, Wed, 31 Dec 2025", loggedToMessage(MealType.LUNCH, LocalDate.of(2025, 12, 31), today))
    }

    @Test
    fun eachFinishedActionHasItsOwnConfirmation() {
        assertEquals("Logged to PM snack, yesterday", foodDetailDoneMessage(FoodDetailDone.Logged(MealType.PM_SNACK, today.minusDays(1), today)))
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
        diary.entries += loggedRice(id = 5L)
        diary.entries += loggedRice(id = 6L)
        val vm = home(diary)
        var deleted = 0

        vm.deleteEntry(5L) { deleted++ }
        // Not confirmed before it is gone
        assertEquals(0, deleted)
        assertEquals(listOf(5L, 6L), diary.entries.map { it.id })
        advanceUntilIdle()

        assertEquals(1, deleted)
        // That entry is really gone, and only that one
        assertEquals(listOf(6L), diary.entries.map { it.id })
    }

    @Test
    fun anEntryThatCouldNotBeDeletedIsNotConfirmed() = runTest(testDispatcher) {
        val diary = RecordingDiary().apply { failDeletes = true }
        diary.entries += loggedRice(id = 5L)
        val vm = home(diary)
        var deleted = 0

        vm.deleteEntry(5L) { deleted++ }
        advanceUntilIdle()

        assertEquals(0, deleted)
        assertTrue(vm.writes.error.value != null)
        assertEquals(listOf(5L), diary.entries.map { it.id })
    }

    // ---------------------------------------------------------------------------------------
    // A write that failed is felt, once
    // ---------------------------------------------------------------------------------------

    @Test
    fun eachFailedWriteIsReportedOnceForItsVibration() = runTest(testDispatcher) {
        val diary = RecordingDiary().apply { failDeletes = true }
        val vm = home(diary)
        var felt = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.writes.failures.collect { felt++ } }

        vm.deleteEntry(5L)
        advanceUntilIdle()
        assertEquals(1, felt)

        // The message is closed and the same write fails again: felt again
        vm.writes.dismiss()
        vm.deleteEntry(5L)
        advanceUntilIdle()
        assertEquals(2, felt)

        // A write that works is not felt as a failure
        diary.failDeletes = false
        vm.deleteEntry(5L)
        advanceUntilIdle()
        assertEquals(2, felt)
    }

    // Two places can show the same failure (a screen and the scaffold, or a screen drawn twice while it changes):
    // the failure is still felt once
    @Test
    fun aFailureShownInTwoPlacesIsFeltOnce() = runTest(testDispatcher) {
        val vm = home(RecordingDiary().apply { failDeletes = true })
        var felt = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.writes.failures.collect { felt++ } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.writes.failures.collect { felt++ } }

        vm.deleteEntry(5L)
        advanceUntilIdle()

        assertEquals(1, felt)
    }

    @Test
    fun theNotSavedDialogGivesTheFailedVibrationFromAnEffectAndHomeUsesIt() {
        val dialog = source("core/designsystem/components/WriteFailedDialog.kt")

        assertTrue(dialog.contains("LaunchedEffect(writes, haptics) {\n        writes.failures.collect { haptics.reject() }\n    }"))
        // Before the early return, so it listens while no failure is showing
        assertTrue(dialog.indexOf("writes.failures.collect") < dialog.indexOf("val text = message ?: return"))
        assertEquals(1, Regex("""haptics\.reject\(\)""").findAll(dialog).count())
        // Home's swipe delete, water quick-add and "Done logging" all fail through this one
        assertTrue(source("core/navigation/MacroBaseScaffold.kt").contains("WriteFailedDialog(homeViewModel.writes)"))
        // Home itself gives no second one
        assertFalse(source("feature/dashboard/HomeScreen.kt").contains("haptics.reject()"))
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

    // Only the act of marking is felt: a day shown already marked says nothing, and the next real mark still does
    @Test
    fun steppingToADayThatIsAlreadyDoneReportsNothing() = runTest(testDispatcher) {
        val prefs = FinishedDaysPrefs(days = setOf(today.minusDays(1)))
        val vm = home(RecordingDiary(), prefs)
        var marked = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.dayMarkedDone.collect { marked++ } }
        val marks = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.finishedDays.collect { } }

        vm.onPreviousDay()
        advanceUntilIdle()
        // The day on screen is marked, and nothing was reported for showing it
        assertEquals(true, vm.finishedDays.value?.contains(vm.selectedDate.value))
        assertEquals(0, marked)

        // The same listener does hear a real mark, so the silence above was not a deaf listener
        vm.onNextDay()
        vm.onToggleDayFinished()
        advanceUntilIdle()
        assertEquals(setOf(today.minusDays(1), today), prefs.days.value)
        assertEquals(1, marked)
        marks.cancel()
    }

    // ---------------------------------------------------------------------------------------
    // Opening the Basket: one on the stack, however it is opened
    // ---------------------------------------------------------------------------------------

    @Test
    fun theBasketOpensOnTopWhenNoneIsOnTheStack() {
        assertEquals(BasketOpening.OPEN, basketOpening(isCurrent = false, isOnBackStack = false))
    }

    // Home, Basket, Search: the header's basket button or a message's "View" goes back to that Basket
    @Test
    fun aBasketFurtherDownTheStackIsReturnedToAndNoSecondOneIsStacked() {
        assertEquals(BasketOpening.RETURN, basketOpening(isCurrent = false, isOnBackStack = true))
        // Unless that would close a form with something typed in it
        assertEquals(BasketOpening.OPEN, basketOpening(isCurrent = false, isOnBackStack = true, formOverIt = true))
    }

    // BUG-023: a double tap, or "View" while the Basket is already open
    @Test
    fun theBasketOnTopStaysAsItIs() {
        assertEquals(BasketOpening.STAY, basketOpening(isCurrent = true, isOnBackStack = true))
        assertEquals(BasketOpening.STAY, basketOpening(isCurrent = true, isOnBackStack = false))
    }

    @Test
    fun everyWayToTheBasketGoesThroughTheOneHelper() {
        val scaffold = source("core/navigation/MacroBaseScaffold.kt")
        val graph = source("core/navigation/NavGraph.kt")
        val helper = scaffold.substring(scaffold.indexOf("fun NavHostController.openBasket() {")).substringBefore("\n}\n")

        assertTrue(helper.contains("val isCurrent = currentDestination?.route == Screen.Basket.route"))
        assertTrue(helper.contains("val isOnBackStack = runCatching { getBackStackEntry(Screen.Basket.route) }.isSuccess"))
        assertTrue(helper.contains("when (basketOpening(isCurrent, isOnBackStack, formOverIt)) {"))
        assertTrue(helper.contains("BasketOpening.RETURN -> popBackStack(Screen.Basket.route, inclusive = false)"))
        // The dock's button, Home's and Search's header buttons (Home's also for its "View"), and
        // "View" from Food Detail and from the Recipes view
        assertTrue(scaffold.contains("val openBasket: () -> Unit = { navController.openBasket() }"))
        assertEquals(4, Regex("""onOpenBasket = \{ navController\.openBasket\(\) \}""").findAll(graph).count())
        assertFalse(graph.contains("navigate(Screen.Basket.route)"))
        // Nothing else in the app opens it by its route
        val others = listOf("feature/detail/FoodDetailScreen.kt", "feature/search/SearchScreen.kt", "feature/basket/BasketScreen.kt", "feature/dashboard/HomeScreen.kt", "core/navigation/AddFoodSheet.kt")
        for (path in others) assertFalse(path, source(path).contains("Screen.Basket"))
    }

    // ---------------------------------------------------------------------------------------
    // The wiring of the confirmations
    // ---------------------------------------------------------------------------------------

    @Test
    fun foodDetailsThreeButtonsAllEndInTheMessageTheTickAndTheWayBack() {
        val detail = source("feature/detail/FoodDetailScreen.kt")
        val announce = detail.substring(detail.indexOf("val announce: (FoodDetailDone) -> Unit = { done ->")).substringBefore("\n    }\n")
        val onDone = detail.substring(detail.indexOf("val onDone: (FoodDetailDone) -> Unit = { done ->")).substringBefore("\n    }\n")

        assertTrue(announce.contains("messages.show(foodDetailDoneMessage(done), actionLabel, if (actionLabel != null) onOpenBasket else null)"))
        assertTrue(announce.contains("haptics.confirm()"))
        assertTrue(onDone.indexOf("announce(done)") in 0 until onDone.indexOf("onNavigateBack()"))
        // "Save changes" and "Log 1 food", and "Add to basket" or "Keep in basket"
        assertEquals(2, Regex("""onClick = \{ viewModel\.logFood\(onDone\) \},""").findAll(detail).count())
        assertEquals(1, Regex("""onClick = \{ viewModel\.keepInBasket\(onDone\) \}""").findAll(detail).count())
        // No button logs or keeps without it
        assertEquals(2, Regex("""viewModel\.logFood\(""").findAll(detail).count())
        assertEquals(1, Regex("""viewModel\.keepInBasket\(""").findAll(detail).count())
    }

    // "Copy" on a diary entry puts the food in the basket: it says so, with "View", and is felt, and the screen stays
    @Test
    fun copyingADiaryEntryInFoodDetailSaysAddedToBasket() {
        val detail = source("feature/detail/FoodDetailScreen.kt")
        val copy = detail.substring(detail.indexOf("viewModel.copyEntry {"), detail.indexOf("text = \"Save changes\","))

        assertTrue(copy.indexOf("viewModel.loadFood(") in 0 until copy.indexOf("announce(FoodDetailDone.AddedToBasket)"))
        assertFalse(copy.contains("onNavigateBack()"))
        assertEquals("Added to basket", foodDetailDoneMessage(FoodDetailDone.AddedToBasket))
        assertEquals("View", foodDetailDoneActionLabel(FoodDetailDone.AddedToBasket))
    }

    @Test
    fun viewOpensTheBasketThroughTheHelperAndSearchHoldsTheBasketButton() {
        val graph = source("core/navigation/NavGraph.kt")
        val detailRoute = graph.substring(graph.indexOf("FoodDetailScreen("), graph.indexOf("// Food Logging Calendar"))
        val search = source("feature/search/SearchScreen.kt")
        val header = search.substring(search.indexOf("private fun SearchHeader("))

        assertTrue(detailRoute.contains("onOpenBasket = { navController.openBasket() }"))
        assertTrue(header.contains("MbBasketButton(count = basketCount, onClick = onOpenBasket)"))
        assertTrue(search.contains("onOpenBasket = onOpenBasket"))
    }

    @Test
    fun theScaffoldLiftsTheMessageOverThePinnedBarThatFoodDetailAndTheBasketReport() {
        val scaffold = source("core/navigation/MacroBaseScaffold.kt")
        val host = scaffold.substring(scaffold.indexOf("MbMessageHost("), scaffold.indexOf("if ((showAddSheet"))

        assertTrue(host.contains("bottom = messageBottomInset("))
        assertTrue(host.contains("pinnedBar = chrome.pinnedBottomBarFor(navBackStackEntry?.id),"))
        for (path in listOf("feature/detail/FoodDetailScreen.kt", "feature/basket/BasketScreen.kt")) {
            assertTrue(path, source(path).contains("if (barIsShown) ReportPinnedBottomBar(with(LocalDensity.current) { actionBarHeightPx.toDp() }, ridesKeyboard = true)"))
            assertTrue(path, source(path).contains(".onSizeChanged { actionBarHeightPx = it.height }"))
        }
    }

    // ---------------------------------------------------------------------------------------
    // What else is felt: steps, removes, clears and deletes, once each and only when they happened
    // ---------------------------------------------------------------------------------------

    @Test
    fun clearingTheBasketSaysWhetherItCleared() {
        val env = BasketEnv()
        env.add(MealType.BREAKFAST)

        // Nothing was asked: nothing is cleared, so nothing is felt
        assertFalse(env.viewModel.confirmClear())
        assertEquals(1, env.basket.items.value.size)

        env.viewModel.pendingClear.ask(Unit, "basket")
        assertTrue(env.viewModel.confirmClear())
        assertTrue(env.basket.items.value.isEmpty())
        assertFalse(env.viewModel.confirmClear())
    }

    @Test
    fun theBasketsStepsRemovesAndClearAreFelt() {
        val basket = source("feature/basket/BasketScreen.kt")

        // A tick only when the amount really moved, as Food Detail's stepper
        assertTrue(basket.contains("val stepped = steppedQuantity(current, delta)"))
        assertTrue(basket.contains("if (stepped != current) haptics.tick()"))
        assertTrue(source("feature/detail/FoodDetailScreen.kt").contains("if (stepped != current) haptics.tick()"))
        // Removed and cleared: confirm, after it happened
        assertTrue(Regex("""viewModel\.removeItem\(item\.id\)\n\s+// [^\n]+\n\s+haptics\.confirm\(\)""").containsMatchIn(basket))
        assertTrue(basket.contains("onConfirm = { if (viewModel.confirmClear()) haptics.confirm() },"))
        // One confirm for each of the two, and the one for "Log N foods"
        assertEquals(3, Regex("""haptics\.confirm\(\)""").findAll(basket).count())
    }

    @Test
    fun removingFromTheBasketInFoodDetailIsFeltBeforeTheScreenCloses() {
        val detail = source("feature/detail/FoodDetailScreen.kt")
        val remove = detail.substring(detail.indexOf("viewModel.removeCurrentBasketItem {")).substringBefore("contentDescription = \"Remove from basket\"")

        assertTrue(remove.indexOf("haptics.confirm()") in 0 until remove.indexOf("onNavigateBack()"))
    }

    // A confirmed delete is felt once it has succeeded: the confirm runs from the write's own "saved"
    // callback. One with an Undo is felt as its row leaves, as on Home
    @Test
    fun deletingACustomFoodARecipeAWaterLogAndAWeighInIsFeltOnceItIsGone() {
        val recipes = source("feature/recipes/RecipesScreen.kt")
        val water = source("feature/water/WaterScreen.kt")
        val weight = source("feature/weight/WeightScreen.kt")
        val customFoods = source("feature/customfoods/CustomFoodsScreen.kt")

        assertTrue(recipes.contains("onConfirm = { viewModel.confirmDelete { haptics.confirm() } },"))
        assertTrue(recipes.contains("pendingDelete.confirm()?.let { deleteRecipe(it, onDeleted) }"))
        for (screen in listOf(water, weight)) {
            assertTrue(Regex("""deleteHaptics\.confirm\(\)\n\s+viewModel\.undoableDelete\.request\(entry\.id\)""").containsMatchIn(screen))
            assertTrue(screen.contains("UndoDeleteMessage(viewModel.undoableDelete, "))
        }
        assertTrue(Regex("""viewModel\.confirmDelete \{\n\s+haptics\.confirm\(\)\n\s+onDeleted\(\)\n\s+\}""").containsMatchIn(customFoods))
        // A delete that fails is felt as a failure by the "Not saved" dialog each of these screens shows
        for (screen in listOf(recipes, water, weight, customFoods)) assertTrue(screen.contains("WriteFailedDialog(viewModel.writes)"))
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

    private fun loggedRice(id: Long) = DiaryEntry(
        id = id,
        uuid = "logged-rice-$id",
        date = today,
        mealType = MealType.LUNCH,
        food = rice,
        serving = rice.servings[0],
        quantity = 1.0,
        calculatedNutrition = rice.nutrition
    )

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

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
        override fun observeFirstLogDate(): kotlinx.coroutines.flow.Flow<java.time.LocalDate?> = kotlinx.coroutines.flow.flowOf(null)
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
        override fun observeCustomFoods() = flowOf(emptyList<Food>())
        override suspend fun getCustomFoods() = emptyList<Food>()
        override suspend fun saveCustomFood(food: CustomFood) = 0L
        override suspend fun deleteCustomFood(id: Long) {}
    }

    private companion object {
        const val RICE_ID = 2_345_678_901_234_567L
    }
}
