package com.panl.hook.padtaskbar

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * GitHub 仓库地址 + 更新检查。
 *
 * 走公开的 releases API（匿名可用，每小时 60 次，够用）：拿到 tag、更新说明、APK 直链。
 * 被代理拦掉或同一 IP 超限时退回网页版——`/releases/latest` 会 302 到 `/releases/tag/<tag>`，
 * 再从 `expanded_assets/<tag>` 里正则捞一个 APK 链接。这条路不占 API 配额，
 * 代价是拿不到更新说明（正文留空，界面上会显示「这个版本没有更新说明」）。
 *
 * 版本比较只看 versionName 的数字段，不看 versionCode：Release 里只有 APK，
 * versionCode 得先下完 20 多 MB 才知道，没必要为了比大小先下载。
 */
object Update {

    const val OWNER = "sakurakingfifth-debug"
    const val REPO = "PadTaskbarMod"
    const val GITHUB_URL = "https://github.com/$OWNER/$REPO"

    private const val API = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
    private const val WEB_LATEST = "$GITHUB_URL/releases/latest"
    private const val WEB_ASSETS = "$GITHUB_URL/releases/expanded_assets/"

    private const val UA = "PadTaskbarMod-Updater"

    /** 一次查询的结果。 */
    data class Release(
        /** 原始 tag，例如 `v2.87`。 */
        val tag: String,
        /** 去掉前缀 v 的版本号，例如 `2.87`。 */
        val version: String,
        /** Release 正文（更新说明）；网页兜底时为空串。 */
        val notes: String,
        val pageUrl: String,
        /** APK 直链；这一版没挂附件时为 null。 */
        val apkUrl: String?,
        val apkSize: Long
    )

    /**
     * 查最新版本。
     *
     * 失败时 [Result] 里带一句能直接显示给用户的原因（403 会解释成「代理拦了 / 请求过频」，
     * 而不是把 HTTP 数字丢给用户看）。
     */
    fun fetchLatest(): Result<Release> {
        val api = runCatching { fetchApi() }
        if (api.isSuccess) return api
        val web = runCatching { fetchWeb() }
        return if (web.isSuccess) web else api
    }

    /**
     * 版本号大小比较，`latest` 比 `current` 新才算 true。
     *
     * 按 `.` `-` `_` `+` 切段逐段比数字，非数字前缀忽略（`v2.87` → `2.87`）；
     * 段数不同时短的一方按 0 补齐，所以 `2.87` 与 `2.87.0` 视为同一版。
     */
    fun isNewer(latest: String, current: String): Boolean {
        val a = segments(latest)
        val b = segments(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun segments(v: String): List<Int> =
        v.trim().trimStart('v', 'V')
            .split('.', '-', '_', '+')
            .map { s -> s.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    // ---------- 两条取数路径 ----------

    private fun fetchApi(): Release {
        val conn = (URL(API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            // GitHub 要求带 UA，否则直接 403
            setRequestProperty("User-Agent", UA)
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                error(
                    when (code) {
                        403 -> "被拒绝（403）：可能是代理拦了 api.github.com，或请求过于频繁"
                        404 -> "仓库或发布页不可访问（404）"
                        else -> "HTTP $code"
                    }
                )
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = json.optString("tag_name").ifBlank { error("响应里没有 tag_name") }

            var apkUrl: String? = null
            var apkSize = 0L
            val assets = json.optJSONArray("assets")
            for (i in 0 until (assets?.length() ?: 0)) {
                val item = assets!!.getJSONObject(i)
                if (item.optString("name").endsWith(".apk", ignoreCase = true)) {
                    apkUrl = item.optString("browser_download_url").ifBlank { null }
                    apkSize = item.optLong("size")
                    break
                }
            }

            return Release(
                tag = tag,
                version = tag.trimStart('v', 'V'),
                notes = json.optString("body"),
                pageUrl = json.optString("html_url").ifBlank { "$GITHUB_URL/releases" },
                apkUrl = apkUrl,
                apkSize = apkSize
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchWeb(): Release {
        val (_, finalUrl) = httpGet(WEB_LATEST)
        val tag = finalUrl.substringAfterLast("/tag/", "").trim().trim('/')
        if (tag.isBlank() || tag.contains("?")) error("读不到版本号")

        val html = runCatching { httpGet(WEB_ASSETS + tag).first }.getOrDefault("")
        val apkPath = Regex("""(/[^"'\s]+/releases/download/[^"'\s]+\.apk)""")
            .find(html)?.groupValues?.get(1)

        return Release(
            tag = tag,
            version = tag.trimStart('v', 'V'),
            notes = "",
            pageUrl = "$GITHUB_URL/releases/tag/$tag",
            apkUrl = apkPath?.let { "https://github.com$it" },
            apkSize = 0L
        )
    }

    /**
     * 拿网页，返回「正文 + 最终地址」。
     *
     * 关掉自动跟随重定向、手动读 `Location` 再递归：`HttpURLConnection` 自动跟随之后
     * `getURL()` 仍然是原始地址，`/releases/latest` 就永远解析不出 tag。
     */
    private fun httpGet(url: String, depth: Int = 0): Pair<String, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 15_000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        }
        try {
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location") ?: error("HTTP $code")
                if (depth >= 5) error("重定向次数过多")
                val next = URL(URL(url), loc).toString()
                return httpGet(next, depth + 1)
            }
            if (code !in 200..299) error("HTTP $code")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return body to url
        } finally {
            conn.disconnect()
        }
    }
}
