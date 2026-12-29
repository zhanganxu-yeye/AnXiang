package com.team.anxiang

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.team.anxiang.ui.editor.EditorModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AdaptiveRenderUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private fun main(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    @Test fun resultAndEditorShareFrameAndActiveDraftCannotBeExported() {
        compose.onNodeWithText("情境自动打码").performClick()
        compose.onNodeWithContentDescription("组合线索").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodesWithText("开始自动识别").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("开始自动识别").performClick()
        lateinit var model: EditorModel
        val activity = compose.activity
        main { model = ViewModelProvider(activity)[EditorModel::class.java] }
        compose.waitUntil(timeoutMillis = 30_000) {
            var ready = false
            main { ready = model.decisionResult != null && model.renderReady }
            ready
        }
        val frame = model.renderedFrame!!
        assertTrue(frame.prepared.palettes.values.any { it.field != null })
        compose.onNodeWithText("个使用自适应网格", substring = true).assertExists()
        compose.onNodeWithText("调整遮挡").performClick()
        main { assertSame(frame, model.renderedFrame) }
        val canvas = compose.onNodeWithContentDescription("图片编辑区域")
        canvas.performTouchInput { down(center - Offset(30f, 30f)); moveTo(center + Offset(30f, 30f), 400) }
        main { assertTrue(model.gestureActive) }
        compose.onNodeWithText("保存图片").assertIsNotEnabled()
        canvas.performTouchInput { up() }
        compose.waitUntil(timeoutMillis = 10_000) {
            var ready = false
            main { ready = model.renderReady && model.renderedFrame!!.key != frame.key }
            ready
        }
        compose.onNodeWithText("保存图片").assertIsEnabled()
        main { assertFalse(frame.bitmap.isRecycled) }
    }
}
