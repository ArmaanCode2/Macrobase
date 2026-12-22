package com.macrobase.app.feature.barcode

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.macrobase.app.domain.model.Barcode

/**
 * Finds a product barcode in a grey picture, on the phone. Only the four kinds printed on food are
 * looked for, so a QR code or a shipping label beside it is never taken for one.
 */
internal class BarcodeReader {
    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E),
                DecodeHintType.TRY_HARDER to true
            )
        )
    }

    /** The digits of a barcode in [source], held upright or sideways, or null when none is readable. */
    fun read(source: LuminanceSource): String? = decode(source)

    private fun decode(source: LuminanceSource): String? = try {
        reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text?.let(Barcode::digitsOf)?.takeIf(Barcode::isValid)
    } catch (e: ReaderException) {
        // Nothing readable in this picture, as in most of them
        null
    } finally {
        reader.reset()
    }

    /** A camera picture's grey values, [rowStride] bytes a line, turned a quarter when [sideways]. */
    fun read(grey: ByteArray, rowStride: Int, width: Int, height: Int, sideways: Boolean): String? {
        if (width <= 0 || height <= 0 || rowStride < width || grey.size < rowStride * (height - 1) + width) return null
        if (!sideways) return read(PlanarYUVLuminanceSource(grey, rowStride, height, 0, 0, width, height, false))
        // The sensor lies on its side in a phone held upright: the bars must run across a line
        val turned = ByteArray(width * height)
        for (y in 0 until height) for (x in 0 until width) turned[x * height + (height - 1 - y)] = grey[y * rowStride + x]
        return read(PlanarYUVLuminanceSource(turned, height, width, 0, 0, height, width, false))
    }
}

/**
 * Reads each camera picture for a barcode and hands over the first one found; after that, nothing
 * until [resume]. Runs on the camera's own background thread, one picture at a time.
 */
internal class BarcodeAnalyzer(private val onFound: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val reader = BarcodeReader()

    @Volatile
    private var paused = false

    fun resume() {
        paused = false
    }

    override fun analyze(image: ImageProxy) {
        image.use { frame ->
            if (paused) return
            val plane = frame.planes.firstOrNull() ?: return
            val grey = ByteArray(plane.buffer.remaining()).also { plane.buffer.get(it) }
            val turn = frame.imageInfo.rotationDegrees
            val found = reader.read(grey, plane.rowStride, frame.width, frame.height, sideways = turn == 90 || turn == 270) ?: return
            paused = true
            onFound(found)
        }
    }
}
