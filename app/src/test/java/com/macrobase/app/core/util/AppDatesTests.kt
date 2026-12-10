package com.macrobase.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** The app's one way of writing a date: the day before the month, and the month as a word. */
class AppDatesTests {

    private val today = LocalDate.of(2026, 12, 10)

    @Test
    fun aDayOfThisYearHasNoYear() {
        assertEquals("Wed, 9 Dec", AppDates.weekdayAndDay(LocalDate.of(2026, 12, 9), today))
        assertEquals("9 Dec", AppDates.day(LocalDate.of(2026, 12, 9), today))
        assertEquals("9 Dec", AppDates.day(LocalDate.of(2026, 12, 9), currentYear = 2026))
    }

    @Test
    fun aDayOfAnotherYearShowsItsYear() {
        assertEquals("Tue, 9 Dec 2025", AppDates.weekdayAndDay(LocalDate.of(2025, 12, 9), today))
        assertEquals("1 Jan 2000", AppDates.day(LocalDate.of(2000, 1, 1), today))
        assertEquals("1 Jan 2027", AppDates.day(LocalDate.of(2027, 1, 1), currentYear = 2026))
    }

    @Test
    fun theDayIsNeverPaddedAndTheMonthIsAWord() {
        // "12/09" could be 9 December or 12 September; "9 Dec" cannot
        assertEquals("9 Dec", AppDates.dayOnly(LocalDate.of(2026, 12, 9)))
        assertEquals("9 Dec 2026", AppDates.dayWithYear(LocalDate.of(2026, 12, 9)))
        assertEquals("Wednesday, 9 Dec", AppDates.fullWeekdayAndDay(LocalDate.of(2026, 12, 9), today))
        assertEquals("Tuesday, 9 Dec 2025", AppDates.fullWeekdayAndDay(LocalDate.of(2025, 12, 9), today))
        assertEquals("December 2026", AppDates.month(YearMonth.of(2026, 12)))
    }

    @Test
    fun theWordsAreEnglishOnAPhoneSetToAnotherLanguage() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            assertEquals("Wed, 9 Dec", AppDates.weekdayAndDay(LocalDate.of(2026, 12, 9), today))
            assertEquals("December 2026", AppDates.month(YearMonth.of(2026, 12)))
        } finally {
            Locale.setDefault(before)
        }
    }
}
