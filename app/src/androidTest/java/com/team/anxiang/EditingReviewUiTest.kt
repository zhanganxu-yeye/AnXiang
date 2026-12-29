package com.team.anxiang

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.geometry.Offset
import androidx.test.platform.app.InstrumentationRegistry
import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import com.team.anxiang.ui.editor.EditorModel
import org.junit.Rule
import org.junit.Test

class EditingReviewUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private fun result() {
        compose.onNodeWithText("情境自动打码").performClick()
        compose.onNodeWithContentDescription("组合线索").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodesWithText("开始自动识别").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("开始自动识别").performClick()
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodesWithText("保护建议 · 已选", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun cancellingPhoneShowsLiveRiskAndSaveWarningWithoutRestoringChoice() {
        result()
        compose.onNodeWithContentDescription("电话号码遮挡开关").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("当前方案：仍有", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("保存图片").performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("保存前请确认").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("返回调整").performClick()
        compose.onNodeWithContentDescription("电话号码遮挡开关").assertIsOff()
        compose.onNodeWithText("撤销").performScrollTo().performClick()
        compose.onNodeWithContentDescription("电话号码遮挡开关").assertIsOn()
        compose.onNodeWithText("调整遮挡").performClick()
        compose.onNodeWithText("编辑图片").assertIsDisplayed()
    }

    @Test fun emptyManualExportCanBeCancelledWithoutDiscardingImage() {
        compose.onNodeWithText("手动打码").performClick()
        compose.onNodeWithContentDescription("示例运单").performScrollTo().performClick()
        compose.onNodeWithText("保存图片").assertIsEnabled().performClick()
        compose.onNodeWithText("保存前请确认").assertIsDisplayed()
        compose.onNodeWithText("未遮挡的 PNG 副本", substring = true).assertExists()
        compose.onNodeWithText("返回调整").performClick()
        compose.onNodeWithText("编辑图片").assertIsDisplayed()
        compose.onNodeWithText("当前方案：仅按所选区域处理", substring = true).assertExists()
        // Exercise the real ActivityResult launcher and its null-result callback.
        compose.onNodeWithText("保存图片").performClick()
        compose.onNodeWithText("仍保存当前方案").performClick()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun waitPackage(predicate: (String) -> Boolean) {
            // Compose's test clock must advance so the launcher's LaunchedEffect can run.
            compose.waitUntil(timeoutMillis = 10_000) {
                val pkg = automation.rootInActiveWindow?.packageName?.toString().orEmpty()
                predicate(pkg)
            }
        }
        waitPackage { it.contains("documentsui") }
        // DocsUI can first navigate out of a folder or hide its keyboard. Its cached
        // accessibility root alone cannot tell when it is safe to send another back.
        val activity = compose.activity
        lateinit var editor: EditorModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            editor = ViewModelProvider(activity)[EditorModel::class.java]
        }
        automation.waitForIdle(500, 5_000)
        var lastBack = 0L
        compose.waitUntil(timeoutMillis = 15_000) {
            var returned = false
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                returned = editor.exportRequest == null || activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            }
            if (!returned && SystemClock.uptimeMillis() - lastBack >= 1_000) {
                automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                lastBack = SystemClock.uptimeMillis()
            }
            returned
        }
        waitPackage { it == "com.team.anxiang" }
        compose.waitUntil(timeoutMillis = 10_000) {
            runCatching { compose.onNodeWithText("编辑图片").assertIsDisplayed() }.isSuccess
        }
        compose.onNodeWithText("编辑图片").assertIsDisplayed()
        compose.onNodeWithText("保存图片").assertIsEnabled()
    }

    @Test fun drawingUndoRedoAndLongPressRemovalKeepExportWarningAccurate() {
        compose.onNodeWithText("手动打码").performClick()
        compose.onNodeWithContentDescription("示例运单").performScrollTo().performClick()
        val canvas = compose.onNodeWithContentDescription("图片编辑区域")
        canvas.performTouchInput { swipe(center - Offset(60f, 60f), center + Offset(60f, 60f), 400) }
        compose.onNodeWithContentDescription("撤销").assertIsEnabled().performClick()
        compose.onNodeWithContentDescription("重做").assertIsEnabled().performClick()
        canvas.performTouchInput { longClick(center) }
        compose.onNodeWithText("保存图片").performClick()
        compose.onNodeWithText("保存前请确认").assertIsDisplayed()
        compose.onNodeWithText("未遮挡的 PNG 副本", substring = true).assertExists()
        compose.onNodeWithText("返回调整").performClick()
        compose.onNodeWithContentDescription("撤销").performClick()
        compose.onNodeWithText("保存图片").performClick()
        compose.onNodeWithText("保存前请确认").assertIsDisplayed()
        compose.onAllNodesWithText("未遮挡的 PNG 副本", substring = true).assertCountEquals(0)
        compose.onNodeWithText("返回调整").performClick()
    }
}
