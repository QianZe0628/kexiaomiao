package cn.edu.haust.campusassistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.KeXiaoMiaoTheme
import com.github.takahirom.roborazzi.captureRoboImage

@Composable
internal fun TestPage(dark: Boolean, scale: Float = 1.3f, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
        KeXiaoMiaoTheme(darkTheme = dark) {
            Box(Modifier.fillMaxSize().background(IrisKeepsake.palette.ground)) { content() }
        }
    }
}

internal fun ComposeTestRule.capturePage(name: String) {
    waitForIdle()
    onRoot().captureRoboImage("src/test/snapshots/images/$name.png")
}
