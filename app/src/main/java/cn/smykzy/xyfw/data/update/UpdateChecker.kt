package cn.smykzy.xyfw.data.update

import cn.smykzy.xyfw.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 一个 GitHub Release 里我们关心的字段。 */
data class UpdateInfo(
    /** 去掉前缀 v 的版本号，如 1.2.0 */
    val version: String,
    /** Release 标题，取不到就退回 tag */
    val title: String,
    /** Release 说明正文（Markdown 原文） */
    val notes: String,
    /** 浏览器可打开的发布页 */
    val pageUrl: String,
    /** 直连 APK（有这个就优先给直接下载） */
    val apkUrl: String?,
    /** 是否比当前安装的版本新 */
    val newer: Boolean,
)

/**
 * 检查更新：读 GitHub 的 releases/latest。
 *
 * 用 `/releases/latest` 而不是列表接口 —— 它本身就排除了 draft 和 prerelease，
 * 不会把测试版推给普通用户。
 *
 * 仓库地址来自 `BuildConfig.UPDATE_REPO_OWNER / UPDATE_REPO_NAME`（写在 app/build.gradle.kts），
 * 换定制仓库时不必改 Kotlin 代码。
 *
 * 国内直连 api.github.com 经常超时，这里按顺序尝试备用镜像（返回的 JSON 结构一致），
 * 任一成功即返回；404 视为「仓库里还没有发布版本」这类确定结论，不再继续换站点。
 */
class UpdateChecker(
    private val apiBases: List<String> = DEFAULT_API_BASES,
    private val owner: String = BuildConfig.UPDATE_REPO_OWNER,
    private val repo: String = BuildConfig.UPDATE_REPO_NAME,
    private val currentVersion: String,
) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun check(): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            var lastError: Exception? = null
            for (base in apiBases) {
                try {
                    return@runCatching fetch(base)
                } catch (e: NoReleaseException) {
                    // 仓库确实没有 Release（或仓库未公开）：换镜像也是同样结果，直接返回
                    throw IOException(e.message ?: NO_RELEASE_HINT)
                } catch (e: Exception) {
                    lastError = e
                }
            }
            throw IOException(networkHint(lastError))
        }
    }

    /** 所有站点都失败时，把底层异常翻译成用户能看懂的一句话。 */
    private fun networkHint(error: Exception?): String = when (error) {
        null -> "检查更新失败，请稍后重试"
        is java.net.UnknownHostException,
        is java.net.ConnectException,
        is java.net.SocketTimeoutException,
        is java.net.NoRouteToHostException -> "连不上 GitHub，请检查网络后重试"
        else -> error.message?.takeIf { it.isNotBlank() } ?: "检查更新失败，请稍后重试"
    }

    /** 单个站点的请求；失败抛异常，由 [check] 决定是否换下一个镜像。 */
    private fun fetch(apiBase: String): UpdateInfo {
        val request = Request.Builder()
            .url("$apiBase/repos/$owner/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "smykzy-xyfw-android/$currentVersion")
            .build()
        val body = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                when (response.code) {
                    404 -> throw NoReleaseException(NO_RELEASE_HINT)
                    403, 429 -> throw IOException("请求太频繁，稍后再试")
                    else -> throw IOException("服务器返回 ${response.code}")
                }
            }
            response.body?.string().orEmpty()
        }
        val json = JSONObject(body)
        val tag = json.optString("tag_name").ifBlank { json.optString("name") }
        val version = normalizeVersion(tag)
        if (version.isBlank()) throw IOException("版本号无法识别")
        return UpdateInfo(
            version = version,
            title = json.optString("name").ifBlank { "三明医科院 $version" },
            notes = json.optString("body").trim(),
            pageUrl = json.optString("html_url").ifBlank { "https://github.com/$owner/$repo/releases" },
            apkUrl = json.optJSONArray("assets")
                ?.let { assets ->
                    (0 until assets.length())
                        .map { assets.getJSONObject(it) }
                        .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
                        ?.optString("browser_download_url")
                        ?.takeIf { it.isNotBlank() }
                },
            newer = isNewer(version, currentVersion),
        )
    }

    /** 仓库里没有 Release（404），属于确定结论，不再换镜像重试。 */
    private class NoReleaseException(message: String) : IOException(message)

    companion object {
        /** 主站 + 国内可用的 GitHub API 反代，按顺序尝试。 */
        val DEFAULT_API_BASES = listOf(
            "https://api.github.com",
            "https://api.kkgithub.com",
            "https://gh-proxy.com/https://api.github.com",
        )

        /** 404 的统一文案：仓库没发过版、仓库不存在、仓库是私有的，GitHub 都返回 404。 */
        const val NO_RELEASE_HINT = "还没有发布过版本（或仓库未公开）"

        /** "v1.2.0" / "1.2.0-beta" -> "1.2.0" */
        fun normalizeVersion(raw: String): String =
            raw.trim().removePrefix("v").removePrefix("V")
                .takeWhile { it.isDigit() || it == '.' }
                .trimEnd('.')

        /**
         * 语义化比较：逐段比数字，缺的段按 0 算，所以 1.3 比 1.2.9 新。
         * 解析不出来时退回 false（宁可漏报，也不给用户推一个假更新）。
         */
        fun isNewer(candidate: String, current: String): Boolean {
            val a = candidate.split('.').map { it.toIntOrNull() ?: return false }
            val b = current.split('.').map { it.toIntOrNull() ?: return false }
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}
