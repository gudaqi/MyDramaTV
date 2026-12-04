package com.mydramatv.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.mydramatv.android.data.AppMode

// 参考主流国产视频 App（哔哩哔哩）的清爽日间 / 柔炭夜间统一色板，摒弃杂乱霓虹渐变
val BrandPink = Color(0xFFFB7299)
val BrandPinkDark = Color(0xFFE85A83)

private val LightCanvas = Color(0xFFF1F2F3)
private val LightSurface = Color(0xFFFFFFFF)
private val LightInputBg = Color(0xFFF1F2F3)
private val LightTextPrimary = Color(0xFF18191C)
private val LightTextSecondary = Color(0xFF61666D)
private val LightTextMuted = Color(0xFF9499A0)
private val LightDivider = Color(0xFFE3E5E7)
private val LightSoftPink = Color(0xFFFFEDF2)

private val DarkCanvas = Color(0xFF17181A)
private val DarkSurface = Color(0xFF222327)
private val DarkInputBg = Color(0xFF2C2E33)
private val DarkTextPrimary = Color(0xFFE7E9EB)
private val DarkTextSecondary = Color(0xFFA2A7AE)
private val DarkTextMuted = Color(0xFF757A82)
private val DarkDivider = Color(0xFF2F3136)
private val DarkSoftPink = Color(0x2EFB7299)

/**
 * 扩展语义色板，提供分割线、顶栏/底栏纯色面、输入框轻底与浅粉选中容器色。
 */
data class AppExtendedColors(
    val isDark: Boolean,
    val barBg: Color,
    val inputBg: Color,
    val divider: Color,
    val textMuted: Color,
    val softAccentBg: Color,
    val accent: Color
)

val LocalAppColors = staticCompositionLocalOf {
    AppExtendedColors(
        isDark = false,
        barBg = LightSurface,
        inputBg = LightInputBg,
        divider = LightDivider,
        textMuted = LightTextMuted,
        softAccentBg = LightSoftPink,
        accent = BrandPink
    )
}

/**
 * 应用全局主题容器：统一使用清爽樱花粉主色与柔灰画布/纯白卡片层级（支持一键切换柔炭深色模式）。
 *
 * @param darkTheme true 为柔炭深色夜间模式，false 为清爽明亮日间模式
 * @param mode 当前所处业务模式（保留参数兼容调用，全应用视觉保持高度统一）
 * @param content 主题包裹的子界面内容
 */
@Composable
fun MyDramaTVTheme(
    darkTheme: Boolean,
    mode: AppMode = AppMode.DRAMA,
    content: @Composable () -> Unit
) {
    @Suppress("UNUSED_VARIABLE")
    val unusedMode = mode

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = BrandPink,
            onPrimary = Color.White,
            secondary = BrandPinkDark,
            background = DarkCanvas,
            onBackground = DarkTextPrimary,
            surface = DarkSurface,
            onSurface = DarkTextPrimary,
            surfaceVariant = DarkInputBg,
            onSurfaceVariant = DarkTextSecondary,
            outline = DarkDivider
        )
    } else {
        lightColorScheme(
            primary = BrandPink,
            onPrimary = Color.White,
            secondary = BrandPinkDark,
            background = LightCanvas,
            onBackground = LightTextPrimary,
            surface = LightSurface,
            onSurface = LightTextPrimary,
            surfaceVariant = LightInputBg,
            onSurfaceVariant = LightTextSecondary,
            outline = LightDivider
        )
    }

    val extended = if (darkTheme) {
        AppExtendedColors(
            isDark = true,
            barBg = DarkSurface,
            inputBg = DarkInputBg,
            divider = DarkDivider,
            textMuted = DarkTextMuted,
            softAccentBg = DarkSoftPink,
            accent = BrandPink
        )
    } else {
        AppExtendedColors(
            isDark = false,
            barBg = LightSurface,
            inputBg = LightInputBg,
            divider = LightDivider,
            textMuted = LightTextMuted,
            softAccentBg = LightSoftPink,
            accent = BrandPink
        )
    }

    CompositionLocalProvider(LocalAppColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
