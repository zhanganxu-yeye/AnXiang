package com.team.anxiang

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class DecisionUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun realDecisionResultShowsStatusAndCanEnterEditor() {
        compose.onNodeWithText("情境自动打码").performClick()
        compose.onNodeWithContentDescription("组合线索").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodesWithText("开始自动识别").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("开始自动识别").performClick()
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodesWithText("保护建议 · 已选", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("初始信息损失代价", substring = true).assertExists()
        compose.onNodeWithText("以上状态仅对应初始建议", substring = true).assertExists()
        compose.onNodeWithText("调整遮挡").performClick()
        compose.onNodeWithText("编辑图片").assertIsDisplayed()
        compose.onNodeWithText("保存图片").assertIsEnabled()
    }
}
