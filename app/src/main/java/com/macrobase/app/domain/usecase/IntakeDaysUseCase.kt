package com.macrobase.app.domain.usecase

import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate

/** What was eaten on each day that has food, and the days marked "Done logging". */
data class IntakeDays(val calories: Map<LocalDate, Double> = emptyMap(), val finished: Set<LocalDate> = emptySet())

/** The days from a start to an end with their calories, as logged, and which of all days are finished. */
class GetIntakeDaysUseCase(
    private val diaryRepository: DiaryRepository,
    private val preferencesRepository: PreferencesRepository
) {
    operator fun invoke(startDate: LocalDate, endDate: LocalDate): Flow<IntakeDays> = combine(
        diaryRepository.observeNutritionAggregations(startDate, endDate),
        preferencesRepository.observeFinishedDays()
    ) { days, finished -> IntakeDays(days.associate { it.date to it.calories }, finished) }
}
