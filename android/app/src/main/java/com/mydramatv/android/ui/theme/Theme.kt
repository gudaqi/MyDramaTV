package com.mydramatv.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.mydramatv.android.data.AppMode

// 复刻 MyDouyin 电脑版「纯黑黑洞」与「极净瓷白」双主题色板
private val VoidBackground = Color(0xFF0A0A0C)
private val VoidSurface = Color(0xFF141418)
private val VoidSurfaceVariant = Color(0xFF1E1E24)

private val PorcelainBackground = Color(0xFFF7F8FA)
private val PorcelainSurface = Color(0xFFFFFFFF)
private val PorcelainSurfaceVariant = Color(0xFFEEF0F4)

private val DramaAccent = Color(0xFFF43F5E)   // 红果短剧暖红强调色
private val LiveTvAccent = Color(0xFF2563EB)  // 电视直播靛蓝强调色
private val VodAccent = Color(0xFF6366F1)     // 影视点播紫蓝强调色

/**
 * 根据当前所处的业务模式返回对应的品牌强调色。
 *
 * @param mode 当前应用模式
 * @return 对应模式的强调色 Color
 */
fun accentForMode(mode: AppMode): Color = when (mode) {
    AppMode.DRAMA -> DramaAccent
    AppMode.LIVE_TV -> LiveTvAccent
    AppMode.VOD -> VodAccent
}

/**
 * 应用全局主题容器，复刻 MyDouyin 的极净瓷白浅色与纯黑黑洞深色双主题风格。
 *
 * @param darkTheme true 为纯黑黑洞深色主题，false 为极净瓷白浅色主题
 * @param mode 当前所处模式，用于动态切换主题主强调色
 * @param content 主题包裹的子界面内容
 */
@Composable
fun MyDramaTVTheme(
    darkTheme: Boolean,
    mode: AppMode,
    content: @Composable () -> Unit
) {
    val accent = accentForMode(mode)
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = accent,
            onPrimary = Color.White,
            background = VoidBackground,
            onBackground = Color(0xFFF3F4F6),
            surface = VoidSurface,
            onSurface = Color(0xFFF3F4F6),
            surfaceVariant = VoidSurfaceVariant,
            onSurfaceVariant = Color(0xFFA1A1AA)
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = Color.White,
            background = PorcelainBackground,
            onBackground = Color(0xFF111827),
            surface = PorcelainSurface,
            onSurface = Color(0xFF111827),
            surfaceVariant = PorcelainSurfaceVariant,
            onSurfaceVariant = Color(0xFF6B7280)
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
