package com.mydramatv.tv.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mydramatv.tv.data.ApiClient
import com.mydramatv.tv.data.AppUpdater
import com.mydramatv.tv.data.LocalPrefs
import com.mydramatv.tv.data.TvReleaseUpdateInfo
import com.mydramatv.tv.ui.components.TvActionButton
import com.mydramatv.tv.ui.theme.TvColors
import kotlinx.coroutines.launch

/**
 * TV 端设置中心：
 * 包含家庭少儿安全内容过滤状态说明、电视直播源一键预设与自定义配置、TVBox 纯 HTTP 影视订阅导入、红果设备身份重置。
 *
 * @param apiClient 本地 Go 核心服务 API 客户端
 * @param currentLiveUrl 当前已配置的电视直播源地址
 * @param currentVodSubUrl 当前已配置的 TVBox 影视订阅地址
 * @param onSaveLiveUrl 保存并加载新的电视直播源回调
 * @param onImportVodSub 导入并加载外部 TVBox 订阅回调
 */
@Composable
fun TvSettingsScreen(
    apiClient: ApiClient,
    prefs: LocalPrefs,
    currentLiveUrl: String,
    currentVodSubUrl: String,
    onSaveLiveUrl: (String) -> Unit,
    onImportVodSub: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var liveInput by remember(currentLiveUrl) { mutableStateOf(currentLiveUrl) }
    var vodSubInput by remember(currentVodSubUrl) { mutableStateOf(currentVodSubUrl) }
    var githubTokenInput by remember { mutableStateOf(prefs.getGitHubToken()) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var downloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var latestRelease by remember { mutableStateOf<TvReleaseUpdateInfo?>(null) }
    var statusTip by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.BgCanvas),
        contentPadding = PaddingValues(start = 24.dp, end = 28.dp, top = 18.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(key = "settings_title") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "系统设置",
                    color = TvColors.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                if (statusTip.isNotEmpty()) {
                    Spacer(Modifier.width(16.dp))
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = TvColors.BadgeGreen,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = statusTip,
                        color = TvColors.BadgeGreen,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // 1. 家庭少儿安全过滤守护说明
        item(key = "settings_safety") {
            SettingsCard(title = "家庭客厅安全防护（已强制开启）") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = TvColors.BadgeGreen,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "已在核心引擎与客户端双层拦截少儿不宜分类、成人/伦理/福利影视条目及敏感直播分组，并自动跳过不安全的 T3 外部脚本站。",
                        color = TvColors.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 20.sp
                    )
                }
            }
        }

        // 2. 电视直播源配置
        item(key = "settings_live") {
            SettingsCard(title = "电视直播源（M3U / TXT）") {
                OutlinedTextField(
                    value = liveInput,
                    onValueChange = { liveInput = it },
                    singleLine = true,
                    placeholder = {
                        Text("粘贴 M3U 或 TXT 直播源订阅链接", color = TvColors.TextMuted, fontSize = 13.sp)
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TvColors.TextPrimary,
                        unfocusedTextColor = TvColors.TextPrimary,
                        focusedContainerColor = TvColors.BgSurfaceElevated,
                        unfocusedContainerColor = TvColors.BgCanvas,
                        focusedBorderColor = TvColors.BorderFocus,
                        unfocusedBorderColor = TvColors.BorderSubtle
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvActionButton(
                        label = "保存并加载直播源",
                        primary = true,
                        onClick = {
                            onSaveLiveUrl(liveInput.trim())
                            statusTip = "已更新直播源并开始刷新频道"
                        }
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "开源公开直播源一键选用：",
                    color = TvColors.TextSecondary,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LocalPrefs.PUBLIC_LIVE_PRESETS.forEach { (label, url) ->
                        TvActionButton(
                            label = label,
                            icon = Icons.Rounded.AutoAwesome,
                            primary = false,
                            onClick = {
                                liveInput = url
                                onSaveLiveUrl(url)
                                statusTip = "已选用：$label"
                            }
                        )
                    }
                }
            }
        }

        // 3. 影视点播 TVBox 订阅导入
        item(key = "settings_vod") {
            SettingsCard(title = "影视点播扩展订阅（纯 HTTP TVBox 接口）") {
                OutlinedTextField(
                    value = vodSubInput,
                    onValueChange = { vodSubInput = it },
                    singleLine = true,
                    placeholder = {
                        Text("可选：粘贴纯 HTTP TVBox 订阅 JSON 地址", color = TvColors.TextMuted, fontSize = 13.sp)
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TvColors.TextPrimary,
                        unfocusedTextColor = TvColors.TextPrimary,
                        focusedContainerColor = TvColors.BgSurfaceElevated,
                        unfocusedContainerColor = TvColors.BgCanvas,
                        focusedBorderColor = TvColors.BorderFocus,
                        unfocusedBorderColor = TvColors.BorderSubtle
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                TvActionButton(
                    label = "导入并过滤安全片源",
                    icon = Icons.Rounded.CloudDownload,
                    primary = true,
                    onClick = {
                        val trimmed = vodSubInput.trim()
                        if (trimmed.isNotEmpty()) {
                            onImportVodSub(trimmed)
                            statusTip = "正在导入外部订阅并过滤少儿不宜站点..."
                        }
                    }
                )
            }
        }

        // 4. 应用一键更新（直连 GitHub Releases，免 U 盘拷贝）
        item(key = "settings_update") {
            SettingsCard(title = "应用一键更新（直连 GitHub Releases）") {
                Text(
                    text = "无需自建后端接口。若仓库为私有，请填入 GitHub 只读口令（Contents: Read-only），仅保存在电视本机。",
                    color = TvColors.TextSecondary,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = githubTokenInput,
                    onValueChange = { githubTokenInput = it },
                    singleLine = true,
                    placeholder = {
                        Text("可选：粘贴 GitHub 只读 Token（公开仓库可留空）", color = TvColors.TextMuted, fontSize = 13.sp)
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TvColors.TextPrimary,
                        unfocusedTextColor = TvColors.TextPrimary,
                        focusedContainerColor = TvColors.BgSurfaceElevated,
                        unfocusedContainerColor = TvColors.BgCanvas,
                        focusedBorderColor = TvColors.BorderFocus,
                        unfocusedBorderColor = TvColors.BorderSubtle
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvActionButton(
                        label = if (checkingUpdate) "检查中..." else "检查最新 TV 版",
                        icon = Icons.Rounded.SystemUpdate,
                        primary = true,
                        onClick = {
                            if (!checkingUpdate && !downloadingUpdate) {
                                prefs.setGitHubToken(githubTokenInput)
                                scope.launch {
                                    checkingUpdate = true
                                    runCatching {
                                        AppUpdater.checkLatestRelease(token = githubTokenInput)
                                    }.onSuccess { info ->
                                        latestRelease = info
                                        val sizeMb = String.format("%.1f MB", info.assetSizeBytes / (1024.0 * 1024.0))
                                        statusTip = "发现新版：${info.assetName}（$sizeMb）"
                                    }.onFailure { err ->
                                        statusTip = err.message ?: "检查更新失败"
                                    }
                                    checkingUpdate = false
                                }
                            }
                        }
                    )
                    if (latestRelease != null) {
                        TvActionButton(
                            label = if (downloadingUpdate) "下载中 $downloadProgress%" else "立即下载并安装",
                            icon = Icons.Rounded.CloudDownload,
                            primary = false,
                            onClick = {
                                val target = latestRelease ?: return@TvActionButton
                                if (!downloadingUpdate) {
                                    scope.launch {
                                        downloadingUpdate = true
                                        downloadProgress = 0
                                        runCatching {
                                            AppUpdater.downloadAndInstall(
                                                context = context,
                                                info = target,
                                                token = githubTokenInput,
                                                onProgress = { pct -> downloadProgress = pct }
                                            )
                                        }.onFailure { err ->
                                            statusTip = err.message ?: "下载安装失败"
                                        }
                                        downloadingUpdate = false
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }

        // 5. 红果短剧匿名设备重置
        item(key = "settings_hg") {
            SettingsCard(title = "红果短剧协议维护") {
                Text(
                    text = "若红果短剧出现加载缓慢或偶发限流，可一键重置本机匿名设备标识。",
                    color = TvColors.TextSecondary,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(12.dp))
                TvActionButton(
                    label = "重置红果匿名设备",
                    icon = Icons.Rounded.Refresh,
                    primary = false,
                    onClick = {
                        scope.launch {
                            runCatching { apiClient.hgResetDevice() }
                                .onSuccess { statusTip = "已重置红果匿名设备身份" }
                                .onFailure { statusTip = "重置失败：${it.message}" }
                        }
                    }
                )
            }
        }
    }
}

/**
 * 设置页通用深色磨砂卡片容器。
 *
 * @param title 卡片标题
 * @param content 卡片内部布局内容
 */
@Composable
private fun SettingsCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = TvColors.BgSurface.copy(alpha = 0.88f),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, TvColors.BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = title,
                color = TvColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}
