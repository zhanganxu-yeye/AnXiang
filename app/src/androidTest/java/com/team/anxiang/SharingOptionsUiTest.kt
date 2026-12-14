package com.team.anxiang

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.team.anxiang.policy.CURRENT_POLICY_VERSION
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharingOptionsUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun platformChangesResetAudienceAndRouteToTheCorrectPolicy() {
        compose.onNodeWithText("情境自动打码").performTouchInput { click() }
        compose.onNodeWithContentDescription("示例运单").performTouchInput { click() }
        compose.onNodeWithText("分享平台：微信").assertIsDisplayed().performClick()
        compose.onNodeWithText("淘宝").performClick()
        compose.onNodeWithText("分享对象：未知对象").assertIsDisplayed().performClick()
        compose.onNodeWithText("店家").performClick()
        compose.onNodeWithText("当前情境：淘宝 / 店家 / 私聊").assertIsDisplayed()
        compose.waitUntil(timeoutMillis = 20000) {
            compose.onAllNodesWithText("通用保护 · $CURRENT_POLICY_VERSION", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("分享平台：淘宝").performClick()
        compose.onNodeWithText("小红书").performClick()
        compose.onNodeWithText("分享对象：未知对象").assertIsDisplayed().performClick()
        compose.onNodeWithText("公开发布").performClick()
        compose.onNodeWithText("当前情境：小红书 / 公众 / 公开").assertIsDisplayed()
        compose.waitUntil(timeoutMillis = 20000) {
            compose.onAllNodesWithText("公开分享 · $CURRENT_POLICY_VERSION", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
