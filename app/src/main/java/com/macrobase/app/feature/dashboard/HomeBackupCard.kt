package com.macrobase.app.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.components.MbButton
import com.macrobase.app.core.designsystem.components.MbButtonKind
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.domain.model.lastBackupText
import java.time.LocalDate

internal const val BACKUP_CARD_TITLE = "Back up your diary"

/** What the card says: the age of the last backup, and why another one matters. */
internal fun backupCardText(lastBackup: LocalDate?, today: LocalDate): String =
    "${lastBackupText(lastBackup, today)}. Your data is only on this phone, so a lost phone loses it."

/**
 * Home's backup reminder. "Back up" opens Data & backup; "Not now" hides it for a month. The rule is
 * [com.macrobase.app.domain.model.backupReminder], and it never shows with the first-run card.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackupCard(lastBackup: LocalDate?, today: LocalDate, onBackUp: () -> Unit, onNotNow: () -> Unit, modifier: Modifier = Modifier) {
    MbPanel(modifier = modifier.fillMaxWidth()) {
        Text(
            text = BACKUP_CARD_TITLE,
            style = AppTypography.Header3,
            color = AppColors.TextPrimary,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = backupCardText(lastBackup, today),
            style = AppTypography.Body2,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp)
        )
        // Wraps when a large font leaves no room for both in one row
        FlowRow(
            modifier = Modifier.padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MbButton(text = "Back up", onClick = onBackUp)
            MbButton(text = "Not now", onClick = onNotNow, kind = MbButtonKind.Secondary)
        }
    }
}
