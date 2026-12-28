package com.mydramatv.android

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.mydramatv.android.core.CoreBridge
import com.mydramatv.android.ui.AppRoot
import com.mydramatv.android.ui.theme.BrandPink
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.net.InetAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * 「轻影」Android 手机版主入口 Activity，负责配置严格的图片内存/磁盘缓存上限、
 * 启动嵌入式本地视频核心服务并渲染主界面。
 */
class MainActivity : ComponentActivity() {

    /**
     * 构建专用于影视海报图床的容错 OkHttpClient：
     * - 注入浏览器 User-Agent，避免采集站图床拒绝默认 okhttp 请求返回 403；
     * - IPv4 优先 DNS，避免残缺 IPv6 导致封面加载挂起黑屏；
     * - 容忍部分老旧资源站图床自签或证书链不完整的 TLS 证书。
     *
     * @return 配置完毕的 OkHttpClient 实例
     */
    private fun buildImageOkHttpClient(): OkHttpClient {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
        }
        val ipv4Dns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                InetAddress.getAllByName(hostname).sortedBy { if (it is Inet4Address) 0 else 1 }
        }
        return OkHttpClient.Builder()
            .dns(ipv4Dns)
            .sslSocketFactory(sslContext.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .connectionPool(ConnectionPool(6, 45, TimeUnit.SECONDS))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                    )
                    .build()
                chain.proceed(req)
            }
            .build()
    }

    /**
     * 配置全局 Coil 图片加载器：限制内存缓存不超过 12% 可用堆内存、磁盘缓存上限 45 MB 自动 LRU 清理，
     * 并接入图床容错 OkHttpClient 保障海报秒开不黑屏。
     */
    private fun configureImageLoader() {
        val loader = ImageLoader.Builder(applicationContext)
            .okHttpClient { buildImageOkHttpClient() }
            .memoryCache {
                MemoryCache.Builder(applicationContext)
                    .maxSizePercent(0.12)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("poster_cache"))
                    .maxSizeBytes(45L * 1024L * 1024L)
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
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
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
 * 干净清爽的纯白品牌启动屏，直接展示与桌面图标一致的「qingying」高清图标。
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
            .background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(id = R.drawable.ic_brand_logo),
                contentDescription = "轻影",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(80.dp)
                    .clip(RoundedCornerShape(20.dp))
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "轻影",
                color = Color(0xFF18191C),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(24.dp))
            if (errorMsg.isNotEmpty()) {
                Text(
                    text = errorMsg,
                    color = BrandPink,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onRetry,
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandPink)
                ) {
                    Text("重新启动", color = Color.White)
                }
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = BrandPink
                )
            }
        }
    }
}
