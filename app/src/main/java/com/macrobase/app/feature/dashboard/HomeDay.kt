package com.macrobase.app.feature.dashboard

import com.macrobase.app.domain.model.BackupReminder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import com.macrobase.app.core.designsystem.components.MbRowMotion
import com.macrobase.app.core.designsystem.components.mbRowMotionNext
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

/**
 * What Home's page has on screen: the day, whether the first-run card is there and whether the
 * backup reminder is (each null while that is not known yet), and what its rows carry ([MbRowMotion]).
 */
internal data class HomeShown(
    val day: HomeDay,
    val setTargetCard: Boolean? = null,
    val rows: MbRowMotion = MbRowMotion.None,
    val backupReminder: BackupReminder? = BackupReminder.Hidden
)

/**
 * True when Home comes back to the day it drew last, so it can start from that picture: the rings
 * stay filled and what changed while Home was away moves from the old values to the new ones.
 */
internal fun homeReturnsToItsDay(lastDrawn: HomeDay?, selectedDate: LocalDate): Boolean =
    lastDrawn != null && lastDrawn.loaded && lastDrawn.summary.date == selectedDate

/**
 * The diary's [current] day when it is the day Home is on. When the diary still holds another day
 * (its answer for [selectedDate] is on its way) an empty, not yet loaded [selectedDate], never
 * another day's foods under this day's name.
 */
internal fun homeDayFor(current: HomeDay, selectedDate: LocalDate): HomeDay =
    if (current.summary.date == selectedDate) {
        current
    } else {
        HomeDay(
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
 * The day Home draws in its first frame. Coming back to the day it drew last, that picture
 * ([lastDrawn]): the next frames move to the diary's day, so a food logged in between is counted
 * in. Otherwise the diary's day for [selectedDate] ([homeDayFor]).
 */
internal fun homeDayOnOpen(lastDrawn: HomeDay?, current: HomeDay, selectedDate: LocalDate): HomeDay =
    if (lastDrawn != null && homeReturnsToItsDay(lastDrawn, selectedDate)) lastDrawn else homeDayFor(current, selectedDate)

/**
 * The day the page should have on screen: always [selectedDate], the day picked in the ViewModel.
 * The diary's day once it has answered for that date. Until then what the page already has for
 * that date (the picture drawn last), or an empty, not yet loaded day: the page never stays on
 * another day's foods while the diary is answering.
 */
internal fun homeDayToShow(shownDay: HomeDay, current: HomeDay, selectedDate: LocalDate): HomeDay = when {
    current.summary.date == selectedDate -> current
    shownDay.summary.date == selectedDate -> shownDay
    else -> homeDayFor(current, selectedDate)
}

/**
 * What Home's page shows one frame after [shown], given the diary's [current] day, the day picked
 * and whether the first-run card ([setTargetCard]) and the backup reminder ([backupReminder]) show,
 * each null while not known. The rows step as
 * every list's do (`mbListShownNext`, [MbRowMotion]):
 *
 * - A food logged, edited or deleted on the day on screen: shown at once; with moving rows the rows
 *   fade and slide. Still rows start moving first (a frame).
 * - Another day, the first day to load, or the card coming or going: the list would play as a
 *   shuffle (every row's key changes, or every row moves down). So the rows lose their node for one
 *   frame, then the change is made in one step with no node, then the rows are still for a frame.
 * - Nothing to change: the rows step towards moving once the day has loaded and the card is
 *   decided, and not before, so nothing slides while the app is still opening.
 *
 * The page is never more than two frames behind the day picked (the frame without the node, then
 * the swap); its rows move again two frames after that.
 */
internal fun homeShownNext(
    shown: HomeShown,
    current: HomeDay,
    selectedDate: LocalDate,
    setTargetCard: Boolean?,
    backupReminder: BackupReminder? = BackupReminder.Hidden
): HomeShown {
    val day = homeDayToShow(shown.day, current, selectedDate)
    val settled = day.loaded && setTargetCard != null && backupReminder != null
    val sameCards = setTargetCard == shown.setTargetCard && backupReminder == shown.backupReminder
    return when {
        day == shown.day && sameCards -> {
            val rows = mbRowMotionNext(shown.rows, settled)
            if (rows == shown.rows) shown else shown.copy(rows = rows)
        }
        sameCards && homeChangeIsCounted(shown.day, day) ->
            if (shown.rows == MbRowMotion.Still) shown.copy(rows = MbRowMotion.Moving) else shown.copy(day = day)
        shown.rows != MbRowMotion.None -> shown.copy(rows = MbRowMotion.None)
        else -> HomeShown(day = day, setTargetCard = setTargetCard, rows = MbRowMotion.None, backupReminder = backupReminder)
    }
}

/**
 * Home's page, moved one [step] a frame towards what the diary and the stores hold. The screen
 * asks for a frame while [isBehind], and draws [shown].
 */
internal class HomePage(first: HomeShown) {
    var shown: HomeShown by mutableStateOf(first)
        private set

    /** True while a [step] would change what is on screen. */
    fun isBehind(current: HomeDay, selectedDate: LocalDate, setTargetCard: Boolean?, backupReminder: BackupReminder? = BackupReminder.Hidden): Boolean =
        homeShownNext(shown, current, selectedDate, setTargetCard, backupReminder) != shown

    /** One frame's step ([homeShownNext]). False when the page already shows what it should. */
    fun step(current: HomeDay, selectedDate: LocalDate, setTargetCard: Boolean?, backupReminder: BackupReminder? = BackupReminder.Hidden): Boolean {
        val next = homeShownNext(shown, current, selectedDate, setTargetCard, backupReminder)
        if (next == shown) return false
        shown = next
        return true
    }
}

/**
 * Whether the list shows the day picked. For the two frames after a day change it still shows the
 * day before: what is drawn for that day (the done control, a meal's info button) then does
 * nothing when tapped, so a tap never acts on a day other than the one it was drawn for.
 */
internal fun homeListIsCurrent(listDate: LocalDate, pickedDate: LocalDate): Boolean = listDate == pickedDate

/**
 * The "Done logging" mark of [date]: true or false once the marks are known, and null while they
 * have not been read yet ([finishedDays] is null). Until then the control shows neither state and
 * takes no tap: an unread store looks like "no marks", and a tap on that would un-mark a finished day.
 */
internal fun dayFinishedMark(date: LocalDate, finishedDays: Set<LocalDate>?): Boolean? = finishedDays?.let { date in it }

/**
 * Whether the calories panel stays where the swipe pulled it once the finger lifts: only when the
 * swipe stepped a day ([step] is not 0). It is let go when the page shows that day, so it never
 * goes back carrying the old day, which reads as a swipe that was refused. A swipe too short to
 * count goes back at once.
 */
internal fun daySwipeHoldsPanel(step: Int): Boolean = step != 0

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
 * removed in the system, when the day is the same, or when what is on screen ([from]) is not a
 * loaded day (the app is opening). A day the diary is still answering for slides in like any other.
 */
internal fun daySlideSide(from: HomeCountKey, to: HomeCountKey, reducedMotion: Boolean): Int = when {
    reducedMotion || !from.loaded -> 0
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
