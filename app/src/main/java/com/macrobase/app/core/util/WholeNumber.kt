package com.macrobase.app.core.util

import java.util.Locale
import kotlin.math.roundToInt

/**
 * How the app writes calories and counts, in one place: rounded and never cut (1,999.6 reads
 * "2,000"), with a thousands separator, always Locale.US so every phone shows the same comma. A
 * value that is not a number (NaN or infinite) reads "-".
 */
fun wholeNumber(value: Double): String =
    if (value.isNaN() || value.isInfinite()) "-" else String.format(Locale.US, "%,d", value.roundToInt())

/** A count with a thousands separator, as [wholeNumber] writes it: 12000 reads "12,000". */
fun wholeNumber(value: Int): String = String.format(Locale.US, "%,d", value)
