package com.mydramatv.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.mydramatv.tv.data.LiveChannel
import com.mydramatv.tv.ui.theme.TvColors

/**
 * 为电视大屏元素附加遥控器焦点监听与点击/确认键（OK / Enter）触发能力。
 * 说明：Compose 1.7+ 的 clickable 节点内部已内置可聚焦节点与 D-Pad 确认键响应，
 * 将 onFocusChanged 置于 clickable 之前即可避免双焦点节点导致遥控器方向键跳焦问题。
 *
 * @param onFocused 焦点状态变化回调
 * @param onClick 遥控器 OK 键或点击触发回调
 * @return 附加焦点与点击处理的 Modifier
 */
fun Modifier.tvFocusableAction(
    onFocused: (Boolean) -> Unit,
    onClick: () -> Unit
): Modifier = this
    .onFocusChanged { state -> onFocused(state.isFocused) }
    .clickable(onClick = onClick)

/**
 * 顶部与分组筛选胶囊（对齐参考图顶栏与「正在直播」分组胶囊，焦点态呈现电光蓝高亮描边与弹性缩放）。
 *
 * @param label 胶囊显示文案
 * @param selected 是否处于当前选中态
 * @param onClick 选中触发回调
 * @param modifier 外部布局修饰符
 */
@Composable
fun TvFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.07f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "chipScale"
    )
    val bgColor = when {
        selected -> TvColors.AccentBlue
        focused -> TvColors.BgSurfaceElevated
        else -> TvColors.BgChip.copy(alpha = 0.72f)
    }
    val borderColor = when {
        focused -> TvColors.AccentBlueGlow
        selected -> TvColors.AccentBlueBright
        else -> TvColors.BorderSubtle
    }
    val textColor = when {
        selected || focused -> TvColors.TextPrimary
        else -> TvColors.TextSecondary
    }

    Box(
        modifier = modifier
            .zIndex(if (focused) 2f else 0f)
            .scale(scale)
            .clip(RoundedCornerShape(20.dp))
            .background(bgColor)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(20.dp)
            )
            .tvFocusableAction(onFocused = { focused = it }, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 13.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

/**
 * Hero 区与弹窗大屏操作按钮，支持电光蓝渐变主样式与毛玻璃次样式。
 *
 * @param label 按钮文案
 * @param icon 可选前置图标
 * @param primary true 为电光蓝渐变主按钮，false 为深色磨砂玻璃次按钮
 * @param onClick 点击或遥控器确认回调
 * @param modifier 外部布局修饰符
 */
@Composable
fun TvActionButton(
    label: String,
    icon: ImageVector? = null,
    primary: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "btnScale"
    )
    val shape = RoundedCornerShape(24.dp)
    val bgBrush = if (primary) {
        Brush.horizontalGradient(
            colors = if (focused) {
                listOf(Color(0xFF3B82F6), Color(0xFF60A5FA))
            } else {
                listOf(Color(0xFF1D4ED8), Color(0xFF2563EB))
            }
        )
    } else {
        Brush.horizontalGradient(
            colors = if (focused) {
                listOf(Color(0xCC24324B), Color(0xCC1E293B))
            } else {
                listOf(Color(0x99162032), Color(0x99121A2A))
            }
        )
    }

    Row(
        modifier = modifier
            .zIndex(if (focused) 2f else 0f)
            .scale(scale)
            .clip(shape)
            .background(bgBrush)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else if (primary) Color(0x5593C5FD) else TvColors.BorderSubtle,
                shape = shape
            )
            .tvFocusableAction(onFocused = { focused = it }, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text = label,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

/**
 * 首页与各模块分区标题栏（参考图「正在直播」「热播剧集与院线大片」栏位样式）。
 *
 * @param title 分区标题
 * @param actionLabel 可选右侧快捷入口文案（如「进入片库」「查看全部」）
 * @param onActionClick 右侧入口点击回调
 * @param trailingChips 可选紧跟标题后的快捷筛选胶囊区域
 * @param modifier 外部布局修饰符
 */
@Composable
fun TvSectionHeader(
    title: String,
    actionLabel: String = "",
    onActionClick: (() -> Unit)? = null,
    trailingChips: (@Composable RowScope.() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(TvColors.AccentCyan, TvColors.AccentBlue)
                    )
                )
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = title,
            color = TvColors.TextPrimary,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        if (trailingChips != null) {
            Spacer(Modifier.width(16.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = trailingChips
            )
        }
        Spacer(Modifier.weight(1f))
        if (actionLabel.isNotEmpty() && onActionClick != null) {
            var focused by remember { mutableStateOf(false) }
            val scale by animateFloatAsState(
                targetValue = if (focused) 1.06f else 1f,
                label = "actionScale"
            )
            Row(
                modifier = Modifier
                    .scale(scale)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (focused) TvColors.AccentBlue.copy(alpha = 0.28f) else Color.Transparent)
                    .border(
                        width = if (focused) 1.5.dp else 0.dp,
                        color = if (focused) TvColors.BorderFocus else Color.Transparent,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .tvFocusableAction(onFocused = { focused = it }, onClick = onActionClick)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = actionLabel,
                    color = if (focused) TvColors.TextPrimary else TvColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = if (focused) TvColors.AccentBlueGlow else TvColors.TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * 参考图风格的「正在直播」大屏磨砂玻璃频道卡片：
 * 展示真实频道 Logo/首字徽标、频道名、分组名、可用线路数与「直播中」红点标签，
 * 遥控器获焦时呈现电光蓝边框与轻微浮起缩放。
 *
 * @param channel 真实直播频道数据
 * @param isFavorite 是否为本机已收藏频道
 * @param onClick 点击或 OK 键进入全屏播放回调
 * @param modifier 外部布局修饰符
 */
@Composable
fun TvLiveCard(
    channel: LiveChannel,
    isFavorite: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
        label = "liveCardScale"
    )
    val shape = RoundedCornerShape(16.dp)

    Box(
        modifier = modifier
            .zIndex(if (focused) 2f else 0f)
            .scale(scale)
            .width(236.dp)
            .height(108.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = if (focused) {
                        listOf(Color(0xFF1A2942), Color(0xFF131D30))
                    } else {
                        listOf(Color(0xFF141C2B), Color(0xFF101724))
                    }
                )
            )
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) TvColors.BorderFocus else TvColors.BorderSubtle,
                shape = shape
            )
            .tvFocusableAction(onFocused = { focused = it }, onClick = onClick)
            .padding(14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1F2D45)),
                    contentAlignment = Alignment.Center
                ) {
                    if (channel.logo.isNotEmpty()) {
                        AsyncImage(
                            model = channel.logo,
                            contentDescription = channel.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.LiveTv,
                            contentDescription = null,
                            tint = TvColors.AccentCyan,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = channel.name,
                    color = TvColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(TvColors.BadgeHotStart, TvColors.BadgeHotEnd)
                            )
                        )
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "直播中",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val metaParts = buildList {
                    if (channel.group.isNotEmpty()) add(channel.group)
                    if (channel.urls.size > 1) add("${channel.urls.size} 条线路")
                    if (isFavorite) add("已收藏")
                }
                Text(
                    text = metaParts.joinToString(" · "),
                    color = if (focused) TvColors.AccentBlueGlow else TvColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 底部装饰流光条（焦点态高亮电光蓝，常态微弱透明蓝灰）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.08f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (focused) 1f else 0.36f)
                        .fillMaxHeight()
                        .background(
                            Brush.horizontalGradient(
                                listOf(TvColors.AccentBlue, TvColors.AccentCyan)
                            )
                        )
                )
            }
        }
    }
}

/**
 * 参考图风格的竖版影视/短剧大屏海报卡片：
 * 2:3 沉浸封面、左上角动态角标、右下角评分（有真实值才渲染）、底部主标题与副标题，
 * 遥控器获焦时自动浮起缩放并亮起电光蓝发光边框。
 *
 * @param title 影片或短剧标题
 * @param coverUrl 封面图地址
 * @param badgeText 可选左上角角标（如更新集数/状态/排名，为空则隐藏）
 * @param scoreText 可选右下角评分（为空则隐藏）
 * @param subtitleText 可选底部副标题（如年份·地区·分类，为空则隐藏）
 * @param badgeAccentColor 左上角角标高亮背景色
 * @param cardWidth 卡片宽度（默认 156.dp）
 * @param onFocused 可选焦点变化外部监听（例如用于联动预览）
 * @param onClick 点击或 OK 键进入播放回调
 * @param modifier 外部布局修饰符
 */
@Composable
fun TvPosterCard(
    title: String,
    coverUrl: String,
    badgeText: String = "",
    scoreText: String = "",
    subtitleText: String = "",
    badgeAccentColor: Color = TvColors.AccentBlue,
    cardWidth: Dp = 156.dp,
    onFocused: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
        label = "posterScale"
    )
    val posterHeight = cardWidth * 1.42f
    val posterShape = RoundedCornerShape(14.dp)

    Column(
        modifier = modifier
            .zIndex(if (focused) 3f else 0f)
            .scale(scale)
            .width(cardWidth)
            .tvFocusableAction(
                onFocused = {
                    focused = it
                    onFocused?.invoke(it)
                },
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(posterHeight)
                .clip(posterShape)
                .background(TvColors.BgSurface)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) TvColors.BorderFocus else TvColors.BorderSubtle,
                    shape = posterShape
                )
        ) {
            if (coverUrl.isNotEmpty()) {
                AsyncImage(
                    model = coverUrl,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = TvColors.TextMuted,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            // 底部暗角渐层，保证评分与海报边缘质感
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xCC060910))
                        )
                    )
            )

            // 左上角真实角标（仅当有值时显示）
            if (badgeText.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(badgeAccentColor.copy(alpha = 0.92f))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = badgeText,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 右下角真实评分（仅当有值时显示）
            if (scoreText.isNotEmpty() && scoreText != "0" && scoreText != "0.0") {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xAA080C14))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = TvColors.BadgeGold,
                        modifier = Modifier.size(11.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = scoreText,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // 遥控器焦点态中心微透播放标
            if (focused) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(TvColors.AccentBlue.copy(alpha = 0.88f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = title,
            color = if (focused) Color.White else TvColors.TextPrimary,
            fontSize = 14.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        if (subtitleText.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitleText,
                color = if (focused) TvColors.AccentBlueGlow else TvColors.TextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 大屏居中加载指示器。
 *
 * @param message 加载提示文本
 * @param modifier 外部布局修饰符
 */
@Composable
fun TvLoadingView(
    message: String = "正在加载精彩内容...",
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(34.dp),
                strokeWidth = 3.dp,
                color = TvColors.AccentBlueBright
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = message,
                color = TvColors.TextSecondary,
                fontSize = 14.sp
            )
        }
    }
}

/**
 * 大屏居中空状态/引导卡片。
 *
 * @param title 主提示标题
 * @param description 辅助说明文案
 * @param actionLabel 可选操作按钮文案
 * @param onAction 可选操作回调
 * @param modifier 外部布局修饰符
 */
@Composable
fun TvEmptyView(
    title: String,
    description: String = "",
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = TvColors.BgSurface.copy(alpha = 0.85f),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, TvColors.BorderSubtle)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 36.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = title,
                    color = TvColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                if (description.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = description,
                        color = TvColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }
                if (actionLabel.isNotEmpty() && onAction != null) {
                    Spacer(Modifier.height(18.dp))
                    TvActionButton(
                        label = actionLabel,
                        primary = true,
                        onClick = onAction
                    )
                }
            }
        }
    }
}
