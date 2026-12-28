package com.mydramatv.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import com.mydramatv.tv.core.CoreBridge
import com.mydramatv.tv.ui.TvAppRoot
import com.mydramatv.tv.ui.components.TvActionButton
import com.mydramatv.tv.ui.theme.TvColors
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
 * 「轻影 TV」智能电视端主入口 Activity：
 * 配置适合电视盒子内存上限的图片缓存策略，异步拉起嵌入式本地 Go 核心协议服务，并渲染大屏主界面。
 */
class MainActivity : ComponentActivity() {

    /**
     * 构建 TV 端海报图床容错 OkHttpClient，注入浏览器 UA、IPv4 优先 DNS 并兼容自签图床证书。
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
                        "Mozilla/5.0 (Linux; Android 12; SmartTV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                    )
                    .build()
                chain.proceed(req)
            }
            .build()
    }

    /**
     * 配置全局 Coil 图片加载器，限制内存缓存与磁盘缓存上限，并接入图床容错客户端保障大屏海报清晰加载。
     */
    private fun configureImageLoader() {
        val loader = ImageLoader.Builder(applicationContext)
            .okHttpClient { buildImageOkHttpClient() }
            .memoryCache {
                MemoryCache.Builder(applicationContext)
                    .maxSizePercent(0.14)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("tv_poster_cache"))
                    .maxSizeBytes(60L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .respectCacheHeaders(false)
            .build()
        Coil.setImageLoader(loader)
    }

    /**
     * Activity 创建回调：初始化图片缓存并异步启动本地核心服务。
     *
     * @param savedInstanceState 系统恢复状态包
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                        bootError = err.message ?: "启动本地引擎失败，请重试"
                    }
                }
            }

            if (baseUrl.isNotEmpty()) {
                TvAppRoot(baseUrl = baseUrl)
            } else {
                TvBrandSplashView(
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
     * Activity 彻底销毁时优雅关闭嵌入式核心服务，释放端口与连接资源。
     */
    override fun onDestroy() {
        if (isFinishing) {
            CoreBridge.shutdown()
        }
        super.onDestroy()
    }
}

/**
 * 影院级深蓝黑大屏启动页，展示品牌 Logo 与加载状态。
 *
 * @param errorMsg 启动异常信息
 * @param onRetry 启动失败后的重试回调
 */
@Composable
private fun TvBrandSplashView(
    errorMsg: String,
    onRetry: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF13203B), TvColors.BgCanvas)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(id = R.drawable.ic_brand_logo),
                contentDescription = "轻影 TV",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(92.dp)
                    .clip(RoundedCornerShape(22.dp))
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = "轻影 TV",
                color = TvColors.TextPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "家庭大屏影院 · 电视直播 · 热门短剧",
                color = TvColors.TextSecondary,
                fontSize = 13.sp
            )
            Spacer(Modifier.height(26.dp))
            if (errorMsg.isNotEmpty()) {
                Text(
                    text = errorMsg,
                    color = TvColors.BadgeHotEnd,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(14.dp))
                TvActionButton(
                    label = "重新启动",
                    primary = true,
                    onClick = onRetry
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.5.dp,
                    color = TvColors.AccentBlueBright
                )
            }
        }
    }
}
