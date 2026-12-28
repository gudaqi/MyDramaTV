package com.mydramatv.android.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * GitHub Release 更新包元数据模型。
 */
data class ReleaseUpdateInfo(
    val tagName: String,
    val releaseName: String,
    val publishedAt: String,
    val assetName: String,
    val assetSizeBytes: Long,
    val apiAssetUrl: String,
    val browserDownloadUrl: String
)

/**
 * 免自建后端接口的应用更新器：
 * 直接通过 GitHub 官方 Releases API 检查并流式下载最新 APK，
 * 兼容公开仓库（免口令）与私有仓库（本机配置只读 Token），并通过 FileProvider 安全拉起系统安装器。
 */
object AppUpdater {

    const val DEFAULT_REPO = "gudaqi/MyDramaTV"
    const val ANDROID_RELEASE_TAG = "latest"

    /**
     * 公开仓库下载加速镜像前缀列表（仅在未传私有 Token 时使用，保障私密口令绝不经过第三方）。
     */
    private val PUBLIC_DOWNLOAD_MIRRORS = listOf(
        "https://gh-proxy.org/",
        "https://hk.gh-proxy.org/",
        ""
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * 查询 GitHub 指定 Release 标签下的最新 APK 信息。
     *
     * @param repo GitHub 仓库路径（如 "gudaqi/MyDramaTV"）
     * @param tag Release 标签名（手机版为 "latest"）
     * @param token 可选只读 GitHub Token（私有仓库必填，公开仓库可留空）
     * @return 解析成功的 ReleaseUpdateInfo
     * @throws IOException 网络异常、私有仓库未填口令或未找到 APK 附件时抛出
     */
    suspend fun checkLatestRelease(
        repo: String = DEFAULT_REPO,
        tag: String = ANDROID_RELEASE_TAG,
        token: String = ""
    ): ReleaseUpdateInfo = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/$repo/releases/tags/$tag"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "MyDramaTV-Updater")
        if (token.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${token.trim()}")
        }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (resp.code == 404 || resp.code == 401 || resp.code == 403) {
                if (token.isBlank()) {
                    throw IOException("当前仓库为私有仓库，请先在下方填入 GitHub 只读口令（Contents: Read）后再检查更新")
                }
                throw IOException("鉴权失败或未找到发布记录（HTTP ${resp.code}），请核对口令权限")
            }
            if (!resp.isSuccessful) {
                throw IOException("检查更新失败（HTTP ${resp.code}）")
            }
            val json = JSONObject(bodyStr)
            val assets = json.optJSONArray("assets")
                ?: throw IOException("当前发布版本暂未包含 APK 安装包")
            var chosen: JSONObject? = null
            val apkAssets = mutableListOf<JSONObject>()
            for (i in 0 until assets.length()) {
                val obj = assets.optJSONObject(i) ?: continue
                if (obj.optString("name").endsWith(".apk", ignoreCase = true)) {
                    apkAssets.add(obj)
                }
            }
            // 优先匹配新版 ShiGuang-android.apk，若存在多个则按 updated_at 取最新上传的包，避免误下残留旧包
            chosen = apkAssets.firstOrNull { it.optString("name").equals("ShiGuang-android.apk", ignoreCase = true) }
                ?: apkAssets.firstOrNull { it.optString("name").contains("ShiGuang", ignoreCase = true) }
                ?: apkAssets.maxByOrNull { it.optString("updated_at") }
            val asset = chosen ?: throw IOException("未在 Release 中找到 .apk 文件")
            ReleaseUpdateInfo(
                tagName = json.optString("tag_name"),
                releaseName = json.optString("name"),
                publishedAt = json.optString("published_at"),
                assetName = asset.optString("name"),
                assetSizeBytes = asset.optLong("size", 0L),
                apiAssetUrl = asset.optString("url"),
                browserDownloadUrl = asset.optString("browser_download_url")
            )
        }
    }

    /**
     * 流式下载 APK 到应用私有缓存目录（cacheDir/updates/），并在完成后自动拉起系统安装界面。
     *
     * @param context Android 上下文
     * @param info 更新包元数据
     * @param token 可选只读 GitHub Token（私有仓库自动通过 Asset API 下载）
     * @param onProgress 下载进度回调（0..100）
     * @throws IOException 下载或写入文件失败时抛出
     */
    suspend fun downloadAndInstall(
        context: Context,
        info: ReleaseUpdateInfo,
        token: String = "",
        onProgress: (Int) -> Unit
    ) {
        val apkFile = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            // 清理历史旧安装包，避免占用本地存储
            dir.listFiles()?.forEach { it.delete() }
            val targetFile = File(dir, info.assetName.ifEmpty { "update.apk" })

            val candidateRequests: List<Request> = if (token.isNotBlank() && info.apiAssetUrl.isNotEmpty()) {
                listOf(
                    Request.Builder()
                        .url(info.apiAssetUrl)
                        .header("Accept", "application/octet-stream")
                        .header("Authorization", "Bearer ${token.trim()}")
                        .header("User-Agent", "MyDramaTV-Updater")
                        .build()
                )
            } else {
                PUBLIC_DOWNLOAD_MIRRORS.map { prefix ->
                    Request.Builder()
                        .url(prefix + info.browserDownloadUrl)
                        .header("User-Agent", "MyDramaTV-Updater")
                        .build()
                }
            }

            var lastErr: Exception? = null
            var downloadedOk = false
            for (req in candidateRequests) {
                try {
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IOException("安装包下载失败（HTTP ${resp.code}）")
                        }
                        val body = resp.body ?: throw IOException("服务器返回空安装包")
                        val total = if (body.contentLength() > 0L) body.contentLength() else info.assetSizeBytes
                        var downloaded = 0L
                        var lastPct = -1
                        body.byteStream().use { input ->
                            FileOutputStream(targetFile).use { output ->
                                val buf = ByteArray(32 * 1024)
                                while (true) {
                                    val read = input.read(buf)
                                    if (read <= 0) break
                                    output.write(buf, 0, read)
                                    downloaded += read
                                    if (total > 0L) {
                                        val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                        if (pct != lastPct) {
                                            lastPct = pct
                                            onProgress(pct)
                                        }
                                    }
                                }
                                output.flush()
                            }
                        }
                    }
                    downloadedOk = true
                    break
                } catch (e: Exception) {
                    lastErr = e
                    targetFile.delete()
                }
            }
            if (!downloadedOk) {
                throw lastErr ?: IOException("安装包下载失败，请检查网络后重试")
            }
            onProgress(100)
            targetFile
        }

        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        }
    }
}
