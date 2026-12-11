package com.macrobase.app.feature.dashboard

import com.macrobase.app.domain.model.DailyNutritionSummary
import java.time.LocalDate

/**
 * A day as Home shows it. [loaded] is false only for the empty day Home starts on before the
 * diary has answered, so nothing counts up from that empty day to the real one.
 */
data class HomeDay(
    val summary: DailyNutritionSummary,
    val loaded: Boolean = false
)

/**
 * What Home's counted numbers and its calorie bar belong to: the day, and whether it has loaded.
 * It is read from the same [HomeDay] as the value, so the two always change together.
 */
internal data class HomeCountKey(val date: LocalDate, val loaded: Boolean)

/** The key of [day]'s numbers. While it stays the same a new value is counted to; when it changes the new value shows at once. */
internal fun homeCountKey(day: HomeDay): HomeCountKey = HomeCountKey(day.summary.date, day.loaded)

/**
 * Whether a change from [from] to [to] is counted to (the number counts, the bar and the rings
 * glide, the rows fade and slide): only between two loaded states of the same day, which is a log,
 * an edit or a delete. Opening the app and changing the day show the new day at once.
 */
internal fun homeChangeIsCounted(from: HomeDay, to: HomeDay): Boolean =
    from.loaded && to.loaded && from.summary.date == to.summary.date

/** The day Home has on screen, and whether its rows fade and slide when the list changes. */
internal data class HomeShown(
    val day: HomeDay,
    val rowsAnimate: Boolean = false
)

/**
 * True when Home comes back to the day it drew last, so it can start from that picture: the rings
 * stay filled and what changed while Home was away moves from the old values to the new ones.
 */
internal fun homeReturnsToItsDay(lastDrawn: HomeDay?, selectedDate: LocalDate): Boolean =
    lastDrawn != null && lastDrawn.loaded && lastDrawn.summary.date == selectedDate

/**
 * The day Home draws in its first frame. Coming back to the day it drew last, that picture
 * ([lastDrawn]): the next frame moves to [current], so a food logged in between is counted in.
 * Otherwise [current], when it is the day Home is on. When [current] still holds another day (the
 * day was changed from the calendar while Home was away) an empty, not yet loaded [selectedDate],
 * never another day's foods under this day's name.
 */
internal fun homeDayOnOpen(lastDrawn: HomeDay?, current: HomeDay, selectedDate: LocalDate): HomeDay = when {
    lastDrawn != null && homeReturnsToItsDay(lastDrawn, selectedDate) -> lastDrawn
    current.summary.date == selectedDate -> current
    else -> HomeDay(
        summary = DailyNutritionSummary(
            date = selectedDate,
            calorieGoal = current.summary.calorieGoal,
            waterGoalMl = current.summary.waterGoalMl,
            proteinPercentage = current.summary.proteinPercentage,
            carbPercentage = current.summary.carbPercentage,
            fatPercentage = current.summary.fatPercentage
        ),
        loaded = false
    )
}

/**
 * What Home shows one frame after [shown], given the diary's [current] day and the day Home is on.
 *
 * - The same day with new foods: shown at once, and the rows fade and slide.
 * - Another day: every row's key changes, which would play as a shuffle. So the rows' animation
 *   is switched off for a frame first, then the whole day is swapped in one step, and the
 *   animation comes back a frame later.
 * - The diary has not answered for the day Home is on yet: what is on screen stays.
 */
internal fun homeShownNext(shown: HomeShown, current: HomeDay, selectedDate: LocalDate): HomeShown = when {
    // A day change is on its way: the rows stop animating before the new day arrives
    shown.day.summary.date != selectedDate && shown.rowsAnimate -> shown.copy(rowsAnimate = false)
    current.summary.date != selectedDate -> shown
    shown.day == current -> if (shown.rowsAnimate) shown else shown.copy(rowsAnimate = true)
    homeChangeIsCounted(shown.day, current) -> HomeShown(current, rowsAnimate = true)
    shown.rowsAnimate -> shown.copy(rowsAnimate = false)
    else -> HomeShown(current, rowsAnimate = false)
}

/**
 * How far the calories panel follows a sideways drag of [dragX] pixels: a third of the way, and
 * never past [capPx] to either side. It shows the swipe is being read before it has gone far
 * enough to count ([daySwipeStep]).
 */
internal fun daySwipePull(dragX: Float, capPx: Float): Float {
    val cap = capPx.coerceAtLeast(0f)
    return (dragX / 3f).coerceIn(-cap, cap)
}

/**
 * The side a new day comes in from: 1 from the right (a later day, as a swipe to the left brings
 * it), -1 from the left (an earlier day), 0 when nothing slides. Nothing slides with animations
 * removed in the system, on the first day to load, or when the day is the same.
 */
internal fun daySlideSide(from: HomeCountKey, to: HomeCountKey, reducedMotion: Boolean): Int = when {
    reducedMotion || !from.loaded || !to.loaded -> 0
    to.date.isAfter(from.date) -> 1
    to.date.isBefore(from.date) -> -1
    else -> 0
}

/** How far a day slides in, of the [widthPx] it is shown in: about a sixth. */
internal fun daySlideDistance(widthPx: Int): Int = widthPx / 6

/**
 * Whether the calorie bar's fill shows at once and does not glide: a day over its target is red
 * and full from the moment it is over.
 */
internal fun calorieBarShowsAtOnce(eaten: Double, goal: Double): Boolean = calorieOverShare(eaten, goal) > 0f
