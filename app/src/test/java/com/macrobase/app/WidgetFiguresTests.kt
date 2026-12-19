package com.macrobase.app

import android.app.Application
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import com.macrobase.app.data.repository.GoalsRepositoryImpl
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.feature.widget.WIDGET_TAP_TO_OPEN_TEXT
import com.macrobase.app.feature.widget.WidgetDraw
import com.macrobase.app.feature.widget.WidgetDrawRecord
import com.macrobase.app.feature.widget.WidgetFigures
import com.macrobase.app.feature.widget.readWidgetFigures
import com.macrobase.app.feature.widget.renderEachWidget
import com.macrobase.app.feature.widget.widgetDraw
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.time.LocalDate

/**
 * Audit of 13 Dec, BUG-008: when the widget cannot read today's figures (Koin not started yet, or
 * a read that fails) it keeps what it shows, instead of drawing 0 kcal against a made-up 2,000.
 */
class WidgetFiguresTests {

    private val today = LocalDate.of(2026, 12, 13)

    /** Today's diary: [summary], or a failure while [failing]. */
    private class Diary(private val summary: DailyNutritionSummary, private val failure: Exception? = null) : DiaryRepository {
        override fun observeFirstLogDate(): kotlinx.coroutines.flow.Flow<java.time.LocalDate?> = kotlinx.coroutines.flow.flowOf(null)
        override suspend fun getDiaryForDate(date: LocalDate): DailyNutritionSummary {
            failure?.let { throw it }
            return summary
        }
        override fun observeDiaryForDate(date: LocalDate) = flowOf(summary)
        override suspend fun getEntryById(entryId: Long): DiaryEntry? = null
        override suspend fun addEntry(entry: DiaryEntry) = 0L
        override suspend fun addEntries(entries: List<DiaryEntry>) {}
        override suspend fun updateEntry(entry: DiaryEntry) {}
        override suspend fun deleteEntry(entryId: Long) {}
        override suspend fun getMonthlyAdherence(year: Int, month: Int) = emptyList<CalendarDaySummary>()
        override fun observeMonthlyAdherence(year: Int, month: Int) = flowOf(emptyList<CalendarDaySummary>())
        override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = flowOf(emptyList<DailyMacroAggregation>())
        override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = emptyList<DailyMacroAggregation>()
    }

    private class Goals(private val goal: Goal, private val failing: Boolean = false) : GoalsRepository {
        override suspend fun getGoals() = goal
        override fun observeGoals(): Flow<Goal> = flow {
            if (failing) throw java.io.IOException("goals file unreadable")
            emit(goal)
        }
        override suspend fun updateGoals(goals: Goal) {}
    }

    private val dayWithFood = DailyNutritionSummary(date = today, totalCaloriesIntake = 1650.0)
    private val goal = Goal(dailyCalorieGoal = 2400.0)

    @Test
    fun theDaysFiguresAndTheRealGoalAreRead() = runBlocking {
        val figures = readWidgetFigures(Diary(dayWithFood), Goals(goal), today)

        assertNotNull(figures)
        assertEquals(1650.0, figures!!.summary.totalCaloriesIntake, 0.0)
        assertEquals(2400.0, figures.goal.dailyCalorieGoal, 0.0)
    }

    // An empty day is a day read: 0 kcal is then true, and the goal is still the user's
    @Test
    fun anEmptyDayIsStillFigures() = runBlocking {
        val figures = readWidgetFigures(Diary(DailyNutritionSummary(date = today)), Goals(goal), today)

        assertEquals(0.0, figures!!.summary.totalCaloriesIntake, 0.0)
        assertEquals(2400.0, figures.goal.dailyCalorieGoal, 0.0)
    }

    // Koin not started yet, or a repository it does not have: no figures, not zeros and 2,000 kcal
    @Test
    fun noRepositoryMeansNoFigures() = runBlocking {
        assertNull(readWidgetFigures(null, null, today))
        assertNull(readWidgetFigures(null, Goals(goal), today))
        assertNull(readWidgetFigures(Diary(dayWithFood), null, today))
    }

    @Test
    fun aReadThatFailsMeansNoFigures() = runBlocking {
        assertNull(readWidgetFigures(Diary(dayWithFood, IllegalStateException("database is locked")), Goals(goal), today))
        assertNull(readWidgetFigures(Diary(dayWithFood), Goals(goal, failing = true), today))
    }

    @Test
    fun aCancelledReadIsNotSwallowed() {
        assertThrows(CancellationException::class.java) {
            runBlocking { readWidgetFigures(Diary(dayWithFood, CancellationException("widget update stopped")), Goals(goal), today) }
        }
    }

    // One widget's failure, an Error included, no longer skips the widgets after it
    @Test
    fun aWidgetThatFailsDoesNotStopTheOthers() = runBlocking {
        val drawn = mutableListOf<Int>()

        renderEachWidget(intArrayOf(1, 2, 3)) { id ->
            if (id == 1) throw OutOfMemoryError("one widget's bitmap")
            if (id == 2) throw IllegalStateException("one widget's views")
            drawn += id
        }

        assertEquals(listOf(3), drawn)
    }

    @Test
    fun aCancelledUpdateStopsAtOnce() {
        val drawn = mutableListOf<Int>()

        assertThrows(CancellationException::class.java) {
            runBlocking {
                renderEachWidget(intArrayOf(1, 2)) { id ->
                    drawn += id
                    throw CancellationException("widget update stopped")
                }
            }
        }
        assertEquals(listOf(1), drawn)
    }
}

/**
 * Audit of 13 Dec, BUG-008: a goals file that cannot be read is no figures, not the default 2,000
 * kcal; a widget that shows figures keeps them when a read fails; one that shows none (just placed,
 * or since a reboot, which drops what every widget shows) gets a full update that says to tap it,
 * since a partial update is ignored before a full one.
 *
 * What a widget is sent is decided by [widgetDraw] and [WidgetDrawRecord], tested here on
 * Robolectric. Robolectric's AppWidgetManager inflates every update, and this suite has no Android
 * resources (unitTests.isIncludeAndroidResources is off, and build.gradle.kts is not changed for
 * a test), so the step from a [WidgetDraw] to RemoteViews is pinned in the source instead.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetDrawTests {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Application get() = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val today = LocalDate.of(2026, 12, 13)

    @After
    fun tearDown() {
        scope.cancel()
    }

    /** A store whose every read fails, as a busy or failing disk does. */
    private class UnreadableStore : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { throw IOException("disk error") }
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = throw IOException("disk error")
    }

    private val dayWithFood = DailyNutritionSummary(date = today, totalCaloriesIntake = 1650.0, totalProteinGrams = 90.0)
    private val figures = WidgetFigures(dayWithFood, Goal(dailyCalorieGoal = 2400.0))

    private fun diary() = object : DiaryRepository {
        override fun observeFirstLogDate(): Flow<LocalDate?> = flowOf(null)
        override suspend fun getDiaryForDate(date: LocalDate) = dayWithFood
        override fun observeDiaryForDate(date: LocalDate) = flowOf(dayWithFood)
        override suspend fun getEntryById(entryId: Long): DiaryEntry? = null
        override suspend fun addEntry(entry: DiaryEntry) = 0L
        override suspend fun addEntries(entries: List<DiaryEntry>) {}
        override suspend fun updateEntry(entry: DiaryEntry) {}
        override suspend fun deleteEntry(entryId: Long) {}
        override suspend fun getMonthlyAdherence(year: Int, month: Int) = emptyList<CalendarDaySummary>()
        override fun observeMonthlyAdherence(year: Int, month: Int) = flowOf(emptyList<CalendarDaySummary>())
        override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = flowOf(emptyList<DailyMacroAggregation>())
        override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = emptyList<DailyMacroAggregation>()
    }

    private fun reboot(bootCount: Int) {
        Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, bootCount)
    }

    // The report's symptom through the real goals repository: its reads, after a few quick retries,
    // stand defaults in for an unreadable file, so the widget drew the real intake against 2,000 kcal
    @Test
    fun aGoalsFileThatCannotBeReadMeansNoFigures() = runBlocking {
        val goals = GoalsRepositoryImpl(context, UnreadableStore())

        assertNull(readWidgetFigures(diary(), goals, today))
    }

    @Test
    fun theStoredGoalIsRead() = runBlocking {
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "goals.preferences_pb") }
        store.edit { it[doublePreferencesKey("daily_calorie_goal")] = 1800.0 }

        assertEquals(1800.0, readWidgetFigures(diary(), GoalsRepositoryImpl(context, store), today)!!.goal.dailyCalorieGoal, 0.0)
    }

    @Test
    fun theFiguresAreAFullUpdate() {
        val draw = widgetDraw(figures, today, showsFiguresSinceBoot = false) as WidgetDraw.Full

        assertTrue(draw.showsFigures)
        assertEquals("1,650 kcal intake", draw.intake)
        assertEquals("750 kcal remaining", draw.status)
        assertEquals(69, draw.progress)
        assertEquals("69%", draw.percent)
        assertEquals("Protein: 90/150g   Carb: 0/300g   Fat: 0/67g", draw.macros)
    }

    // A failed read draws nothing over the figures a widget shows, nor over their date
    @Test
    fun withoutFiguresAWidgetThatShowsFiguresKeepsThem() {
        assertEquals(WidgetDraw.KeepShown, widgetDraw(null, today, showsFiguresSinceBoot = true))
    }

    // Just placed, or since a reboot: a partial update would be ignored, and the layout has no tap
    @Test
    fun withoutFiguresAWidgetThatShowsNoneSaysToTapIt() {
        val draw = widgetDraw(null, today, showsFiguresSinceBoot = false) as WidgetDraw.Full

        assertFalse(draw.showsFigures)
        assertEquals(WIDGET_TAP_TO_OPEN_TEXT, draw.intake)
        for (text in listOf(draw.date, draw.status, draw.percent, draw.macros)) {
            assertEquals("", text)
        }
        assertEquals(0, draw.progress)
    }

    @Test
    fun aWidgetShowsFiguresOnlyAfterAFullDrawOfThemSinceTheLastBoot() {
        reboot(3)
        val record = WidgetDrawRecord(context)
        assertFalse("a widget just placed shows only its layout", record.showsFiguresSinceBoot(7))

        record.record(7, showsFigures = true)
        assertTrue(record.showsFiguresSinceBoot(7))
        assertFalse(record.showsFiguresSinceBoot(8))
        // The process does not live from one update to the next
        assertTrue(WidgetDrawRecord(context).showsFiguresSinceBoot(7))

        reboot(4)
        assertFalse("a reboot drops what every widget shows", WidgetDrawRecord(context).showsFiguresSinceBoot(7))
    }

    @Test
    fun theStateThatSaysToTapAndARemovedWidgetShowNoFigures() {
        reboot(5)
        val record = WidgetDrawRecord(context)
        record.record(7, showsFigures = true)
        record.record(8, showsFigures = true)

        record.record(7, showsFigures = false)
        record.forget(intArrayOf(8))

        assertFalse(record.showsFiguresSinceBoot(7))
        assertFalse(record.showsFiguresSinceBoot(8))
    }

    // The step from a draw to the widget: Robolectric cannot inflate the layout here (see the class note)
    @Test
    fun keepShownSetsOnlyTheTapAndAFullDrawIsRecordedAfterItsUpdate() {
        val provider = listOf(File("src/main/java/com/macrobase/app"), File("app/src/main/java/com/macrobase/app"))
            .first { it.isDirectory }.resolve("feature/widget/MacroBaseWidgetProvider.kt").readText().replace("\r\n", "\n")
        val render = provider.substringAfter("private suspend fun renderWidget(").substringBefore("\n    /** [this] as the widget's views")
        val keep = render.substringAfter("WidgetDraw.KeepShown -> {").substringBefore("is WidgetDraw.Full -> {")
        val full = render.substringAfter("is WidgetDraw.Full -> {")

        assertTrue(keep.contains("appWidgetManager.partiallyUpdateAppWidget(appWidgetId, views)"))
        assertTrue(keep.contains("views.setOnClickPendingIntent(R.id.widget_root, openTodayIntent(context))"))
        assertFalse(keep.contains("setTextViewText"))
        assertTrue(full.indexOf("appWidgetManager.updateAppWidget(appWidgetId, draw.toViews(context))") in 0 until full.indexOf("shown.record(appWidgetId, draw.showsFigures)"))
        val views = provider.substringAfter("private fun WidgetDraw.Full.toViews(").substringBefore("\n    }\n")
        assertTrue(views.contains("views.setOnClickPendingIntent(R.id.widget_root, openTodayIntent(context))"))
        for (id in listOf("tv_widget_date", "tv_widget_intake", "tv_widget_remaining", "tv_widget_percentage", "tv_widget_macros")) {
            assertTrue(id, views.contains("views.setTextViewText(R.id.$id, "))
        }
    }

    // What the layout shows before the first update: no sample date or figures that read as real
    @Test
    fun theLayoutHoldsNoSampleFigures() {
        val layout = listOf(File("src/main/res/layout/widget_macrobase.xml"), File("app/src/main/res/layout/widget_macrobase.xml")).first { it.isFile }
        val document = javax.xml.parsers.DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(layout)
        val android = "http://schemas.android.com/apk/res/android"
        val texts = document.getElementsByTagName("TextView").let { list ->
            (0 until list.length).map { list.item(it) as org.w3c.dom.Element }
                .associate { it.getAttributeNS(android, "id").substringAfter("/") to it.getAttributeNS(android, "text") }
        }

        for (id in listOf("tv_widget_date", "tv_widget_intake", "tv_widget_remaining", "tv_widget_percentage", "tv_widget_macros")) {
            val text = texts.getValue(id)
            assertFalse("$id: $text", text.any { it.isDigit() } || text.contains("kcal") || text.contains("Mon"))
        }
    }
}
