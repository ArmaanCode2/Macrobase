package com.macrobase.app.feature.barcode

import android.util.Log
import android.util.Size
import android.view.ViewGroup
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.Executors

/**
 * The camera's picture, read for a barcode while [reads]. [onFound] is called on the main thread
 * with the digits; [onUnavailable] when there is no camera to use or it could not start. The
 * pictures are looked at one by one in memory and never kept.
 */
@Composable
internal fun BarcodeCamera(
    reads: Boolean,
    torchOn: Boolean,
    onFound: (String) -> Unit,
    onUnavailable: () -> Unit,
    modifier: Modifier = Modifier,
    /** The camera runs; whether it has a flash. */
    onOpened: (hasFlash: Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val found by rememberUpdatedState(onFound)
    val unavailable by rememberUpdatedState(onUnavailable)
    val opened by rememberUpdatedState(onOpened)
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val analyzer = remember { BarcodeAnalyzer { digits -> mainExecutor.execute { found(digits) } } }
    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // Drawn with the rest of the screen, so its corners can be round
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var camera by remember { mutableStateOf<Camera?>(null) }

    LaunchedEffect(reads) { if (reads) analyzer.resume() else analyzer.pause() }
    LaunchedEffect(torchOn, camera) { camera?.cameraControl?.enableTorch(torchOn) }

    DisposableEffect(lifecycleOwner) {
        val pictures = Executors.newSingleThreadExecutor()
        val preview = Preview.Builder().build()
        // Enough for the bars at arm's length, and few enough points to read each picture quickly
        val size = ResolutionSelector.Builder()
            .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
            .build()
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(size)
            .build()
        var left = false
        var provider: ProcessCameraProvider? = null
        val opening = ProcessCameraProvider.getInstance(context)
        opening.addListener({
            if (left) return@addListener
            try {
                val cameras = opening.get()
                provider = cameras
                preview.setSurfaceProvider(previewView.surfaceProvider)
                analysis.setAnalyzer(pictures, analyzer)
                cameras.unbindAll()
                camera = cameras.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    .also { opened(it.cameraInfo.hasFlashUnit()) }
            } catch (e: Exception) {
                Log.w("BarcodeCamera", "The camera could not start: ${e.message}", e)
                unavailable()
            }
        }, mainExecutor)
        onDispose {
            left = true
            // Only what this screen opened: the label scanner may have the camera by now
            runCatching { provider?.unbind(preview, analysis) }
            analysis.clearAnalyzer()
            pictures.shutdown()
            camera = null
        }
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}
