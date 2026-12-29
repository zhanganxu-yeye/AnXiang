package com.team.anxiang

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mlkit.vision.barcode.common.Barcode
import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import com.team.anxiang.detection.*
import com.team.anxiang.sampling.*
import com.team.anxiang.ui.editor.EditorModel
import com.team.anxiang.ui.samples.QuickSample
import com.team.anxiang.ui.screens.Scene
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class CodeSamplingDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun await(check: () -> Boolean) {
        repeat(400) {
            val ready = AtomicBoolean()
            main { ready.set(check()) }
            if (ready.get()) return
            Thread.sleep(25)
        }
        fail("Timed out waiting for code/sampling state")
    }
    private fun document(bitmap: Bitmap) = UprightImage(ImageDocument("synthetic-code", "sample://code",
        PixelSize(bitmap.width, bitmap.height), ImageOrientation.NORMAL, ImageFormat.PNG), bitmap)

    // Generated once using qrcode 8.2, version 1/L, payload ANXIANG-P4-TEST.
    // Static modules avoid adding a QR encoder to the production application or its tests.
    private val qr = """
        111111100011101111111
        100000101110101000001
        101110100011101011101
        101110101100101011101
        101110100100101011101
        100000101001001000001
        111111101010101111111
        000000000100000000000
        111110111001010101010
        110010000011101110010
        101001110100101011001
        000110000001110000010
        110101101010100111011
        000000001110101111010
        111111101111001000001
        100000100110010101111
        101110101111000011010
        101110101010101101100
        101110101010110010000
        100000101110111011101
        111111101110110001100
    """.trimIndent().lines()
    private fun drawQr(canvas: Canvas, x: Int, y: Int, module: Int) {
        val paint = Paint().apply { color = Color.BLACK }
        qr.forEachIndexed { row, line -> line.forEachIndexed { column, c ->
            if (c == '1') canvas.drawRect((x + column * module).toFloat(), (y + row * module).toFloat(),
                (x + (column + 1) * module).toFloat(), (y + (row + 1) * module).toFloat(), paint)
        } }
    }
    private fun drawEan(canvas: Canvas, x: Int, y: Int) {
        // Synthetic EAN-13 5901234123457, encoded from standard digit/parity patterns.
        val digits = "901234123457"
        val odd = listOf("0001101", "0011001", "0010011", "0111101", "0100011", "0110001", "0101111", "0111011", "0110111", "0001011")
        val even = odd.map { s -> s.reversed().map { if (it == '0') '1' else '0' }.joinToString("") }
        val right = odd.map { s -> s.map { if (it == '0') '1' else '0' }.joinToString("") }
        val parity = "LGGLLG" // First digit 5.
        val bits = "101" + (0..5).joinToString("") { i ->
            (if (parity[i] == 'L') odd else even)[digits[i] - '0']
        } + "01010" + (6..11).joinToString("") { right[digits[it] - '0'] } + "101"
        val paint = Paint().apply { color = Color.BLACK }
        bits.forEachIndexed { i, bit -> if (bit == '1') canvas.drawRect((x + i * 3).toFloat(), y.toFloat(),
            (x + (i + 1) * 3).toFloat(), (y + 130).toFloat(), paint) }
    }

    @Test fun actualBundledDetectorFindsQrAndEanWithoutExposingPayload() = runBlocking {
        val bitmap = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        val canvas = Canvas(bitmap)
        drawQr(canvas, 70, 70, 10)
        drawEan(canvas, 500, 350)
        try {
            val result = MlKitCodeRegionDetector().detect(document(bitmap)) as CodeDetection.Success
            assertTrue(result.regions.any { it.format == Barcode.FORMAT_QR_CODE && it.region.left in 65..75 })
            assertTrue("Code geometry: ${result.regions}", result.regions.any {
                it.format == Barcode.FORMAT_EAN_13 && com.team.anxiang.review.RectangleCoverage.fullyCovered(
                    ImageRegion(500, 350, 785, 480), listOf(it.protection(PixelSize(900, 600))))
            })
            assertTrue(result.regions.all { it.suggestion(PixelSize(900, 600)).entityIds.isEmpty() })
        } finally { bitmap.recycle() }
    }

    @Test fun longImageCodeCoordinatesMapBackFromFullResolutionTiles() = runBlocking {
        val bitmap = Bitmap.createBitmap(600, 4000, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        drawQr(Canvas(bitmap), 90, 3300, 8)
        try {
            val result = MlKitCodeRegionDetector().detect(document(bitmap)) as CodeDetection.Success
            val candidates = result.regions.filter { it.region.top in 3280..3320 && it.region.left in 70..110 }
            assertEquals(1, candidates.size)
            assertTrue(candidates[0].region.bottom in 3450..3490)
        } finally { bitmap.recycle() }
    }

    private fun withModel(failure: Boolean = false, jitter: Boolean = false, block: (EditorModel) -> Unit) {
        val store = ViewModelStore()
        lateinit var model: EditorModel
        var bitmap: Bitmap? = null
        main {
            var detections = 0
            val phone = FieldEntity("phone", "合成号码", null, FieldType.PHONE, null, setOf("ocr"),
                listOf(ImageRegion(200, 400, 300, 430)), "合成测试", EvidenceStatus.SUPPORTED)
            model = EditorModel(ApplicationProvider.getApplicationContext<Application>(),
                TextRecognizer { Outcome.Success(listOf(OcrSpan("ocr", "合成文字", ImageRegion(180, 350, 360, 380), 0, "test"))) },
                EntityExtractor { Outcome.Success(listOf(phone)) }, RelationResolver { ResolvedRelations(emptyList(), emptyList()) },
                CodeRegionDetector {
                    detections++
                    if (failure) CodeDetection.Failure("合成检测失败")
                    else if (jitter && detections > 1) CodeDetection.Success(listOf(
                        CodeRegion("jitter", ImageRegion(402, 801, 482, 841), Barcode.FORMAT_QR_CODE)))
                    else CodeDetection.Success(listOf(CodeRegion("one", ImageRegion(400, 800, 480, 840), Barcode.FORMAT_QR_CODE)))
                })
            store.put("editor", model)
            model.openSample(QuickSample.PROFILE)
            bitmap = model.image!!.bitmap
            model.selectPolicy(Scene.MOMENTS.context)
            model.recognizeText()
        }
        try {
            await { model.decisionResult != null && model.currentReview != null && !model.reviewBusy }
            block(model)
        } finally { main { model.close(); store.clear() }; bitmap?.recycle() }
    }

    @Test fun defaultCodeProtectionCancellationReviewExportWarningAndUndoAreConsistent() = withModel { model ->
        main {
            assertTrue(model.items.any { it.id == "code:one" && it.enabled })
            assertTrue(model.uncoveredCodeIds.isEmpty())
            model.toggleMasks(setOf("code:one"), false)
        }
        await { !model.reviewBusy && model.uncoveredCodeIds == setOf("one") }
        main { model.requestExport() }
        await { model.exportPrompt != null }
        main {
            assertTrue(model.exportPrompt!!.warnings.any { "码候选区域未完整遮挡" in it })
            model.dismissExportPrompt()
            model.selectBackground(ImageRegion(410, 810, 445, 835))
        }
        await { !model.backgroundBusy && model.backgroundResults.isNotEmpty() }
        main {
            assertTrue(model.backgroundResults.values.all { it == BackgroundSampling.Fallback(SamplingFallback.UNSAFE_SELECTION) })
            model.undo() // Background selection.
            model.undo() // Code cancellation.
        }
        await { !model.reviewBusy && model.uncoveredCodeIds.isEmpty() }
    }

    @Test fun movedDeletedAndUndoneManualRegionsStayExcludedAcrossContexts() = withModel { model ->
        val a = ImageRegion(50, 50, 90, 90)
        val b = ImageRegion(100, 50, 140, 90)
        main {
            model.edit(model.items + RedactionItem("manual", listOf(a)))
            model.edit(model.items.map { if (it.id == "manual") it.copy(regions = listOf(b)) else it })
            model.removeMask("manual")
            model.undo(); model.undo(); model.undo()
            assertFalse(model.items.any { it.id == "manual" })
            model.selectBackground(a)
        }
        await { !model.backgroundBusy && model.backgroundResults.isNotEmpty() }
        main {
            assertTrue(model.backgroundResults.values.all { it == BackgroundSampling.Fallback(SamplingFallback.UNSAFE_SELECTION) })
            model.selectPolicy(Scene.FAMILY.context)
        }
        await { model.assessmentContext == Scene.FAMILY.context && model.decisionResult != null }
        main { model.selectBackground(b) }
        await { !model.backgroundBusy && model.backgroundResults.isNotEmpty() }
        main {
            assertTrue(model.backgroundResults.values.all { it == BackgroundSampling.Fallback(SamplingFallback.UNSAFE_SELECTION) })
            assertTrue(model.exclusionRevision > 0)
            model.openSample(QuickSample.ORDER)
            assertEquals(0L, model.exclusionRevision)
        }
    }

    @Test fun retainedOcrTextIsExcludedButSafeWhiteBackgroundIsUsable() = withModel { model ->
        main { model.selectBackground(ImageRegion(200, 353, 235, 375)) }
        await { !model.backgroundBusy && model.backgroundResults.isNotEmpty() }
        main {
            assertTrue(model.backgroundResults.values.all { it == BackgroundSampling.Fallback(SamplingFallback.UNSAFE_SELECTION) })
            model.selectBackground(ImageRegion(700, 380, 735, 415))
        }
        await { !model.backgroundBusy && model.backgroundResults.isNotEmpty() }
        main { assertTrue(model.backgroundResults.values.all { it is BackgroundSampling.Ready }) }
    }

    @Test fun detectorFailureKeepsSemanticDecisionButDisablesSamplingAndWarnsOnExport() = withModel(failure = true) { model ->
        main {
            assertTrue(model.analysisProgress.complete)
            assertNotNull(model.decisionResult)
            model.prepareBackground()
        }
        await { !model.backgroundBusy && model.backgroundResults.isNotEmpty() }
        main {
            assertTrue(model.backgroundResults.values.all { it == BackgroundSampling.Fallback(SamplingFallback.ANALYSIS_INCOMPLETE) })
            model.requestExport()
        }
        await { model.exportPrompt != null }
        main { assertTrue(model.exportPrompt!!.warnings.any { "码区域检测尚未成功完成" in it }) }
    }

    @Test fun analysisRetryDoesNotReenableCancelledCodeWhenDetectorBoxJitters() = withModel(jitter = true) { model ->
        main { model.toggleMasks(setOf("code:one"), false); model.recognizeText() }
        await { model.analysisProgress.complete && model.decisionResult != null && !model.reviewBusy }
        main {
            assertEquals("one", model.codes.single().id)
            assertEquals(1, model.items.count { it.id.startsWith("code:") })
            assertFalse(model.items.single { it.id == "code:one" }.enabled)
            assertEquals(setOf("one"), model.uncoveredCodeIds)
        }
    }
}
