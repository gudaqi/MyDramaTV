package com.mydramatv.android.ui.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.AppUpdater
import com.mydramatv.android.data.LocalPrefs
import com.mydramatv.android.data.ReleaseUpdateInfo
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 分组卡片式「设置与偏好」页面，遵循清爽的国产旗舰应用规范：
 * - 外观与显示（日/夜模式一键切换）
 * - 播放源订阅（电视直播 M3U 地址 + 预设一键填入、TVBox 影视订阅弹窗编辑）
 * - 数据与维护（本地续播记忆条数展示与一键清理、红果游客设备重置）
 *
 * @param api Go 内核 HTTP API 客户端
 * @param prefs 本地偏好与观看记录存储
 * @param darkTheme 当前是否处于深色模式
 * @param liveUrl 当前配置的直播源地址
 * @param vodSubUrl 当前配置的影视点播订阅地址
 * @param onToggleTheme 切换日夜主题回调
 * @param onSaveLiveUrl 保存直播源地址回调
 * @param onSaveVodSubUrl 保存影视点播订阅地址回调
 * @param onVodConfigReloaded 影视订阅重新加载成功后通知外部刷新站点列表
 * @param onBack 返回上一页回调
 */
@Composable
fun SettingsScreen(
    api: ApiClient,
    prefs: LocalPrefs,
    darkTheme: Boolean,
    liveUrl: String,
    vodSubUrl: String,
    onToggleTheme: () -> Unit,
    onSaveLiveUrl: (String) -> Unit,
    onSaveVodSubUrl: (String) -> Unit,
    onVodConfigReloaded: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current

    var historyCount by remember { mutableIntStateOf(prefs.getRecentHistory(null).size) }
    var showLiveDialog by remember { mutableStateOf(false) }
    var showVodDialog by remember { mutableStateOf(false) }
    var showTokenDialog by remember { mutableStateOf(false) }
    var githubToken by remember { mutableStateOf(prefs.getGitHubToken()) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var downloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var latestRelease by remember { mutableStateOf<ReleaseUpdateInfo?>(null) }
    var updateStatusText by remember { mutableStateOf("") }
    var resettingDevice by remember { mutableStateOf(false) }
    var savingVod by remember { mutableStateOf(false) }

    val appVersion = remember(context) {
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        }.getOrDefault("")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 顶栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ext.barBg)
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = "设置与偏好",
                fontSize = 16.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        HorizontalDivider(color = ext.divider, thickness = 0.5.dp)

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // 分组 1：外观与体验
            item {
                SettingsGroupCard(title = "外观与显示") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleTheme() }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SettingsIconBadge(
                            icon = Icons.Default.Brightness6,
                            tint = ext.accent,
                            bg = ext.softAccentBg
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "柔炭深色模式",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (darkTheme) "已开启暗色护眼外观" else "当前为清爽明亮日间外观",
                                fontSize = 11.5.sp,
                                color = ext.textMuted
                            )
                        }
                        Switch(
                            checked = darkTheme,
                            onCheckedChange = { onToggleTheme() }
                        )
                    }
                }
            }

            // 分组 2：内容源配置
            item {
                SettingsGroupCard(title = "播放源订阅") {
                    val liveLabel = LocalPrefs.PUBLIC_LIVE_PRESETS.firstOrNull { it.second == liveUrl }?.first
                        ?: liveUrl.ifEmpty { "未配置直播源" }
                    SettingsActionRow(
                        icon = Icons.Default.LiveTv,
                        iconTint = Color(0xFF0EA5E9),
                        iconBg = Color(0x1A0EA5E9),
                        title = "电视直播 M3U 订阅",
                        subtitle = liveLabel,
                        onClick = { showLiveDialog = true }
                    )
                    HorizontalDivider(
                        color = ext.divider,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(start = 56.dp)
                    )
                    SettingsActionRow(
                        icon = Icons.Default.Movie,
                        iconTint = Color(0xFF8B5CF6),
                        iconBg = Color(0x1A8B5CF6),
                        title = "影视 TVBox 聚合订阅",
                        subtitle = vodSubUrl.ifEmpty { "默认内置多站聚合片库（点击可自定义订阅）" },
                        onClick = { showVodDialog = true }
                    )
                }
            }

            // 分组 3：数据与维护
            item {
                SettingsGroupCard(title = "数据与维护") {
                    SettingsActionRow(
                        icon = Icons.Default.DeleteSweep,
                        iconTint = Color(0xFFF97316),
                        iconBg = Color(0x1AF97316),
                        title = "清空本地续播记录",
                        subtitle = if (historyCount > 0) "已保存 $historyCount 条剧集/影视秒级进度" else "暂无观看记录",
                        onClick = {
                            prefs.clearHistory()
                            historyCount = 0
                            Toast.makeText(context, "已清空本地观看记录", Toast.LENGTH_SHORT).show()
                        }
                    )
                    HorizontalDivider(
                        color = ext.divider,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(start = 56.dp)
                    )
                    SettingsActionRow(
                        icon = Icons.Default.Refresh,
                        iconTint = Color(0xFF10B981),
                        iconBg = Color(0x1A10B981),
                        title = "重置红果短剧游客身份",
                        subtitle = if (resettingDevice) "正在重新注册设备凭证..." else "当短剧拉流提示限流或异常时点击刷新",
                        onClick = {
                            if (!resettingDevice) {
                                resettingDevice = true
                                scope.launch {
                                    runCatching { api.hgResetDevice() }
                                        .onSuccess {
                                            Toast.makeText(context, "游客设备身份已重新生成", Toast.LENGTH_SHORT).show()
                                        }
                                        .onFailure { err ->
                                            Toast.makeText(context, err.message ?: "重置失败", Toast.LENGTH_SHORT).show()
                                        }
                                    resettingDevice = false
                                }
                            }
                        }
                    )
                }
            }

            // 分组 4：应用更新（免自建后端，直连 GitHub Releases）
            item {
                SettingsGroupCard(title = "应用更新") {
                    SettingsActionRow(
                        icon = Icons.Default.SystemUpdate,
                        iconTint = ext.accent,
                        iconBg = ext.softAccentBg,
                        title = "检查最新安装包",
                        subtitle = when {
                            downloadingUpdate -> "正在下载安装包：$downloadProgress%"
                            checkingUpdate -> "正在连接 GitHub 检查最新版本..."
                            updateStatusText.isNotEmpty() -> updateStatusText
                            else -> "直连 GitHub Releases，免浏览器与 U 盘一键覆盖安装"
                        },
                        onClick = {
                            if (!checkingUpdate && !downloadingUpdate) {
                                scope.launch {
                                    checkingUpdate = true
                                    updateStatusText = ""
                                    runCatching {
                                        AppUpdater.checkLatestRelease(token = githubToken)
                                    }.onSuccess { info ->
                                        latestRelease = info
                                        val sizeMb = String.format("%.1f MB", info.assetSizeBytes / (1024.0 * 1024.0))
                                        updateStatusText = "发现安装包：${info.assetName}（$sizeMb）"
                                    }.onFailure { err ->
                                        updateStatusText = err.message ?: "检查更新失败"
                                    }
                                    checkingUpdate = false
                                }
                            }
                        }
                    )

                    if (latestRelease != null) {
                        HorizontalDivider(color = ext.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 52.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = latestRelease!!.releaseName.ifEmpty { latestRelease!!.assetName },
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (latestRelease!!.publishedAt.isNotEmpty()) {
                                    Text(
                                        text = "发布时间：${latestRelease!!.publishedAt.replace("T", " ").removeSuffix("Z")}",
                                        fontSize = 11.5.sp,
                                        color = ext.textMuted
                                    )
                                }
                            }
                            Button(
                                enabled = !downloadingUpdate,
                                onClick = {
                                    val target = latestRelease ?: return@Button
                                    scope.launch {
                                        downloadingUpdate = true
                                        downloadProgress = 0
                                        runCatching {
                                            AppUpdater.downloadAndInstall(
                                                context = context,
                                                info = target,
                                                token = githubToken,
                                                onProgress = { pct -> downloadProgress = pct }
                                            )
                                        }.onFailure { err ->
                                            updateStatusText = err.message ?: "下载失败"
                                            Toast.makeText(context, updateStatusText, Toast.LENGTH_LONG).show()
                                        }
                                        downloadingUpdate = false
                                    }
                                },
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Text(if (downloadingUpdate) "$downloadProgress%" else "立即安装", fontSize = 12.sp)
                            }
                        }
                    }

                    HorizontalDivider(color = ext.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 52.dp))

                    SettingsActionRow(
                        icon = Icons.Default.VpnKey,
                        iconTint = Color(0xFF0EA5E9),
                        iconBg = Color(0x180EA5E9),
                        title = "GitHub 更新口令（私有仓库必填）",
                        subtitle = if (githubToken.isNotEmpty()) "已配置只读口令（仅存本机）" else "未配置（公开仓库可留空，私有仓库请填入只读 Token）",
                        onClick = { showTokenDialog = true }
                    )
                }
            }

            // 分组 5：关于
            item {
                SettingsGroupCard(title = "关于") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SettingsIconBadge(
                            icon = Icons.Default.Info,
                            tint = ext.textMuted,
                            bg = ext.inputBg
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val verText = if (appVersion.isNotEmpty()) "v$appVersion" else ""
                            Text(
                                text = "拾光 $verText".trim(),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "内嵌 Go 媒体加速核心 + Media3 硬解引擎",
                                fontSize = 11.5.sp,
                                color = ext.textMuted
                            )
                        }
                    }
                }
            }
        }
    }

    // GitHub 只读更新口令配置弹窗
    if (showTokenDialog) {
        var tokenDraft by remember(githubToken) { mutableStateOf(githubToken) }
        AlertDialog(
            onDismissRequest = { showTokenDialog = false },
            title = { Text("配置 GitHub 更新口令", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "私有仓库检查更新需填入 Fine-grained Token（仅勾选 Contents: Read-only 权限即可），口令仅保存在本机。",
                        fontSize = 12.sp,
                        color = ext.textMuted
                    )
                    OutlinedTextField(
                        value = tokenDraft,
                        onValueChange = { tokenDraft = it },
                        label = { Text("GitHub 只读 Token") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        githubToken = tokenDraft.trim()
                        prefs.setGitHubToken(githubToken)
                        showTokenDialog = false
                        Toast.makeText(context, "更新口令已保存", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showTokenDialog = false }) { Text("取消") }
            }
        )
    }

    // 直播源编辑弹窗
    if (showLiveDialog) {
        var draft by remember(liveUrl) { mutableStateOf(liveUrl) }
        AlertDialog(
            onDismissRequest = { showLiveDialog = false },
            title = { Text("配置电视直播源", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("M3U / TXT 订阅地址") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("常用公开直播源（点击填入）：", fontSize = 12.sp, color = ext.textMuted)
                    LocalPrefs.PUBLIC_LIVE_PRESETS.forEach { (label, url) ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (draft == url) ext.softAccentBg else ext.inputBg,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { draft = url }
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                color = if (draft == url) ext.accent else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveLiveUrl(draft.trim())
                        showLiveDialog = false
                        Toast.makeText(context, "直播源已更新", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showLiveDialog = false }) { Text("取消") }
            }
        )
    }

    // TVBox 影视订阅编辑弹窗
    if (showVodDialog) {
        var draft by remember(vodSubUrl) { mutableStateOf(vodSubUrl) }
        AlertDialog(
            onDismissRequest = { if (!savingVod) showVodDialog = false },
            title = { Text("配置影视点播订阅", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("TVBox 配置接口地址（留空使用内置站）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "提示：支持标准 TVBox JSON 接口地址，清空保存即可切回默认内置聚合源。",
                        fontSize = 11.5.sp,
                        color = ext.textMuted
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !savingVod,
                    onClick = {
                        val target = draft.trim()
                        savingVod = true
                        scope.launch {
                            runCatching {
                                if (target.isNotEmpty()) {
                                    api.tvLoadConfig(target)
                                }
                                onSaveVodSubUrl(target)
                                onVodConfigReloaded()
                            }.onSuccess {
                                showVodDialog = false
                                Toast.makeText(context, "影视订阅已保存并生效", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "订阅解析失败", Toast.LENGTH_SHORT).show()
                            }
                            savingVod = false
                        }
                    }
                ) { Text(if (savingVod) "校验中..." else "保存并应用") }
            },
            dismissButton = {
                TextButton(
                    enabled = !savingVod,
                    onClick = { showVodDialog = false }
                ) { Text("取消") }
            }
        )
    }
}

/**
 * 分组卡片容器：带小号分类标题与圆角边框卡面。
 *
 * @param title 分组小标题
 * @param content 分组内设置项列表内容
 */
@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = LocalAppColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = ext.textMuted,
            modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)
        )
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(0.5.dp, ext.divider, RoundedCornerShape(14.dp))
                .clip(RoundedCornerShape(14.dp))
        ) {
            Column(content = content)
        }
    }
}

/**
 * 标准设置操作行：圆角图标徽章 + 主副文案 + 右向箭头。
 */
@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val ext = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingsIconBadge(icon = icon, tint = iconTint, bg = iconBg)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    color = ext.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = ext.textMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * 32dp 柔和底色图标容器，提升分组设置项视觉辨识度。
 */
@Composable
private fun SettingsIconBadge(
    icon: ImageVector,
    tint: Color,
    bg: Color
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}
