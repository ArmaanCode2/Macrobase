package com.macrobase.app.domain.usecase

import kotlinx.coroutines.flow.combine
import com.macrobase.app.domain.model.WaterDayTotal
import com.macrobase.app.domain.model.WaterHistory
import kotlinx.coroutines.flow.map
import java.util.Locale
import com.macrobase.app.domain.model.ConsistencyStatistics
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.MacroAveragesStatistics
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.model.WaterEntry
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.model.WeightStatistics
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.repository.StatisticsRepository
import com.macrobase.app.domain.repository.WaterRepository
import com.macrobase.app.domain.repository.WeightRepository
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

class GetWeightHistoryUseCase(
    private val weightRepository: WeightRepository
) {
    operator fun invoke(): Flow<List<WeightEntry>> {
        return weightRepository.observeWeightHistory()
    }

    operator fun invoke(startDate: LocalDate, endDate: LocalDate): Flow<List<WeightEntry>> {
        return weightRepository.observeWeightRange(startDate, endDate)
    }

    suspend fun logWeight(date: LocalDate, weightKg: Double, note: String? = null): Long {
        require(weightKg in 20.0..500.0) { "Weight must be between 20.0 kg and 500.0 kg" }
        return weightRepository.addWeightEntry(WeightEntry(date = date, weightKg = weightKg, note = note))
    }
}

class GetWeightForDateUseCase(
    private val weightRepository: WeightRepository
) {
    operator fun invoke(date: LocalDate): Flow<WeightEntry?> {
        return weightRepository.observeWeightForDate(date)
    }

    suspend fun snapshot(date: LocalDate): WeightEntry? {
        return weightRepository.getWeightForDate(date)
    }
}

class AddWeightEntryUseCase(
    private val weightRepository: WeightRepository
) {
    suspend operator fun invoke(date: LocalDate, weightKg: Double, note: String? = null): Long {
        require(weightKg in 20.0..500.0) { "Weight must be between 20.0 kg and 500.0 kg" }
        return weightRepository.addWeightEntry(WeightEntry(date = date, weightKg = weightKg, note = note))
    }
}

class DeleteWeightEntryUseCase(
    private val weightRepository: WeightRepository
) {
    suspend operator fun invoke(entryId: Long) {
        weightRepository.deleteWeightEntry(entryId)
    }

    suspend operator fun invoke(date: LocalDate) {
        weightRepository.deleteWeightEntryForDate(date)
    }
}

class GetWaterForDateUseCase(
    private val waterRepository: WaterRepository
) {
    operator fun invoke(date: LocalDate): Flow<Double> {
        return waterRepository.observeWaterTotalForDate(date)
    }

    suspend fun addWater(date: LocalDate, amountMl: Double): Long {
        require(amountMl > 0) { "Water amount must be greater than 0" }
        return waterRepository.addWaterEntry(WaterEntry(date = date, amountMl = amountMl))
    }
}

class GetWaterEntriesUseCase(
    private val waterRepository: WaterRepository
) {
    operator fun invoke(date: LocalDate): Flow<List<WaterEntry>> {
        return waterRepository.observeWaterEntriesForDate(date)
    }
}

class AddWaterEntryUseCase(
    private val waterRepository: WaterRepository
) {
    suspend operator fun invoke(date: LocalDate, amountMl: Double): Long {
        require(amountMl > 0) { "Water amount must be greater than 0" }
        return waterRepository.addWaterEntry(WaterEntry(date = date, amountMl = amountMl))
    }
}

class UpdateWaterEntryUseCase(
    private val waterRepository: WaterRepository
) {
    suspend operator fun invoke(entry: WaterEntry) {
        require(entry.amountMl > 0) { "Water amount must be greater than 0" }
        waterRepository.updateWaterEntry(entry)
    }
}

class DeleteWaterEntryUseCase(
    private val waterRepository: WaterRepository
) {
    suspend operator fun invoke(entryId: Long) {
        waterRepository.deleteWaterEntry(entryId)
    }
}

class GetWaterHistoryUseCase(
    private val waterRepository: WaterRepository
) {
    operator fun invoke(startDate: LocalDate, endDate: LocalDate): Flow<List<WaterEntry>> {
        return waterRepository.observeWaterHistory(startDate, endDate)
    }

    /**
     * Section 4 of the Averages view: every calendar day from [startDate] to [endDate] with its
     * water added up, 0 for a day with none. Water counts every day, logged or finished or not,
     * from the first day any water was logged ([waterHistory]).
     */
    fun observeDailyTotals(startDate: LocalDate, endDate: LocalDate): Flow<WaterHistory> =
        combine(invoke(startDate, endDate), waterRepository.observeFirstWaterDate()) { entries, firstDay ->
            waterHistory(entries, startDate, endDate, firstDay)
        }
}

/**
 * [entries] as one total per calendar day from [startDate] to [endDate], oldest first; an entry
 * outside them is left out. The days before [firstDay], the first day water was ever logged, are
 * not days without water but days before the user kept count, so they are left out too, as the
 * Consistency view leaves out the days before the first food. No day at all when none was logged.
 */
fun waterHistory(entries: List<WaterEntry>, startDate: LocalDate, endDate: LocalDate, firstDay: LocalDate?): WaterHistory {
    if (firstDay == null) return WaterHistory()
    val from = maxOf(startDate, firstDay)
    val byDay = entries.groupBy { it.date }.mapValues { (_, day) -> day.sumOf { it.amountMl } }
    val days = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(endDate) }
        .map { WaterDayTotal(it, byDay[it] ?: 0.0) }
        .toList()
    return WaterHistory(days, countedFrom = firstDay.takeIf { it.isAfter(startDate) && days.isNotEmpty() })
}

class GetGoalsUseCase(
    private val goalsRepository: GoalsRepository
) {
    operator fun invoke(): Flow<Goal> {
        return goalsRepository.observeGoals()
    }

    /** The goal in force on [date], as the goal history holds it (BUG-020). */
    fun forDate(date: LocalDate): Flow<Goal> = goalsRepository.observeGoalsForDates(listOf(date)).map { it.single() }

    /** False until goals are saved for the first time, so the strategy is still the untouched default. */
    suspend fun hasSaved(): Boolean = goalsRepository.hasSavedGoals()

    suspend fun snapshot(): Goal {
        return goalsRepository.getGoals()
    }
}

class UpdateGoalsUseCase(
    private val goalsRepository: GoalsRepository
) {
    suspend operator fun invoke(goal: Goal): Result<Unit> {
        if (!goal.isValidPercentageSum) {
            return Result.failure(
                IllegalArgumentException(
                    "Macro percentages must total exactly 100% (currently ${String.format(Locale.US, "%.2f", goal.totalPercentageExact)}%)"
                )
            )
        }
        if (goal.dailyCalorieGoal <= 0.0) {
            return Result.failure(IllegalArgumentException("Calorie goal must be greater than 0"))
        }
        goalsRepository.updateGoals(goal)
        return Result.success(Unit)
    }
}

/** Drops a strategy change scheduled for tomorrow, so the current strategy stays (BUG-031). */
class CancelScheduledGoalUseCase(
    private val goalsRepository: GoalsRepository
) {
    /** False when there was no change left to cancel. */
    suspend operator fun invoke(): Boolean = goalsRepository.cancelScheduledGoal()
}

class GetStatisticsUseCase(
    private val statisticsRepository: StatisticsRepository
) {
    fun observeNutritionConsistency(startDate: LocalDate, endDate: LocalDate): Flow<com.macrobase.app.domain.model.ConsistencyStatistics> {
        return statisticsRepository.observeNutritionConsistency(startDate, endDate)
    }

    suspend fun getNutritionConsistency(startDate: LocalDate, endDate: LocalDate): com.macrobase.app.domain.model.ConsistencyStatistics {
        return statisticsRepository.getNutritionConsistency(startDate, endDate)
    }

    fun observeMacroAverages(startDate: LocalDate, endDate: LocalDate): Flow<com.macrobase.app.domain.model.MacroAveragesStatistics> {
        return statisticsRepository.observeMacroAverages(startDate, endDate)
    }

    suspend fun getMacroAverages(startDate: LocalDate, endDate: LocalDate): com.macrobase.app.domain.model.MacroAveragesStatistics {
        return statisticsRepository.getMacroAverages(startDate, endDate)
    }

    fun observeFinishedDayAverages(startDate: LocalDate, endDate: LocalDate, finishedDays: Set<LocalDate>): Flow<com.macrobase.app.domain.model.MacroAveragesStatistics> =
        statisticsRepository.observeFinishedDayAverages(startDate, endDate, finishedDays)

    fun observePatterns(startDate: LocalDate, endDate: LocalDate, finishedDays: Set<LocalDate>?): Flow<com.macrobase.app.domain.model.PatternsReport> =
        statisticsRepository.observePatterns(startDate, endDate, finishedDays)

    fun observeWeightStatistics(startDate: LocalDate, endDate: LocalDate): Flow<WeightStatistics> {
        return statisticsRepository.observeWeightStatistics(startDate, endDate)
    }

    /** The day of the first diary entry with calories, or null with none. */
    fun observeFirstLogDate(): Flow<LocalDate?> = statisticsRepository.observeFirstLogDate()

    /** How many times the data behind the figures has changed: kept figures from an older count are reloading. */
    fun observeDataGeneration(): Flow<Long> = statisticsRepository.observeDataGeneration()

    suspend fun getWeightStatistics(startDate: LocalDate, endDate: LocalDate): WeightStatistics {
        return statisticsRepository.getWeightStatistics(startDate, endDate)
    }
}
