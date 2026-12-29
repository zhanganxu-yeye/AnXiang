package com.team.anxiang

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import com.team.anxiang.policy.*
import com.team.anxiang.ui.editor.EditorModel
import com.team.anxiang.ui.samples.QuickSample
import com.team.anxiang.ui.screens.Scene
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class SharePolicyDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private fun raw() = app.assets.open("policies/sharing-v1.json").bufferedReader().use { it.readText() }

    @Test fun readsOneCatalogAndSelectsAllPresetContexts() = runBlocking {
        var loads = 0
        val resolver = JsonSharePolicyResolver { loads++; raw() }
        val selected = listOf(Scene.FAMILY, Scene.MOMENTS, Scene.PUBLIC_SOCIAL).map {
            JsonSharePolicyResolver.decode(resolver.resolve(it.context))
        }
        assertEquals(listOf("family", "moments", "public"), selected.map { it.profile.id })
        assertEquals(1, loads)
        assertTrue(selected.all { it.version == CURRENT_POLICY_VERSION })
        assertFalse(FieldType.NAME in selected.first().profile.mustHide)
        assertTrue(FieldType.NAME in selected.last().profile.mustHide)
        assertFalse(FieldType.AMOUNT in selected.last().profile.mustHide)
        assertTrue(FieldType.AMOUNT in selected.last().profile.preferRetain)
    }

    @Test fun unknownContextUsesGenericButWrongVersionFailsExplicitly() = runBlocking {
        val resolver = JsonSharePolicyResolver { raw() }
        val unknown = ShareContext(null, null, null, ContextSource.UNKNOWN, CURRENT_POLICY_VERSION)
        val selected = JsonSharePolicyResolver.decode(resolver.resolve(unknown))
        assertEquals("generic", selected.profile.id)
        assertTrue(FieldType.ADDRESS in selected.profile.mustHide)
        assertTrue(runCatching { resolver.resolve(unknown.copy(policyVersion = "wrong-version")) }.isFailure)
        val valid = resolver.resolve(unknown)
        assertTrue(runCatching { JsonSharePolicyResolver.decode(valid.copy(version = "wrong-version")) }.isFailure)
    }

    @Test fun rejectsBrokenOrConflictingCatalogs() = runBlocking {
        val wrongSchema = JSONObject(raw()).put("schemaVersion", 999).toString()
        val conflict = JSONObject(raw()).apply { getJSONObject("fallback").getJSONArray("mustHide").put("AMOUNT") }.toString()
        val unknownType = JSONObject(raw()).apply { getJSONObject("fallback").getJSONArray("mustHide").put("NOT_A_TYPE") }.toString()
        val duplicateIds = JSONObject(raw()).apply {
            val first = getJSONArray("profiles").getJSONObject(0)
            put("profiles", JSONArray().put(first).put(JSONObject(first.toString())))
        }.toString()
        for (invalid in listOf("{}", wrongSchema, conflict, unknownType, duplicateIds)) {
            assertTrue(runCatching { JsonSharePolicyResolver { invalid }.resolve(Scene.PUBLIC_SOCIAL.context) }.isFailure)
        }
    }

    @Test fun policySwitchPreservesTheImageOcrFieldsAndRelations() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        lateinit var model: EditorModel
        instrumentation.runOnMainSync { model = EditorModel(app); model.openSample(QuickSample.PARCEL); model.recognizeText() }
        fun await(check: () -> Boolean) {
            repeat(150) {
                val ready = AtomicBoolean()
                instrumentation.runOnMainSync { ready.set(check()) }
                if (ready.get()) return
                Thread.sleep(100)
            }
            fail("Timed out waiting for synthetic image analysis or policy")
        }
        var bitmap: android.graphics.Bitmap? = null
        try {
            await { model.ocrState is WorkState.Finished && model.fields.isNotEmpty() }
            lateinit var previousState: WorkState<List<OcrSpan>>
            lateinit var previousFields: List<FieldEntity>
            lateinit var previousRelations: ResolvedRelations
            instrumentation.runOnMainSync {
                previousState = model.ocrState
                previousFields = model.fields
                previousRelations = model.relations
                bitmap = model.image!!.bitmap
                model.selectPolicy(Scene.PUBLIC_SOCIAL.context)
            }
            await { model.sharePolicy?.profile?.id == "public" && model.assessmentContext == Scene.PUBLIC_SOCIAL.context && model.riskAssessment != null }
            instrumentation.runOnMainSync { model.selectPolicy(Scene.FAMILY.context) }
            await { model.sharePolicy?.profile?.id == "family" && model.assessmentContext == Scene.FAMILY.context && model.riskAssessment != null }
            instrumentation.runOnMainSync {
                val nameId = previousFields.single { it.type == FieldType.NAME }.id
                assertTrue(model.riskAssessment!!.constraints.none { nameId in it.alternatives })
                assertSame(previousState, model.ocrState)
                assertSame(previousFields, model.fields)
                assertSame(previousRelations, model.relations)
                assertSame(bitmap, model.image!!.bitmap)
            }
        } finally {
            instrumentation.runOnMainSync { model.close() }
            bitmap?.recycle()
        }
    }
}
