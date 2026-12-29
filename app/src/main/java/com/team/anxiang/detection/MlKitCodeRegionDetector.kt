package com.team.anxiang.detection

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.team.anxiang.data.UprightImage
import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.data.model.PixelSize
import com.team.anxiang.ocr.mapLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt

class MlKitCodeRegionDetector : CodeRegionDetector {
    override suspend fun detect(image: UprightImage): CodeDetection = withContext(Dispatchers.Default) {
        try {
            val size = image.document.uprightSize
            val tiles = codeTiles(size) // Refuse incomplete scans instead of silently truncating.
            val scanner = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().enableAllPotentialBarcodes().build())
            val found = mutableListOf<CodeRegion>()
            try {
                val full = ImageRegion(0, 0, size.width, size.height)
                val scans = if (tiles.size > 1) listOf(full) + tiles else tiles
                for ((index, tile) in scans.withIndex()) {
                    ensureActive()
                    val crop = Bitmap.createBitmap(image.bitmap, tile.left, tile.top,
                        tile.right - tile.left, tile.bottom - tile.top)
                    try {
                        val ratio = if (index == 0 && tiles.size > 1) 1536.0 / maxOf(crop.width, crop.height) else 1.0
                        val input = if (ratio < 1) Bitmap.createScaledBitmap(crop,
                            (crop.width * ratio).roundToInt().coerceAtLeast(1),
                            (crop.height * ratio).roundToInt().coerceAtLeast(1), true) else crop
                        try {
                            val result = scanner.process(InputImage.fromBitmap(input, 0)).awaitInputRelease()
                            ensureActive()
                            for (barcode in result) {
                                val box = barcode.boundingBox ?: continue
                                val mapped = tile.mapLine(box.left, box.top, box.right, box.bottom,
                                    PixelSize(input.width, input.height)) ?: continue
                                // Never read rawValue/rawBytes/displayValue or any payload getter.
                                found += CodeRegion("", mapped, barcode.format)
                                require(found.size <= 1024) { "Code candidate budget exceeded" }
                            }
                        } finally { if (input !== crop) input.recycle() }
                    } finally { if (crop !== image.bitmap) crop.recycle() }
                }
            } finally { scanner.close() }
            CodeDetection.Success(mergeCodeRegions(found))
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { CodeDetection.Failure("码区域检测失败或超出扫描预算，请人工检查。") }
        catch (_: OutOfMemoryError) { CodeDetection.Failure("码区域检测内存不足，请人工检查。") }
    }
}

/** Cancellation cannot release native input buffers until the ML Kit Task completes. */
private suspend fun <T> Task<T>.awaitInputRelease(): T = suspendCoroutine { continuation ->
    addOnCompleteListener(Runnable::run) { task ->
        if (task.isSuccessful) continuation.resume(task.result)
        else continuation.resumeWithException(task.exception ?: IllegalStateException("Code scan cancelled"))
    }
}
