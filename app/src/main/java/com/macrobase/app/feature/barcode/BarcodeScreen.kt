package com.macrobase.app.feature.barcode

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.components.MbButton
import com.macrobase.app.core.designsystem.components.MbButtonKind
import com.macrobase.app.core.designsystem.components.MbIconButton
import com.macrobase.app.core.designsystem.components.MbTextField
import com.macrobase.app.core.designsystem.components.rememberMbHaptics
import com.macrobase.app.feature.scanner.PermissionButton
import com.macrobase.app.feature.scanner.permissionButton

/** What stands where the camera's picture would be. */
internal enum class BarcodePanel { CAMERA, ASK_FOR_CAMERA, NO_CAMERA, NOT_FOUND }

internal fun barcodePanel(state: BarcodeUiState, hasPermission: Boolean, cameraFailed: Boolean): BarcodePanel = when {
    state.notFound != null -> BarcodePanel.NOT_FOUND
    !hasPermission -> BarcodePanel.ASK_FOR_CAMERA
    cameraFailed -> BarcodePanel.NO_CAMERA
    else -> BarcodePanel.CAMERA
}

/**
 * Finds a food by its barcode: the camera reads it, or its number is typed below, which works
 * without a camera too. A food that is found opens its page ([onFoodFound]); a number no food has
 * offers to scan the label or make the food, which then keeps the number.
 */
@Composable
fun BarcodeScreen(
    viewModel: BarcodeViewModel,
    onFoodFound: (Long) -> Unit,
    onScanLabel: (barcode: String) -> Unit,
    onCreateFood: (barcode: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val haptics = rememberMbHaptics()

    fun cameraAllowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var hasPermission by remember { mutableStateOf(cameraAllowed()) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var cameraFailed by remember { mutableStateOf(false) }
    var torchOn by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        if (!granted) denied = true
    }
    var hasFlash by remember { mutableStateOf(false) }
    var isInUse by remember { mutableStateOf(false) }
    // Allowed in Settings while away: the camera opens on return
    LifecycleResumeEffect(Unit) {
        hasPermission = cameraAllowed()
        isInUse = true
        onPauseOrDispose {
            // Nothing is read while a back swipe is on its way, and the phone puts the light out
            // when the camera is left: the button says so too
            isInUse = false
            torchOn = false
        }
    }
    LaunchedEffect(Unit) { if (!hasPermission && !denied) permission.launch(Manifest.permission.CAMERA) }
    LaunchedEffect(viewModel) {
        viewModel.found.collect { foodId ->
            haptics.confirm()
            onFoodFound(foodId)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = AppSpacing.screenMargin)
    ) {
        // The picture gives way to the keyboard, so the field and its button stay in view above it
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(top = AppSpacing.sm)
                .clip(AppShapes.Card)
                .border(1.dp, AppColors.Edge, AppShapes.Card),
            contentAlignment = Alignment.Center
        ) {
            when (barcodePanel(uiState, hasPermission, cameraFailed)) {
                BarcodePanel.CAMERA -> {
                    BarcodeCamera(
                        reads = uiState.cameraReads && isInUse,
                        torchOn = torchOn,
                        onFound = viewModel::onScanned,
                        onUnavailable = { cameraFailed = true },
                        onOpened = { hasFlash = it },
                        modifier = Modifier.fillMaxSize()
                    )
                    // Where to hold the barcode; the whole picture is read
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.8f)
                            .fillMaxHeight(0.4f)
                            .border(2.dp, AppColors.Primary, AppShapes.CardSmall)
                    )
                    if (hasFlash) MbIconButton(
                        icon = if (torchOn) Ph.Flashlight.regular else Ph.Flashlight.light,
                        contentDescription = "Flash",
                        onClick = { torchOn = !torchOn },
                        outlined = !torchOn,
                        size = 48.dp,
                        tint = if (torchOn) AppColors.OnPrimary else AppColors.TextPrimary,
                        fill = if (torchOn) AppColors.Primary else AppColors.Scrim,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(AppSpacing.sm)
                    )
                }
                BarcodePanel.ASK_FOR_CAMERA -> {
                    val activity = context as? Activity
                    val button = permissionButton(
                        deniedOnce = denied,
                        showRationale = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
                    )
                    PanelText(
                        title = "The camera is off",
                        text = if (button == PermissionButton.OPEN_SETTINGS) {
                            "Turn it on for MacroBase in Settings to scan a barcode, or type its number below."
                        } else {
                            "MacroBase needs the camera to read a barcode. The picture stays on your phone. You can also type the number below."
                        }
                    ) {
                        MbButton(
                            text = if (button == PermissionButton.OPEN_SETTINGS) "Open settings" else "Allow camera",
                            onClick = {
                                if (button == PermissionButton.OPEN_SETTINGS) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                        )
                                    }
                                } else {
                                    permission.launch(Manifest.permission.CAMERA)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                BarcodePanel.NO_CAMERA -> PanelText(
                    title = "The camera could not start",
                    text = "Type the number under the barcode below."
                )
                BarcodePanel.NOT_FOUND -> {
                    val barcode = uiState.notFound.orEmpty()
                    PanelText(
                        title = "No food has this barcode",
                        text = "$barcode is not in the foods on this phone. Add it once, and the next scan finds it."
                    ) {
                        MbButton(text = "Scan the label", icon = Ph.Scan.regular, onClick = { onScanLabel(barcode) }, modifier = Modifier.fillMaxWidth())
                        MbButton(text = "Create food", kind = MbButtonKind.Secondary, onClick = { onCreateFood(barcode) }, modifier = Modifier.fillMaxWidth())
                        MbButton(text = "Try another barcode", kind = MbButtonKind.Secondary, onClick = viewModel::tryAgain, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        if (uiState.notFound == null) {
            // Taller than what the keyboard leaves on a phone held sideways: then it scrolls, to the field
            // in use and on to the button
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                MbTextField(
                    value = uiState.typed,
                    onValueChange = viewModel::onTyped,
                    label = "Or type the number under the barcode",
                    errorText = uiState.error,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { viewModel.findTyped() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = AppSpacing.md)
                )
                MbButton(
                    text = "Find food",
                    enabled = uiState.typed.isNotBlank() && !uiState.isLooking,
                    onClick = viewModel::findTyped,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                )
            }
        } else {
            Box(modifier = Modifier.padding(bottom = 12.dp))
        }
    }
}

/** Words and buttons in place of the picture; they scroll when the keyboard leaves little room. Read out when they appear. */
@Composable
private fun PanelText(title: String, text: String, buttons: @Composable ColumnScope.() -> Unit = {}) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(AppSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
    ) {
        Column(
            modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)
        ) {
            Text(text = title, style = AppTypography.Header2, color = AppColors.TextPrimary, textAlign = TextAlign.Center)
            Text(text = text, style = AppTypography.Body2, color = AppColors.TextSecondary, textAlign = TextAlign.Center)
        }
        buttons()
    }
}
