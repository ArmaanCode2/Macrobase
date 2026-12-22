package com.macrobase.app.core.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingCommand
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * This flow as a StateFlow that keeps its last value while nobody collects it, as
 * `stateIn(scope, WhileSubscribed(stopTimeoutMs), initialValue)` does, except that the kept value
 * learns of data changes made meanwhile. While the flow is stopped, each new value of
 * [generation] (the count of changes to the data behind it) runs [markStale] over the kept value,
 * so a screen that comes back after a restore, or after food was logged elsewhere, knows from its
 * first frame that its old figures are reloading. They dim once that has lasted Stats' short delay
 * (rememberStatsReloadDimmed), so a reload answered at once does not flicker. While the flow runs,
 * the flow itself answers a change.
 */
fun <T> Flow<T>.stateKeptWhileAway(
    scope: CoroutineScope,
    stopTimeoutMs: Long,
    initialValue: T,
    generation: Flow<Long>,
    markStale: (T) -> T
): StateFlow<T> {
    val state = MutableStateFlow(initialValue)
    // Read and written on the scope's dispatcher only, as both coroutines below run there
    var running = false
    val upstream = this
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        SharingStarted.WhileSubscribed(stopTimeoutMs).command(state.subscriptionCount)
            .distinctUntilChanged()
            .collectLatest { command ->
                if (command == SharingCommand.START) {
                    running = true
                    try {
                        upstream.collect { state.value = it }
                    } finally {
                        running = false
                    }
                }
            }
    }
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        generation.distinctUntilChanged().drop(1).collect {
            if (!running) state.update(markStale)
        }
    }
    return state.asStateFlow()
}

/**
 * This flow, with [default] in front of it when its first value has not come within [timeoutMs]:
 * a store that never answers then leaves the defaults on screen, never a spinner for good. Its
 * values replace the default whenever they come.
 */
fun <T> Flow<T>.defaultAfter(timeoutMs: Long, default: T): Flow<T> {
    val upstream = this
    return channelFlow {
        // The default goes only before the first value, never after it, whichever thread is first
        val gate = Mutex()
        var answered = false
        val fallback = launch {
            delay(timeoutMs)
            gate.withLock { if (!answered) send(default) }
        }
        upstream.collect { value ->
            gate.withLock {
                answered = true
                fallback.cancel()
            }
            send(value)
        }
    }
}
