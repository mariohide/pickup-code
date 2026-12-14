package app.pickup.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeColorContrastTest {

    @Test
    fun `标准浅色与深色配色已有灰阶分层时保持原色不变`() {
        val light = expressiveLightColorScheme()
        assertEquals(light.onSurfaceVariant, light.ensureSecondaryTextContrast(darkTheme = false).onSurfaceVariant)

        val dark = darkColorScheme()
        assertEquals(dark.onSurfaceVariant, dark.ensureSecondaryTextContrast(darkTheme = true).onSurfaceVariant)
    }

    @Test
    fun `浅色动态配色中次级文字与主文字同色时混出清晰中灰并满足 AA 对比度`() {
        val collapsedLight = expressiveLightColorScheme().copy(
            surface = Color(0xFFFCFCFF),
            surfaceContainerLow = Color(0xFFF1F1F3),
            surfaceContainer = Color(0xFFE4E4E7),
            onSurface = Color(0xFF010102),
            onSurfaceVariant = Color(0xFF010102),
        )

        val fixed = collapsedLight.ensureSecondaryTextContrast(darkTheme = false)

        assertTrue(contrastRatio(fixed.onSurface, fixed.onSurfaceVariant) >= 2.0f)
        assertTrue(contrastRatio(fixed.onSurfaceVariant, fixed.surfaceContainerLow) >= 4.5f)
        assertTrue(contrastRatio(fixed.onSurfaceVariant, fixed.surfaceContainer) >= 4.5f)
    }

    @Test
    fun `深色动态配色中次级文字与主文字同色时混出清晰次灰并满足 AA 对比度`() {
        val collapsedDark = darkColorScheme().copy(
            surface = Color(0xFF121214),
            surfaceContainerLow = Color(0xFF1D1D20),
            onSurface = Color(0xFFFFFFFF),
            onSurfaceVariant = Color(0xFFFFFFFF),
        )

        val fixed = collapsedDark.ensureSecondaryTextContrast(darkTheme = true)

        assertTrue(contrastRatio(fixed.onSurface, fixed.onSurfaceVariant) >= 1.5f)
        assertTrue(contrastRatio(fixed.onSurfaceVariant, fixed.surfaceContainerLow) >= 4.5f)
    }
}
