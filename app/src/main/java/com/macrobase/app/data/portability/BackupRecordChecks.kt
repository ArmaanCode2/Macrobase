package com.macrobase.app.data.portability

import com.macrobase.app.core.config.PortabilityConfig
import com.macrobase.app.domain.model.LeftOutBackupRecord
import com.macrobase.app.domain.model.MacroBaseBackupData
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * The days a backup's diary, weight and water records restore on (audit of 13 Dec, BUG-007).
 *
 * The rule: a record restores on its dateEpochDay when that day is from 1900-01-01 to 2100-12-31
 * (the years the app's date picker offers, so every day the app can log, 1 January 1970 from a phone
 * whose clock was reset included), or on any day its dateString names too. This app's export writes
 * every stored day with its own dateString, so a day an earlier build stored outside those years
 * still goes through the phone's own backups; a value written by mistake (milliseconds or seconds
 * where a day belongs) never matches a dateString, so the window still catches it. A dateEpochDay
 * that is missing or outside those years gives way to a dateString inside them. A record on no day
 * that passes is left out and named by its file and place, never refusing the rest of the backup.
 */
object BackupDays {
    val FIRST: Long = LocalDate.of(PortabilityConfig.FIRST_RESTORABLE_YEAR, 1, 1).toEpochDay()
    val LAST: Long = LocalDate.of(PortabilityConfig.LAST_RESTORABLE_YEAR, 12, 31).toEpochDay()

    /** Stands in for a record with no day at all: neither field could be read. */
    const val UNREADABLE = Long.MIN_VALUE

    private val DATE_RANGE = LocalDate.MIN.toEpochDay()..LocalDate.MAX.toEpochDay()

    /** Whether LocalDate can hold [epochDay]: the export writes only such days. */
    fun isDate(epochDay: Long): Boolean = epochDay in DATE_RANGE

    private fun inYears(epochDay: Long): Boolean = epochDay in FIRST..LAST

    private fun parse(dateString: String?): Long? = try {
        dateString?.trim()?.takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it).toEpochDay() }
    } catch (e: DateTimeParseException) {
        null
    }

    /**
     * A record's day as it is read: its dateEpochDay inside the years, else its dateString's day inside
     * them, else what the record holds (checked by [isRestorable]), or [UNREADABLE].
     */
    fun of(epochDay: Long?, dateString: String?): Long {
        if (epochDay != null && inYears(epochDay)) return epochDay
        val written = parse(dateString)
        if (written != null && inYears(written)) return written
        return epochDay ?: written ?: UNREADABLE
    }

    /** Whether a record read as [epochDay], beside its [dateString], restores (see the rule above). */
    fun isRestorable(epochDay: Long, dateString: String?): Boolean =
        inYears(epochDay) || (isDate(epochDay) && parse(dateString) == epochDay)

    /** For a record that does not restore: whether it names a readable date at all (one outside the years). */
    private fun namesADate(epochDay: Long, dateString: String?): Boolean = isDate(epochDay) || parse(dateString) != null

    private fun <T> partition(
        file: String,
        records: List<T>,
        epochDay: (T) -> Long,
        dateString: (T) -> String?,
        leftOut: MutableList<LeftOutBackupRecord>
    ): List<T> {
        if (records.all { isRestorable(epochDay(it), dateString(it)) }) return records
        return records.filterIndexed { index, record ->
            val restorable = isRestorable(epochDay(record), dateString(record))
            if (!restorable) leftOut += LeftOutBackupRecord(file, index + 1, datedOutsideRange = namesADate(epochDay(record), dateString(record)))
            restorable
        }
    }

    /**
     * [data] without its diary, weight and water records on a day that does not restore, which join
     * its [MacroBaseBackupData.leftOut] by file and place in the list as read (1 for the first).
     * The archive check runs it after the record counts (which see the file as written), and the
     * restore again, for records built anywhere else; on data already checked it changes nothing.
     */
    fun withRestorableDays(data: MacroBaseBackupData): MacroBaseBackupData {
        val leftOut = mutableListOf<LeftOutBackupRecord>()
        val diaryEntries = partition(PortabilityConfig.FILE_DIARY, data.diaryEntries, { it.dateEpochDay }, { it.dateString }, leftOut)
        val weightEntries = partition(PortabilityConfig.FILE_WEIGHT, data.weightEntries, { it.dateEpochDay }, { it.dateString }, leftOut)
        val waterEntries = partition(PortabilityConfig.FILE_WATER, data.waterEntries, { it.dateEpochDay }, { it.dateString }, leftOut)
        if (leftOut.isEmpty()) return data
        return data.copy(
            diaryEntries = diaryEntries,
            weightEntries = weightEntries,
            waterEntries = waterEntries,
            leftOut = data.leftOut + leftOut
        )
    }
}

/**
 * A record's createdAt when its file has none (audit of 13 Dec, BUG-012): the oldest possible, so a
 * dated copy of the same record wins, in the backup ([withoutRepeatedRecords]) and against this
 * phone's in a Merge. It used to be the time the file was read, which beat every dated copy. Never
 * stored: a restored record without one gets the time of the restore.
 */
const val CREATED_AT_UNKNOWN = Long.MIN_VALUE

/** [createdAt] as stored: the time of the restore ([now]) when the backup gave none. */
fun storedCreatedAt(createdAt: Long, now: Long): Long = if (createdAt == CREATED_AT_UNKNOWN) now else createdAt

/**
 * [data] with each record once, and how many copies were left out (audit of 13 Dec, BUG-012). A
 * record is the same as another by the key its table holds once: a custom food, recipe or diary
 * entry by uuid, a weight by its day. The copy with the newest createdAt stays, the later one in
 * the file on a tie, as Merge settles a backup's record against this phone's (newer wins, a tie
 * goes to the backup); a copy without createdAt is the oldest ([CREATED_AT_UNKNOWN]). Without this,
 * each copy counted as imported and the last one written replaced the others, whatever its
 * createdAt. Records keep their order in the file.
 *
 * Water logs are all kept: their table has no such key, and logs read from a file without times
 * all get the same one (the moment it is read), so matching them by day and time could drop real
 * logs.
 */
fun withoutRepeatedRecords(data: MacroBaseBackupData): Pair<MacroBaseBackupData, Int> {
    val customFoods = newestPerKey(data.customFoods, { it.uuid }, { it.createdAt })
    val recipes = newestPerKey(data.recipes, { it.uuid }, { it.createdAt })
    val diaryEntries = newestPerKey(data.diaryEntries, { it.uuid }, { it.createdAt })
    val weightEntries = newestPerKey(data.weightEntries, { it.dateEpochDay }, { it.createdAt })
    val left = (data.customFoods.size - customFoods.size) + (data.recipes.size - recipes.size) +
        (data.diaryEntries.size - diaryEntries.size) + (data.weightEntries.size - weightEntries.size)
    if (left == 0) return data to 0
    return data.copy(
        customFoods = customFoods,
        recipes = recipes,
        diaryEntries = diaryEntries,
        weightEntries = weightEntries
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
