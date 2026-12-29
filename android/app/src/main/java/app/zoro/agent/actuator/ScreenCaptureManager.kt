package app.zoro.agent.actuator

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

data class EncodedFrame(
    val base64Jpeg: String,
    val sha256Hash: String,
    val width: Int,
    val height: Int
)

/**
 * MediaProjection screenshot capture with smart downscale (<=720px) and JPEG compression.
 * Screenshots stay on-device except frames sent to the user's chosen provider during an active task.
 */
object ScreenCaptureManager {
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    fun isProjectionActive(): Boolean = mediaProjection != null

    fun startProjection(context: Context, resultCode: Int, data: Intent) {
        stopProjection()
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = mgr.getMediaProjection(resultCode, data) ?: return
        val metrics = context.resources.displayMetrics
        val width = (metrics.widthPixels / 2).coerceAtLeast(360)
        val height = (metrics.heightPixels / 2).coerceAtLeast(640)

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        val display = projection.createVirtualDisplay(
            "ZoroScreenCapture",
            width,
            height,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            null
        )

        mediaProjection = projection
        imageReader = reader
        virtualDisplay = display
    }

    fun captureLatestFrame(): EncodedFrame? {
        val reader = imageReader ?: return null
        val image = reader.acquireLatestImage() ?: return null
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width

            val raw = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            raw.copyPixelsFromBuffer(buffer)
            val cropped = Bitmap.createBitmap(raw, 0, 0, image.width, image.height)
            raw.recycle()
            val encoded = encodeDownscaledBitmap(cropped)
            cropped.recycle()
            encoded
        } catch (_: Throwable) {
            null
        } finally {
            image.close()
        }
    }

    fun encodeDownscaledBitmap(source: Bitmap, maxEdge: Int = 720, quality: Int = 65): EncodedFrame {
        val scale = minOf(1f, maxEdge.toFloat() / maxOf(source.width, source.height).coerceAtLeast(1))
        val targetW = (source.width * scale).toInt().coerceAtLeast(1)
        val targetH = (source.height * scale).toInt().coerceAtLeast(1)
        val scaled = if (scale < 0.99f) {
            Bitmap.createScaledBitmap(source, targetW, targetH, true)
        } else {
            source
        }

        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        if (scaled !== source) scaled.recycle()

        val bytes = baos.toByteArray()
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hashHex = digest.joinToString("") { "%02x".format(it) }.take(24)
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)

        return EncodedFrame(
            base64Jpeg = b64,
            sha256Hash = hashHex,
            width = targetW,
            height = targetH
        )
    }

    fun stopProjection() {
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        runCatching { mediaProjection?.stop() }
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
    }
}
