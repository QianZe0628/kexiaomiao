package cn.edu.haust.campusassistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.haust.campusassistant.core.designsystem.*
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class DesignSystemTest {
    @get:Rule val rule = createComposeRule()

    @Test fun textAndButtonsMeetNormalTextContrast() {
        for (p in listOf(LightIrisPalette, DarkIrisPalette)) {
            val inks = listOf(p.ink, p.body, p.grey, p.faint, p.slate, p.iris, p.hueApricot,
                p.hueNeutral, p.hueTeal, p.hueRose, p.hueBlue)
            for (surface in listOf(p.ground, p.groundTop, p.card, p.chip, p.chipGround)) {
                for (ink in inks) {
                    assertTrue("Insufficient contrast for $ink on $surface", contrastRatio(ink, surface) >= 4.5f)
                }
            }
            assertTrue(contrastRatio(p.iris, LiquidOpticalTokens.segmentFill(p == DarkIrisPalette)) >= 4.5f)
            for (color in inks) assertTrue(contrastRatio(color, color.readableInk()) >= 4.5f)
            for (color in listOf(p.washTop, p.washBottom)) assertTrue(contrastRatio(color, Color.White) >= 4.5f)
        }
        assertEquals(Color.Black, DarkIrisPalette.ground)
        with(IrisTypography) {
            listOf(displayLarge, displayMedium, displaySmall, headlineLarge, headlineMedium, headlineSmall,
                titleLarge, titleMedium, titleSmall, bodyLarge, bodyMedium, bodySmall, labelLarge, labelMedium,
                labelSmall).forEach { assertEquals("tnum", it.fontFeatureSettings) }
        }
    }

    @Test fun edgeSwipeRespectsIntent() {
        assertFalse(shouldDismissPage(0.03f, 9f))
        assertFalse(shouldDismissPage(0.32f, -1.8f))
        assertTrue(shouldDismissPage(0.36f, 0f))
        assertTrue(shouldDismissPage(0.16f, 1.5f))
    }

    @Test fun controlsAndStates() {
        var retries = 0
        rule.setContent {
            var dark by remember { mutableStateOf(false) }
            KeXiaoMiaoTheme(darkTheme = dark) {
                Column(
                    Modifier.fillMaxWidth().background(IrisKeepsake.palette.ground).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LiquidSwitch(dark, { dark = it }, Modifier.semantics { contentDescription = "深色模式" })
                    LiquidSegmentedControl(listOf("本周", "下周"), 0, {})
                    IrisLoadingState("正在同步课表…")
                    IrisEmptyState("今天没有课", "明天 08:00 上课")
                    IrisRetryCard("同步未完成", { retries++ }, detail = "已保留上次同步的课表")
                }
            }
        }
        val toggle = rule.onNodeWithContentDescription("深色模式")
        toggle.assertIsOff()
        rule.onRoot().captureRoboImage("src/test/snapshots/images/design_light.png")
        toggle.performClick().assertIsOn()
        rule.onNodeWithText("重试").performClick()
        rule.runOnIdle { assertEquals(1, retries) }
        rule.onRoot().captureRoboImage("src/test/snapshots/images/design_dark.png")
    }
}
