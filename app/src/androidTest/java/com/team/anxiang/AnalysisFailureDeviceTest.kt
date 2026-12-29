package com.team.anxiang

import android.app.Application
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.team.anxiang.data.*
import com.team.anxiang.ui.editor.EditorModel
import com.team.anxiang.ui.samples.QuickSample
import com.team.anxiang.ui.screens.Scene
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class AnalysisFailureDeviceTest {
    @Test fun extractionFailureDoesNotPublishEmptyAssessmentAndCanRetry() {
        exerciseFailure(failRelations = false)
    }

    @Test fun relationFailureDoesNotPublishEmptyAssessmentAndCanRetry() {
        exerciseFailure(failRelations = true)
    }

    private fun exerciseFailure(failRelations: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val failFirst = AtomicBoolean(true)
        val store = ViewModelStore()
        lateinit var model: EditorModel
        var bitmap: android.graphics.Bitmap? = null
        instrumentation.runOnMainSync {
            val app = ApplicationProvider.getApplicationContext<Application>()
            model = EditorModel(app, TextRecognizer { Outcome.Success(emptyList()) },
                EntityExtractor {
                    if (!failRelations && failFirst.getAndSet(false)) Outcome.Failure(ProcessingError.EXTRACT)
                    else Outcome.Success(emptyList())
                }, RelationResolver {
                    if (failRelations && failFirst.getAndSet(false)) error("Synthetic relation failure")
                    ResolvedRelations(emptyList(), emptyList())
                }, com.team.anxiang.detection.CodeRegionDetector { com.team.anxiang.detection.CodeDetection.Success(emptyList()) })
            store.put("editor", model)
            model.openSample(QuickSample.PROFILE)
            bitmap = model.image!!.bitmap
            model.selectPolicy(Scene.MOMENTS.context)
            model.recognizeText()
        }
        fun await(check: () -> Boolean) {
            repeat(100) {
                val ready = AtomicBoolean()
                instrumentation.runOnMainSync { ready.set(check()) }
                if (ready.get()) return
                Thread.sleep(50)
            }
            fail("Timed out waiting for analysis state")
        }
        try {
            await { model.ocrState is WorkState.Finished && model.sharePolicy != null }
            instrumentation.runOnMainSync {
                assertTrue((model.ocrState as WorkState.Finished).outcome is Outcome.Failure)
                assertFalse(model.analysisProgress.complete)
                assertEquals(StepStatus.SUCCESS, model.analysisProgress.ocr)
                assertTrue(model.analysisError.isNotBlank())
                assertTrue(model.fields.isEmpty())
                assertNull(model.riskAssessment)
                model.recognizeText()
            }
            await { model.analysisProgress.complete && model.riskAssessment != null }
            instrumentation.runOnMainSync {
                assertTrue(model.analysisError.isEmpty())
                assertTrue(model.fields.isEmpty())
                assertTrue(model.riskAssessment!!.constraints.isEmpty())
            }
        } finally {
            instrumentation.runOnMainSync { model.close(); store.clear() }
            bitmap?.recycle()
        }
    }
}
