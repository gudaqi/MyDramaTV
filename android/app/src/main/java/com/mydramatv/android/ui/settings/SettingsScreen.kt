package com.mydramatv.android.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.LocalPrefs
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 应用设置页面，提供主题切换（极净瓷白 / 纯黑黑洞）、电视直播 M3U 订阅配置、
 * 外部 TVBox 订阅导入与红果短剧匿名设备重置。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param darkTheme 当前是否为纯黑黑洞深色主题
 * @param onToggleDarkTheme 切换浅色/深色主题回调
 * @param liveUrl 当前电视直播 M3U 订阅地址
 * @param onSaveLiveUrl 保存电视直播源地址回调
 * @param vodSubUrl 当前外部 TVBox 订阅地址
 * @param onSaveVodSubUrl 保存外部影视订阅地址回调
 * @param onBack 返回上一页回调
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    api: ApiClient,
    darkTheme: Boolean,
    onToggleDarkTheme: (Boolean) -> Unit,
    liveUrl: String,
    onSaveLiveUrl: (String) -> Unit,
    vodSubUrl: String,
    onSaveVodSubUrl: (String) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val extColors = LocalAppColors.current
    var liveInput by remember(liveUrl) { mutableStateOf(liveUrl) }
    var vodInput by remember(vodSubUrl) { mutableStateOf(vodSubUrl) }
    var statusMsg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置与片源管理") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (statusMsg.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = statusMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // 外观主题卡片
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, extColors.cardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("纯黑黑洞深色主题", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (darkTheme) "当前：纯黑黑洞深色" else "当前：极净瓷白浅色",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = darkTheme, onCheckedChange = onToggleDarkTheme)
                }
            }

            // 电视直播源配置卡片
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, extColors.cardBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("电视直播源（M3U / TXT）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "纯文本播放列表，不含可执行代码，安全放心。可填写自家 IPTV 或下方开源社区公开源。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = liveInput,
                        onValueChange = { liveInput = it },
                        placeholder = { Text("粘贴 .m3u / .txt 直播源地址") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onSaveLiveUrl(liveInput.trim())
                            statusMsg = "电视直播源已保存，返回「电视直播」页即可生效"
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("保存直播源")
                    }

                    HorizontalDivider()
                    Text("开源社区公开源快捷填入：", style = MaterialTheme.typography.labelMedium)
                    LocalPrefs.PUBLIC_LIVE_PRESETS.forEach { (label, url) ->
                        OutlinedButton(
                            onClick = {
                                liveInput = url
                                onSaveLiveUrl(url)
                                statusMsg = "已选用：$label"
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(label, maxLines = 1)
                        }
                    }
                }
            }

            // 影视点播 TVBox 订阅导入卡片
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, extColors.cardBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("影视点播订阅（可选）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "支持导入纯 HTTP 的 TVBox JSON / T4 订阅（自动跳过 T3 爬虫脚本以保障本机安全）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = vodInput,
                        onValueChange = { vodInput = it },
                        placeholder = { Text("粘贴 TVBox 订阅 URL（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        enabled = !busy && vodInput.isNotBlank(),
                        onClick = {
                            scope.launch {
                                busy = true
                                statusMsg = "正在拉取并校验影视订阅..."
                                runCatching {
                                    val loaded = api.tvLoadConfig(vodInput.trim())
                                    onSaveVodSubUrl(vodInput.trim())
                                    statusMsg = "导入成功，新增 ${loaded.size} 个安全纯 HTTP 影视站点"
                                }.onFailure { err ->
                                    statusMsg = "导入失败：${err.message}"
                                }
                                busy = false
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("导入影视订阅")
                    }
                }
            }

            // 红果短剧匿名设备维护卡片
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, extColors.cardBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("红果短剧维护", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "如果红果短剧偶尔遇到限流或加载不出视频，可点击下方按钮重新生成本地匿名设备指纹。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            scope.launch {
                                busy = true
                                runCatching {
                                    api.hgResetDevice()
                                    statusMsg = "已重置红果匿名设备身份"
                                }.onFailure { err ->
                                    statusMsg = "重置失败：${err.message}"
                                }
                                busy = false
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("重置红果匿名设备")
                    }
                }
            }
        }
    }
}
