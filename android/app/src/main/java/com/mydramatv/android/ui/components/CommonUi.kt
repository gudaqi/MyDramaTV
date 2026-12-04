package com.mydramatv.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mydramatv.android.ui.theme.LocalAppColors

/**
 * 哔哩哔哩首页式单行融合顶栏：将品牌字「轻影」、轻盈搜索框与日夜/设置快捷入口融在一行，
 * 省出约 44dp 纵向视野，让海报列表打开即现。
 *
 * @param searchValue 当前搜索框文本
 * @param onSearchValueChange 搜索框文本变化回调
 * @param placeholder 搜索提示占位文案
 * @param onSearch 提交搜索回调
 * @param onClear 清空搜索回调
 * @param darkTheme 当前是否为深色模式
 * @param onToggleTheme 切换日夜主题回调
 * @param onOpenSettings 打开设置页回调
 */
@Composable
fun HomeSearchTopBar(
    searchValue: String,
    onSearchValueChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val ext = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ext.barBg)
            .statusBarsPadding()
            .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "轻影",
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            color = ext.accent
        )
        Spacer(Modifier.width(10.dp))
        CapsuleSearchBar(
            value = searchValue,
            onValueChange = onSearchValueChange,
            placeholder = placeholder,
            onSearch = onSearch,
            onClear = onClear,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(4.dp))
        SoftIconButton(onClick = onToggleTheme) {
            Icon(
                imageVector = if (darkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                contentDescription = "切换日夜模式",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp)
            )
        }
        SoftIconButton(onClick = onOpenSettings) {
            Icon(
                imageVector = Icons.Default.Settings,
                contentDescription = "设置",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

/**
 * 轻盈原生的圆角搜索条（对标哔哩哔哩顶栏搜索框手感：36dp 轻巧高度、柔灰底无生硬外框）。
 *
 * @param value 当前输入内容
 * @param onValueChange 输入内容变化回调
 * @param placeholder 未输入时的提示占位文字
 * @param onSearch 触发搜索回调
 * @param onClear 清空输入回调
 * @param modifier 外部布局修饰符
 */
@Composable
fun CapsuleSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalAppColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(ext.inputBg)
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = "搜索",
            tint = ext.textMuted,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    fontSize = 13.sp,
                    color = ext.textMuted,
                    maxLines = 1
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(ext.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClear),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "清空",
                    tint = ext.textMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
            Spacer(Modifier.width(2.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onSearch)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "搜索",
                    color = ext.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * 哔哩哔哩风格下划线页签项，简洁清爽、视觉噪音低，适用于主 Tab、直播分组与影视站点切换。
 *
 * @param text 页签名称
 * @param selected 是否处于当前选中态
 * @param onClick 点击切换回调
 */
@Composable
fun UnderlineTabItem(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val ext = LocalAppColors.current
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 6.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = text,
            fontSize = if (selected) 15.sp else 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) ext.accent else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .width(if (selected) 20.dp else 0.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) ext.accent else ext.barBg)
        )
    }
}

/**
 * 轻柔二次筛选标签（浅粉选中底 + 粉字，未选中柔灰底），用于分类、路线、分集分段选择。
 *
 * @param text 标签文本
 * @param selected 是否处于选中态
 * @param onClick 点击切换回调
 */
@Composable
fun ElegantPillChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val ext = LocalAppColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) ext.softAccentBg else ext.inputBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) ext.accent else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

/**
 * 无边框轻量顶栏图标按钮，触控舒适、视觉干净利落。
 *
 * @param onClick 点击回调
 * @param content 内部图标内容
 */
@Composable
fun SoftIconButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
