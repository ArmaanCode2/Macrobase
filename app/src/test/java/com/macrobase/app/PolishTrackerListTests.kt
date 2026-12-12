package com.macrobase.app

import com.macrobase.app.core.designsystem.components.MbListShown
import com.macrobase.app.core.designsystem.components.mbListShownNext
import com.macrobase.app.feature.dashboard.RowsMoving
import com.macrobase.app.feature.dashboard.RowsStill
import com.macrobase.app.feature.dashboard.rowMotionSpecs
import com.macrobase.app.domain.model.WaterEntry
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.feature.water.WaterUiState
import com.macrobase.app.feature.water.waterListIsTheSame
import com.macrobase.app.feature.water.waterLogKey
import com.macrobase.app.feature.weight.WeightTimeInterval
import com.macrobase.app.feature.weight.WeightUiState
import com.macrobase.app.feature.weight.weightListIsTheSame
import com.macrobase.app.feature.weight.weightLogKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Polish step 4.12: the Weight and Water log lists redrew at once when a log was added, edited or
 * deleted. Their rows now fade and slide as Home's do, and only then: opening the screen and
 * changing the day or the range swap the list in one piece.
 */
class TrackerListMotionTests {

    /** A list of [rows] for [day]; [loaded] is false for the state drawn before the first answer. */
    private data class Page(val day: Int, val rows: List<Int>, val loaded: Boolean = true)

    private fun next(shown: MbListShown<Page>, current: Page): MbListShown<Page> =
        mbListShownNext(shown, current, settled = Page::loaded, sameList = { a, b -> a.loaded && b.loaded && a.day == b.day })

    /** Steps [shown] until nothing changes, and returns every state on the way. */
    private fun steps(shown: MbListShown<Page>, current: Page): List<MbListShown<Page>> {
        val states = mutableListOf<MbListShown<Page>>()
        var at = shown
        while (true) {
            val after = next(at, current)
            if (after == at) return states
            states += after
            at = after
        }
    }

    private val monday = Page(day = 1, rows = listOf(1, 2))

    @Test
    fun aRowAddedToTheListOnScreenShowsAtOnceWithItsRowsAnimating() {
        val shown = MbListShown(monday, rowsAnimate = true)
        val added = monday.copy(rows = listOf(1, 2, 3))

        assertEquals(listOf(MbListShown(added, rowsAnimate = true)), steps(shown, added))
    }

    @Test
    fun aRowDeletedFromTheListOnScreenShowsAtOnceWithItsRowsAnimating() {
        val shown = MbListShown(monday, rowsAnimate = true)
        val deleted = monday.copy(rows = listOf(2))

        assertEquals(listOf(MbListShown(deleted, rowsAnimate = true)), steps(shown, deleted))
    }

    // A leaving row plays the animation it had the frame before, so the switch comes before the swap
    @Test
    fun anotherDayIsSwappedWithTheRowsStill() {
        val shown = MbListShown(monday, rowsAnimate = true)
        val tuesday = Page(day = 2, rows = listOf(7, 8, 9))

        assertEquals(
            listOf(
                MbListShown(monday, rowsAnimate = false),
                MbListShown(tuesday, rowsAnimate = false),
                MbListShown(tuesday, rowsAnimate = true)
            ),
            steps(shown, tuesday)
        )
    }

    @Test
    fun theFirstListToLoadArrivesWithTheRowsStill() {
        val opening = MbListShown(Page(day = 1, rows = emptyList(), loaded = false))

        assertEquals(
            listOf(MbListShown(monday, rowsAnimate = false), MbListShown(monday, rowsAnimate = true)),
            steps(opening, monday)
        )
    }

    @Test
    fun nothingAnimatesWhileTheListIsStillLoading() {
        val opening = MbListShown(Page(day = 1, rows = emptyList(), loaded = false))

        assertSame(opening, next(opening, opening.content))
        assertFalse(opening.rowsAnimate)
    }

    // Coming back to a screen whose ViewModel still holds the list: its first frame has still rows
    @Test
    fun aListAlreadyLoadedOnOpenStartsStillAndThenAnimates() {
        val opened = MbListShown(monday)

        assertFalse(opened.rowsAnimate)
        assertEquals(listOf(MbListShown(monday, rowsAnimate = true)), steps(opened, monday))
    }

    @Test
    fun aSettledPageStaysAsItIs() {
        val shown = MbListShown(monday, rowsAnimate = true)

        assertSame(shown, next(shown, monday))
    }

    // ----- Water

    private val today = LocalDate.of(2026, 10, 20)
    private fun water(date: LocalDate = today, loaded: Boolean = true, vararg ids: Long) =
        WaterUiState(selectedDate = date, entries = ids.map { WaterEntry(id = it, date = date, amountMl = 250.0) }, isLoaded = loaded)

    @Test
    fun aWaterLogAddedOrDeletedOnTheDayOnScreenIsTheSameList() {
        assertTrue(waterListIsTheSame(water(ids = longArrayOf(1)), water(ids = longArrayOf(1, 2))))
        assertTrue(waterListIsTheSame(water(ids = longArrayOf(1, 2)), water(ids = longArrayOf(2))))
    }

    @Test
    fun anotherWaterDayAndTheFirstDayToLoadAreNot() {
        assertFalse(waterListIsTheSame(water(ids = longArrayOf(1)), water(date = today.minusDays(1), ids = longArrayOf(5))))
        assertFalse(waterListIsTheSame(water(loaded = false), water(ids = longArrayOf(1))))
    }

    // An edit keeps the row's id, so its row stays where it is
    @Test
    fun aWaterRowIsKeyedByItsId() {
        val log = WaterEntry(id = 42, date = today, amountMl = 250.0)

        assertEquals("entry-42", waterLogKey(log))
        assertEquals(waterLogKey(log), waterLogKey(log.copy(amountMl = 500.0)))
        assertNotEquals(waterLogKey(log), waterLogKey(log.copy(id = 43)))
    }

    // ----- Weight

    private fun weight(from: LocalDate = today.minusDays(29), to: LocalDate = today, loaded: Boolean = true, days: Int = 0) =
        WeightUiState(
            selectedDate = to,
            fromDate = from,
            toDate = to,
            entries = (0 until days).map { WeightEntry(id = it + 1L, date = to.minusDays(it.toLong()), weightKg = 80.0) },
            isLoaded = loaded,
            today = to
        )

    @Test
    fun aWeighInAddedOrDeletedInTheRangeOnScreenIsTheSameList() {
        assertTrue(weightListIsTheSame(weight(days = 2), weight(days = 3)))
        assertTrue(weightListIsTheSame(weight(days = 3), weight(days = 2)))
        // The day ribbon moves the day a new weigh-in goes to, not the range that is listed
        assertTrue(weightListIsTheSame(weight(days = 2), weight(days = 2).copy(selectedDate = today.minusDays(3))))
    }

    @Test
    fun anotherRangeAndTheFirstRangeToLoadAreNot() {
        assertFalse(weightListIsTheSame(weight(days = 2), weight(from = today.minusMonths(3).plusDays(1), days = 2)))
        assertFalse(weightListIsTheSame(weight(days = 2), weight(to = today.plusDays(1), days = 2)))
        assertFalse(weightListIsTheSame(weight(loaded = false), weight(days = 2)))
        // The same days under another chip are the same list
        assertTrue(weightListIsTheSame(weight(days = 2), weight(days = 2).copy(selectedInterval = WeightTimeInterval.CUSTOM)))
    }

    // Saving a day's weight again replaces its row under a new id: the day is what stays
    @Test
    fun aWeighInIsKeyedByItsDay() {
        val log = WeightEntry(id = 5, date = today, weightKg = 80.0)

        assertEquals(weightLogKey(log), weightLogKey(log.copy(id = 9, weightKg = 79.5)))
        assertNotEquals(weightLogKey(log), weightLogKey(log.copy(date = today.minusDays(1))))
    }

    // ----- The screens

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun eachTrackerIsOneLazyListWithKeyedRows() {
        val water = source("feature/water/WaterScreen.kt")
        val weight = source("feature/weight/WeightScreen.kt")

        for (screen in listOf(water, weight)) {
            // Never a lazy list inside a scrolling column
            assertFalse(screen.contains("verticalScroll("))
            assertEquals(1, Regex("""\bLazyColumn\(""").findAll(screen).count())
            assertTrue(screen.contains("item(key = \"logsTitle\", contentType = \"logsTitle\")"))
            assertTrue(screen.contains("item(key = \"noLogs\", contentType = \"noLogs\")"))
        }
        assertTrue(water.contains("itemsIndexed(page.entries, key = { _, entry -> waterLogKey(entry) }, contentType = { _, _ -> \"entry\" })"))
        assertTrue(weight.contains("itemsIndexed(logs, key = { _, entry -> weightLogKey(entry) }, contentType = { _, _ -> \"entry\" })"))
    }

    @Test
    fun theRowsUseHomesRowMotionAndStayStillWithAnimationsRemoved() {
        for (path in listOf("feature/water/WaterScreen.kt", "feature/weight/WeightScreen.kt")) {
            val screen = source(path)

            // Home's helper, so the three timings live in one place (HomeMotion.kt)
            assertTrue(path, screen.contains("import com.macrobase.app.feature.dashboard.homeRowMotion"))
            assertTrue(path, Regex("""homeRowMotion\(rowsAnimate\)""").findAll(screen).count() >= 2)
            assertFalse(path, screen.contains("animateItem("))
            assertTrue(path, screen.contains("val rowsAnimate = shown.rowsAnimate && !reducedMotion"))
        }
        // Still is not "no animation": the rows keep their node, with specs that do nothing (review D1)
        assertEquals(RowsStill, rowMotionSpecs(animate = false))
        assertNotNull(RowsStill.placement)
    }

    // Review D10: the first row had no top padding, so a row that became first lost 8 dp at once while it slid.
    // Every row has the same padding now, and the heading leaves that much less under it, so nothing moves at rest
    @Test
    fun everyRowHasTheSameTopPaddingAndTheHeadingLeavesTheRest() {
        for (path in listOf("feature/water/WaterScreen.kt", "feature/weight/WeightScreen.kt")) {
            val screen = source(path)

            assertFalse(path, screen.contains("position == 0"))
            assertTrue(path, screen.contains("bottomGap = TrackerTitleGap - AppSpacing.rowGap)"))
            assertTrue(path, screen.contains("private val TrackerTitleGap = 10.dp"))
            assertTrue(path, screen.contains(".padding(top = AppSpacing.sectionGap, bottom = bottomGap)"))
            // The entries and the "nothing logged" line both start one row gap under the heading
            assertEquals(path, 2, Regex("""\.padding\(top = AppSpacing\.rowGap\)""").findAll(screen).count())
        }
    }

    // ----- Which specs the rows get through a change (review D1)

    @Test
    fun anotherDayIsStillOnTheFrameBeforeTheSwapAndOnTheSwapItself() {
        val shown = MbListShown(monday, rowsAnimate = true)
        val tuesday = Page(day = 2, rows = listOf(7, 8, 9))

        val frames = listOf(shown) + steps(shown, tuesday)

        assertEquals(listOf(1, 1, 2, 2), frames.map { it.content.day })
        assertEquals(listOf(RowsMoving, RowsStill, RowsStill, RowsMoving), frames.map { rowMotionSpecs(it.rowsAnimate) })
    }

    @Test
    fun theFirstListToLoadComesInStillAndOnlyThenMoves() {
        val opening = MbListShown(Page(day = 1, rows = emptyList(), loaded = false))

        val frames = listOf(opening) + steps(opening, monday)

        assertEquals(listOf(RowsStill, RowsStill, RowsMoving), frames.map { rowMotionSpecs(it.rowsAnimate) })
    }

    // A weigh-in or a glass added on the list on screen: the rows were moving and stay moving
    @Test
    fun aRowAddedToTheListOnScreenKeepsTheMovingSpecs() {
        val shown = MbListShown(monday, rowsAnimate = true)

        val frames = listOf(shown) + steps(shown, monday.copy(rows = listOf(1, 2, 3)))

        assertEquals(listOf(RowsMoving, RowsMoving), frames.map { rowMotionSpecs(it.rowsAnimate) })
    }
}
