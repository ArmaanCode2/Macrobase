package com.macrobase.app.core.util

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * The deletes being written right now, for the whole app. Leaving a screen makes its waiting delete
 * real, but the write can still be running when the next screen opens: an export would then hold a
 * row the user deleted, and a delete that ran after a restore could take a restored row that got the
 * same id. Both wait for [await] first.
 */
class RunningDeletes {
    private val jobs: MutableSet<Job> = ConcurrentHashMap.newKeySet()

    fun track(job: Job) {
        jobs += job
        job.invokeOnCompletion { jobs -= job }
    }

    /** Returns once every delete that has started is finished. */
    suspend fun await() = jobs.toList().joinAll()
}

/**
 * A delete with an Undo, for a list whose rows are told apart by [T] (their row id). Asked for, the
 * row is only hidden; it is really deleted by [commit], when its message leaves without Undo, the
 * next row is deleted, the screen is left or the app goes to the background. Until then the
 * database still has it, so an app that is closed in between has lost nothing.
 *
 * Home does the same for a food and for a whole meal, with totals to work out again
 * (HomeViewModel.deleteEntryWithUndo).
 */
class UndoableDelete<T : Any>(
    private val scope: CoroutineScope,
    private val writes: SafeWrites,
    private val running: RunningDeletes,
    /** Returns once the list's own data no longer has the row, so it never flashes back. */
    private val awaitDropped: suspend (T) -> Unit = {},
    private val delete: suspend (T) -> Unit
) {
    private val _hidden = MutableStateFlow<Set<T>>(emptySet())

    /** The rows the list leaves out: the one whose delete waits, and any still being written. */
    val hidden: StateFlow<Set<T>> = _hidden.asStateFlow()

    private val _waiting = MutableStateFlow<T?>(null)

    /** The row whose delete can still be undone, or null. At most one waits at a time. */
    val waiting: StateFlow<T?> = _waiting.asStateFlow()

    /** Hides [target] and waits for its Undo. One already waiting becomes real. */
    fun request(target: T) {
        // Asked for twice (a screen reader's action and a tap): the first stands
        if (target in _hidden.value) return
        commit()
        _hidden.update { it + target }
        _waiting.value = target
    }

    /** Undo: [target] comes back as it was, if its delete is still waiting. */
    fun undo(target: T) {
        if (_waiting.value != target) return
        _waiting.value = null
        _hidden.update { it - target }
    }

    /**
     * Really deletes the row that waits; with [target], only when it is that one. A delete that
     * fails brings the row back and shows the write-failed message.
     */
    fun commit(target: T? = null) {
        val pending = _waiting.value ?: return
        if (target != null && target != pending) return
        _waiting.value = null
        running.track(
            writes.launch(
                onSaved = {
                    scope.launch {
                        withTimeoutOrNull(HIDDEN_AFTER_DELETE_MS) { awaitDropped(pending) }
                        _hidden.update { it - pending }
                    }
                },
                onFailed = { _hidden.update { it - pending } }
            ) {
                // Started, it finishes even if the screen's ViewModel is cleared meanwhile
                withContext(NonCancellable) { delete(pending) }
            }
        )
    }

    /** For the ViewModel's onCleared, when [scope] is cancelled already: a delete still waiting is made real. */
    fun commitOnCleared() {
        val pending = _waiting.value ?: return
        _waiting.value = null
        running.track(
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
                try {
                    delete(pending)
                } catch (e: Exception) {
                    // Nobody is left to tell, and the row is still there
                    Log.w("UndoableDelete", "The delete left waiting could not be made: ${e.message}", e)
                }
            }
        )
    }

    private companion object {
        /** How long a deleted row stays hidden while the list has not answered: far longer than it takes. */
        const val HIDDEN_AFTER_DELETE_MS = 2_000L
    }
}
