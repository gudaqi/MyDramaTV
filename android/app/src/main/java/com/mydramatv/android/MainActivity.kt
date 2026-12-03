package com.mydramatv.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.mydramatv.android.core.CoreBridge
import com.mydramatv.android.ui.AppRoot
import kotlinx.coroutines.launch

/**
 * Android 手机版主入口 Activity，负责配置 Coil 严格内存/磁盘缓存上限、
 * 启动嵌入的 Go 核心服务并渲染 Compose 界面。
 */
class MainActivity : ComponentActivity() {

    /**
     * 配置全局 Coil 图片加载器：限制内存缓存不超过 15% 可用堆内存、磁盘缓存上限 60 MB 自动 LRU 清理，
     * 确保长时间刷短剧与影视海报时不会出现内存膨胀或硬盘写满。
     */
    private fun configureImageLoader() {
        val loader = ImageLoader.Builder(applicationContext)
            .memoryCache {
                MemoryCache.Builder(applicationContext)
                    .maxSizePercent(0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("poster_cache"))
                    .maxSizeBytes(60L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .respectCacheHeaders(false)
            .build()
        Coil.setImageLoader(loader)
    }

    /**
     * Activity 创建回调：启用全面屏沉浸布局，初始化图片缓存策略并异步启动本地 Go 核心服务。
     *
     * @param savedInstanceState 系统恢复状态包
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureImageLoader()
        setContent {
            var baseUrl by remember { mutableStateOf(CoreBridge.currentBaseUrl()) }
            var bootError by remember { mutableStateOf("") }
            val scope = rememberCoroutineScope()

            LaunchedEffect(Unit) {
                if (baseUrl.isEmpty()) {
                    runCatching {
                        CoreBridge.ensureStarted(applicationContext)
                    }.onSuccess { url ->
                        baseUrl = url
                    }.onFailure { err ->
                        bootError = err.message ?: "启动本地核心服务失败"
                    }
                }
            }

            if (baseUrl.isNotEmpty()) {
                AppRoot(baseUrl = baseUrl)
            } else {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            if (bootError.isNotEmpty()) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(text = bootError, color = MaterialTheme.colorScheme.error)
                                    Spacer(Modifier.height(12.dp))
                                    Button(
                                        onClick = {
                                            bootError = ""
                                            scope.launch {
                                                runCatching { CoreBridge.ensureStarted(applicationContext) }
                                                    .onSuccess { baseUrl = it }
                                                    .onFailure { bootError = it.message ?: "启动失败" }
                                            }
                                        }
                                    ) {
                                        Text("重试启动")
                                    }
                                }
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator()
                                    Spacer(Modifier.height(12.dp))
                                    Text("正在启动本地视频核心...")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Activity 彻底销毁时优雅关闭本机 Go 核心服务，释放端口资源。
     */
    override fun onDestroy() {
        if (isFinishing) {
            CoreBridge.shutdown()
        }
        super.onDestroy()
    }
}
