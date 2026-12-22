package com.macrobase.app.data.repository

import com.macrobase.app.domain.model.rank.SeenRank
import com.macrobase.app.domain.model.StatsChoice
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.macrobase.app.core.util.DeviceClock
import com.macrobase.app.domain.model.UnitSystem
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.repository.PreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeParseException

private val Context.dataStore by preferencesDataStore(
    name = "user_preferences",
    corruptionHandler = preferencesCorruptionHandler
)

class PreferencesRepositoryImpl(
    private val context: Context,
    private val store: DataStore<Preferences> = context.dataStore,
    /** Today, for refusing a "Done logging" mark on a day still to come. */
    private val clock: Clock = DeviceClock
) : PreferencesRepository {

    /** Every read goes through here, so an unreadable file means default settings, not a crash (BUG-053). */
    private val data = store.data.emptyOnIoError("profile")

    private object Keys {
        val FIRST_NAME = stringPreferencesKey("first_name")
        val LAST_NAME = stringPreferencesKey("last_name")
        val TIME_ZONE = stringPreferencesKey("time_zone")
        val UNIT_SYSTEM = stringPreferencesKey("unit_system")
        val CURRENT_WEIGHT_KG = doublePreferencesKey("current_weight_kg")
        val TARGET_WEIGHT_KG = doublePreferencesKey("target_weight_kg")
        val HEIGHT_CM = doublePreferencesKey("height_cm")
        val WATER_GOAL_ML = doublePreferencesKey("water_goal_ml")
        val SEEN_RANK_RULES_VERSION = intPreferencesKey("seen_rank_rules_version")
        val SEEN_RANK_SEASON = longPreferencesKey("seen_rank_season_start")
        /** ISO dates (2026-11-14) of the days marked "Done logging". */
        val FINISHED_LOG_DAYS = stringSetPreferencesKey("finished_log_days")
        val STATS_FINISHED_DAYS_ONLY = booleanPreferencesKey("stats_finished_days_only")
        /** Stats' last view and ranges ([StatsChoice]), by name. */
        val STATS_VIEW = stringPreferencesKey("stats_view")
        val STATS_WEIGHT_RANGE = stringPreferencesKey("stats_weight_range")
        val STATS_CONSISTENCY_RANGE = stringPreferencesKey("stats_consistency_range")
        val STATS_AVERAGES_RANGE = stringPreferencesKey("stats_averages_range")
        /** ISO dates: when a backup was last exported from this phone, and when its reminder was put off. */
        val LAST_BACKUP_DAY = stringPreferencesKey("last_backup_day")
        val BACKUP_REMINDER_DISMISSED_DAY = stringPreferencesKey("backup_reminder_dismissed_day")
        /** The rank seen last ([SeenRank.encode]), the ISO date of the last restore, and the last day that reached its target. */
        val SEEN_RANK_TIER = stringPreferencesKey("seen_rank_tier")
        val RANK_RESTORED_DAY = stringPreferencesKey("rank_restored_day")
        val TARGET_REACHED_DAY = stringPreferencesKey("target_reached_day")

        /** Stored here but not part of the profile, so they do not count as a saved one. */
        val NOT_PROFILE: Set<Preferences.Key<*>> = setOf(SEEN_RANK_RULES_VERSION, SEEN_RANK_SEASON, FINISHED_LOG_DAYS, STATS_FINISHED_DAYS_ONLY, STATS_VIEW, STATS_WEIGHT_RANGE, STATS_CONSISTENCY_RANGE, STATS_AVERAGES_RANGE, LAST_BACKUP_DAY, BACKUP_REMINDER_DISMISSED_DAY, SEEN_RANK_TIER, RANK_RESTORED_DAY, TARGET_REACHED_DAY)

        fun of(choice: StatsChoice): Preferences.Key<String> = when (choice) {
            StatsChoice.VIEW -> STATS_VIEW
            StatsChoice.WEIGHT_RANGE -> STATS_WEIGHT_RANGE
            StatsChoice.CONSISTENCY_RANGE -> STATS_CONSISTENCY_RANGE
            StatsChoice.AVERAGES_RANGE -> STATS_AVERAGES_RANGE
        }
    }

    override suspend fun getPreferences(): UserPreferences {
        return observePreferences().first()
    }

    override fun observePreferences(): Flow<UserPreferences> = preferencesFrom(data)

    // A backup holds the stored profile or fails, never defaults standing in for it (BUG-053)
    override suspend fun getPreferencesForBackup(): UserPreferences = preferencesFrom(store.data).first()

    /** The profile as [source]'s preferences hold it. */
    private fun preferencesFrom(source: Flow<Preferences>): Flow<UserPreferences> {
        return source.map { prefs ->
            val unitStr = prefs[Keys.UNIT_SYSTEM] ?: UnitSystem.METRIC.name
            UserPreferences(
                firstName = prefs[Keys.FIRST_NAME] ?: "",
                lastName = prefs[Keys.LAST_NAME] ?: "",
                timeZone = prefs[Keys.TIME_ZONE] ?: "UTC",
                unitSystem = try { UnitSystem.valueOf(unitStr) } catch (e: Exception) { UnitSystem.METRIC },
                dailyWaterGoalMl = prefs[Keys.WATER_GOAL_ML] ?: 2500.0,
                heightCm = prefs[Keys.HEIGHT_CM],
                currentWeightKg = prefs[Keys.CURRENT_WEIGHT_KG],
                targetWeightKg = prefs[Keys.TARGET_WEIGHT_KG]
            )
        }
    }

    override suspend fun updatePreferences(preferences: UserPreferences) {
        store.edit { prefs ->
            prefs[Keys.FIRST_NAME] = preferences.firstName
            prefs[Keys.LAST_NAME] = preferences.lastName
            prefs[Keys.TIME_ZONE] = preferences.timeZone
            prefs[Keys.UNIT_SYSTEM] = preferences.unitSystem.name
            prefs[Keys.WATER_GOAL_ML] = preferences.dailyWaterGoalMl
            // Null means the user cleared the field, so the stored value goes too (BUG-028)
            setOrRemove(prefs, Keys.HEIGHT_CM, preferences.heightCm)
            setOrRemove(prefs, Keys.CURRENT_WEIGHT_KG, preferences.currentWeightKg)
            setOrRemove(prefs, Keys.TARGET_WEIGHT_KG, preferences.targetWeightKg)
        }
    }

    private fun setOrRemove(prefs: MutablePreferences, key: Preferences.Key<Double>, value: Double?) {
        if (value == null) prefs.remove(key) else prefs[key] = value
    }

    // The rank notices, the finished days and the Stats switch are not part of the profile: a
    // backup import must still restore a profile on a phone that has only those
    override suspend fun hasSavedPreferences(): Boolean =
        data.first().asMap().keys.any { it !in Keys.NOT_PROFILE }

    override fun observeSeenRankRulesVersion(): Flow<Int> = data.map { it[Keys.SEEN_RANK_RULES_VERSION] ?: 0 }

    override suspend fun setSeenRankRulesVersion(version: Int) {
        store.edit { it[Keys.SEEN_RANK_RULES_VERSION] = version }
    }

    override fun observeSeenRankSeason(): Flow<Long> = data.map { it[Keys.SEEN_RANK_SEASON] ?: Long.MIN_VALUE }

    override suspend fun setSeenRankSeason(seasonStartEpochDay: Long) {
        store.edit { it[Keys.SEEN_RANK_SEASON] = seasonStartEpochDay }
    }

    override suspend fun replaceSeenRank(now: SeenRank): SeenRank? {
        var before: SeenRank? = null
        store.edit { prefs ->
            val restoredToday = prefs[Keys.RANK_RESTORED_DAY]?.let(::parseDay) == LocalDate.now(clock)
            before = if (restoredToday) null else prefs[Keys.SEEN_RANK_TIER]?.let(SeenRank::decode)
            prefs[Keys.SEEN_RANK_TIER] = now.encode()
        }
        return before
    }

    override suspend fun settleMomentsAfterRestore() {
        store.edit { prefs ->
            val today = LocalDate.now(clock).toString()
            prefs.remove(Keys.SEEN_RANK_TIER)
            prefs[Keys.RANK_RESTORED_DAY] = today
            prefs[Keys.TARGET_REACHED_DAY] = today
        }
    }

    override suspend fun markTargetReached(day: LocalDate): Boolean {
        var first = false
        store.edit { prefs ->
            first = prefs[Keys.TARGET_REACHED_DAY] != day.toString()
            prefs[Keys.TARGET_REACHED_DAY] = day.toString()
        }
        return first
    }

    override fun observeFinishedDays(): Flow<Set<LocalDate>> = finishedDaysFrom(data)

    // A backup holds the stored days or fails, as for the profile (BUG-053)
    override suspend fun getFinishedDaysForBackup(): Set<LocalDate> = finishedDaysFrom(store.data).first()

    private fun finishedDaysFrom(source: Flow<Preferences>): Flow<Set<LocalDate>> =
        source.map { prefs -> prefs[Keys.FINISHED_LOG_DAYS].orEmpty().mapNotNull(::parseDay).toSet() }

    private fun parseDay(text: String): LocalDate? = try {
        LocalDate.parse(text)
    } catch (e: DateTimeParseException) {
        null
    }

    override suspend fun setDayFinished(date: LocalDate, finished: Boolean): Boolean {
        if (date.isAfter(LocalDate.now(clock))) return false
        store.edit { prefs ->
            val days = prefs[Keys.FINISHED_LOG_DAYS].orEmpty()
            setFinishedDays(prefs, if (finished) days + date.toString() else days - date.toString())
        }
        return true
    }

    override suspend fun restoreFinishedDays(days: Set<LocalDate>, replace: Boolean) {
        val today = LocalDate.now(clock)
        val restored = days.filterNot { it.isAfter(today) }.map { it.toString() }.toSet()
        store.edit { prefs ->
            setFinishedDays(prefs, if (replace) restored else prefs[Keys.FINISHED_LOG_DAYS].orEmpty() + restored)
        }
    }

    private fun setFinishedDays(prefs: MutablePreferences, days: Set<String>) {
        if (days.isEmpty()) prefs.remove(Keys.FINISHED_LOG_DAYS) else prefs[Keys.FINISHED_LOG_DAYS] = days
    }

    override fun observeStatsFinishedDaysOnly(): Flow<Boolean> = data.map { it[Keys.STATS_FINISHED_DAYS_ONLY] ?: false }

    override suspend fun setStatsFinishedDaysOnly(finishedOnly: Boolean) {
        store.edit { it[Keys.STATS_FINISHED_DAYS_ONLY] = finishedOnly }
    }

    // A backup holds the stored switch or fails, as for the profile (BUG-053)
    override suspend fun getStatsFinishedDaysOnlyForBackup(): Boolean =
        store.data.map { it[Keys.STATS_FINISHED_DAYS_ONLY] ?: false }.first()

    // Straight from the store: an unreadable file fails rather than reading as no switch, which a
    // Merge would write over (audit of 13 Dec, BUG-004)
    override suspend fun hasStoredStatsFinishedDaysOnly(): Boolean =
        store.data.first().contains(Keys.STATS_FINISHED_DAYS_ONLY)

    // Read once when Stats opens; an unreadable file reads as nothing remembered (BUG-053). Not in
    // a backup: the export writes the profile field by field, and an import writes only those
    override suspend fun getStatsChoices(): Map<StatsChoice, String> {
        val prefs = data.first()
        return StatsChoice.entries.mapNotNull { choice -> prefs[Keys.of(choice)]?.let { choice to it } }.toMap()
    }

    override suspend fun setStatsChoice(choice: StatsChoice, value: String) {
        store.edit { it[Keys.of(choice)] = value }
    }

    override fun observeLastBackupDay(): Flow<LocalDate?> = data.map { it[Keys.LAST_BACKUP_DAY]?.let(::parseDay) }

    override suspend fun setLastBackupDay(day: LocalDate) {
        store.edit { it[Keys.LAST_BACKUP_DAY] = day.toString() }
    }

    override fun observeBackupReminderDismissedDay(): Flow<LocalDate?> =
        data.map { it[Keys.BACKUP_REMINDER_DISMISSED_DAY]?.let(::parseDay) }

    override suspend fun setBackupReminderDismissedDay(day: LocalDate) {
        store.edit { it[Keys.BACKUP_REMINDER_DISMISSED_DAY] = day.toString() }
    }
}
