package com.macrobase.app.core.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.macrobase.app.core.util.UndoableDelete
import kotlinx.coroutines.flow.first

/** The one word every Undo is called. */
const val UNDO_LABEL = "Undo"

/**
 * The message of the delete waiting in [delete]: [text] with "Undo", for as long as it can be taken
 * back. When the message leaves without Undo (its time is up, or the next delete's takes its place)
 * the row is really deleted; so it is when the screen is left or the app goes to the background.
 * Home's own version is HomeDeleteUndoMessage.
 */
@Composable
fun <T : Any> UndoDeleteMessage(delete: UndoableDelete<T>, text: String) {
    val messages = LocalMbMessages.current
    val waiting by delete.waiting.collectAsState()
    LaunchedEffect(waiting, delete, messages) {
        val target = waiting ?: return@LaunchedEffect
        val messageId = messages.showUndo(text, UNDO_LABEL) { delete.undo(target) }
        try {
            snapshotFlow { messages.current?.id != messageId }.first { it }
            // By this row, so after an Undo, or once a newer delete waits, this does nothing
            delete.commit(target)
        } finally {
            // Ended another way: no Undo is left on screen with nothing to undo
            messages.dismiss(messageId)
        }
    }
    LifecycleResumeEffect(delete) {
        onPauseOrDispose { delete.commit() }
    }
    // The pause is only heard after a resume, so a screen left while it was arriving commits here
    DisposableEffect(delete) {
        onDispose { delete.commit() }
    }
}
