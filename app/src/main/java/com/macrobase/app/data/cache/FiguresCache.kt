package com.macrobase.app.data.cache

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.ConsistencyStatistics
import com.macrobase.app.domain.model.MacroAveragesStatistics
import com.macrobase.app.domain.model.WeightStatistics
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.StatisticsRepository
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import java.time.LocalDate

/**
 * Statistics and calendar figures kept ready for the screens.
 *
 * Each range or month asked for is worked out once and shared by every screen that shows it. It is
 * kept up to date in the background until [KEEP_WARM_MS] after the last screen showing it closes:
 * a change to the diary, weight or goals works it out again on the calculation lane (the
 * repositories settle a burst of changes into one calculation). Going back to it shows it at once.
 *
 * The figures are also saved, so after the app starts they show at once while the live figures
 * are worked out and replace them. A saved copy is dropped as soon as the data behind it changes
 * (see [onDiaryChanged] and the others); figures kept up to date save themselves again, so a saved
 * copy lags a change only for the moment it takes to work the figures out again.
 *
 * Once figures stop being kept up to date, their last value in memory goes too: shown again, they
 * start from the saved copy (if the data has not changed since) and the live figures, never from
 * a value held from before (audit BUG-009). [clearAll] lets go of every range no screen shows, for
 * a restored backup.
 *
 * [generation] counts the changes to the data behind the figures: a screen that kept figures while
 * away shows them as reloading when the count has moved since, until the new ones arrive.
 */
class FiguresCache(
    private val scope: CoroutineScope,
    private val store: SnapshotStore?,
    /** How many ranges and months are kept at once; the least recently asked for one is let go. */
    private val maxLive: Int = 24
) {
    /**
     * One range or month: its shared figures, the job they run in, and [handed], the flow
     * [figures] hands out for it. [users] counts the collectors that hold it, from the moment one
     * asks for it (under the lock), so it is never let go between being asked for and its sharing
     * starting, which the shared flow's own count only shows later (audit of 8d2c60b, item 2).
     */
    private class Live(val flow: SharedFlow<*>, val job: Job) {
        var handed: Flow<*> = flow
        var users = 0
        val isWatched: Boolean get() = users > 0
    }

    private val _generation = MutableStateFlow(0L)

    /**
     * How many times the data behind the figures has changed: a diary, weight or goals change, or a
     * restored backup ([clearAll]). Figures kept from an older count show as reloading.
     */
    val generation: StateFlow<Long> = _generation.asStateFlow()

    private fun nextGeneration() = _generation.update { it + 1 }

    // Access order, so the least recently asked for range or month comes first
    private val live = LinkedHashMap<String, Live>(16, 0.75f, true)

    /**
     * Lets go of the least recently asked for figures no screen watches, until at most [maxLive]
     * are kept. Watched ones are kept even past the limit, until no screen watches them, and so is
     * [keep], the one just asked for.
     */
    private fun trim(keep: String) {
        val entries = live.entries.iterator()
        while (live.size > maxLive && entries.hasNext()) {
            val entry = entries.next()
            if (!entry.value.isWatched && entry.key != keep) {
                entry.value.job.cancel()
                entries.remove()
            }
        }
    }

    /**
     * The figures under [key]: the saved copy first, if any, then the live figures from [source].
     * The flow finds its range again when it is collected, so figures asked for just before a
     * restore let them go ([clearAll]) are worked out again, never waited on forever.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T> figures(key: String, codec: SnapshotCodec<T>, source: () -> Flow<T>): Flow<T> = synchronized(live) {
        liveEntry(key, codec, source).handed as Flow<T>
    }

    /** The range under [key], made when there is none. Call with the lock held. */
    private fun <T> liveEntry(key: String, codec: SnapshotCodec<T>, source: () -> Flow<T>): Live =
        live[key] ?: run {
            val job = SupervisorJob(scope.coroutineContext[Job])
            // Once the figures stop being kept up to date their last value is dropped with them, so
            // a screen opened later never sees figures from before a change it did not watch (BUG-009)
            val sharing = SharingStarted.WhileSubscribed(KEEP_WARM_MS, replayExpirationMillis = 0)
            val shared = flow {
                store?.read(key, codec)?.let { emit(it.value) }
                // A source that fails is tried again a little later, as the rank's replay is, so
                // these figures never stop updating for good (BUG-051)
                emitAll(
                    flow { emitAll(source()) }
                        .onEach { value -> store?.write(key, "", value, codec) }
                        .retryWhen { cause, attempt ->
                            Log.w(TAG, "Figures $key failed, trying again: ${cause.message}")
                            delay(RETRY_DELAY_MS * (attempt + 1))
                            true
                        }
                )
            }
                .distinctUntilChanged()
                .shareIn(CoroutineScope(scope.coroutineContext + job), sharing, replay = 1)
            val entry = Live(shared, job)
            entry.handed = flow {
                // Held from the moment it is asked for, so a clearAll() cannot let it go before its
                // sharing starts; the range found now, which may be a new one since a restore
                val held = synchronized(live) { liveEntry(key, codec, source).also { it.users++ } }
                try {
                    @Suppress("UNCHECKED_CAST")
                    emitAll(held.flow as SharedFlow<T>)
                } finally {
                    synchronized(live) { held.users-- }
                }
            }
            live[key] = entry
            trim(keep = key)
            entry
        }

    /**
     * The diary changed: the saved calendar months, consistency and averages are dropped. Figures
     * being kept up to date save themselves again once worked out; the others are worked out when
     * next shown.
     */
    fun onDiaryChanged() {
        store?.delete { key -> DIARY_KINDS.any { key.startsWith(it) } }
        nextGeneration()
    }

    /** The goals changed: everything scored against them is dropped, as for a diary change. */
    fun onGoalsChanged() = onDiaryChanged()

    /**
     * Drops the saved weight figures under any key but [current]. Stats once kept a copy of the
     * whole weigh-in history for each range end ("weight_2000-01-01_<day>"), and those stayed on
     * disk until the next weigh-in change; one key holds it now. Run once when the app starts.
     */
    fun dropOldWeightFigures(current: String) {
        store?.delete { key -> key.startsWith(WEIGHT_KIND) && key != current }
    }

    /** The weight log changed: the saved weight figures are dropped. */
    fun onWeightChanged() {
        store?.delete { key -> key.startsWith(WEIGHT_KIND) }
        nextGeneration()
    }

    /**
     * The data behind every figure was replaced (a restored backup): every range and month no
     * screen shows is let go with its last value, so the next screen to ask works it out from the
     * new data instead of showing the old figures first (audit BUG-009). One a screen shows stays:
     * its source is watching the data and works it out again from the restore's own change, and
     * letting it go would leave that screen waiting on figures that never come.
     */
    fun clearAll() {
        synchronized(live) {
            val entries = live.entries.iterator()
            while (entries.hasNext()) {
                val entry = entries.next()
                if (!entry.value.isWatched) {
                    entry.value.job.cancel()
                    entries.remove()
                }
            }
        }
        nextGeneration()
    }

    companion object {
        /** How long figures are kept up to date after the last screen showing them closes. */
        const val KEEP_WARM_MS = 10 * 60 * 1000L

        private const val TAG = "FiguresCache"

        /** The first wait before a failed source is tried again; each later try waits longer. */
        private const val RETRY_DELAY_MS = 5_000L

        /** The rank's snapshot, kept apart: it carries its own check of the data it was worked out from. */
        const val RANK_SNAPSHOT_KEY = "rank"

        private const val WEIGHT_KIND = "weight_"
        private val DIARY_KINDS = listOf("consistency_", "averages_", "calendar_")

        fun consistencyKey(start: LocalDate, end: LocalDate) = "consistency_${start}_$end"
        fun averagesKey(start: LocalDate, end: LocalDate) = "averages_${start}_$end"
        /** Stats reads every weigh-in under one key ([com.macrobase.app.feature.weight.WEIGHT_HISTORY_END]), whatever its range. */
        fun weightKey(start: LocalDate, end: LocalDate) = "$WEIGHT_KIND${start}_$end"
        fun calendarKey(year: Int, month: Int) = "calendar_${year}_$month"
    }
}

/** The statistics, served from [cache]. Everything not cached goes straight to [inner]. */
class CachedStatisticsRepository(
    private val inner: StatisticsRepository,
    private val cache: FiguresCache
) : StatisticsRepository by inner {

    override fun observeNutritionConsistency(startDate: LocalDate, endDate: LocalDate): Flow<ConsistencyStatistics> =
        cache.figures(FiguresCache.consistencyKey(startDate, endDate), ConsistencyCodec) {
            inner.observeNutritionConsistency(startDate, endDate)
        }

    override fun observeMacroAverages(startDate: LocalDate, endDate: LocalDate): Flow<MacroAveragesStatistics> =
        cache.figures(FiguresCache.averagesKey(startDate, endDate), MacroAveragesCodec) {
            inner.observeMacroAverages(startDate, endDate)
        }

    override fun observeWeightStatistics(startDate: LocalDate, endDate: LocalDate): Flow<WeightStatistics> =
        cache.figures(FiguresCache.weightKey(startDate, endDate), WeightStatisticsCodec) {
            inner.observeWeightStatistics(startDate, endDate)
        }

    override fun observeDataGeneration(): Flow<Long> = cache.generation
}

/** The diary, with calendar months served from [cache]. Everything else goes straight to [inner]. */
class CachedDiaryRepository(
    private val inner: DiaryRepository,
    private val cache: FiguresCache
) : DiaryRepository by inner {

    override fun observeMonthlyAdherence(year: Int, month: Int): Flow<List<CalendarDaySummary>> =
        cache.figures(FiguresCache.calendarKey(year, month), CalendarMonthCodec) {
            inner.observeMonthlyAdherence(year, month)
        }

    override fun observeDataGeneration(): Flow<Long> = cache.generation
}
