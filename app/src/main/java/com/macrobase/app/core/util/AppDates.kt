package com.macrobase.app.core.util

import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * How the app writes a date, in one place: the day before the month and the month as a word, so
 * "9 Dec" cannot be read as 12 September. The year shows only when it is not the current one.
 * Always Locale.US, so the words are the same on every phone.
 */
object AppDates {
    private val WEEKDAY_DAY = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.US)
    private val WEEKDAY_DAY_YEAR = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.US)
    private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.US)
    private val DAY_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)
    private val FULL_WEEKDAY_DAY = DateTimeFormatter.ofPattern("EEEE, d MMM", Locale.US)
    private val FULL_WEEKDAY_DAY_YEAR = DateTimeFormatter.ofPattern("EEEE, d MMM yyyy", Locale.US)
    private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
    private val TIME_24 = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val TIME_12 = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

    /** "Wed, 9 Dec", or "Wed, 9 Dec 2025" for a day in another year than [today]'s. */
    fun weekdayAndDay(date: LocalDate, today: LocalDate = LocalDate.now()): String =
        date.format(if (date.year == today.year) WEEKDAY_DAY else WEEKDAY_DAY_YEAR)

    /** "9 Dec", or "9 Dec 2025" for a day in another year than [today]'s. */
    fun day(date: LocalDate, today: LocalDate = LocalDate.now()): String = day(date, today.year)

    /** "9 Dec", or "9 Dec 2025" for a day outside [currentYear]. */
    fun day(date: LocalDate, currentYear: Int): String = date.format(if (date.year == currentYear) DAY else DAY_YEAR)

    /** "9 Dec", never with the year: for a chart's axis and its tooltip, where the range gives the year. */
    fun dayOnly(date: LocalDate): String = date.format(DAY)

    /** "9 Dec 2026", always with the year. */
    fun dayWithYear(date: LocalDate): String = date.format(DAY_YEAR)

    /**
     * "Wednesday, 9 Dec", the weekday in full, for a title or a screen reader; "Wednesday, 9 Dec
     * 2025" for a day in another year than [today]'s.
     */
    fun fullWeekdayAndDay(date: LocalDate, today: LocalDate = LocalDate.now()): String =
        date.format(if (date.year == today.year) FULL_WEEKDAY_DAY else FULL_WEEKDAY_DAY_YEAR)

    /** "December 2026". */
    fun month(month: YearMonth): String = month.format(MONTH)

    /**
     * A time of day as the phone shows its clock: "21:05" when it is set to the 24-hour clock
     * ([is24Hour], read once from `DateFormat.is24HourFormat`), "9:05 PM" when it is not.
     */
    fun time(time: LocalTime, is24Hour: Boolean): String = time.format(if (is24Hour) TIME_24 else TIME_12)
}
