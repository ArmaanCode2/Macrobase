package com.macrobase.app.feature.importexport

import com.macrobase.app.core.util.RunningDeletes
import java.time.Clock
import com.macrobase.app.core.util.DeviceClock
import com.macrobase.app.domain.repository.PreferencesRepository
import java.time.ZoneId
import java.time.Instant
import com.macrobase.app.core.util.AppDates
import android.text.format.DateFormat
import com.macrobase.app.core.util.wholeNumber
import com.macrobase.app.core.designsystem.components.MbDialog
import android.provider.OpenableColumns
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macrobase.app.core.config.PortabilityConfig
import com.macrobase.app.core.util.briefErrorText
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.components.MbButton
import com.macrobase.app.core.designsystem.components.MbButtonKind
import com.macrobase.app.core.designsystem.components.MbIcon
import com.macrobase.app.core.designsystem.components.MbIconCircle
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.rememberIsScrolled
import com.macrobase.app.core.navigation.ReportContentScrolled
import com.macrobase.app.domain.model.BackupPreview
import com.macrobase.app.domain.model.BackupRecordCountsDto
import com.macrobase.app.domain.model.ImportMode
import com.macrobase.app.domain.model.ImportResult
import com.macrobase.app.domain.model.MacroBaseBackupData
import com.macrobase.app.domain.model.leftOutRecordsText
import com.macrobase.app.domain.usecase.ExportUserDataUseCase
import com.macrobase.app.domain.usecase.ImportUserDataUseCase
import com.macrobase.app.domain.usecase.ValidateBackupUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate

data class ImportExportUiState(
    val isExporting: Boolean = false,
    val exportSuccessMessage: String? = null,
    val exportErrorMessage: String? = null,
    val isValidating: Boolean = false,
    val isImporting: Boolean = false,
    val previewData: BackupPreview? = null,
    val validationError: String? = null,
    val showOverwriteConfirmation: Boolean = false,
    val importResult: ImportResult? = null
)

class ImportExportViewModel(
    private val exportUserDataUseCase: ExportUserDataUseCase,
    private val validateBackupUseCase: ValidateBackupUseCase,
    private val importUserDataUseCase: ImportUserDataUseCase,
    /** Remembers the day of the last export, for Profile and Home's reminder. */
    private val preferencesRepository: PreferencesRepository? = null,
    private val clock: Clock = DeviceClock,
    /** Deletes made real by leaving their screen for this one: read and restored only once they are written. */
    private val runningDeletes: RunningDeletes = RunningDeletes()
) : ViewModel() {

    private val _uiState = MutableStateFlow(ImportExportUiState())
    val uiState: StateFlow<ImportExportUiState> = _uiState.asStateFlow()

    /**
     * The archive is built in memory first, so a failure while reading the data never touches
     * the chosen file (it may be an older backup the user picked to replace). Only a file this
     * export started writing is removed with [discardOutput] when the write fails, so no
     * half-written archive is left to be restored later (BUG-017). [discardOutput] returns
     * whether the file was deleted.
     */
    fun exportBackup(
        outputStreamSupplier: () -> OutputStream?,
        discardOutput: () -> Boolean = { false },
        discardIfEmpty: () -> Boolean = { false }
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true, exportSuccessMessage = null, exportErrorMessage = null) }
            // Leaving the screen does not stop the export, as with a restore: the file was created
            // when its place was picked, and a stopped export left it empty (BUG-048)
            withContext(Dispatchers.IO + NonCancellable) {
                var writeStarted = false
                try {
                    runningDeletes.await()
                    var leftOut = 0
                    val archive = ByteArrayOutputStream().also { leftOut = exportUserDataUseCase.writeBackupArchiveCountingLeftOut(it) }.toByteArray()
                    val stream = outputStreamSupplier()
                    if (stream == null) {
                        val note = discardAfterFailure(writeStarted, discardOutput, discardIfEmpty)
                        _uiState.update { it.copy(isExporting = false, exportErrorMessage = "Failed to open destination file.$note") }
                        return@withContext
                    }
                    stream.use { out ->
                        writeStarted = true
                        out.write(archive)
                    }
                    rememberBackupDay()
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            exportSuccessMessage = "Backup exported successfully!" + exportLeftOutNote(leftOut)
                        )
                    }
                } catch (e: OutOfMemoryError) {
                    // More data than this phone's memory holds: a message, not a crash (BUG-049)
                    val note = discardAfterFailure(writeStarted, discardOutput, discardIfEmpty)
                    _uiState.update {
                        it.copy(isExporting = false, exportErrorMessage = PortabilityConfig.BACKUP_TOO_LARGE_TO_EXPORT_MESSAGE + note)
                    }
                } catch (e: Exception) {
                    val note = discardAfterFailure(writeStarted, discardOutput, discardIfEmpty)
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            exportErrorMessage = "Export failed: ${e.message ?: "Unknown error"}.$note"
                        )
                    }
                }
            }
        }
    }

    /** The backup is written and closed. A day that cannot be kept does not make it a failed export. */
    private suspend fun rememberBackupDay() {
        try {
            preferencesRepository?.setLastBackupDay(LocalDate.now(clock))
        } catch (e: Exception) {
            android.util.Log.w("ImportExport", "The day of this backup was not kept: ${e.message}")
        }
    }

    /**
     * Removes what a failed export left, and says so: a half-written file, or, before anything
     * was written, the file the picker created, but only when it is empty (BUG-048). The chosen
     * file may be an older backup picked to replace, which [discardIfEmpty] never deletes.
     */
    private fun discardAfterFailure(writeStarted: Boolean, discardOutput: () -> Boolean, discardIfEmpty: () -> Boolean): String = when {
        writeStarted -> if (discardOutput()) " The incomplete file was deleted." else ""
        discardIfEmpty() -> " The empty file was deleted."
        else -> ""
    }

    fun validateAndPreviewBackup(inputStreamSupplier: () -> InputStream?) {
        viewModelScope.launch {
            _uiState.update { it.copy(isValidating = true, validationError = null, previewData = null) }
            try {
                val stream = inputStreamSupplier()
                if (stream == null) {
                    _uiState.update { it.copy(isValidating = false, validationError = "Failed to open selected backup file.") }
                    return@launch
                }
                val validation = stream.use { validateBackupUseCase(it) }
                if (validation.isValid && validation.backupData != null && validation.manifest != null) {
                    val data = validation.backupData
                    val preview = BackupPreview(
                        exportedAt = validation.manifest.exportedAt,
                        appVersion = validation.manifest.appVersion,
                        backupVersion = validation.manifest.backupVersion,
                        // What will actually be restored, not what the manifest claims (BUG-017)
                        counts = BackupRecordCountsDto(
                            diaryEntries = data.diaryEntries.size,
                            customFoods = data.customFoods.size,
                            recipes = data.recipes.size,
                            weightEntries = data.weightEntries.size,
                            waterEntries = data.waterEntries.size,
                            goals = if (data.goals != null) 1 else 0,
                            preferences = if (data.preferences != null) 1 else 0
                        ),
                        backupData = data,
                        // Records the restore will leave out, named (audit of 13 Dec, BUG-007)
                        leftOutText = leftOutRecordsText(data.leftOut)
                    )
                    _uiState.update { it.copy(isValidating = false, previewData = preview) }
                } else {
                    _uiState.update {
                        it.copy(
                            isValidating = false,
                            validationError = validation.errorMessage ?: "Invalid backup file."
                        )
                    }
                }
            } catch (e: OutOfMemoryError) {
                _uiState.update { it.copy(isValidating = false, validationError = PortabilityConfig.BACKUP_TOO_LARGE_FOR_DEVICE_MESSAGE) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isValidating = false,
                        validationError = "Failed to parse backup: ${briefErrorText(e, "Corrupted file")}"
                    )
                }
            }
        }
    }

    fun onSelectImportMode(mode: ImportMode) {
        val preview = _uiState.value.previewData ?: return
        if (mode == ImportMode.OVERWRITE) {
            _uiState.update { it.copy(showOverwriteConfirmation = true) }
        } else {
            executeImport(preview.backupData, ImportMode.MERGE)
        }
    }

    fun confirmOverwriteImport() {
        val preview = _uiState.value.previewData ?: return
        _uiState.update { it.copy(showOverwriteConfirmation = false) }
        executeImport(preview.backupData, ImportMode.OVERWRITE)
    }

    private fun executeImport(backupData: MacroBaseBackupData, mode: ImportMode) {
        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true, previewData = null) }
            runningDeletes.await()
            val result = importUserDataUseCase(backupData, mode)
            _uiState.update { it.copy(isImporting = false, importResult = result) }
        }
    }

    fun dismissPreview() {
        _uiState.update { it.copy(previewData = null, validationError = null) }
    }

    fun dismissOverwriteConfirmation() {
        _uiState.update { it.copy(showOverwriteConfirmation = false) }
    }

    fun dismissResult() {
        _uiState.update { it.copy(importResult = null, exportSuccessMessage = null, exportErrorMessage = null) }
    }
}

/** What an export says of the stored records it left out, as their day cannot be written (audit of 13 Dec, BUG-007). */
internal fun exportLeftOutNote(leftOut: Int): String = when {
    leftOut <= 0 -> ""
    leftOut == 1 -> " 1 record whose date cannot be read was left out."
    else -> " $leftOut records whose dates cannot be read were left out."
}

/**
 * Data & backup. The scaffold draws the pinned "Data & backup" header, so this screen starts with
 * its lead line, then the status banners and the export and restore cards.
 */
@Composable
fun ImportExportScreen(
    viewModel: ImportExportViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    // The backup preview's time, as the phone shows its clock
    val is24Hour = remember { DateFormat.is24HourFormat(context) }
    val uiState by viewModel.uiState.collectAsState()

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(PortabilityConfig.BACKUP_MIME_TYPE)
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.exportBackup(
                // "wt" truncates, so replacing a larger older backup leaves no stale bytes behind;
                // providers without "wt" get the default mode, as before
                outputStreamSupplier = {
                    runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
                        ?: context.contentResolver.openOutputStream(uri)
                },
                discardOutput = { runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrDefault(false) },
                // Only a file that is known to be empty: an unknown size keeps it
                discardIfEmpty = {
                    runCatching {
                        val size = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
                        }
                        size == 0L && DocumentsContract.deleteDocument(context.contentResolver, uri)
                    }.getOrDefault(false)
                }
            )
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.validateAndPreviewBackup {
                context.contentResolver.openInputStream(uri)
            }
        }
    }

    val scrollState = rememberScrollState()
    ReportContentScrolled(scrollState.rememberIsScrolled())

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = AppSpacing.screenMargin)
    ) {
        Text(
            text = "Export and restore your offline MacroBase database. You own 100% of your personal nutrition data.",
            style = AppTypography.Body2.copy(fontSize = 14.5.sp, lineHeight = 21.sp),
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp)
        )

        // Status / Banner Feedback
        uiState.exportSuccessMessage?.let { msg ->
            StatusBanner(message = msg, isSuccess = true)
        }

        uiState.exportErrorMessage?.let { err ->
            StatusBanner(message = err, isSuccess = false)
        }

        uiState.validationError?.let { err ->
            // Bounded even if a message ever grows: it once held a whole backup file (BUG-047)
            StatusBanner(message = err, isSuccess = false, maxLines = 4)
        }

        // 1. Export User Data Card
        BackupCard(
            icon = Ph.UploadSimple.light,
            title = "Export user data",
            description = "Packages your food diary logs, custom foods, recipes, weight history, hydration records, and goals into a portable ZIP archive.",
            modifier = Modifier.padding(top = 16.dp),
            details = {
                Row(verticalAlignment = Alignment.Top) {
                    MbIcon(
                        icon = Ph.Info.light,
                        contentDescription = null,
                        size = 15.dp,
                        tint = AppColors.TextMuted,
                        modifier = Modifier.padding(top = 1.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Stored completely offline on your device. Never uploaded to the cloud.",
                        style = AppTypography.Caption,
                        color = AppColors.TextMuted
                    )
                }
                Text(
                    // Auto Backup excludes MacroBase data from Google's cloud (BUG-018)
                    text = "Android's Google cloud backup does not include MacroBase data. Export a backup file to keep a copy.",
                    style = AppTypography.Caption,
                    color = AppColors.TextMuted
                )
            }
        ) {
            if (uiState.isExporting) {
                BusyRow(label = "Creating backup archive...")
            } else {
                MbButton(
                    text = "Export backup file",
                    icon = Ph.Export.regular,
                    onClick = {
                        val defaultName = "${PortabilityConfig.BACKUP_ZIP_FILENAME_PREFIX}${LocalDate.now()}.zip"
                        exportLauncher.launch(defaultName)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 2. Restore User Data Card
        BackupCard(
            icon = Ph.DownloadSimple.light,
            title = "Restore user data",
            description = "Restore your records from a previously exported backup archive. You can choose to merge missing entries or replace your existing database.",
            modifier = Modifier.padding(top = 12.dp)
        ) {
            if (uiState.isValidating || uiState.isImporting) {
                val label = if (uiState.isValidating) "Validating backup archive..." else "Restoring database transactionally..."
                BusyRow(label = label)
            } else {
                MbButton(
                    text = "Select backup file to restore",
                    kind = MbButtonKind.Secondary,
                    icon = Ph.Database.light,
                    onClick = {
                        importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Schema & Compatibility Footer
        Text(
            text = "Backup format: ${PortabilityConfig.BACKUP_FORMAT_NAME}, database version ${PortabilityConfig.DATABASE_SCHEMA_VERSION}",
            style = AppTypography.Caption,
            color = AppColors.TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 26.dp)
        )

        Spacer(modifier = Modifier.height(AppSpacing.xxl))
    }

    // ==========================================
    // MODAL DIALOGS
    // ==========================================

    // 1. Backup Preview Dialog
    uiState.previewData?.let { preview ->
        MbDialog(
            onDismiss = { viewModel.dismissPreview() },
            title = "Backup archive preview",
            // Three choices, one under the other, as before
            buttons = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
                ) {
                    MbButton(
                        text = "Merge with existing data",
                        onClick = { viewModel.onSelectImportMode(ImportMode.MERGE) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    MbButton(
                        text = "Overwrite entire database",
                        kind = MbButtonKind.Danger,
                        onClick = { viewModel.onSelectImportMode(ImportMode.OVERWRITE) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    MbButton(
                        text = "Cancel",
                        kind = MbButtonKind.Secondary,
                        onClick = { viewModel.dismissPreview() },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        ) {
            // The dialog scrolls its content itself; a second scroll in here would have no height to measure against
            Text(text = "Created: ${backupCreatedText(preview.exportedAt, ZoneId.systemDefault(), is24Hour)}", style = AppTypography.Caption, color = AppColors.TextSecondary)
            Text(text = "App version ${preview.appVersion}, backup format ${preview.backupVersion}", style = AppTypography.Caption, color = AppColors.TextSecondary)
            Spacer(modifier = Modifier.height(AppSpacing.lg))
            Text(text = "Archive contents:", style = AppTypography.Body1, color = AppColors.TextPrimary)
            Spacer(modifier = Modifier.height(6.dp))

            CountList(
                rows = listOf(
                    "Diary entries" to preview.counts.diaryEntries,
                    "Custom foods" to preview.counts.customFoods,
                    "Recipes" to preview.counts.recipes,
                    "Weight entries" to preview.counts.weightEntries,
                    "Water logs" to preview.counts.waterEntries,
                    "Goals configuration" to preview.counts.goals,
                    "Profile preferences" to preview.counts.preferences
                )
            )
            preview.leftOutText?.let { text ->
                Spacer(modifier = Modifier.height(AppSpacing.md))
                Text(text = text, style = AppTypography.Caption, color = AppColors.TextSecondary)
            }

            Spacer(modifier = Modifier.height(AppSpacing.lg))
            Text(text = "Select restore mode:", style = AppTypography.Body2, color = AppColors.TextSecondary)
        }
    }

    // 2. Overwrite Confirmation Dialog
    if (uiState.showOverwriteConfirmation) {
        MbDialog(
            onDismiss = { viewModel.dismissOverwriteConfirmation() },
            title = "Replace your data?",
            confirmText = "Replace my data",
            onConfirm = { viewModel.confirmOverwriteImport() },
            confirmKind = MbButtonKind.Danger,
            icon = { MbIcon(icon = Ph.Warning.light, contentDescription = null, size = 36.dp, tint = AppColors.Error) }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                Text(
                    text = "This replaces all your food diary entries, custom foods, recipes, weight history and water logs with the ones in the backup, and empties your basket.",
                    style = AppTypography.Body1,
                    color = AppColors.TextPrimary
                )
                Text(
                    text = "The built-in food catalog is not changed.",
                    style = AppTypography.Caption,
                    color = AppColors.AccentStrong
                )
                Text(
                    text = "This cannot be undone.",
                    style = AppTypography.Body2,
                    color = AppColors.Error
                )
            }
        }
    }

    // Export in progress: it blocks Back and the header arrow, so its result is seen. An export
    // that is left anyway still finishes (BUG-048). Hide lets the user out if a file provider never
    // answers; the card still shows the export running
    var exportDialogHidden by remember(uiState.isExporting) { mutableStateOf(false) }
    if (uiState.isExporting && !exportDialogHidden) {
        MbDialog(
            onDismiss = {},
            title = "Exporting your data",
            // Its one button is the quiet kind: hiding is a way out, not the thing to do
            confirmText = "Hide",
            onConfirm = { exportDialogHidden = true },
            dismissText = null,
            confirmKind = MbButtonKind.Secondary,
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ) {
            BusyRow(label = "Keep MacroBase open until this finishes.")
        }
    }

    // 3. Restore in progress: it blocks Back and the header arrow, so the result below is always
    // seen. A restore that is left anyway still finishes in the repository (BUG-010)
    if (uiState.isImporting) {
        MbDialog(
            onDismiss = {},
            title = "Restoring your data",
            // No button: nothing closes it until the restore has finished
            buttons = null,
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ) {
            BusyRow(label = "Keep MacroBase open until this finishes.")
        }
    }

    // 4. Import Result Dialog
    uiState.importResult?.let { result ->
        MbDialog(
            onDismiss = { viewModel.dismissResult() },
            title = if (result.isSuccess) "Restore complete" else "Restore failed",
            confirmText = "Done",
            onConfirm = { viewModel.dismissResult() },
            dismissText = null,
            icon = {
                val icon = if (result.isSuccess) Ph.CheckCircle.regular else Ph.WarningCircle.regular
                val tint = if (result.isSuccess) AppColors.Success else AppColors.Error
                MbIcon(icon = icon, contentDescription = null, size = 36.dp, tint = tint)
            }
        ) {
            Text(
                text = result.message.ifBlank { result.errorMessage ?: "" },
                style = AppTypography.Body1,
                color = AppColors.TextPrimary
            )
            if (result.isSuccess) {
                Spacer(modifier = Modifier.height(AppSpacing.lg))
                CountList(
                    rows = listOf(
                        "Records imported" to result.recordsImported,
                        "Records updated" to result.recordsUpdated,
                        "Records skipped" to result.recordsSkipped,
                        "Conflicts resolved" to result.conflictsResolved
                    )
                )
            }
        }
    }
}

/**
 * A backup action card (the demo's bk-card): an icon circle beside the heading, the description and
 * any [details], then the card's action ([action]: its button, or a spinner while it works).
 */
@Composable
private fun BackupCard(
    @DrawableRes icon: Int,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    details: (@Composable ColumnScope.() -> Unit)? = null,
    action: @Composable ColumnScope.() -> Unit
) {
    MbPanel(modifier = modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MbIconCircle(icon = icon, size = 44.dp, iconSize = 22.dp)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
            ) {
                Text(text = title, style = AppTypography.Header2, color = AppColors.TextPrimary)
                Text(
                    text = description,
                    style = AppTypography.Body2.copy(fontSize = 13.sp),
                    color = AppColors.TextSecondary
                )
                if (details != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    details()
                }
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        action()
    }
}

/** The spinner and its label, in the place of the card's button while the work runs. */
@Composable
private fun BusyRow(label: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            color = AppColors.Primary,
            trackColor = AppColors.BarTrack,
            strokeWidth = 2.5.dp,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(text = label, style = AppTypography.Body2, color = AppColors.TextSecondary)
    }
}

/** A success or error message: a rounded panel tinted in the status colour, with its icon. */
@Composable
private fun StatusBanner(message: String, isSuccess: Boolean, maxLines: Int = Int.MAX_VALUE) {
    val tint = if (isSuccess) AppColors.Success else AppColors.Error
    val shape = AppShapes.CardSmall
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(shape)
            .background(tint.copy(alpha = 0.10f))
            .border(1.dp, tint.copy(alpha = 0.35f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MbIcon(
            icon = if (isSuccess) Ph.CheckCircle.regular else Ph.WarningCircle.regular,
            contentDescription = null,
            size = 20.dp,
            tint = tint
        )
        Text(
            text = message,
            style = AppTypography.Body1.copy(fontSize = 14.sp),
            color = AppColors.TextPrimary,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * When a backup was made, from its manifest's [exportedAt] (an ISO instant such as
 * "2026-12-11T09:23:45.123Z"), in the phone's [zone]: "11 Dec 2026, 14:53", the time as the
 * phone shows its clock ([is24Hour]). Text that is not an instant is shown as it is.
 */
internal fun backupCreatedText(exportedAt: String, zone: ZoneId, is24Hour: Boolean): String {
    val created = runCatching { Instant.parse(exportedAt.trim()).atZone(zone) }.getOrNull() ?: return exportedAt
    return "${AppDates.dayWithYear(created.toLocalDate())}, ${AppDates.time(created.toLocalTime(), is24Hour)}"
}

/** Label / value rows (the backup's counts), with a thin line between rows. */
@Composable
private fun CountList(rows: List<Pair<String, Int>>) {
    val shape = AppShapes.InputBox
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AppColors.RowFill)
            .border(1.dp, AppColors.Edge, shape)
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        rows.forEachIndexed { index, (label, count) ->
            if (index > 0) HorizontalDivider(color = AppColors.Divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = label, style = AppTypography.Body2, color = AppColors.TextSecondary)
                Text(
                    text = wholeNumber(count),
                    style = AppTypography.Body1,
                    color = AppColors.TextPrimary,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}
