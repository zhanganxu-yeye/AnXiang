package com.team.anxiang.ocr

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt

private const val MAX_EDGE = 2048

internal fun ocrTiles(size: PixelSize): List<ImageRegion> {
    val vertical = size.height >= 2.5 * size.width
    val horizontal = size.width >= 2.5 * size.height
    val length = if (vertical) size.height else size.width
    if ((!vertical && !horizontal) || length <= MAX_EDGE) {
        return listOf(ImageRegion(0, 0, size.width, size.height))
    }
    val window = maxOf(MAX_EDGE, if (vertical) size.width else size.height)
    return buildList {
        var start = 0
        while (true) {
            val end = minOf(start + window, length)
            add(if (vertical) ImageRegion(0, start, size.width, end) else ImageRegion(start, 0, end, size.height))
            if (end == length) break
            start = end - window / 8
        }
    }
}

internal fun ImageRegion.mapLine(left: Int, top: Int, right: Int, bottom: Int, input: PixelSize): ImageRegion? {
    val width = (this.right - this.left).toLong()
    val height = (this.bottom - this.top).toLong()
    val l = this.left + (left.coerceIn(0, input.width) * width / input.width).toInt()
    val t = this.top + (top.coerceIn(0, input.height) * height / input.height).toInt()
    val r = this.left + ((right.coerceIn(0, input.width) * width + input.width - 1) / input.width).toInt()
    val b = this.top + ((bottom.coerceIn(0, input.height) * height + input.height - 1) / input.height).toInt()
    return if (right > left && bottom > top && r > l && b > t) ImageRegion(l, t, r, b) else null
}

class ChineseOcr : TextRecognizer {
    override suspend fun recognize(image: UprightImage): Outcome<List<OcrSpan>> = withContext(Dispatchers.Default) {
        try {
            val client = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            val spans = mutableListOf<OcrSpan>()
            val source = image.bitmap
            try {
                for (tile in ocrTiles(image.document.uprightSize)) {
                    ensureActive()
                    val crop = Bitmap.createBitmap(source, tile.left, tile.top, tile.right - tile.left, tile.bottom - tile.top)
                    try {
                        val ratio = MAX_EDGE.toDouble() / maxOf(crop.width, crop.height)
                        val input = if (ratio < 1) Bitmap.createScaledBitmap(crop,
                            (crop.width * ratio).roundToInt().coerceAtLeast(1),
                            (crop.height * ratio).roundToInt().coerceAtLeast(1), true) else crop
                        try {
                            val size = PixelSize(input.width, input.height)
                            val result = client.process(InputImage.fromBitmap(input, 0)).awaitCompletion()
                            for (block in result.textBlocks) for (line in block.lines) {
                                val box = line.boundingBox ?: continue
                                val region = tile.mapLine(box.left, box.top, box.right, box.bottom, size) ?: continue
                                if (line.text.isBlank() || spans.any { it.rawText == line.text && overlaps(it.region, region) }) continue
                                val id = "${image.document.sessionId}:$region:${line.text.hashCode()}"
                                spans += OcrSpan(id, line.text, region, 0, "ML Kit Chinese", line.confidence)
                            }
                        } finally { if (input !== crop) input.recycle() }
                    } finally { if (crop !== source) crop.recycle() }
                }
            } finally { client.close() }
            val ordered = spans.sortedWith(compareBy({ it.region.top }, { it.region.left }, { it.id }))
            Outcome.Success(ordered.mapIndexed { index, span -> span.copy(readingOrder = index) })
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            Outcome.Failure(ProcessingError.OCR)
        } catch (_: OutOfMemoryError) {
            Outcome.Failure(ProcessingError.OCR)
        }
    }
}

private fun overlaps(a: ImageRegion, b: ImageRegion): Boolean {
    val width = minOf(a.right, b.right) - maxOf(a.left, b.left)
    val height = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
    if (width <= 0 || height <= 0) return false
    val smallerArea = minOf((a.right - a.left).toLong() * (a.bottom - a.top),
        (b.right - b.left).toLong() * (b.bottom - b.top))
    return width.toLong() * height * 2 >= smallerArea
}

/** ML Kit retains the input bitmap until completion, even if the caller cancels. */
private suspend fun <T> Task<T>.awaitCompletion(): T = suspendCoroutine { continuation ->
    addOnCompleteListener(Runnable::run) { result ->
        if (result.isSuccessful) continuation.resume(result.result)
        else continuation.resumeWithException(result.exception ?: IllegalStateException("OCR task cancelled"))
    }
}
