package com.mydramatv.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.mydramatv.android.data.AppMode

// 复刻 MyDouyin 电脑版「纯黑黑洞」与「极净瓷白」双主题高级质感色板
private val VoidBackground = Color(0xFF09090B)
private val VoidSurface = Color(0xFF131317)
private val VoidSurfaceVariant = Color(0xFF1C1C22)

private val PorcelainBackground = Color(0xFFF5F6FA)
private val PorcelainSurface = Color(0xFFFFFFFF)
private val PorcelainSurfaceVariant = Color(0xFFECEEF4)

private val DramaStart = Color(0xFFF43F5E)
private val DramaEnd = Color(0xFFFB7185)

private val LiveTvStart = Color(0xFF2563EB)
private val LiveTvEnd = Color(0xFF38BDF8)

private val VodStart = Color(0xFF6366F1)
private val VodEnd = Color(0xFF8B5CF6)

/**
 * 扩展语义色板，提供极细描边色、氛围渐变与悬浮底栏背景色，增强界面高级质感。
 */
data class AppExtendedColors(
    val isDark: Boolean,
    val cardBorder: Color,
    val navBarBackground: Color,
    val accentStart: Color,
    val accentEnd: Color
) {
    /**
     * 构造当前模式的横向主题渐变画刷，用于高亮胶囊、主按钮与角标。
     *
     * @return 水平线性渐变 Brush
     */
    fun accentBrush(): Brush = Brush.horizontalGradient(listOf(accentStart, accentEnd))
}

val LocalAppColors = staticCompositionLocalOf {
    AppExtendedColors(
        isDark = true,
        cardBorder = Color.White.copy(alpha = 0.08f),
        navBarBackground = Color(0xEE15151B),
        accentStart = DramaStart,
        accentEnd = DramaEnd
    )
}

/**
 * 根据当前业务模式返回起止渐变强调色对。
 *
 * @param mode 当前应用模式
 * @return Pair(起始强调色, 结束强调色)
 */
fun accentGradientForMode(mode: AppMode): Pair<Color, Color> = when (mode) {
    AppMode.DRAMA -> DramaStart to DramaEnd
    AppMode.LIVE_TV -> LiveTvStart to LiveTvEnd
    AppMode.VOD -> VodStart to VodEnd
}

/**
 * 应用全局主题容器，复刻 MyDouyin 电脑版的「极净瓷白」浅色与「纯黑黑洞」深色双主题视觉规范。
 *
 * @param darkTheme true 为纯黑黑洞深色主题，false 为极净瓷白浅色主题
 * @param mode 当前所处模式，用于动态切换主题主强调色与氛围渐变
 * @param content 主题包裹的子界面内容
 */
@Composable
fun MyDramaTVTheme(
    darkTheme: Boolean,
    mode: AppMode,
    content: @Composable () -> Unit
) {
    val (accentStart, accentEnd) = accentGradientForMode(mode)
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = accentStart,
            onPrimary = Color.White,
            secondary = accentEnd,
            background = VoidBackground,
            onBackground = Color(0xFFF4F4F5),
            surface = VoidSurface,
            onSurface = Color(0xFFF4F4F5),
            surfaceVariant = VoidSurfaceVariant,
            onSurfaceVariant = Color(0xFF9CA3AF)
        )
    } else {
        lightColorScheme(
            primary = accentStart,
            onPrimary = Color.White,
            secondary = accentEnd,
            background = PorcelainBackground,
            onBackground = Color(0xFF111827),
            surface = PorcelainSurface,
            onSurface = Color(0xFF111827),
            surfaceVariant = PorcelainSurfaceVariant,
            onSurfaceVariant = Color(0xFF6B7280)
        )
    }

    val extended = AppExtendedColors(
        isDark = darkTheme,
        cardBorder = if (darkTheme) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f),
        navBarBackground = if (darkTheme) Color(0xF015151C) else Color(0xF5FFFFFF),
        accentStart = accentStart,
        accentEnd = accentEnd
    )

    CompositionLocalProvider(LocalAppColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
