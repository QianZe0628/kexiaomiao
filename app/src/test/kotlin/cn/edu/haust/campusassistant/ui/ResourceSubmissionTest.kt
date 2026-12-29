package cn.edu.haust.campusassistant.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.haust.campusassistant.feature.resources.HekehuiUgcSheet
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xhdpi")
class ResourceSubmissionTest {
    @get:Rule val ui = createComposeRule()

    @Test fun compactSheetKeepsActionsReachableAndRequiresConsent() {
        var sent = 0
        ui.setContent {
            TestPage(dark = true) {
                HekehuiUgcSheet(
                    requestCourse = "机械制图", savedContributor = "笔记组",
                    onSubmit = { sent++; Result.failure(IllegalStateException()) },
                    onDismiss = {}, onMessage = {},
                )
            }
        }
        val close = ui.onNodeWithContentDescription("关闭投稿")
        val top = close.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val button = ui.onNodeWithText("提交求资料")
        val anchor = button.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        ui.onNodeWithText("笔记组").performScrollTo().assertIsDisplayed()
        assertEquals(top, close.fetchSemanticsNode().boundsInRoot)
        assertEquals(anchor, button.fetchSemanticsNode().boundsInRoot)
        button.performClick()
        ui.onNodeWithText("请先确认版权与禁传合规声明").assertIsDisplayed()
        ui.assertFullText("复制发群审核", "提交求资料")
        ui.onNode(isDialog()).captureRoboImage("src/test/snapshots/images/resource_submit_dark.png")
        ui.onNodeWithText("贡献资料").performClick()
        ui.onNodeWithText("提交审核").assertIsDisplayed()
        ui.onNodeWithText("网盘分享链接").performScrollTo().assertIsDisplayed()
        ui.runOnIdle { assertEquals(0, sent) }
    }
}
