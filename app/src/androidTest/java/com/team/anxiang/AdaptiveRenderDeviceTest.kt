package com.team.anxiang

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import com.team.anxiang.detection.*
import com.team.anxiang.render.*
import com.team.anxiang.ui.editor.EditorModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class AdaptiveRenderDeviceTest {
    private val size = PixelSize(260, 190)
    private val a = ImageRegion(60, 65, 170, 95)
    private val b = ImageRegion(190, 65, 230, 95)
    private val masks get() = listOf(RedactionItem("a", listOf(a), renderSeed = 91L), RedactionItem("b", listOf(b), renderSeed = 92L))
    private fun image(kind: String = "white", variant: Int = 0): UprightImage {
        val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        for (y in 0 until size.height) for (x in 0 until size.width) {
            val c = when (kind) {
                "dark" -> 0xFF151515.toInt()
                "gradient" -> { val v = 70 + x / 3; 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v }
                "bubble" -> if (x < 115) 0xFFFFFFFF.toInt() else 0xFF6688AA.toInt()
                "dense" -> if ((x / 4 + y / 4) % 2 == 0) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
                else -> 0xFFFFFFFF.toInt()
            }
            val privatePixel = listOf(a, b).any { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
            bitmap.setPixel(x, y, if (privatePixel) (if ((x + y + variant) % 2 == 0) 0xFFFF00FF.toInt() else 0xFF005500.toInt()) else c)
        }
        return UprightImage(ImageDocument("synthetic-render", "sample://render", size, ImageOrientation.NORMAL, ImageFormat.PNG), bitmap)
    }
    private fun snapshot(image: UprightImage, items: List<RedactionItem> = masks, complete: Boolean = true,
        config: RenderConfig = RenderConfig()) = RenderSnapshot.create(RenderKey(image.document.sessionId, 1, 1, 1, 1, 1),
        size, items, listOf(a, b), complete, false, config = config)
    private fun pixels(bitmap: Bitmap): IntArray = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }
    private fun assertCovered(original: Bitmap, output: Bitmap, regions: List<ImageRegion>) {
        for (y in 0 until size.height) for (x in 0 until size.width) {
            val inside = regions.any { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
            if (inside) assertEquals("Alpha at $x,$y", 255, output.getPixel(x, y) ushr 24)
            else assertEquals("Outside mask at $x,$y", original.getPixel(x, y), output.getPixel(x, y))
        }
    }

    @Test fun changingBothSensitiveInteriorsDoesNotChangeSamplingPalettesOrAnyOutputPixel() = runBlocking {
        val first = image("dark", 0)
        val second = image("dark", 1)
        var left: RenderedFrame? = null
        var right: RenderedFrame? = null
        try {
            val p1 = RenderCoordinator.prepare(first, snapshot(first))
            val p2 = RenderCoordinator.prepare(second, snapshot(second))
            assertEquals(p1.sampling, p2.sampling)
            assertEquals(p1.palettes, p2.palettes)
            assertTrue(p1.palettes.values.all { it.field != null })
            left = RenderCoordinator.render(first, p1)
            right = RenderCoordinator.render(second, p2)
            assertArrayEquals(pixels(left.bitmap), pixels(right.bitmap))
            assertCovered(first.bitmap, left.bitmap, listOf(a, b))
        } finally { left?.bitmap?.recycle(); right?.bitmap?.recycle(); first.bitmap.recycle(); second.bitmap.recycle() }
    }

    @Test fun preparedRendererRebuildsExactlyAndRejectsMismatchedMasks() = runBlocking {
        val source = image()
        val prepared = RenderCoordinator.prepare(source, snapshot(source))
        val first = RenderCoordinator.render(source, prepared)
        try {
            val second = (PreparedMosaicRenderer(prepared).render(source, prepared.snapshot.items) as Outcome.Success).value
            try { assertArrayEquals(pixels(first.bitmap), pixels(second)) } finally { second.recycle() }
            val modified = prepared.snapshot.items.map { it.copy(enabled = false) }
            assertTrue(PreparedMosaicRenderer(prepared).render(source, modified) is Outcome.Failure)
        } finally { first.bitmap.recycle(); source.bitmap.recycle() }
    }

    @Test fun sixSyntheticBackgroundFamiliesUseVerifiedGradientOrExplainableFixedFallback() = runBlocking {
        for (kind in listOf("white", "dark", "gradient", "bubble", "dense", "edge")) {
            val source = image(kind)
            val items = if (kind == "edge") listOf(RedactionItem("edge", listOf(ImageRegion(0, 0, 259, 190)), renderSeed = 51)) else listOf(masks[0])
            val prepared = RenderCoordinator.prepare(source, snapshot(source, items))
            val palette = prepared.palettes.values.single()
            when (kind) {
                "white", "dark" -> assertTrue("$kind: $palette", palette.field is BackgroundField.Uniform)
                "gradient" -> assertTrue("$kind: $palette", palette.field is BackgroundField.Linear)
                "bubble", "dense", "edge" -> assertNull("$kind: $palette", palette.field)
            }
            val frame = RenderCoordinator.render(source, prepared)
            try { assertCovered(source.bitmap, frame.bitmap, items.flatMap { it.regions }) }
            finally { frame.bitmap.recycle(); source.bitmap.recycle() }
        }
    }

    @Test fun overlapAndReversedInputOrderKeepOpaqueStablePixelsWithoutLeakingEdges() = runBlocking {
        val source = image()
        val items = listOf(masks[0], RedactionItem("overlap", listOf(ImageRegion(120, 80, 210, 115)), renderSeed = 55))
        val p1 = RenderCoordinator.prepare(source, snapshot(source, items))
        val p2 = RenderCoordinator.prepare(source, snapshot(source, items.reversed()))
        val f1 = RenderCoordinator.render(source, p1)
        val f2 = RenderCoordinator.render(source, p2)
        try {
            assertArrayEquals(pixels(f1.bitmap), pixels(f2.bitmap))
            assertCovered(source.bitmap, f1.bitmap, items.flatMap { it.regions })
            assertEquals(source.bitmap.getPixel(59, 65), f1.bitmap.getPixel(59, 65))
        } finally { f1.bitmap.recycle(); f2.bitmap.recycle(); source.bitmap.recycle() }
    }

    @Test fun analysisAndCellBudgetsUseActualFixedOpaqueOutput() = runBlocking {
        val source = image()
        for (snap in listOf(snapshot(source, complete = false), snapshot(source, config = RenderConfig(maxCells = 1)))) {
            val prepared = RenderCoordinator.prepare(source, snap)
            val frame = RenderCoordinator.render(source, prepared)
            try {
                assertTrue(prepared.palettes.values.all { it.field == null })
                for (item in masks) for (y in item.regions[0].top until item.regions[0].bottom)
                    for (x in item.regions[0].left until item.regions[0].right) assertEquals(item.colorArgb, frame.bitmap.getPixel(x, y))
            } finally { frame.bitmap.recycle() }
        }
        source.bitmap.recycle()
    }

    @Test fun wrongImageSessionCannotReusePreparation() = runBlocking {
        val source = image()
        val prepared = RenderCoordinator.prepare(source, snapshot(source))
        try {
            assertTrue(PreparedMosaicRenderer(prepared).render(source.copy(document = source.document.copy(sessionId = "other")),
                prepared.snapshot.items) is Outcome.Failure)
        } finally { source.bitmap.recycle() }
    }

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun await(check: () -> Boolean) {
        repeat(400) {
            val ready = AtomicBoolean()
            main { ready.set(check()) }
            if (ready.get()) return
            Thread.sleep(25)
        }
        fail("Timed out waiting for current render/export")
    }
    private fun withModel(invalidTargets: Boolean = false, block: (EditorModel, File) -> Unit) {
        val store = ViewModelStore()
        val app = ApplicationProvider.getApplicationContext<Application>()
        val input = File.createTempFile("p5-input", ".png", app.cacheDir)
        val source = image()
        input.outputStream().use { source.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        source.bitmap.recycle()
        lateinit var model: EditorModel
        main {
            model = EditorModel(app, TextRecognizer { Outcome.Success(emptyList()) }, EntityExtractor {
                Outcome.Success(if (invalidTargets) listOf(FieldEntity("outside", "合成目标", null, FieldType.PHONE,
                    null, setOf("ocr"), listOf(ImageRegion(500, 500, 550, 550)), "合成异常", EvidenceStatus.SUPPORTED)) else emptyList())
            },
                RelationResolver { ResolvedRelations(emptyList(), emptyList()) }, CodeRegionDetector { CodeDetection.Success(emptyList()) })
            store.put("editor", model)
            model.open(Uri.fromFile(input))
        }
        try {
            await { model.image != null && !model.busy }
            main { model.recognizeText() }
            await { model.analysisProgress.complete && model.renderReady }
            main { model.edit(masks) }
            await { model.renderReady }
            block(model, input)
        } finally {
            main { model.exportRequest?.let { model.completeExport(it.id, null) }; model.close(); store.clear() }
            input.delete()
        }
    }

    @Test fun modelExportsExactlyTheCurrentPreviewAndKeepsSourceFileAndBitmapUntouched() = withModel { model, input ->
        val before = input.readBytes()
        val original = pixels(model.image!!.bitmap)
        val frame = model.renderedFrame!!
        val expected = pixels(frame.bitmap)
        val file = File.createTempFile("p5-export", ".png", input.parentFile)
        try {
            main { model.requestExport() }
            await { model.exportPrompt != null }
            main {
                assertEquals(frame.key, model.exportPrompt!!.renderKey)
                model.confirmExport(model.exportPrompt!!.id)
                assertEquals(frame.key, model.exportRequest!!.renderKey)
                model.completeExport(model.exportRequest!!.id, Uri.fromFile(file))
            }
            await { !model.busy && model.lastSaved != null }
            val decoded = BitmapFactory.decodeFile(file.path)
            try { assertArrayEquals(expected, pixels(decoded)) } finally { decoded.recycle() }
            assertArrayEquals(before, input.readBytes())
            assertArrayEquals(original, pixels(model.image!!.bitmap))
            assertFalse(frame.bitmap.isRecycled)
        } finally { file.delete() }
    }

    @Test fun undoRestoresSeedAndTextureAndRapidEditsCannotConfirmAnOldRender() = withModel { model, _ ->
        val frame = model.renderedFrame!!
        val before = pixels(frame.bitmap)
        val seeds = model.items.map { it.renderSeed }
        main {
            model.edit(model.items.map { it.copy(regions = it.regions.map { r -> r.copy(bottom = r.bottom - 3) }, userModified = true) })
            model.requestExport()
            model.undo()
        }
        await { model.renderReady }
        main {
            assertNull(model.exportRequest)
            assertNull(model.exportPrompt)
            assertEquals(seeds, model.items.map { it.renderSeed })
            assertNotEquals(frame.key, model.renderedFrame!!.key)
        }
        assertArrayEquals(before, pixels(model.renderedFrame!!.bitmap))
    }

    @Test fun invalidSemanticGeometryCannotBlockManualFixedColorExport() = withModel(invalidTargets = true) { model, input ->
        val file = File.createTempFile("p5-safe-fallback", ".png", input.parentFile)
        try {
            main {
                assertTrue(model.renderReady)
                assertTrue(model.renderedFrame!!.prepared.palettes.values.all { it.field == null })
                model.requestExport()
            }
            await { model.exportPrompt != null }
            main {
                model.confirmExport(model.exportPrompt!!.id)
                model.completeExport(model.exportRequest!!.id, Uri.fromFile(file))
            }
            await { !model.busy && model.lastSaved != null }
            val decoded = BitmapFactory.decodeFile(file.path)
            try { assertEquals(masks[0].colorArgb, decoded.getPixel(a.left, a.top)) }
            finally { decoded.recycle() }
        } finally { file.delete() }
    }
}
