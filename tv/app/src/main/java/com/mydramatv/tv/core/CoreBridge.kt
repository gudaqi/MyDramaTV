package com.mydramatv.tv.core

import android.content.Context
import com.mydramatv.core.engine.Engine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 负责启动、查询和优雅停止嵌入在 TV APK 内部的 Go 核心协议与流媒体解密服务。
 */
object CoreBridge {

    @Volatile
    private var baseUrl: String = ""

    /**
     * 在后台 IO 线程启动本地 Go 核心 HTTP 服务并缓存回环访问地址。
     *
     * @param context Android 应用上下文，用于获取内部私有存储目录
     * @return 启动成功后返回形如 "http://127.0.0.1:<port>" 的本地基础地址
     * @throws IllegalStateException 当核心服务未能分配有效端口时抛出
     */
    suspend fun ensureStarted(context: Context): String = withContext(Dispatchers.IO) {
        if (baseUrl.isNotEmpty()) {
            return@withContext baseUrl
        }
        val dataDir = context.filesDir.absolutePath
        val port = Engine.start(dataDir)
        if (port <= 0L) {
            throw IllegalStateException("本地核心服务未能分配有效端口")
        }
        baseUrl = "http://127.0.0.1:$port"
        baseUrl
    }

    /**
     * 获取当前已启动的本地 Go 服务基础地址；若未启动则返回空字符串。
     *
     * @return 本地回环服务基础 URL
     */
    fun currentBaseUrl(): String = baseUrl

    /**
     * 优雅停止本地 Go 核心服务并清空缓存端口。
     */
    fun shutdown() {
        runCatching { Engine.stop() }
        baseUrl = ""
    }
}
