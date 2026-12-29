package cn.edu.haust.campusassistant.core.designsystem

import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Keep the feature on the base styles so a local copy(fontSize = …) still aligns digits.
private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = weight,
    letterSpacing = 0.sp,
    fontFeatureSettings = "tnum",
)

internal val IrisTypography = Typography(
    displayLarge = type(52, 60, FontWeight.Bold),
    displayMedium = type(44, 52, FontWeight.Bold),
    displaySmall = type(36, 44, FontWeight.Bold),
    headlineLarge = type(32, 40, FontWeight.Bold),
    headlineMedium = type(28, 36, FontWeight.Bold),
    headlineSmall = type(24, 32, FontWeight.SemiBold),
    titleLarge = type(21, 28, FontWeight.SemiBold),
    titleMedium = type(17, 24, FontWeight.SemiBold),
    titleSmall = type(15, 21, FontWeight.SemiBold),
    bodyLarge = type(16, 24),
    bodyMedium = type(14, 21),
    bodySmall = type(13, 19),
    labelLarge = type(14, 20, FontWeight.Medium),
    labelMedium = type(13, 18, FontWeight.Medium),
    labelSmall = type(12, 16, FontWeight.Medium),
)

internal fun contrastRatio(a: Color, b: Color): Float {
    val x = a.luminance()
    val y = b.luminance()
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
}

/** Pick a readable foreground even for user-selected or course-specific accents. */
internal fun Color.readableInk(preferred: Color = Color.White): Color = when {
    contrastRatio(this, preferred) >= 4.5f -> preferred
    luminance() > 0.179f -> Color.Black
    else -> Color.White
}
