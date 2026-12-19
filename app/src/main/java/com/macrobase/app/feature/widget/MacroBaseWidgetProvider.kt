package com.macrobase.app.feature.widget

import com.macrobase.app.core.util.wholeNumber
import com.macrobase.app.core.util.AppDates
import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import android.widget.RemoteViews
import com.macrobase.app.MainActivity
import com.macrobase.app.R
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.GoalsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.roundToInt

class MacroBaseWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        // Booked before anything can fail, so every update, the 30-minute one included, re-arms the
        // next midnight refresh; that also restores it after a reboot (BUG-048)
        scheduleMidnightRefresh(context)
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                renderEachWidget(appWidgetIds) { widgetId -> renderWidget(context, appWidgetManager, widgetId) }
            } catch (e: Throwable) {
                Log.e("MacroBaseWidget", "Error updating widget IDs: ${appWidgetIds.joinToString()}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            // The date changed, or the clock or time zone moved: today is another day (BUG-048)
            ACTION_MIDNIGHT_REFRESH, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> updateAllWidgets(context)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        runCatching { WidgetDrawRecord(context).forget(appWidgetIds) }
            .onFailure { Log.w("MacroBaseWidget", "Could not forget removed widgets", it) }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        // The last widget is gone, so nothing needs refreshing at midnight
        runCatching { midnightAlarmManager(context)?.cancel(midnightRefreshIntent(context)) }
            .onFailure { Log.w("MacroBaseWidget", "Could not cancel the midnight refresh", it) }
    }

    private suspend fun renderWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
        val today = LocalDate.now()

        // 1. Today's figures, through Koin; null when they cannot be read
        val figures = try {
            val koin = GlobalContext.getOrNull()
            readWidgetFigures(koin?.getOrNull<DiaryRepository>(), koin?.getOrNull<GoalsRepository>(), today)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // An Error too: the widget still gets its tap, or says to tap it (audit of 13 Dec, BUG-008)
            Log.w("MacroBaseWidget", "Could not reach the repositories; the widget keeps what it shows", e)
            null
        }
        val shown = WidgetDrawRecord(context)
        when (val draw = widgetDraw(figures, today, shown.showsFiguresSinceBoot(appWidgetId))) {
            WidgetDraw.KeepShown -> {
                // Nothing is drawn over the figures and the date on screen: a midnight refresh that
                // failed must not put yesterday's totals under today's date, nor zeros under any. Only
                // the tap is set again, merged into what the widget shows (audit of 13 Dec, BUG-008)
                val views = RemoteViews(context.packageName, R.layout.widget_macrobase)
                views.setOnClickPendingIntent(R.id.widget_root, openTodayIntent(context))
                appWidgetManager.partiallyUpdateAppWidget(appWidgetId, views)
            }
            is WidgetDraw.Full -> {
                appWidgetManager.updateAppWidget(appWidgetId, draw.toViews(context))
                // After the update, so a widget is never taken to show figures it was not sent
                shown.record(appWidgetId, draw.showsFigures)
            }
        }
    }

    /** [this] as the widget's views: every text, the bar, and the tap. */
    private fun WidgetDraw.Full.toViews(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_macrobase)
        views.setTextViewText(R.id.tv_widget_date, date)
        views.setTextViewText(R.id.tv_widget_intake, intake)
        views.setTextViewText(R.id.tv_widget_remaining, status)
        views.setTextColor(R.id.tv_widget_remaining, statusColor)
        views.setProgressBar(R.id.pb_widget_calories, 100, progress, false)
        views.setTextViewText(R.id.tv_widget_percentage, percent)
        views.setTextViewText(R.id.tv_widget_macros, macros)
        // Root Click Action: Opens MainActivity on today's dashboard
        views.setOnClickPendingIntent(R.id.widget_root, openTodayIntent(context))
        return views
    }

    /** Opens MainActivity on today's dashboard. */
    private fun openTodayIntent(context: Context): PendingIntent {
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_WIDGET_OPEN_TODAY
            // With SINGLE_TOP the running activity gets onNewIntent instead of being recreated;
            // CLEAR_TOP closes anything opened above it, such as a file picker (BUG-030)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            1001,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val ACTION_WIDGET_OPEN_TODAY = "com.macrobase.app.ACTION_WIDGET_OPEN_TODAY"

        /** The action widgets drawn before 1.2.4 still send until their next redraw. */
        const val LEGACY_ACTION_WIDGET_LOG_FOOD = "com.macrobase.app.ACTION_WIDGET_LOG_FOOD"
        const val ACTION_MIDNIGHT_REFRESH = "com.macrobase.app.ACTION_WIDGET_MIDNIGHT_REFRESH"
        private const val REQUEST_MIDNIGHT_REFRESH = 1002

        /** How late after midnight the refresh may land: the shortest inexact window Android 12+ allows. */
        internal const val MIDNIGHT_WINDOW_MILLIS = 10 * 60_000L

        /**
         * The first instant of tomorrow in [now]'s time zone. Where a DST change skips midnight,
         * that is the first valid time of the day.
         */
        internal fun nextMidnightMillis(now: ZonedDateTime): Long =
            now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()

        /**
         * Books one refresh just after the next midnight, replacing any booked before (BUG-048).
         * RTC does not wake the phone: the refresh lands when it is next awake, which is when the
         * widget can be seen. An inexact window needs no exact-alarm permission.
         */
        internal fun scheduleMidnightRefresh(context: Context, now: ZonedDateTime = ZonedDateTime.now()) {
            runCatching {
                midnightAlarmManager(context)?.setWindow(
                    AlarmManager.RTC,
                    nextMidnightMillis(now),
                    MIDNIGHT_WINDOW_MILLIS,
                    midnightRefreshIntent(context)
                )
            }.onFailure { Log.w("MacroBaseWidget", "Could not book the midnight refresh", it) }
        }

        private fun midnightAlarmManager(context: Context): AlarmManager? =
            context.getSystemService(AlarmManager::class.java)

        private fun midnightRefreshIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_MIDNIGHT_REFRESH,
            Intent(context, MacroBaseWidgetProvider::class.java).setAction(ACTION_MIDNIGHT_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun updateAllWidgets(context: Context) {
            runCatching {
                val appWidgetManager = AppWidgetManager.getInstance(context) ?: return
                val componentName = ComponentName(context, MacroBaseWidgetProvider::class.java)
                val ids = appWidgetManager.getAppWidgetIds(componentName)
                if (ids != null && ids.isNotEmpty()) {
                    val intent = Intent(context, MacroBaseWidgetProvider::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                    }
                    context.sendBroadcast(intent)
                }
            }
        }
    }
}

/** What a widget with no figures to show says, above its tap to open the app. */
internal const val WIDGET_TAP_TO_OPEN_TEXT = "Tap to open MacroBase"

/**
 * Renders each of [ids] in turn. One that fails, with an Error too, is logged and the rest are still
 * drawn (audit of 13 Dec, BUG-008); a cancelled update stops at once.
 */
internal suspend fun renderEachWidget(ids: IntArray, render: suspend (Int) -> Unit) {
    for (id in ids) {
        try {
            render(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e("MacroBaseWidget", "Error updating widget $id", e)
        }
    }
}

/** What the widget draws: the day's totals and the user's goal. */
internal data class WidgetFigures(val summary: DailyNutritionSummary, val goal: Goal)

/** What one update draws on a widget (audit of 13 Dec, BUG-008). */
internal sealed interface WidgetDraw {
    /** Only the tap is set again, merged into what the widget shows: its figures and date stay. */
    data object KeepShown : WidgetDraw

    /** A full update: every text, the bar ([progress], 0 to 100) and the tap. */
    data class Full(
        val date: String,
        val intake: String,
        val status: String,
        val statusColor: Int,
        val progress: Int,
        val percent: String,
        val macros: String,
        /** True for the day's figures; false for the state that says to tap the widget. */
        val showsFigures: Boolean
    ) : WidgetDraw
}

/** A widget with no figures to show: no date, no numbers, only what tapping it does. */
internal val WIDGET_TAP_TO_OPEN_DRAW: WidgetDraw.Full get() = WidgetDraw.Full(
    date = "",
    intake = WIDGET_TAP_TO_OPEN_TEXT,
    status = "",
    statusColor = WIDGET_TEXT_COLOR,
    progress = 0,
    percent = "",
    macros = "",
    showsFigures = false
)

/**
 * What a widget draws for [today]: its [figures], or, when they could not be read, nothing over
 * the figures it shows ([showsFiguresSinceBoot]). A widget that shows none (just placed, or since a
 * reboot, which drops what every widget shows) gets a full update that says to tap it: a partial
 * update is ignored before a full one, so it would keep the layout and no tap (audit of 13 Dec,
 * BUG-008).
 */
internal fun widgetDraw(figures: WidgetFigures?, today: LocalDate, showsFiguresSinceBoot: Boolean): WidgetDraw {
    if (figures == null) return if (showsFiguresSinceBoot) WidgetDraw.KeepShown else WIDGET_TAP_TO_OPEN_DRAW
    val summary = figures.summary
    val goal = figures.goal

    // Dynamic Calorie Intake & Status Calculation
    val intake = summary.totalCaloriesIntake
    val targetCal = goal.dailyCalorieGoal
    val (statusText, statusColor) = widgetCalorieStatus(intake, targetCal)

    // Progress Bar & Percent
    val pct = if (targetCal > 0.0) {
        ((intake / targetCal) * 100.0).roundToInt().coerceAtLeast(0)
    } else 0

    // Macronutrients Text with Protein Goal Indicator
    val pIntake = summary.totalProteinGrams
    val cIntake = summary.totalCarbsGrams
    val fIntake = summary.totalFatGrams

    val pGoal = goal.proteinGrams
    val cGoal = goal.carbGrams
    val fGoal = goal.fatGrams

    val proteinText = if (pGoal > 0.0 && pIntake >= pGoal) {
        String.format(Locale.US, "Protein: %d/%dg \u2713", pIntake.roundToInt(), pGoal.roundToInt())
    } else {
        String.format(Locale.US, "Protein: %d/%dg", pIntake.roundToInt(), pGoal.roundToInt())
    }
    val macrosText = String.format(
        Locale.US,
        "%s   Carb: %d/%dg   Fat: %d/%dg",
        proteinText,
        cIntake.roundToInt(), cGoal.roundToInt(),
        fIntake.roundToInt(), fGoal.roundToInt()
    )

    return WidgetDraw.Full(
        date = AppDates.weekdayAndDay(today, today),
        intake = "${wholeNumber(intake)} kcal intake",
        status = statusText,
        statusColor = statusColor,
        progress = pct.coerceAtMost(100),
        percent = "$pct%",
        macros = macrosText,
        showsFigures = true
    )
}

/**
 * Which widgets show figures drawn since the phone last started (audit of 13 Dec, BUG-008). A
 * reboot drops what every widget shows, and a widget just placed shows only its layout, so a
 * widget counts as showing figures only when the boot count saved at its last full draw of figures
 * is this boot's. Saved to a file: the process does not live from one update to the next.
 */
internal class WidgetDrawRecord(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val resolver = context.contentResolver

    /** This boot's number (Android 7 and later); -1 where it cannot be read. */
    private fun bootCount(): Int = try {
        Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, -1)
    } catch (e: Exception) {
        -1
    }

    fun showsFiguresSinceBoot(widgetId: Int): Boolean {
        val key = key(widgetId)
        return prefs.contains(key) && prefs.getInt(key, 0) == bootCount()
    }

    /** After a full update: [showsFigures] for the day's figures, false for the state that says to tap the widget. */
    fun record(widgetId: Int, showsFigures: Boolean) {
        val editor = prefs.edit()
        if (showsFigures) editor.putInt(key(widgetId), bootCount()) else editor.remove(key(widgetId))
        editor.commit()
    }

    fun forget(widgetIds: IntArray) {
        val editor = prefs.edit()
        widgetIds.forEach { editor.remove(key(it)) }
        editor.commit()
    }

    private fun key(widgetId: Int) = "figures_boot_$widgetId"

    private companion object {
        const val PREFS_NAME = "macrobase_widget"
    }
}

/**
 * Today's totals and goal, or null when they cannot be read: Koin not started yet, a repository it
 * does not have, or a read that failed (audit of 13 Dec, BUG-008). Then the widget keeps what it
 * shows; it used to draw 0 kcal against a made-up 2,000 kcal goal over the real figures. An empty
 * day is figures (0 kcal is then true). A cancelled read is not swallowed.
 */
internal suspend fun readWidgetFigures(diary: DiaryRepository?, goals: GoalsRepository?, today: LocalDate): WidgetFigures? {
    if (diary == null || goals == null) return null
    return try {
        // The stored goal or a failure, never the defaults the goals flow stands in for an
        // unreadable file: those drew the real intake against 2,000 kcal (audit of 13 Dec, BUG-008)
        WidgetFigures(summary = diary.getDiaryForDate(today), goal = goals.getGoalsStrict())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("MacroBaseWidget", "Could not read today's figures; the widget keeps what it shows", e)
        null
    }
}

/** The widget's text colours (Mentor): values, an over-target status and a target hit. */
internal val WIDGET_TEXT_COLOR = 0xFFEDF2EE.toInt()
internal val WIDGET_OVER_COLOR = 0xFFFF8A7E.toInt()
internal val WIDGET_HIT_COLOR = 0xFF6FE07C.toInt()

/** The status beside the intake and its colour: over, target hit, or what remains. */
internal fun widgetCalorieStatus(intake: Double, targetCal: Double): Pair<String, Int> {
    val diff = targetCal - intake
    return when {
        targetCal <= 0.0 -> {
            "${wholeNumber(intake)} kcal" to WIDGET_TEXT_COLOR
        }
        intake > targetCal + 25.0 -> {
            "${wholeNumber(intake - targetCal)} kcal over" to WIDGET_OVER_COLOR
        }
        kotlin.math.abs(diff) <= 50.0 && intake > 0.0 -> {
            "Target Hit \u2713" to WIDGET_HIT_COLOR
        }
        else -> {
            "${wholeNumber(diff.coerceAtLeast(0.0))} kcal remaining" to WIDGET_TEXT_COLOR
        }
    }
}
