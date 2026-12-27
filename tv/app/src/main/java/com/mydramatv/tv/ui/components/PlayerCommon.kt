package com.mydramatv.tv.ui.components

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.net.InetAddress
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * IPv4 优先的 DNS 解析器，避免家庭路由器残缺 IPv6 导致电视流连接挂起。
 */
private val Ipv4PreferredDns = object : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val all = InetAddress.getAllByName(hostname).toList()
        return all.sortedBy { if (it is Inet4Address) 0 else 1 }
    }
}

/**
 * 全局复用的轻量媒体拉流 OkHttpClient 与连接池。
 */
private val SharedTvMediaOkHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .dns(Ipv4PreferredDns)
        .connectionPool(ConnectionPool(6, 60, TimeUnit.SECONDS))
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()
}

/**
 * 构建针对智能电视/电视盒子调优的 Media3 ExoPlayer 实例：
 * - 复用 IPv4 优先轻量 OkHttp 连接池，提升起播与切台速度；
 * - 设置明确的缓冲字节上限，兼顾高码率 4K 流畅与低内存盒子稳定性；
 * - 点播启用 CLOSEST_SYNC 关键帧快速定位，遥控器快进快退丝滑无卡顿。
 *
 * @param context Android 应用上下文
 * @param minBufferMs 最小保持缓冲毫秒数
 * @param maxBufferMs 最大允许超前缓冲毫秒数
 * @param startBufferMs 首次起播所需缓冲毫秒数
 * @param rebufferMs 卡顿/快进后恢复播放所需缓冲毫秒数
 * @param seekClosestSync 是否启用关键帧近似快进定位（点播/短剧 true，直播 false）
 * @param targetBufferBytes 允许在内存中缓冲的最大字节上限
 * @param backBufferMs 已播片段保留回退毫秒数
 * @param minRetryCount 单个媒体分片失败时的自动重试次数
 * @return 初始化完毕的 ExoPlayer 实例
 */
@OptIn(UnstableApi::class)
fun buildTvExoPlayer(
    context: Context,
    minBufferMs: Int,
    maxBufferMs: Int,
    startBufferMs: Int,
    rebufferMs: Int,
    seekClosestSync: Boolean = true,
    targetBufferBytes: Int = 14 * 1024 * 1024,
    backBufferMs: Int = 0,
    minRetryCount: Int = 3
): ExoPlayer {
    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(minBufferMs, maxBufferMs, startBufferMs, rebufferMs)
        .setTargetBufferBytes(targetBufferBytes)
        .setBackBuffer(backBufferMs, false)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()

    val httpFactory = OkHttpDataSource.Factory(SharedTvMediaOkHttpClient)
        .setUserAgent("Mozilla/5.0 (Linux; Android 12; SmartTV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")

    val mediaSourceFactory = DefaultMediaSourceFactory(httpFactory)
        .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(minRetryCount))

    val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    return ExoPlayer.Builder(context)
        .setLoadControl(loadControl)
        .setMediaSourceFactory(mediaSourceFactory)
        .build()
        .apply {
            setAudioAttributes(audioAttributes, true)
            setHandleAudioBecomingNoisy(true)
            if (seekClosestSync) {
                setSeekParameters(SeekParameters.CLOSEST_SYNC)
            }
            playWhenReady = true
        }
}

/**
 * 监听宿主生命周期，在电视切回系统桌面或待机（ON_STOP）时自动暂停播放。
 *
 * @param exoPlayer 受控的 ExoPlayer 实例
 */
@Composable
fun ObserveTvLifecyclePause(exoPlayer: ExoPlayer) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && exoPlayer.isPlaying) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
}

/**
 * 将毫秒时长格式化为 mm:ss 或 HH:mm:ss 文本。
 *
 * @param ms 毫秒值
 * @return 格式化后的时间字符串
 */
fun formatDurationMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L)) / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}
