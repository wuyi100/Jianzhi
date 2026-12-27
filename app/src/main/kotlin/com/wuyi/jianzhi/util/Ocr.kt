package com.wuyi.jianzhi.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** 本地 OCR：从「屏幕使用时间」截图里识别"X 小时 Y 分"的数字。只做识别，不上传。 */
object Ocr {
    suspend fun ocrMinutes(context: Context, uri: Uri): Long? {
        val rawBitmap = decode(context.applicationContext, uri) ?: return null
        // 统一转为 ARGB_8888，防止广色域截图解码出 RGBA_F16 被 ML Kit 拒绝。
        val bitmap = if (rawBitmap.config == Bitmap.Config.ARGB_8888) {
            rawBitmap
        } else {
            val copy = rawBitmap.copy(Bitmap.Config.ARGB_8888, false)
            if (!rawBitmap.isRecycled) rawBitmap.recycle()
            copy ?: return null
        }
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        val closed = AtomicBoolean(false)
        fun closeOnce() {
            if (closed.compareAndSet(false, true)) runCatching { recognizer.close() }
        }
        var processStarted = false
        val text = try {
            suspendCancellableCoroutine<String?> { cont ->
                cont.invokeOnCancellation {
                    // 若 process() 已启动，等 addOnCompleteListener 回收与关闭，避免并发 close() 竞争。
                    if (!processStarted) closeOnce()
                }
                try {
                    val task = recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    processStarted = true
                    task.addOnSuccessListener { if (cont.isActive) cont.resume(it.text) }
                        .addOnFailureListener { if (cont.isActive) cont.resume(null) }
                        .addOnCanceledListener { if (cont.isActive) cont.resume(null) }
                        .addOnCompleteListener {
                            closeOnce()
                            if (!bitmap.isRecycled) bitmap.recycle()
                        }
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        } finally {
            if (!processStarted) {
                closeOnce()
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
        return text?.let { parseMinutes(it) }
    }

    private fun decode(context: Context, uri: Uri): Bitmap? = try {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val w = info.size.width
            val h = info.size.height
            val max = 1600
            if (w > max || h > max) {
                val scale = max.toFloat() / maxOf(w, h)
                decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            }
        }
    } catch (e: Exception) {
        null
    }

    /** 优先取"使用时间/使用时长/屏幕"附近 60 字内的数字，否则取全文最大值。 */
    fun parseMinutes(text: String): Long? {
        val candidates = extract(text)
        if (candidates.isEmpty()) return null
        val key = listOf("使用时间", "使用时长", "屏幕").map { text.indexOf(it) }.filter { it >= 0 }.minOrNull()
        if (key != null) {
            val window = text.substring(key, minOf(text.length, key + 60))
            val near = extract(window)
            if (near.isNotEmpty()) return near.max()
        }
        return candidates.max()
    }

    private fun extract(text: String): List<Long> {
        val out = ArrayList<Long>()
        for (m in Regex("(\\d+)\\s*小\\s*时\\s*(?:(\\d+)\\s*分)?").findAll(text)) {
            val h = m.groupValues[1].toLong()
            val mm = m.groupValues.getOrNull(2)?.toLongOrNull() ?: 0L
            out += h * 60 + mm
        }
        for (m in Regex("(\\d+)\\s*分").findAll(text)) {
            out += m.groupValues[1].toLong()
        }
        return out.distinct()
    }
}
