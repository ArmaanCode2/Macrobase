package com.macrobase.app.domain.usecase

import com.macrobase.app.core.util.DeviceClock
import com.macrobase.app.domain.model.BackupReminder
import com.macrobase.app.domain.model.backupReminder
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Clock
import java.time.LocalDate

/** Home's backup reminder ([backupReminder]), from the diary and the days kept in the preferences. */
class BackupReminderUseCase(
    private val preferencesRepository: PreferencesRepository,
    private val diaryRepository: DiaryRepository,
    private val clock: Clock = DeviceClock
) {
    operator fun invoke(): Flow<BackupReminder> = combine(
        preferencesRepository.observeLastBackupDay(),
        preferencesRepository.observeBackupReminderDismissedDay(),
        diaryRepository.observeLoggedDayCount()
    ) { lastBackup, dismissedOn, loggedDays -> backupReminder(LocalDate.now(clock), lastBackup, dismissedOn, loggedDays) }

    /** Puts the reminder off from today. */
    suspend fun dismiss() = preferencesRepository.setBackupReminderDismissedDay(LocalDate.now(clock))
}
