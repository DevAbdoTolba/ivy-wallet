package com.ivy.wallet.finance

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import java.nio.FloatBuffer
import kotlin.math.roundToInt

/** PP-OCRv5 mobile. Detect on a reduced image, read individual regions at original resolution. */
internal class ReceiptOcr(private val context: Context) {
    private val env = OrtEnvironment.getEnvironment()
    private fun asset(model: String, extension: String) =
        context.assets.open("ocr/" + model + "." + extension)
    private fun session(name: String) = OrtSession.SessionOptions().use { opts ->
        opts.setIntraOpNumThreads(2)
        opts.setInterOpNumThreads(1)
        env.createSession(asset(name, "onnx").use { it.readBytes() }, opts)
    }
    private fun infer(session: OrtSession, image: Bitmap, w: Int, h: Int, detect: Boolean): FloatArray {
        val pixels = IntArray(w * h)
        Bitmap.createScaledBitmap(image, w, h, true).getPixels(pixels, 0, w, 0, 0, w, h)
        val floats = FloatArray(pixels.size * 3)
        for (channel in 0..2) {
            val mean = if (detect) floatArrayOf(.485f, .456f, .406f)[channel] else .5f
            val std = if (detect) floatArrayOf(.229f, .224f, .225f)[channel] else .5f
            for (i in pixels.indices) {
                val bgr = (pixels[i] ushr (channel * 8)) and 255
                floats[channel * pixels.size + i] = (bgr / 255f - mean) / std
            }
        }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(floats), longArrayOf(1, 3, h.toLong(), w.toLong())).use { input ->
            session.run(mapOf(session.inputNames.first() to input)).use { output ->
                val result = (output[0] as OnnxTensor).floatBuffer
                return FloatArray(result.remaining()).also { result.get(it) }
            }
        }
    }

    private fun boxes(bitmap: Bitmap): List<Rect> {
        val ratio = 960.0 / maxOf(bitmap.width, bitmap.height)
        val w = (bitmap.width * ratio / 32).roundToInt().coerceAtLeast(1) * 32
        val h = (bitmap.height * ratio / 32).roundToInt().coerceAtLeast(1) * 32
        val scores = session("PP-OCRv5_mobile_det").use { infer(it, bitmap, w, h, true) }
        val queue = IntArray(w * h)
        val boxes = mutableListOf<Rect>()
        for (start in scores.indices) {
            if (scores[start] < .3f) continue
            var head = 0
            var end = 0
            fun enqueue(index: Int) {
                if (index in scores.indices && scores[index] >= .3f) {
                    scores[index] = 0f
                    queue[end++] = index
                }
            }
            enqueue(start)
            val box = Rect(start % w, start / w, start % w + 1, start / w + 1)
            while (head < end) {
                val pos = queue[head++]
                val x = pos % w
                val y = pos / w
                box.union(x, y, x + 1, y + 1)
                if (x > 0) enqueue(pos - 1)
                if (x < w - 1) enqueue(pos + 1)
                enqueue(pos - w); enqueue(pos + w)
            }
            if (end < 12 || box.height() < 3) continue
            val pad = (box.height() * .55).roundToInt()
            box.inset(-pad, -pad)
            boxes += Rect(box.left.coerceAtLeast(0) * bitmap.width / w,
                box.top.coerceAtLeast(0) * bitmap.height / h,
                box.right.coerceAtMost(w) * bitmap.width / w,
                box.bottom.coerceAtMost(h) * bitmap.height / h)
        }
        return boxes.filter { it.width() > 0 && it.height() > 0 }.sortedBy { it.centerY() }.take(250)
    }

    private inner class Reader(name: String) : AutoCloseable {
        private val model = session(name)
        private val chars = listOf("") + asset(name, "txt").bufferedReader().use { it.readLines() } + " "
        fun read(bitmap: Bitmap): Reading {
            val width = (48 * bitmap.width / bitmap.height).coerceIn(32, 1280)
            val output = infer(model, bitmap, width, 48, false)
            val text = StringBuilder()
            var sum = 0f
            var count = 0
            var last = -1
            for (row in 0 until output.size / chars.size) {
                val base = row * chars.size
                val best = chars.indices.maxBy { output[base + it] }
                if (best != 0 && best != last) {
                    text.append(chars[best])
                    sum += output[base + best]
                    count++
                }
                last = best
            }
            return Reading(logicalText(text.toString()), sum / maxOf(count, 1))
        }
        override fun close() = model.close()
    }
    fun read(bitmap: Bitmap): List<Reading> {
        val boxes = boxes(bitmap)
        val lines = mutableListOf<MutableList<Pair<Rect, Reading>>>()
        Reader("en_PP-OCRv5_mobile_rec").use { english ->
            Reader("arabic_PP-OCRv5_mobile_rec").use { arabic ->
                for (box in boxes) {
                    val region = Bitmap.createBitmap(bitmap, box.left, box.top, box.width(), box.height())
                    val best = listOf(english.read(region), arabic.read(region)).maxBy { it.score }
                    if (region !== bitmap) region.recycle()
                    if (best.text.isBlank()) continue
                    val prev = lines.lastOrNull()?.first()?.first
                    if (prev == null || box.centerY() - prev.centerY() > minOf(box.height(), prev.height()) * .5) {
                        lines.add(mutableListOf())
                    }
                    lines.last().add(box to best)
                }
            }
        }
        return lines.map { parts ->
            Reading(parts.sortedBy { it.first.left }.joinToString(" ") { it.second.text },
                parts.minOf { it.second.score })
        }
    }
}
