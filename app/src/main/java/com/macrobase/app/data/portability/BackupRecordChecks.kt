package com.macrobase.app.data.portability

import com.macrobase.app.core.config.PortabilityConfig
import com.macrobase.app.domain.model.MacroBaseBackupData
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * The days a backup's diary, weight and water records may be on (audit of 13 Dec, BUG-007): the
 * years the app's date picker offers (Material's 1900 to 2100), so every day the app can log, 1
 * January 1970 from a phone whose clock was reset included. Outside them a day is a damaged file:
 * a missing one used to become 1970-01-01 (and the rank was replayed from there), and one written
 * in milliseconds failed in every later export and read.
 */
object BackupDays {
    val FIRST: Long = LocalDate.of(1900, 1, 1).toEpochDay()
    val LAST: Long = LocalDate.of(2100, 12, 31).toEpochDay()

    /** Stands in for a record whose day could not be read at all; never restorable. */
    const val UNREADABLE = Long.MIN_VALUE

    fun isRestorable(epochDay: Long): Boolean = epochDay in FIRST..LAST

    /** A record's day: its dateEpochDay, else the day its dateString names, else [UNREADABLE]. */
    fun of(epochDay: Long?, dateString: String?): Long {
        if (epochDay != null) return epochDay
        return try {
            dateString?.let { LocalDate.parse(it.trim()).toEpochDay() } ?: UNREADABLE
        } catch (e: DateTimeParseException) {
            UNREADABLE
        }
    }

    /**
     * Why [data] cannot be restored as it is, or null: the first diary, weight or water record on
     * a day that is not restorable. The message names the file and the record's place, never its
     * content (BUG-047).
     */
    fun problemWith(data: MacroBaseBackupData): String? = listOf(
        PortabilityConfig.FILE_DIARY to data.diaryEntries.map { it.dateEpochDay },
        PortabilityConfig.FILE_WEIGHT to data.weightEntries.map { it.dateEpochDay },
        PortabilityConfig.FILE_WATER to data.waterEntries.map { it.dateEpochDay }
    ).firstNotNullOfOrNull { (file, days) ->
        val index = days.indexOfFirst { !isRestorable(it) }
        if (index < 0) null else "This backup is damaged: $file record ${index + 1} has no valid date. Nothing can be restored from it."
    }
}

/**
 * [data] with each record once, and how many copies were left out (audit of 13 Dec, BUG-012). A
 * record is the same as another by the key a Merge matches it on: a custom food, recipe or diary
 * entry by uuid, a weight by its day, a water log by its day and time. The copy with the newest
 * createdAt stays, the later one in the file on a tie, as Merge settles a backup's record against
 * this phone's (newer wins, a tie goes to the backup); water logs have no edit time, so the later
 * one stays. Without this, each copy counted as imported and the last one written replaced the
 * others, whatever its createdAt. Records keep their order in the file.
 */
fun withoutRepeatedRecords(data: MacroBaseBackupData): Pair<MacroBaseBackupData, Int> {
    val customFoods = newestPerKey(data.customFoods, { it.uuid }, { it.createdAt })
    val recipes = newestPerKey(data.recipes, { it.uuid }, { it.createdAt })
    val diaryEntries = newestPerKey(data.diaryEntries, { it.uuid }, { it.createdAt })
    val weightEntries = newestPerKey(data.weightEntries, { it.dateEpochDay }, { it.createdAt })
    val waterEntries = newestPerKey(data.waterEntries, { it.dateEpochDay to it.timestamp }, { 0L })
    val left = (data.customFoods.size - customFoods.size) + (data.recipes.size - recipes.size) +
        (data.diaryEntries.size - diaryEntries.size) + (data.weightEntries.size - weightEntries.size) +
        (data.waterEntries.size - waterEntries.size)
    if (left == 0) return data to 0
    return data.copy(
        customFoods = customFoods,
        recipes = recipes,
        diaryEntries = diaryEntries,
        weightEntries = weightEntries,
        waterEntries = waterEntries
    ) to left
}

/** One record per [key] of [records]: the one with the newest [createdAt], the later on a tie, in file order. */
private fun <T, K> newestPerKey(records: List<T>, key: (T) -> K, createdAt: (T) -> Long): List<T> {
    val kept = HashMap<K, Int>()
    records.forEachIndexed { index, record ->
        val other = kept[key(record)]
        if (other == null || createdAt(record) >= createdAt(records[other])) kept[key(record)] = index
    }
    if (kept.size == records.size) return records
    val keep = kept.values.toHashSet()
    return records.filterIndexed { index, _ -> index in keep }
}
