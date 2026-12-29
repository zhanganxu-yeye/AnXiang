package com.team.anxiang

import android.app.Application
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import com.team.anxiang.ui.editor.EditorModel
import com.team.anxiang.ui.samples.QuickSample
import com.team.anxiang.ui.screens.Scene
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class EditingReviewDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun await(check: () -> Boolean) {
        repeat(200) {
            val ready = AtomicBoolean()
            main { ready.set(check()) }
            if (ready.get()) return
            Thread.sleep(25)
        }
        fail("Timed out waiting for edit/review/export state")
    }
    private fun withModel(analyze: Boolean = true, block: (EditorModel) -> Unit) {
        val store = ViewModelStore()
        lateinit var model: EditorModel
        var bitmap: android.graphics.Bitmap? = null
        main {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val phone = FieldEntity("phone", "合成号码", null, FieldType.PHONE, null, setOf("ocr"),
                listOf(ImageRegion(20, 20, 80, 40)), "合成依据", EvidenceStatus.SUPPORTED)
            model = EditorModel(app, TextRecognizer { Outcome.Success(emptyList()) },
                EntityExtractor { Outcome.Success(listOf(phone)) },
                RelationResolver { ResolvedRelations(emptyList(), emptyList()) },
                com.team.anxiang.detection.CodeRegionDetector { com.team.anxiang.detection.CodeDetection.Success(emptyList()) })
            store.put("editor", model)
            model.openSample(QuickSample.PROFILE)
            bitmap = model.image!!.bitmap
            if (analyze) { model.selectPolicy(Scene.MOMENTS.context); model.recognizeText() }
        }
        try {
            if (analyze) await { model.currentReview != null && !model.reviewBusy && model.decisionResult != null }
            block(model)
        } finally {
            main {
                model.exportRequest?.let { model.completeExport(it.id, null) }
                model.close()
                store.clear()
            }
            bitmap?.recycle()
        }
    }
    private fun reviewed(model: EditorModel, safe: Boolean) = await {
        model.currentReview?.let { it.editRevision == model.editRevision && it.allConstraintsSatisfied == safe } == true
    }

    @Test fun cancellationUndoRedoUpdatesReviewAndKeepsSeedAndRawEvidence() = withModel { model ->
        val seed = model.items.single().renderSeed
        val fields = model.fields
        val ocr = model.ocrState
        main { model.toggleMasks(model.items.map { it.id }.toSet(), false) }
        reviewed(model, false)
        main {
            assertEquals(EditOperation.KEEP, model.overrides.last().operation)
            model.undo()
        }
        reviewed(model, true)
        main {
            assertEquals(seed, model.items.single().renderSeed)
            assertTrue(model.overrides.isEmpty())
            model.redo()
        }
        reviewed(model, false)
        main { assertSame(fields, model.fields); assertSame(ocr, model.ocrState) }
    }

    @Test fun movementAndOnePixelResizeRevealRiskAndManualCoverageCanRepairIt() = withModel { model ->
        val original = model.items.single()
        val r = original.regions.single()
        main { model.edit(listOf(original.copy(regions = listOf(ImageRegion(r.left + 100, r.top, r.right + 100, r.bottom))))) }
        reviewed(model, false)
        main { assertEquals(EditOperation.MOVE, model.overrides.last().operation); model.undo() }
        reviewed(model, true)
        main { model.edit(listOf(original.copy(regions = listOf(r.copy(right = r.right - 1))))) }
        reviewed(model, false)
        main {
            assertEquals(EditOperation.RESIZE, model.overrides.last().operation)
            model.edit(model.items + RedactionItem("manual", listOf(r)))
        }
        reviewed(model, true)
        main { assertTrue(model.items.last().entityIds.isEmpty()); model.undo() }
        reviewed(model, false)
        main { model.redo() }
        reviewed(model, true)
    }

    @Test fun contextSwitchRestoresEachDraftWithoutRerunningOcrOrReenablingCancelledMasks() = withModel { model ->
        val ocr = model.ocrState
        val fields = model.fields
        main { model.toggleMasks(model.items.map { it.id }.toSet(), false) }
        reviewed(model, false)
        val draft = model.items
        main { model.selectPolicy(Scene.FAMILY.context) }
        await { model.assessmentContext == Scene.FAMILY.context && model.currentReview != null }
        main { assertTrue(model.items.all { it.enabled }); model.selectPolicy(Scene.MOMENTS.context) }
        await { model.assessmentContext == Scene.MOMENTS.context && model.currentReview != null }
        reviewed(model, false)
        main {
            assertEquals(draft, model.items)
            assertSame(ocr, model.ocrState)
            assertSame(fields, model.fields)
            assertEquals(Scene.MOMENTS.context, model.overrides.last().context)
        }
    }

    @Test fun furtherEditInvalidatesRiskConfirmationAndStaleConfirmationCannotOpenPicker() = withModel { model ->
        main { model.toggleMasks(model.items.map { it.id }.toSet(), false); model.requestExport() }
        await { model.exportPrompt != null }
        val oldId = model.exportPrompt!!.id
        main { model.undo(); model.confirmExport(oldId) }
        reviewed(model, true)
        main { assertNull(model.exportRequest); assertNull(model.exportPrompt) }
    }

    @Test fun pickerRequestFreezesDraftAndWrongOrCancelledCallbackNeverWrites() = withModel { model ->
        main { model.toggleMasks(model.items.map { it.id }.toSet(), false); model.requestExport() }
        await { model.exportPrompt != null }
        main { model.confirmExport(model.exportPrompt!!.id) }
        val request = model.exportRequest!!
        val app = ApplicationProvider.getApplicationContext<Application>()
        val sentinel = File.createTempFile("export-sentinel", ".png", app.cacheDir)
        sentinel.writeBytes(byteArrayOf(1, 2, 3))
        try {
            main {
                model.edit(emptyList())
                model.selectPolicy(Scene.FAMILY.context)
                assertEquals(request.items, model.items)
                assertEquals(Scene.MOMENTS.context, model.policyContext)
                model.completeExport("stale-request", Uri.fromFile(sentinel))
                assertEquals(request.id, model.exportRequest!!.id)
                model.completeExport(request.id, null)
                assertFalse(model.interactionLocked)
                assertEquals(request.items, model.items)
            }
            assertArrayEquals(byteArrayOf(1, 2, 3), sentinel.readBytes())
        } finally { sentinel.delete() }
    }

    @Test fun confirmedFrozenSnapshotSavesAndDuplicateCallbackIsIgnored() = withModel { model ->
        val app = ApplicationProvider.getApplicationContext<Application>()
        val file = File.createTempFile("p3-redacted", ".png", app.cacheDir)
        val other = File.createTempFile("p3-duplicate", ".png", app.cacheDir)
        other.writeBytes(byteArrayOf(9))
        try {
            main { model.requestExport() }
            await { model.exportRequest != null }
            val request = model.exportRequest!!
            val region = request.items.single().regions.single()
            val expected = model.renderedFrame!!.bitmap.getPixel(region.left, region.top)
            val before = model.image!!.bitmap.getPixel(region.left, region.top)
            main { model.completeExport(request.id, Uri.fromFile(file)) }
            await { !model.busy }
            main {
                assertNotNull(model.lastSaved)
                model.completeExport(request.id, Uri.fromFile(other))
                assertEquals(before, model.image!!.bitmap.getPixel(region.left, region.top))
            }
            val decoded = BitmapFactory.decodeFile(file.path)
            assertNotNull(decoded)
            try { assertEquals(expected, decoded.getPixel(region.left, region.top)) }
            finally { decoded.recycle() }
            assertArrayEquals(byteArrayOf(9), other.readBytes())
        } finally { file.delete(); other.delete() }
    }

    @Test fun emptyManualCopyRequiresConfirmationButCanBeSaved() = withModel(analyze = false) { model ->
        val app = ApplicationProvider.getApplicationContext<Application>()
        val file = File.createTempFile("p3-unredacted", ".png", app.cacheDir)
        try {
            main { model.requestExport() }
            await { model.exportPrompt != null }
            main {
                assertTrue(model.exportPrompt!!.warnings.any { "未遮挡" in it })
                model.confirmExport(model.exportPrompt!!.id)
                model.completeExport(model.exportRequest!!.id, Uri.fromFile(file))
            }
            await { !model.busy }
            main { assertNotNull(model.lastSaved); assertTrue(model.items.isEmpty()) }
            val decoded = BitmapFactory.decodeFile(file.path)
            assertNotNull(decoded)
            decoded.recycle()
        } finally { file.delete() }
    }

    @Test fun rapidEditsAndActiveGestureCannotPublishStaleReviewOrStartExport() = withModel { model ->
        main {
            repeat(10) {
                model.toggleMasks(model.items.map { it.id }.toSet(), false)
                model.toggleMasks(model.items.map { it.id }.toSet(), true)
            }
            model.updateGestureActive(true)
            model.requestExport()
            assertNull(model.exportRequest)
            assertNull(model.exportPrompt)
            model.updateGestureActive(false)
        }
        reviewed(model, true)
    }
}
