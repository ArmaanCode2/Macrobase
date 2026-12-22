package com.macrobase.app.core.util

import java.time.LocalDate
import java.time.ZoneId

object DashboardDateFormatter {

    fun formatDashboardDate(
        selectedDate: LocalDate,
        today: LocalDate = LocalDate.now(ZoneId.systemDefault())
    ): String {
        return if (selectedDate == today) {
            "Today"
        } else {
            AppDates.weekdayAndDay(selectedDate, today)
        }
    }
}
