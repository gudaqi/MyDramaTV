package com.mydramatv.tv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 影院级暗夜蓝黑大屏调色板，对齐参考图视觉语言并进行层次感与通透度升级。
 */
object TvColors {
    val BgCanvas = Color(0xFF080C14)          // 主画布深邃蓝黑底
    val BgRail = Color(0xFF0C121E)            // 左侧导航栏底色
    val BgSurface = Color(0xFF131B2B)         // 磨砂卡片默认底色
    val BgSurfaceElevated = Color(0xFF1A253A) // 焦点态/浮层表面色
    val BgGlass = Color(0xCC111827)           // 半透明毛玻璃遮罩底色
    val BgChip = Color(0xFF182235)            // 未选中胶囊底色

    val AccentBlue = Color(0xFF2563EB)        // 主电光蓝（按钮/选中胶囊）
    val AccentBlueBright = Color(0xFF3B82F6)  // 高亮焦点边框电光蓝
    val AccentBlueGlow = Color(0xFF60A5FA)    // 冰蓝辉光与次高亮
    val AccentCyan = Color(0xFF38BDF8)        // 独播/清晰度冰蓝标签

    val BadgeHotStart = Color(0xFFFF5E3A)     // 热播/直播中珊瑚橙红起点
    val BadgeHotEnd = Color(0xFFEF4444)       // 热播/直播中珊瑚橙红终点
    val BadgeGold = Color(0xFFF59E0B)         // 评分/口碑琥珀金
    val BadgeGreen = Color(0xFF10B981)        // 安全过滤/在线状态翡翠绿

    val TextPrimary = Color(0xFFF8FAFC)       // 一级主标题纯白微冷
    val TextSecondary = Color(0xFF94A3B8)     // 二级描述/元数据灰蓝
    val TextMuted = Color(0xFF64748B)         // 三级辅助提示文字

    val BorderSubtle = Color(0x18FFFFFF)      // 卡片常态极细高光描边
    val BorderFocus = Color(0xFF4F8BFF)       // 遥控器焦点态电光蓝描边
    val Divider = Color(0x14FFFFFF)           // 左侧栏与区域极细分割线
}

private val TvDarkColorScheme = darkColorScheme(
    primary = TvColors.AccentBlue,
    onPrimary = Color.White,
    secondary = TvColors.AccentCyan,
    onSecondary = Color.White,
    background = TvColors.BgCanvas,
    onBackground = TvColors.TextPrimary,
    surface = TvColors.BgSurface,
    onSurface = TvColors.TextPrimary,
    surfaceVariant = TvColors.BgSurfaceElevated,
    onSurfaceVariant = TvColors.TextSecondary,
    error = TvColors.BadgeHotEnd
)

private val TvTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 34.sp,
        lineHeight = 42.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Bold
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    )
)

/**
 * 拾光 TV 全局影院深色主题包装器。
 *
 * @param content 子级可组合界面树
 */
@Composable
fun MyDramaTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TvDarkColorScheme,
        typography = TvTypography,
        content = content
    )
}
