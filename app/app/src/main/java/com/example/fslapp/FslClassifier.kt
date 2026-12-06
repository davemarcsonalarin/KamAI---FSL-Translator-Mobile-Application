package com.example.fslapp

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Runs the exported TFLite model fully on-device.
 * Model contract (from the training notebook):
 *   input  : 1 x 160 x 160 x 3, float32, RGB, raw pixel values 0-255 (normalization is inside the model)
 *   output : softmax over the letters listed in labels.txt, same order
 */
class FslClassifier(context: Context) : AutoCloseable {

    /** top = best 3 guesses as (letter index, probability); margin = best minus second best. */
    data class Result(
        val index: Int,
        val confidence: Float,
        val margin: Float,
        val top: List<Pair<Int, Float>>,
    )

    val letters: List<Char>
    private val interpreter: Interpreter
    private val inputBuffer: ByteBuffer
    private val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
    private val output: Array<FloatArray>

    init {
        letters = context.assets.open(LABELS_FILE).bufferedReader().readLines()
            .map { it.trim() }.filter { it.isNotEmpty() }.map { it[0] }

        val bytes = context.assets.open(MODEL_FILE).use { it.readBytes() }
        val modelBuffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        modelBuffer.put(bytes)
        modelBuffer.rewind()
        interpreter = Interpreter(modelBuffer, Interpreter.Options().setNumThreads(4))

        // Fail early if the model and the app disagree.
        val inShape = interpreter.getInputTensor(0).shape()
        require(inShape.size == 4 && inShape[1] == INPUT_SIZE && inShape[2] == INPUT_SIZE && inShape[3] == 3) {
            "Model input is ${inShape.joinToString("x")}, app expects 1x$INPUT_SIZE x$INPUT_SIZE x3"
        }
        val outN = interpreter.getOutputTensor(0).shape().last()
        require(outN == letters.size) { "Model has $outN outputs but labels.txt has ${letters.size} letters" }

        inputBuffer = ByteBuffer.allocateDirect(4 * INPUT_SIZE * INPUT_SIZE * 3).order(ByteOrder.nativeOrder())
        output = Array(1) { FloatArray(letters.size) }
    }

    /** [handCrop] should be a square crop around the hand (see cropSquare). */
    fun classify(handCrop: Bitmap): Result {
        val scaled = Bitmap.createScaledBitmap(handCrop, INPUT_SIZE, INPUT_SIZE, true) // bilinear, like training
        scaled.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        inputBuffer.rewind()
        for (p in pixels) {
            inputBuffer.putFloat(((p shr 16) and 0xFF).toFloat()) // R
            inputBuffer.putFloat(((p shr 8) and 0xFF).toFloat())  // G
            inputBuffer.putFloat((p and 0xFF).toFloat())          // B
        }
        interpreter.run(inputBuffer, output)

        val probs = output[0]
        val order = probs.indices.sortedByDescending { probs[it] }
        val best = order[0]
        val second = if (order.size > 1) probs[order[1]] else 0f
        return Result(
            index = best,
            confidence = probs[best],
            margin = probs[best] - second,
            top = order.take(3).map { it to probs[it] },
        )
    }

    override fun close() = interpreter.close()

    companion object {
        const val INPUT_SIZE = 160                       // must match IMG_SIZE in the notebook
        const val MODEL_FILE = "fsl_model.tflite"        // copy of fsl_mobilenetv2_float16.tflite
        const val LABELS_FILE = "labels.txt"
    }
}
