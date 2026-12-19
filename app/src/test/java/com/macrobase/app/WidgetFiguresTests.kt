package com.macrobase.app

import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.feature.widget.readWidgetFigures
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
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

    // With no figures the widget only sets its tap again: the numbers and the date stay as shown
    @Test
    fun withoutFiguresTheWidgetKeepsWhatItShows() {
        val provider = listOf(File("src/main/java/com/macrobase/app"), File("app/src/main/java/com/macrobase/app"))
            .first { it.isDirectory }.resolve("feature/widget/MacroBaseWidgetProvider.kt").readText().replace("\r\n", "\n")
        val render = provider.substringAfter("private suspend fun renderWidget(").substringBefore("\n    companion object")
        val noFigures = render.substringAfter("if (figures == null) {").substringBefore("\n        }\n")

        assertTrue(noFigures.contains("appWidgetManager.partiallyUpdateAppWidget(appWidgetId, views)"))
        assertTrue(noFigures.contains("return"))
        assertFalse(noFigures.contains("setTextViewText"))
        assertFalse(render.contains("var goal = Goal()"))
        assertFalse(render.contains("using defaults"))
    }
}
