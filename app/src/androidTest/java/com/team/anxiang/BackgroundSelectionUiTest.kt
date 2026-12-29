package com.team.anxiang

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class BackgroundSelectionUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun manualBackgroundTapHasUndoRedoAndIncompleteAnalysisUsesPureColor() {
        compose.onNodeWithText("手动打码").performClick()
        compose.onNodeWithContentDescription("示例运单").performScrollTo().performClick()
        val canvas = compose.onNodeWithContentDescription("图片编辑区域")
        canvas.performTouchInput { swipe(center - Offset(40f, 40f), center + Offset(40f, 40f), 400) }
        compose.onNodeWithText("选背景").performClick()
        canvas.performTouchInput { click(center) }
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("恢复自动背景").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("文字或码区域分析不完整，使用固定纯色。").assertExists()
        compose.onNodeWithContentDescription("撤销").performClick()
        compose.onAllNodesWithText("恢复自动背景").assertCountEquals(0)
        compose.onNodeWithContentDescription("重做").performClick()
        compose.onNodeWithText("恢复自动背景").assertExists()
    }
}
