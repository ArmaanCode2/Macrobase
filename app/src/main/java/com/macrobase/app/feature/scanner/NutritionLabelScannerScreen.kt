package com.macrobase.app.feature.scanner

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.launch
import com.macrobase.app.core.designsystem.components.rememberReducedMotion
import com.macrobase.app.core.designsystem.components.rememberMbHaptics
import com.macrobase.app.core.designsystem.components.mbClickable
import com.macrobase.app.core.designsystem.components.innerTopHighlight
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.MbMotion
import com.macrobase.app.core.designsystem.components.MbIconButton
import com.macrobase.app.core.designsystem.components.MbIcon
import com.macrobase.app.core.designsystem.components.MbChip
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.AppBrushes
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.annotation.DrawableRes
import com.macrobase.app.core.designsystem.components.MbButtonKind
import com.macrobase.app.core.designsystem.components.MbButton
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.content.Intent
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.BoxScope
import androidx.activity.compose.BackHandler
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.domain.model.scanner.NutritionLabelDraft


/**
 * Whether the shutter can take a picture now: only once the camera is bound (BUG-038), and never
 * behind a modal (BUG-037).
 */
internal fun shutterEnabled(state: ScannerUiState, cameraBound: Boolean, captureInProgress: Boolean): Boolean =
    cameraBound && !state.cameraUnavailable && !state.isAnalyzing && !captureInProgress && !state.hasOpenModal

/**
 * Whether the camera's controls are hidden from a screen reader: while a modal is open or a label
 * is being analysed. They are off then (BUG-037), and a screen reader must not still reach them
 * behind the modal or the overlay.
 */
internal fun scannerControlsHidden(state: ScannerUiState): Boolean = state.hasOpenModal || state.isAnalyzing

internal enum class PermissionButton { REQUEST, OPEN_SETTINGS }

/**
 * What the denied screen's button does. Once Android has said no and shows no rationale, it will
 * not ask again ("Don't ask again", or a second denial), so the button opens Settings (BUG-039).
 */
internal fun permissionButton(deniedOnce: Boolean, showRationale: Boolean): PermissionButton =
    if (deniedOnce && !showRationale) PermissionButton.OPEN_SETTINGS else PermissionButton.REQUEST

@Composable
fun NutritionLabelScannerScreen(
    viewModel: NutritionLabelScannerViewModel,
    onNavigateBack: () -> Unit,
    onDraftExtracted: (NutritionLabelDraft) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsState()

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        // Decoded at a bounded size off the main thread, with the normal quality checks (BUG-044)
        if (uri != null) viewModel.processGalleryImage(uri)
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    // Set once Android has said no, to tell "not asked yet" from "will not ask again" (BUG-039)
    var cameraPermissionDenied by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasCameraPermission = isGranted
        if (!isGranted) cameraPermissionDenied = true
    }

    // Granted in Settings while away: the camera opens on return (BUG-039)
    LifecycleResumeEffect(Unit) {
        hasCameraPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        onPauseOrDispose { }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var isDebugMode by remember { mutableStateOf(false) }

    // Scanned draft will be reviewed by user in the interactive review modal before applying


    var cameraInstance by remember { mutableStateOf<Camera?>(null) }
    var imageCaptureUseCase by remember { mutableStateOf<ImageCapture?>(null) }
    var isCaptureInProgress by remember { mutableStateOf(false) }

    // The shutter's feedback: a tick, and the picture blinking black (nothing moves with animations removed)
    val haptics = rememberMbHaptics()
    val reducedMotion = rememberReducedMotion()
    val shutterBlink = remember { Animatable(0f) }
    val blinkScope = rememberCoroutineScope()

    DisposableEffect(lifecycleOwner) {
        onDispose {
            try {
                val cameraProvider = ProcessCameraProvider.getInstance(context).get()
                cameraProvider.unbindAll()
            } catch (ignored: Throwable) {}
        }
    }

    // Sync torch state
    LaunchedEffect(uiState.isTorchOn) {
        cameraInstance?.cameraControl?.enableTorch(uiState.isTorchOn)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Background)
    ) {
        // Behind an open modal or the analysing overlay the camera's controls are off, and they are
        // hidden from a screen reader too, so it reaches only what the modal or the overlay offers
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (scannerControlsHidden(uiState)) Modifier.clearAndSetSemantics { } else Modifier)
        ) {
            if (hasCameraPermission) {
                // 1. CameraX PreviewView
                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }

                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                        cameraProviderFuture.addListener({
                            try {
                                val cameraProvider = cameraProviderFuture.get()

                                val preview = Preview.Builder().build().also {
                                    it.setSurfaceProvider(previewView.surfaceProvider)
                                }

                                val resolutionSelector = androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
                                    .setResolutionStrategy(
                                        androidx.camera.core.resolutionselector.ResolutionStrategy(
                                            android.util.Size(1920, 1080),
                                            androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                        )
                                    )
                                    .build()
                                val imageCapture = ImageCapture.Builder()
                                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                    .setTargetRotation(previewView.display?.rotation ?: 0)
                                    .setResolutionSelector(resolutionSelector)
                                    .build()
                                val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

                                cameraProvider.unbindAll()
                                cameraInstance = cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    cameraSelector,
                                    preview,
                                    imageCapture
                                )
                                // Only a bound camera can take the picture, so the shutter waits for this (BUG-038)
                                imageCaptureUseCase = imageCapture
                                viewModel.onCameraBound()
                            } catch (e: Throwable) {
                                // No back camera, or CameraX could not start: say so and offer a photo (BUG-038)
                                viewModel.onCameraBindFailed(e.localizedMessage ?: e.javaClass.simpleName)
                            }
                        }, ContextCompat.getMainExecutor(ctx))

                        previewView
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // 2. Framing Guide Overlay (with cutout and glowing green brackets)
                ScannerFramingOverlay(
                    modifier = Modifier.fillMaxSize()
                )

                // The shutter's blink: the picture goes black and clears in about 140 ms. Its alpha is
                // read while drawing, so the blink recomposes nothing; it takes no touches
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val alpha = shutterBlink.value
                            if (alpha > 0f) drawRect(color = AppColors.Background, alpha = alpha)
                        }
                )

                // The camera could not start: a photo of the label still works (BUG-038)
                if (uiState.cameraUnavailable) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(AppSpacing.lg),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
                    ) {
                        Text(
                            text = "The camera could not start.",
                            style = AppTypography.Header2,
                            color = AppColors.TextPrimary,
                            textAlign = TextAlign.Center
                        )
                        MbButton(
                            text = "Choose a photo",
                            onClick = { galleryLauncher.launch("image/*") },
                            enabled = !uiState.isAnalyzing && !uiState.hasOpenModal
                        )
                    }
                }

                // Debug Spatial Grid & Token Overlay: debug builds only, a released app never shows it
                if (com.macrobase.app.BuildConfig.DEBUG && isDebugMode) {
                    ScannerDebugOverlay(
                        debugData = uiState.draft?.debugData,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // 3. Top Action Bar (Back button, Flash toggle, Title)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = AppSpacing.xl, start = AppSpacing.md, end = AppSpacing.md),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ScannerControl(
                        icon = Ph.ArrowLeft.light,
                        contentDescription = "Back",
                        onClick = onNavigateBack,
                        enabled = !uiState.hasOpenModal
                    )

                    // On the instruction banner's pill, so it reads over a white label too
                    Text(
                        text = "Nutrition scanner",
                        style = AppTypography.Header2,
                        color = AppColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(horizontal = AppSpacing.sm)
                            .scannerTextPill()
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Photo from the gallery
                        ScannerControl(
                            icon = Ph.Image.light,
                            contentDescription = "Choose a photo",
                            onClick = { galleryLauncher.launch("image/*") },
                            // Also off while a camera capture is being handed over, before the overlay shows
                            enabled = !uiState.isAnalyzing && !isCaptureInProgress && !uiState.hasOpenModal
                        )

                        // Debug Mode Toggle: debug builds only, a released app never shows it
                        if (com.macrobase.app.BuildConfig.DEBUG) ScannerControl(
                            icon = Ph.Info.light,
                            contentDescription = "Debug Overlay",
                            onClick = { isDebugMode = !isDebugMode },
                            enabled = !uiState.isAnalyzing && !uiState.hasOpenModal,
                            active = isDebugMode,
                            stateDescription = scannerSwitchState(isDebugMode)
                        )

                        ScannerControl(
                            icon = if (uiState.isTorchOn) Ph.Flashlight.regular else Ph.Flashlight.light,
                            contentDescription = "Flash",
                            onClick = { viewModel.toggleTorch() },
                            enabled = !uiState.isAnalyzing && !uiState.hasOpenModal,
                            active = uiState.isTorchOn,
                            stateDescription = scannerSwitchState(uiState.isTorchOn)
                        )
                    }
                }

                // 4. Instructions Banner
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 80.dp, start = AppSpacing.lg, end = AppSpacing.lg),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Fill the box with the Nutrition Facts panel.",
                        style = AppTypography.Body2,
                        color = AppColors.TextPrimary,
                        modifier = Modifier.scannerTextPill()
                    )
                }

                // 5. Bottom Capture Button
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(bottom = AppSpacing.xxl),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // On the same pill as the instruction banner, so it reads over a white label too
                    Text(
                        text = "Hold steady and tap to scan",
                        style = AppTypography.Caption,
                        color = AppColors.TextSecondary,
                        modifier = Modifier.scannerTextPill()
                    )
                    Spacer(modifier = Modifier.height(AppSpacing.md))

                    // Shutter Button: a light ring around the brand's green disc. It shrinks a little
                    // while pressed, as every control of the app does
                    val isShutterEnabled = shutterEnabled(uiState, cameraBound = imageCaptureUseCase != null, captureInProgress = isCaptureInProgress)
                    Box(
                        modifier = Modifier
                            .size(ShutterSize)
                            .alpha(if (isShutterEnabled) 1f else AppColors.DisabledAlpha)
                            .mbClickable(enabled = isShutterEnabled, pressedScale = shutterPressedScale(reducedMotion)) {
                                val capture = imageCaptureUseCase
                                if (capture != null && !isCaptureInProgress) {
                                    isCaptureInProgress = true
                                    // Felt and seen with the tap, before the camera answers
                                    haptics.tick()
                                    if (shutterBlinks(reducedMotion)) {
                                        blinkScope.launch {
                                            shutterBlink.snapTo(1f)
                                            shutterBlink.animateTo(0f, tween(SHUTTER_BLINK_MS, easing = MbMotion.Ease))
                                        }
                                    }
                                    android.util.Log.d("MacroBaseScanner", "STAGE: CAPTURE_BUTTON_PRESSED")
                                    capture.takePicture(
                                        ContextCompat.getMainExecutor(context),
                                        object : ImageCapture.OnImageCapturedCallback() {
                                            override fun onCaptureSuccess(image: ImageProxy) {
                                                android.util.Log.d("MacroBaseScanner", "STAGE: CAPTURE_CALLBACK_STARTED (format=${image.format}, ${image.width}x${image.height})")
                                                try {
                                                    // Copy the JPEG bytes and close the frame now; decoding runs off
                                                    // the main thread in the ViewModel (BUG-044)
                                                    val frame = jpegFrame(image)
                                                    if (frame != null) {
                                                        viewModel.processCameraFrame(frame.bytes, frame.rotationDegrees)
                                                    } else {
                                                        android.util.Log.e("MacroBaseScanner", "STAGE: DECODE_FAILED")
                                                        viewModel.onCameraCaptureError("Unable to decode captured frame. Please try again.")
                                                    }
                                                } catch (t: Throwable) {
                                                    android.util.Log.e("MacroBaseScanner", "STAGE: CAPTURE_EXCEPTION: ${t.message}", t)
                                                    // Ensure ImageProxy is closed even on unexpected exceptions
                                                    try { image.close() } catch (_: Throwable) {}
                                                    viewModel.onCameraCaptureError(t.localizedMessage ?: "Processing error")
                                                } finally {
                                                    isCaptureInProgress = false
                                                }
                                            }

                                            override fun onError(exception: ImageCaptureException) {
                                                android.util.Log.e("MacroBaseScanner", "STAGE: CAPTURE_ERROR: ${exception.message}", exception)
                                                isCaptureInProgress = false
                                                viewModel.onCameraCaptureError(exception.localizedMessage ?: "Capture error")
                                            }
                                        }
                                    )
                                }
                            }
                            .clip(CircleShape)
                            .border(2.dp, AppColors.TextPrimary, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(ShutterDiscSize)
                                .clip(CircleShape)
                                .background(AppBrushes.PrimaryButtonGradient)
                                .innerTopHighlight(),
                            contentAlignment = Alignment.Center
                        ) {
                            // Dark ink on the green fill, as on the app's green buttons
                            MbIcon(icon = Ph.Camera.regular, contentDescription = "Capture label", size = 30.dp, tint = AppColors.OnPrimary)
                        }
                    }
                }
            } else {
                // The modals and the gallery result below serve this screen too: a photo needs no camera (BUG-039)
                val activity = context as? android.app.Activity
                val button = permissionButton(
                    deniedOnce = cameraPermissionDenied,
                    showRationale = activity != null &&
                        ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
                )
                CameraPermissionDeniedContent(
                    opensSettings = button == PermissionButton.OPEN_SETTINGS,
                    onRequestPermission = {
                        if (button == PermissionButton.OPEN_SETTINGS) {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                )
                            }
                        } else {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    onChoosePhoto = { galleryLauncher.launch("image/*") },
                    onNavigateBack = onNavigateBack,
                    // Under an open modal its buttons are off, as the camera's are (BUG-037)
                    enabled = !uiState.hasOpenModal && !uiState.isAnalyzing,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Back while analysing is its Cancel: the scanner stays open (BUG-037)
        BackHandler(enabled = uiState.isAnalyzing) { viewModel.retryCapture() }

        // 6. Analyzing Loading Overlay
        AnimatedVisibility(
            visible = uiState.isAnalyzing,
            enter = fadeIn(tween(MbMotion.TabEnterMs, easing = MbMotion.Ease)),
            exit = fadeOut(tween(MbMotion.ExitMs, easing = MbMotion.Ease))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AppColors.Background.copy(alpha = 0.8f)),
                contentAlignment = Alignment.Center
            ) {
                // Taps anywhere but Cancel stop here, so nothing underneath starts a second scan or
                // leaves (BUG-056). This layer sits behind the overlay's content as a sibling, so
                // Cancel gets its own taps first, finger movement included.
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        }
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
                ) {
                    CircularProgressIndicator(
                        color = AppColors.Primary,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "Analyzing nutrition label",
                        style = AppTypography.Header2,
                        color = AppColors.TextPrimary,
                        // Read out as the overlay appears: the camera's controls have just gone quiet
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                    Text(
                        text = uiState.currentProcessingStep ?: "Running on-device recognition...",
                        style = AppTypography.Body2,
                        color = AppColors.TextSecondary
                    )
                    MbButton(
                        text = "Cancel",
                        onClick = { viewModel.retryCapture() },
                        kind = MbButtonKind.Secondary
                    )
                }
            }
        }

        // 7. Image Quality Check Warning Modal
        uiState.qualityError?.let { error ->
            ScannerModal(paneTitle = error.title, onBack = { viewModel.dismissQualityError() }) {
                ScannerCard {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        MbIcon(icon = Ph.Warning.light, contentDescription = null, size = 40.dp, tint = AppColors.MacroCarbs)
                        Spacer(modifier = Modifier.height(AppSpacing.sm))
                        Text(
                            text = error.title,
                            style = AppTypography.Header2,
                            color = AppColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        Text(
                            text = error.message,
                            style = AppTypography.Body2,
                            color = AppColors.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        Text(
                            text = "Tip: ${error.recommendation}",
                            style = AppTypography.Body1,
                            color = AppColors.CalorieText,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.lg))
                        MbButton(
                            text = "Retake photo",
                            onClick = { viewModel.dismissQualityError() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // 8. No Text Detected Modal
        if (uiState.state is com.macrobase.app.domain.model.scanner.ScannerState.NoTextDetected) {
            ScannerModal(paneTitle = "No readable text detected", onBack = { viewModel.retryCapture() }) {
                ScannerCard {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        MbIcon(icon = Ph.Warning.light, contentDescription = null, size = 40.dp, tint = AppColors.MacroCarbs)
                        Spacer(modifier = Modifier.height(AppSpacing.sm))
                        Text(
                            text = "No readable text detected",
                            style = AppTypography.Header2,
                            color = AppColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        Text(
                            text = "No readable text was detected.",
                            style = AppTypography.Body1,
                            color = AppColors.TextPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        Text(
                            text = "Tip: Ensure the camera is pointed at the nutrition label in good lighting, avoid glare, and hold steady.",
                            style = AppTypography.Body2,
                            color = AppColors.CalorieText,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.lg))
                        MbButton(
                            text = "Retake photo",
                            onClick = { viewModel.retryCapture() },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.sm))
                        MbButton(
                            text = "Return to manual entry",
                            onClick = onNavigateBack,
                            kind = MbButtonKind.Secondary,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // 9. Parse Failed (No Nutrition Information Identified) Modal
        if (uiState.state is com.macrobase.app.domain.model.scanner.ScannerState.ParseFailed) {
            ScannerModal(paneTitle = "Nutrition info not found", onBack = { viewModel.retryCapture() }) {
                ScannerCard {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        MbIcon(icon = Ph.Warning.light, contentDescription = null, size = 40.dp, tint = AppColors.MacroCarbs)
                        Spacer(modifier = Modifier.height(AppSpacing.sm))
                        Text(
                            text = "Nutrition info not found",
                            style = AppTypography.Header2,
                            color = AppColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        Text(
                            text = "Nutrition information could not be identified.",
                            style = AppTypography.Body1,
                            color = AppColors.TextPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        Text(
                            text = "Tip: The scanner detected text, but could not identify a valid Nutrition Facts table. Align the label inside the green frame and avoid cropping columns.",
                            style = AppTypography.Body2,
                            color = AppColors.CalorieText,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.lg))
                        MbButton(
                            text = "Retake photo",
                            onClick = { viewModel.retryCapture() },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.sm))
                        MbButton(
                            text = "Return to manual entry",
                            onClick = onNavigateBack,
                            kind = MbButtonKind.Secondary,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // 10. Interactive Nutrition Review Modal (Success, PartialSuccess, LowConfidence)
        val activeDraft = uiState.draft
        if (activeDraft != null && !uiState.isAnalyzing) {
            NutritionLabelReviewModal(
                draft = activeDraft,
                onApply = { chosenDraft ->
                    onDraftExtracted(chosenDraft)
                },
                onRetake = {
                    viewModel.retryCapture()
                }
            )
        }

        // 11. Recognition Error Modal
        uiState.errorMessage?.let { errorMsg ->
            ScannerModal(paneTitle = "Recognition error", onBack = { viewModel.retryCapture() }) {
                ScannerCard {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        MbIcon(icon = Ph.Warning.light, contentDescription = null, size = 40.dp, tint = AppColors.ProgressOver)
                        Spacer(modifier = Modifier.height(AppSpacing.sm))
                        Text(
                            text = "Recognition error",
                            style = AppTypography.Header2,
                            color = AppColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        Text(
                            text = errorMsg,
                            style = AppTypography.Body2,
                            color = AppColors.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.lg))
                        MbButton(
                            text = "Try again",
                            onClick = { viewModel.retryCapture() },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.sm))
                        MbButton(
                            text = "Return to manual entry",
                            onClick = onNavigateBack,
                            kind = MbButtonKind.Secondary,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

/**
 * Custom Canvas drawing framing guide and darkened mask outside the nutrition label bounding box.
 */
@Composable
fun ScannerFramingOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 3.dp.toPx()
        val cornerLength = 32.dp.toPx()
        val cornerRadius = 16.dp.toPx()

        val guideWidth = size.width * 0.84f
        val guideHeight = size.height * 0.54f
        val guideLeft = (size.width - guideWidth) / 2f
        val guideTop = size.height * 0.18f
        val guideRight = guideLeft + guideWidth
        val guideBottom = guideTop + guideHeight

        // Dark scrim around cutout
        drawRect(
            color = AppColors.Background.copy(alpha = 0.4f),
            topLeft = Offset.Zero,
            size = size
        )

        // Clear cutout window
        drawRoundRect(
            color = Color.Transparent,
            topLeft = Offset(guideLeft, guideTop),
            size = Size(guideWidth, guideHeight),
            cornerRadius = CornerRadius(cornerRadius, cornerRadius),
            blendMode = BlendMode.Clear
        )

        // Subtle bounding guide stroke
        drawRoundRect(
            color = AppColors.TextPrimary.copy(alpha = 0.3f),
            topLeft = Offset(guideLeft, guideTop),
            size = Size(guideWidth, guideHeight),
            cornerRadius = CornerRadius(cornerRadius, cornerRadius),
            style = Stroke(width = 1.dp.toPx())
        )

        // Emerald corner brackets
        val brandColor = AppColors.Primary

        // Top Left
        drawLine(brandColor, Offset(guideLeft, guideTop + cornerLength), Offset(guideLeft, guideTop), strokeWidth)
        drawLine(brandColor, Offset(guideLeft, guideTop), Offset(guideLeft + cornerLength, guideTop), strokeWidth)

        // Top Right
        drawLine(brandColor, Offset(guideRight - cornerLength, guideTop), Offset(guideRight, guideTop), strokeWidth)
        drawLine(brandColor, Offset(guideRight, guideTop), Offset(guideRight, guideTop + cornerLength), strokeWidth)

        // Bottom Left
        drawLine(brandColor, Offset(guideLeft, guideBottom - cornerLength), Offset(guideLeft, guideBottom), strokeWidth)
        drawLine(brandColor, Offset(guideLeft, guideBottom), Offset(guideLeft + cornerLength, guideBottom), strokeWidth)

        // Bottom Right
        drawLine(brandColor, Offset(guideRight - cornerLength, guideBottom), Offset(guideRight, guideBottom), strokeWidth)
        drawLine(brandColor, Offset(guideRight, guideBottom), Offset(guideRight, guideBottom - cornerLength), strokeWidth)
    }
}

/**
 * A scanner modal. Its scrim takes every touch, so nothing beneath starts a scan or leaves, and
 * system Back does what the modal's own Retake or dismiss button does (BUG-037). A screen reader
 * is told its [paneTitle] as it appears, and finds nothing behind it ([scannerControlsHidden]).
 */
@Composable
private fun ScannerModal(paneTitle: String, onBack: () -> Unit, padding: Dp = AppSpacing.lg, content: @Composable BoxScope.() -> Unit) {
    BackHandler(onBack = onBack)
    // The card fades in while growing from 96 % of its size; with animations removed it is simply there
    val reducedMotion = rememberReducedMotion()
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(MbMotion.TabEnterMs, easing = MbMotion.Ease)) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            // Read while drawing: the scrim darkens with the card, and the modal recomposes nothing
            .drawBehind { drawRect(color = AppColors.Scrim, alpha = enter.value) }
            .semantics { this.paneTitle = paneTitle }
    ) {
        // Behind the content as a sibling, so the modal's own buttons and scrolling get their touches first
        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val progress = enter.value
                    val scale = scannerModalScale(progress, reducedMotion)
                    alpha = progress
                    scaleX = scale
                    scaleY = scale
                }
                .padding(padding),
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

/** The dark pill the scanner's words sit on, so they read over whatever the camera shows, a white label too. */
private fun Modifier.scannerTextPill(): Modifier = this
    .clip(AppShapes.InputBox)
    .background(AppColors.Scrim)
    .border(1.dp, AppColors.Edge, AppShapes.InputBox)
    .padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm)

/**
 * A control over the camera picture: the app's outlined round button, 48 dp, on a dark disc so it
 * reads over whatever the camera shows. [active] (the flash is on) fills it green with dark ink.
 * The disc is the button's own, so a disabled control dims all of it and a press scales all of it.
 * [stateDescription] says what a switch is set to ("On", "Off"), so it is not announced the same
 * either way.
 */
@Composable
private fun ScannerControl(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean,
    active: Boolean = false,
    stateDescription: String? = null
) {
    MbIconButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = if (stateDescription != null) Modifier.semantics { this.stateDescription = stateDescription } else Modifier,
        size = ScannerControlSize,
        tint = AppColors.OnPrimary,
        outlined = !active,
        enabled = enabled,
        fill = if (active) AppColors.Primary else AppColors.Scrim
    )
}

/** What a scanner switch is set to, for a screen reader. */
internal fun scannerSwitchState(on: Boolean): String = if (on) "On" else "Off"


/**
 * A card of the scanner (a result to review, or why there is none): the app's panel on the sheet's
 * fill, so the camera picture does not show through it.
 */
@Composable
private fun ScannerCard(
    modifier: Modifier = Modifier,
    contentPadding: Dp = AppSpacing.lg,
    content: @Composable ColumnScope.() -> Unit
) {
    MbPanel(
        modifier = modifier
            .fillMaxWidth()
            .background(AppColors.SheetFill, AppShapes.Card),
        contentPadding = PaddingValues(contentPadding),
        content = content
    )
}

/** A tinted note inside a scanner card: a warning, an error or what was done to the values. */
@Composable
private fun ScannerNote(
    tint: Color,
    contentPadding: PaddingValues = PaddingValues(AppSpacing.sm),
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.InputBox)
            .background(tint.copy(alpha = 0.13f))
            .border(1.dp, tint.copy(alpha = 0.3f), AppShapes.InputBox)
            .padding(contentPadding)
    ) {
        content()
    }
}

/** The smallest touch target of the scanner's own controls. */
private val ScannerControlSize = 48.dp

/** The shutter: its ring, and the green disc inside it. */
private val ShutterSize = 72.dp
private val ShutterDiscSize = 58.dp

/** How long the picture takes to clear after the shutter's blink: the app's quick way out, 140 ms. */
internal const val SHUTTER_BLINK_MS = MbMotion.ExitMs

/** Whether taking a picture blinks the screen: not with animations removed in the system. */
internal fun shutterBlinks(reducedMotion: Boolean): Boolean = !reducedMotion

/** How far the shutter shrinks while pressed; it stays as it is with animations removed. */
internal fun shutterPressedScale(reducedMotion: Boolean): Float = if (reducedMotion) 1f else 0.92f

/** The smallest a scanner card is while it comes in. */
internal const val SCANNER_MODAL_START_SCALE = 0.96f

/**
 * A scanner card's size at [progress] (0 to 1) of its way in: from 96 % to full size. With
 * animations removed it is full size throughout, and only its fade is left.
 */
internal fun scannerModalScale(progress: Float, reducedMotion: Boolean): Float =
    if (reducedMotion) 1f else SCANNER_MODAL_START_SCALE + (1f - SCANNER_MODAL_START_SCALE) * progress.coerceIn(0f, 1f)

@Composable
fun CameraPermissionDeniedContent(
    onRequestPermission: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Android no longer asks, so the button opens the app's settings (BUG-039). */
    opensSettings: Boolean = false,
    /** A photo of the label needs no camera (BUG-039). */
    onChoosePhoto: (() -> Unit)? = null,
    enabled: Boolean = true
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Background)
            .padding(AppSpacing.lg),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
            modifier = Modifier.padding(AppSpacing.md)
        ) {
            MbIcon(icon = Ph.Camera.light, contentDescription = null, size = 64.dp, tint = AppColors.TextSecondary)

            Text(
                text = "Camera permission required",
                style = AppTypography.Header1,
                color = AppColors.TextPrimary
            )

            Text(
                text = if (opensSettings) {
                    "Camera access is off for MacroBase. Turn it on in Settings, or scan a photo of the label you already have."
                } else {
                    "To scan nutrition labels locally on your device, MacroBase needs camera access. Images are processed 100% on-device and never uploaded."
                },
                style = AppTypography.Body1,
                color = AppColors.TextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(AppSpacing.sm))

            MbButton(
                text = if (opensSettings) "Open settings" else "Grant camera permission",
                onClick = onRequestPermission,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )

            if (onChoosePhoto != null) {
                MbButton(
                    text = "Choose a photo",
                    onClick = onChoosePhoto,
                    enabled = enabled,
                    kind = MbButtonKind.Secondary,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            MbButton(
                text = "Return to manual entry",
                onClick = onNavigateBack,
                enabled = enabled,
                kind = MbButtonKind.Secondary,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** A captured frame's JPEG bytes and how far to turn them upright. */
private class JpegFrame(val bytes: ByteArray, val rotationDegrees: Int)

/**
 * Copies a captured frame's JPEG bytes and closes the frame straight away, so the camera can
 * deliver the next one. Decoding happens later, off the main thread (BUG-044).
 */
private fun jpegFrame(image: ImageProxy): JpegFrame? {
    val rotationDegrees = image.imageInfo.rotationDegrees
    return try {
        val buffer = image.planes[0].buffer
        buffer.rewind()
        JpegFrame(ByteArray(buffer.remaining()).also { buffer.get(it) }, rotationDegrees)
    } catch (t: Throwable) {
        android.util.Log.e("MacroBaseScanner", "STAGE: IMAGE_BUFFER_EXTRACTION_FAILED: ${t.message}", t)
        null
    } finally {
        try { image.close() } catch (_: Throwable) {}
    }
}

/**
 * Interactive Review Modal presenting extracted nutrition values.
 * Allows inspecting uncertain fields, toggling dual-basis columns (Per 100g vs Per Serving),
 * viewing OCR source snippets, and confirming before populating the Custom Food form.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NutritionLabelReviewModal(
    draft: com.macrobase.app.domain.model.scanner.NutritionLabelDraft,
    onApply: (com.macrobase.app.domain.model.scanner.NutritionLabelDraft) -> Unit,
    onRetake: () -> Unit
) {
    // Null until the user picks, when the label does not say what its values are per (BUG-020)
    var selectedBasis by remember(draft) { mutableStateOf(draft.defaultOutputBasis) }
    var expandedFieldKey by remember { mutableStateOf<String?>(null) }

    // Exactly what Apply will hand to the Custom Food form
    // Range checks for the basis chosen, so a value of unknown basis is judged once it has one (BUG-042)
    val shown = withRangeWarnings(selectedBasis?.let { draft.withOutputBasis(it) } ?: draft)

    val nutrientItems = listOf(
        Triple("Calories", shown.calories, "calories"),
        Triple("Protein", shown.protein, "protein"),
        Triple("Carbohydrates", shown.carbs, "carbs"),
        Triple("Total fat", shown.fat, "fat"),
        Triple("Saturated fat", shown.saturatedFat, "saturatedFat"),
        Triple("Sodium", shown.sodium, "sodium"),
        Triple("Total sugars", shown.sugar, "sugar"),
        Triple("Dietary fiber", shown.fiber, "fiber")
    )

    // Back is Retake here, as the modal's own button, so it never leaves the scanner (BUG-037)
    ScannerModal(paneTitle = "Nutrition facts review", onBack = onRetake, padding = AppSpacing.md) {
        ScannerCard(modifier = Modifier.padding(vertical = AppSpacing.sm), contentPadding = AppSpacing.md) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Nutrition facts review",
                    style = AppTypography.Header2,
                    color = AppColors.TextPrimary
                )
                Spacer(modifier = Modifier.height(AppSpacing.xs))
                Text(
                    text = "Compare these values with the label.",
                    style = AppTypography.Body2,
                    color = AppColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
                // The same warning icon as the "Check" tag on a value
                Row(
                    modifier = Modifier.padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MbIcon(icon = Ph.Warning.light, contentDescription = null, size = 14.dp, tint = AppColors.Warning)
                    Text(
                        text = "Tap an item marked Check to see where it was read.",
                        style = AppTypography.Body2,
                        color = AppColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(AppSpacing.sm))
                FlowRow(
                    modifier = Modifier.selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.md, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
                ) {
                    for (option in draft.outputBasisOptions) {
                        MbChip(
                            text = when (option) {
                                com.macrobase.app.domain.model.scanner.NutritionBasis.PER_1_G -> "Per 1 g"
                                com.macrobase.app.domain.model.scanner.NutritionBasis.PER_SERVING -> "Per serving"
                                com.macrobase.app.domain.model.scanner.NutritionBasis.PER_100_ML -> "Per 100 ml"
                                else -> "Per 100 g"
                            },
                            selected = selectedBasis == option,
                            onClick = { selectedBasis = option }
                        )
                    }
                }

                val basisNote = when {
                    selectedBasis == null ->
                        "The label doesn't say whether these values are per 100 g or per serving. Choose the one printed on the pack."
                    draft.detectedBasis == com.macrobase.app.domain.model.scanner.NutritionBasis.PER_100_ML ->
                        "These values are per 100 ml and are saved for 100 ml."
                    !draft.canConvertToPer100g -> {
                        val size = shown.servingSize ?: 1.0
                        val sizeText = if (size % 1.0 == 0.0) size.roundToInt().toString() else size.toString()
                        val unitName = shown.servingUnit?.displayName ?: "serving"
                        "The label gives no serving weight in grams, so these values are saved for $sizeText $unitName."
                    }
                    else -> null
                }
                if (basisNote != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = basisNote,
                        style = AppTypography.Caption,
                        color = AppColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }

                if (!draft.normalizationNote.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    ScannerNote(tint = AppColors.Success, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MbIcon(icon = Ph.Info.light, contentDescription = null, size = 14.dp, tint = AppColors.Success)
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = draft.normalizationNote,
                                style = AppTypography.Caption,
                                color = AppColors.TextPrimary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(AppSpacing.sm))

                // Field Cards
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for ((name, parsed, key) in nutrientItems) {
                        val isExpanded = expandedFieldKey == key
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = ScannerControlSize)
                                .mbClickable(
                                    pressedScale = 0.985f,
                                    onClickLabel = if (isExpanded) "Hide the source of $name" else "Show the source of $name"
                                ) {
                                    expandedFieldKey = if (isExpanded) null else key
                                }
                                .clip(AppShapes.InputBox)
                                .background(AppColors.RowFill)
                                .border(1.dp, AppColors.Edge, AppShapes.InputBox),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Column(modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = name,
                                        style = AppTypography.Body2,
                                        color = AppColors.TextPrimary
                                    )

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = if (parsed != null) "${parsed.value} ${parsed.unit}" else "Not detected",
                                            style = AppTypography.Body1,
                                            color = if (parsed != null) AppColors.TextPrimary else AppColors.TextDisabled
                                        )

                                        // A clean row shows nothing: no check compares the OCR passes,
                                        // so a tick would claim one (BUG-041)
                                        if (parsed != null) {
                                            if (parsed.needsReview) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(AppColors.WarningSurface)
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    MbIcon(icon = Ph.Warning.light, contentDescription = null, size = 12.dp, tint = AppColors.Warning)
                                                    Spacer(modifier = Modifier.size(4.dp))
                                                    Text(
                                                        text = "Check",
                                                        style = AppTypography.Caption,
                                                        color = AppColors.Warning
                                                    )
                                                }
                                            }
                                        }

                                        MbIcon(
                                            icon = if (isExpanded) Ph.CaretUp.light else Ph.CaretDown.light,
                                            contentDescription = null,
                                            size = 16.dp,
                                            tint = AppColors.TextMuted
                                        )
                                    }
                                }

                                if (isExpanded && parsed != null) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(AppColors.SurfaceAlt)
                                    ) {
                                        Column(modifier = Modifier.padding(8.dp)) {
                                            if (parsed.sourceValue != null) {
                                                Text(
                                                    text = "Source on label: ${parsed.sourceValue} ${parsed.sourceUnit ?: parsed.unit} (${parsed.sourceBasis.displayName})",
                                                    style = AppTypography.Caption,
                                                    color = AppColors.TextSecondary
                                                )
                                            }
                                            if (!parsed.sourceText.isNullOrBlank()) {
                                                Text(
                                                    text = "Raw OCR text: \"${parsed.sourceText}\"",
                                                    style = AppTypography.Caption,
                                                    color = AppColors.TextSecondary
                                                )
                                            }
                                            // Only values with a known per-100 g form show one (BUG-021)
                                            val norm100g = parsed.normalizedPer100g
                                                ?: parsed.value.takeIf { parsed.basis == com.macrobase.app.domain.model.scanner.NutritionBasis.PER_100_G }
                                            if (norm100g != null) {
                                                val norm1g = parsed.normalizedPer1g ?: (norm100g / 100.0)
                                                Text(
                                                    text = "Canonical Per 100g: $norm100g ${parsed.unit}",
                                                    style = AppTypography.Caption,
                                                    color = AppColors.TextPrimary
                                                )
                                                Text(
                                                    text = "Derived Per 1g: $norm1g ${parsed.unit}",
                                                    style = AppTypography.Caption,
                                                    color = AppColors.TextPrimary
                                                )
                                            }
                                            Text(
                                                text = "Confidence: ${parsed.confidence.name} | Method: ${parsed.extractionMethod}",
                                                style = AppTypography.Caption,
                                                color = AppColors.TextDisabled
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Critical warnings first, every one of them, never cut off (BUG-042)
                if (shown.criticalWarnings.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(AppSpacing.sm))
                    ScannerNote(tint = AppColors.Error) {
                        Column {
                            for (warn in shown.criticalWarnings) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                ) {
                                    MbIcon(icon = Ph.WarningCircle.light, contentDescription = "Check this value", size = 14.dp, tint = AppColors.Error)
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(
                                        text = warn,
                                        style = AppTypography.Caption,
                                        color = AppColors.TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                if (draft.warnings.isNotEmpty()) {
                    var showAllWarnings by remember(draft) { mutableStateOf(false) }
                    Spacer(modifier = Modifier.height(AppSpacing.sm))
                    ScannerNote(tint = AppColors.Warning) {
                        Column {
                            val shownWarnings = if (showAllWarnings) draft.warnings else draft.warnings.take(3)
                            for (warn in shownWarnings) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                ) {
                                    MbIcon(icon = Ph.Info.light, contentDescription = null, size = 14.dp, tint = AppColors.Warning)
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(
                                        text = warn,
                                        style = AppTypography.Caption,
                                        color = AppColors.TextSecondary
                                    )
                                }
                            }
                            if (draft.warnings.size > 3) {
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = ScannerControlSize)
                                        .mbClickable(pressedScale = 0.98f) { showAllWarnings = !showAllWarnings },
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Text(
                                        text = if (showAllWarnings) "Show fewer" else "Show all (${draft.warnings.size})",
                                        style = AppTypography.Body2,
                                        color = AppColors.Primary
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(AppSpacing.md))

                MbButton(
                    text = "Apply to custom food",
                    onClick = {
                        val basis = selectedBasis ?: return@MbButton
                        onApply(withRangeWarnings(draft.withOutputBasis(basis)))
                    },
                    enabled = selectedBasis != null,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(AppSpacing.xs))

                MbButton(
                    text = "Retake photo",
                    onClick = onRetake,
                    kind = MbButtonKind.Secondary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun ScannerDebugOverlay(
    debugData: com.macrobase.app.domain.model.scanner.ScannerDebugData?,
    modifier: Modifier = Modifier
) {
    if (debugData == null) return

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val canvasW = size.width
            val canvasH = size.height

            val refW = kotlin.math.max(1f, debugData.tableRectRight)
            val refH = kotlin.math.max(1f, debugData.tableRectBottom)
            val scaleX = canvasW / refW
            val scaleY = canvasH / refH

            // 1. Column Dividers (Vibrant Green)
            for (col in debugData.columns) {
                val cx = col.centerX * scaleX
                drawLine(
                    color = AppColors.Primary,
                    start = Offset(cx, 0f),
                    end = Offset(cx, canvasH),
                    strokeWidth = 3f
                )
            }

            // 2. Row Dividers (Cyan)
            for (row in debugData.rows) {
                val cy = row.centerY * scaleY
                drawLine(
                    color = AppColors.WaterCyan,
                    start = Offset(0f, cy),
                    end = Offset(canvasW, cy),
                    strokeWidth = 2f
                )
            }

            // 3. Token Bounding Boxes (Yellow)
            for (tok in debugData.tokens) {
                val l = tok.left * scaleX
                val t = tok.top * scaleY
                val w = (tok.right - tok.left) * scaleX
                val h = (tok.bottom - tok.top) * scaleY

                drawRect(
                    color = AppColors.MacroCarbs,
                    topLeft = Offset(l, t),
                    size = Size(w, h),
                    style = Stroke(width = 2f)
                )
            }
        }

        // 4. Floating Diagnostic Summary Card
        Box(
            modifier = Modifier
                .padding(top = 90.dp, start = 16.dp, end = 16.dp)
                .fillMaxWidth()
                .clip(AppShapes.InputBox)
                .background(AppColors.Scrim)
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = "SPATIAL GRID DEBUG OVERLAY",
                    style = AppTypography.Caption,
                    color = AppColors.Primary
                )
                Text(
                    text = "Columns (${debugData.columns.size}): " + debugData.columns.joinToString(", ") { it.name },
                    style = AppTypography.Caption,
                    color = AppColors.TextPrimary
                )
                Text(
                    text = "Rows (${debugData.rows.size}): " + debugData.rows.take(6).joinToString(", ") { it.nutrientKey },
                    style = AppTypography.Caption,
                    color = AppColors.WaterCyan
                )
                if (debugData.servingSizeGrams != null) {
                    Text(
                        text = "Serving Size: ${debugData.servingSizeGrams}g (${debugData.servingSizeText ?: ""})",
                        style = AppTypography.Caption,
                        color = AppColors.MacroCarbs
                    )
                }
            }
        }
    }
}

