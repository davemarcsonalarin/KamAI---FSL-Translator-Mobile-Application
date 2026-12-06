package com.example.fslapp

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import kotlin.math.max

/** Square region (in bitmap pixels) around the detected hand. */
data class HandBox(val cx: Float, val cy: Float, val side: Float)

/**
 * Finds and tracks one hand with MediaPipe Hand Landmarker (VIDEO mode keeps tracking state
 * between frames, so it is faster than detecting from scratch every frame).
 * Frames must be passed in with increasing timestamps.
 */
class HandTracker(context: Context) : AutoCloseable {

    private val landmarker: HandLandmarker

    init {
        val base = BaseOptions.builder().setModelAssetPath(MODEL_FILE).build()
        val options = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.VIDEO)
            .setNumHands(1)
            .setMinHandDetectionConfidence(0.5f)
            .setMinHandPresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .build()
        landmarker = HandLandmarker.createFromOptions(context, options)
    }

    /** [upright] must already be rotated so the person sees it the right way up. */
    fun detect(upright: Bitmap, timestampMs: Long): HandBox? {
        val result = landmarker.detectForVideo(BitmapImageBuilder(upright).build(), timestampMs)
        val hand = result.landmarks().firstOrNull() ?: return null
        if (hand.isEmpty()) return null

        var minX = 1f; var maxX = 0f; var minY = 1f; var maxY = 0f
        for (lm in hand) {
            minX = minOf(minX, lm.x()); maxX = maxOf(maxX, lm.x())
            minY = minOf(minY, lm.y()); maxY = maxOf(maxY, lm.y())
        }
        val w = upright.width.toFloat()
        val h = upright.height.toFloat()
        val side = max((maxX - minX) * w, (maxY - minY) * h) * (1f + 2f * CROP_PADDING)
        return HandBox(cx = (minX + maxX) / 2f * w, cy = (minY + maxY) / 2f * h, side = side)
    }

    override fun close() = landmarker.close()

    companion object {
        const val MODEL_FILE = "hand_landmarker.task"
        /** Extra margin around the landmarks, as a fraction of the hand size. TUNE THIS: the
         *  training crops were not tight, so too small a value hurts accuracy. */
        const val CROP_PADDING = 0.25f
    }
}

/** Square crop that stays inside the image (shifts or shrinks instead of stretching). */
fun cropSquare(src: Bitmap, box: HandBox): Bitmap {
    val side = minOf(box.side, src.width.toFloat(), src.height.toFloat()).toInt().coerceAtLeast(16)
    val left = (box.cx - side / 2f).toInt().coerceIn(0, src.width - side)
    val top = (box.cy - side / 2f).toInt().coerceIn(0, src.height - side)
    return Bitmap.createBitmap(src, left, top, side, side)
}
