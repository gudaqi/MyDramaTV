package com.mydramatv.android.ui.settings

import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mydramatv.android.data.ApiClient
import com.mydramatv.android.data.LocalPrefs
import com.mydramatv.android.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 应用设置页面：清爽原生分组白卡风格，提供深浅主题切换、电视直播 M3U 配置、
 * 外部纯 HTTP 影视订阅导入、本机轻量观看续播记录清理及红果匿名设备维护。
 *
 * @param api 本地 Go 核心 API 客户端
 * @param prefs 本地偏好设置管理器
 * @param darkTheme 当前是否为深色夜间模式
 * @param onToggleDarkTheme 切换深浅模式回调
 * @param liveUrl 当前电视直播 M3U 订阅地址
 * @param onSaveLiveUrl 保存直播源地址回调
 * @param vodSubUrl 当前外部 TVBox 订阅地址
 * @param onSaveVodSubUrl 保存影视订阅地址回调
 * @param onBack 返回上一页回调
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    api: ApiClient,
    prefs: LocalPrefs,
    darkTheme: Boolean,
    onToggleDarkTheme: (Boolean) -> Unit,
    liveUrl: String,
    onSaveLiveUrl: (String) -> Unit,
    vodSubUrl: String,
    onSaveVodSubUrl: (String) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val ext = LocalAppColors.current
    var liveInput by remember(liveUrl) { mutableStateOf(liveUrl) }
    var vodInput by remember(vodSubUrl) { mutableStateOf(vodSubUrl) }
    var statusMsg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var historyCount by remember { mutableIntStateOf(prefs.getRecentHistory().size) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ext.barBg)
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                text = "设置与片源",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = ext.divider)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (statusMsg.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ext.softAccentBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = statusMsg,
                        fontSize = 13.sp,
                        color = ext.accent,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // 外观模式卡片
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("深色夜间模式", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (darkTheme) "已开启护眼深色模式" else "当前为清爽日间浅色",
                            fontSize = 12.sp,
                            color = ext.textMuted
                        )
                    }
                    Switch(
                        checked = darkTheme,
                        onCheckedChange = onToggleDarkTheme,
                        colors = SwitchDefaults.colors(checkedTrackColor = ext.accent)
                    )
                }
            }

            // 本机续播记忆卡片
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("本机续播记录", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "仅在本机轻记最近 20 部进度（当前 $historyCount 条）",
                            fontSize = 12.sp,
                            color = ext.textMuted
                        )
                    }
                    OutlinedButton(
                        enabled = historyCount > 0,
                        onClick = {
                            prefs.clearHistory()
                            historyCount = 0
                            statusMsg = "已清空本机观看续播记录"
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("清空", fontSize = 12.5.sp)
                    }
                }
            }

            // 电视直播源卡片
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("电视直播源（M3U / TXT）", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "纯文本播放列表，安全无插件。可填自家 IPTV 地址，或直接点下方开源社区公开源。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = liveInput,
                        onValueChange = { liveInput = it },
                        placeholder = { Text("粘贴 .m3u / .txt 直播源地址", fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onSaveLiveUrl(liveInput.trim())
                            statusMsg = "电视直播源已保存，返回「直播」页即可生效"
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ext.accent)
                    ) {
                        Text("保存直播源", color = Color.White)
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = ext.divider)
                    Text("开源社区公开源一键填入：", fontSize = 12.sp, color = ext.textMuted)
                    LocalPrefs.PUBLIC_LIVE_PRESETS.forEach { (label, url) ->
                        OutlinedButton(
                            onClick = {
                                liveInput = url
                                onSaveLiveUrl(url)
                                statusMsg = "已选用：$label"
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(label, maxLines = 1, fontSize = 12.5.sp)
                        }
                    }
                }
            }

            // 影视点播订阅卡片
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("影视点播订阅（可选）", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "支持导入纯 HTTP 的 TVBox JSON / T4 订阅，自动过滤不安全的爬虫脚本。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = vodInput,
                        onValueChange = { vodInput = it },
                        placeholder = { Text("粘贴 TVBox 订阅 URL（可选）", fontSize = 13.sp) },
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
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ext.accent)
                    ) {
                        Text("导入影视订阅", color = Color.White)
                    }
                }
            }

            // 红果维护卡片
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("红果短剧维护", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "若短剧偶发限流或无法起播，可点击重置本机匿名设备指纹。",
                        fontSize = 12.sp,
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
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("重置红果匿名设备")
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
