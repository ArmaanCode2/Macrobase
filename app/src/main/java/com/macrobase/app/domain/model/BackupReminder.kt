package com.macrobase.app.domain.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** A backup this many days old is due again; a reminder put off comes back after as many. */
const val BACKUP_REMINDER_DAYS = 30

/** Nothing is asked of a new user: the reminder waits until this many days have food. */
const val BACKUP_REMINDER_MIN_LOGGED_DAYS = 7

/** Whether Home reminds of a backup, and the day of the last one (null: there is none). */
data class BackupReminder(val shows: Boolean, val lastBackup: LocalDate? = null) {
    companion object {
        val Hidden = BackupReminder(shows = false)
    }
}

/**
 * The reminder on [today]: it shows when there is something to lose ([loggedDays] days with food),
 * the last backup is [BACKUP_REMINDER_DAYS] or more days old or was never made, and it was not put
 * off ([dismissedOn]) in as many days. A day after today, from a phone whose clock was set back,
 * counts as today.
 */
fun backupReminder(today: LocalDate, lastBackup: LocalDate?, dismissedOn: LocalDate?, loggedDays: Int): BackupReminder {
    fun isRecent(day: LocalDate?) = day != null && daysAgo(day, today) < BACKUP_REMINDER_DAYS
    return BackupReminder(
        shows = loggedDays >= BACKUP_REMINDER_MIN_LOGGED_DAYS && !isRecent(lastBackup) && !isRecent(dismissedOn),
        lastBackup = lastBackup
    )
}

/** "No backup yet", "Last backup: today", "Last backup: yesterday" or "Last backup: 34 days ago". */
fun lastBackupText(lastBackup: LocalDate?, today: LocalDate): String {
    if (lastBackup == null) return "No backup yet"
    return "Last backup: " + when (val days = daysAgo(lastBackup, today)) {
        0L -> "today"
        1L -> "yesterday"
        else -> "$days days ago"
    }
}

private fun daysAgo(day: LocalDate, today: LocalDate): Long = ChronoUnit.DAYS.between(day, today).coerceAtLeast(0L)
