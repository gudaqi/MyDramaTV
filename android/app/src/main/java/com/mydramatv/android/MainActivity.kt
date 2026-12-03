package com.mydramatv.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.mydramatv.android.core.CoreBridge
import com.mydramatv.android.ui.AppRoot
import kotlinx.coroutines.launch

/**
 * 「轻影」Android 手机版主入口 Activity，负责配置严格的图片内存/磁盘缓存上限、
 * 启动嵌入式本地视频核心服务并渲染主界面。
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
                DiskCache.Builder(applicationContext)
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
     * Activity 创建回调：启用全面屏沉浸布局，初始化图片缓存策略并异步启动本地视频服务。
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
                        bootError = err.message ?: "启动失败，请重试"
                    }
                }
            }

            if (baseUrl.isNotEmpty()) {
                AppRoot(baseUrl = baseUrl)
            } else {
                BrandSplashView(
                    errorMsg = bootError,
                    onRetry = {
                        bootError = ""
                        scope.launch {
                            runCatching { CoreBridge.ensureStarted(applicationContext) }
                                .onSuccess { baseUrl = it }
                                .onFailure { bootError = it.message ?: "启动失败，请重试" }
                        }
                    }
                )
            }
        }
    }

    /**
     * Activity 彻底销毁时优雅关闭本地服务，释放端口与内存资源。
     */
    override fun onDestroy() {
        if (isFinishing) {
            CoreBridge.shutdown()
        }
        super.onDestroy()
    }
}

/**
 * 极简干净的「轻影」品牌启动屏，替代生硬的系统白屏或技术提示语。
 *
 * @param errorMsg 启动失败时的提示信息，正常启动为空字符串
 * @param onRetry 启动失败后的重试回调
 */
@Composable
private fun BrandSplashView(
    errorMsg: String,
    onRetry: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF09090B)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFFF43F5E), Color(0xFF6366F1))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "轻影",
                    tint = Color.White,
                    modifier = Modifier.size(40.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "轻影",
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(24.dp))
            if (errorMsg.isNotEmpty()) {
                Text(
                    text = errorMsg,
                    color = Color(0xFFFB7185),
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = onRetry, shape = RoundedCornerShape(20.dp)) {
                    Text("重新启动")
                }
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = Color.White.copy(alpha = 0.7f)
                )
            }
        }
    }
}
