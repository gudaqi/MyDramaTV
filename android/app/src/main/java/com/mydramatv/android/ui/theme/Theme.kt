package com.mydramatv.android.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.mydramatv.android.data.AppMode

// 旗舰电光蓝 + 极净浅灰白 / 深邃影院暗夜蓝双主题色板（对齐手机端与 TV 端统一美学）
val BrandBlue = Color(0xFF2563EB)
val BrandBlueDark = Color(0xFF1D4ED8)
val BrandBlueLight = Color(0xFF3B82F6)
val BrandCoralStart = Color(0xFFFF5E3A)
val BrandCoralEnd = Color(0xFFEF4444)
val BrandGold = Color(0xFFF59E0B)

// 兼容旧引用别名，统一映射至新电光蓝主色
val BrandPink = BrandBlue
val BrandPinkDark = BrandBlueDark

private val LightCanvas = Color(0xFFF5F7FA)
private val LightSurface = Color(0xFFFFFFFF)
private val LightInputBg = Color(0xFFEEF2F6)
private val LightTextPrimary = Color(0xFF0F172A)
private val LightTextSecondary = Color(0xFF475569)
private val LightTextMuted = Color(0xFF94A3B8)
private val LightDivider = Color(0xFFE2E8F0)
private val LightSoftAccent = Color(0xFFEFF6FF)

private val DarkCanvas = Color(0xFF090D16)
private val DarkSurface = Color(0xFF131B2B)
private val DarkInputBg = Color(0xFF1C263B)
private val DarkTextPrimary = Color(0xFFF8FAFC)
private val DarkTextSecondary = Color(0xFF94A3B8)
private val DarkTextMuted = Color(0xFF64748B)
private val DarkDivider = Color(0xFF1E293B)
private val DarkSoftAccent = Color(0x332563EB)

/**
 * 扩展语义色板，提供分割线、顶栏/底栏纯色面、输入框轻底与浅蓝选中容器色。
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
        softAccentBg = LightSoftAccent,
        accent = BrandBlue
    )
}

/**
 * 应用全局主题容器：采用电光蓝主色、极净瓷白日间画布与影院暗夜蓝深色画布，
 * 支持状态栏图标颜色随深色 Hero 头图与深浅主题自动适配。
 *
 * @param darkTheme true 为影院暗夜深色模式，false 为极净瓷白日间模式
 * @param mode 当前所处业务模式
 * @param darkSystemBars 系统状态栏图标是否使用浅色文字（深色模式、首页深色头图或全屏播放时为 true）
 * @param content 主题包裹的子界面内容
 */
@Composable
fun MyDramaTVTheme(
    darkTheme: Boolean,
    mode: AppMode = AppMode.HOME,
    darkSystemBars: Boolean = darkTheme,
    content: @Composable () -> Unit
) {
    @Suppress("UNUSED_VARIABLE")
    val unusedMode = mode

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context.findActivity() ?: return@SideEffect
            val window = activity.window
            @Suppress("DEPRECATION")
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
                window.isStatusBarContrastEnforced = false
            }
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkSystemBars
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = BrandBlueLight,
            onPrimary = Color.White,
            secondary = BrandBlue,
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
            primary = BrandBlue,
            onPrimary = Color.White,
            secondary = BrandBlueDark,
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
            softAccentBg = DarkSoftAccent,
            accent = BrandBlueLight
        )
    } else {
        AppExtendedColors(
            isDark = false,
            barBg = LightSurface,
            inputBg = LightInputBg,
            divider = LightDivider,
            textMuted = LightTextMuted,
            softAccentBg = LightSoftAccent,
            accent = BrandBlue
        )
    }

    CompositionLocalProvider(LocalAppColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
