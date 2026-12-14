package app.pickup.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext

/**
 * 主题跟随设备：深浅色跟随系统设置；Android 12 起取壁纸动态配色，更早的系统用 M3 基线配色。
 */
@Composable
fun PickupTheme(content: @Composable () -> Unit) {
    val darkTheme = isSystemInDarkTheme()
    val baseScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> expressiveLightColorScheme()
    }
    MaterialExpressiveTheme(
        colorScheme = baseScheme.ensureSecondaryTextContrast(darkTheme),
        content = content,
    )
}

/**
 * 部分 OEM 系统在未启用壁纸调色板时，会将动态配色的 onSurfaceVariant 与 onSurface 映射到同一色值，
 * 导致主次文字失去灰阶层次。两者对比度过近时，按页面底色混出柔和中灰（浅/深色均保持 WCAG AA 可读性）。
 */
internal fun ColorScheme.ensureSecondaryTextContrast(darkTheme: Boolean): ColorScheme {
    if (contrastRatio(onSurface, onSurfaceVariant) >= MIN_PRIMARY_SECONDARY_RATIO) {
        return this
    }
    val blendFraction = if (darkTheme) DARK_SECONDARY_BLEND else LIGHT_SECONDARY_BLEND
    return copy(onSurfaceVariant = lerp(onSurface, surface, blendFraction))
}

internal fun contrastRatio(first: Color, second: Color): Float {
    val l1 = first.luminance()
    val l2 = second.luminance()
    return (maxOf(l1, l2) + 0.05f) / (minOf(l1, l2) + 0.05f)
}

private const val MIN_PRIMARY_SECONDARY_RATIO = 1.2f
private const val LIGHT_SECONDARY_BLEND = 0.35f
private const val DARK_SECONDARY_BLEND = 0.28f
