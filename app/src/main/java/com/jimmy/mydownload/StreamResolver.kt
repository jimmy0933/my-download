package com.jimmy.mydownload

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URL
import java.util.concurrent.TimeUnit

data class StreamChoice(
    val title: String,
    val label: String,
    val url: String,
    val kind: String,
    val referer: String,
    val detail: String = "",
    val userAgent: String = "",
    /** Separate HLS audio playlist (X serves audio apart from video); "" if muxed. */
    val audioUrl: String = "",
    /** Average (or peak) stream bitrate in bits/s from the master playlist; 0 = unknown. */
    val bandwidth: Long = 0L,
    /** Known or estimated size in bytes; 0 = unknown. */
    val sizeBytes: Long = 0L
)

object StreamResolver {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        // Notices a connection that died when the network changed (Wi-Fi <-> mobile); without
        // it every later request kept waiting on the dead one.
        .pingInterval(8, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            // BrowserMediaRequest attaches WebView cookies for the original host
            // by hand; OkHttp keeps such headers across redirects, so drop them
            // whenever a hop leaves that host.
            val request = chain.request()
            val origin = request.header(BrowserMediaRequest.COOKIE_HOST)
            val builder = request.newBuilder().removeHeader(BrowserMediaRequest.COOKIE_HOST)
            if (origin != null && !origin.equals(request.url.host, true)) {
                builder.removeHeader("Cookie")
            }
            chain.proceed(builder.build())
        }
        .build()

    suspend fun inspect(input: String): List<StreamChoice> = withContext(Dispatchers.IO) {
        val url = input.trim()
        require(url.startsWith("https://", ignoreCase = true)) { "請輸入 HTTPS 網址" }
        var siteError = ""
        if (Av01Resolver.supports(url)) {
            try {
                return@withContext Av01Resolver.inspect(url)
            } catch (e: Exception) {
                siteError = e.message ?: "影片資訊 API 無法使用"
            }
        }
        try {
            client.newCall(BrowserMediaRequest.builder(url, url).build()).execute().use {
                if (!it.isSuccessful) throw IOException("網址回應 HTTP " + it.code)
                val finalUrl = it.request.url.toString()
                val type = it.header("Content-Type").orEmpty().lowercase()
                val title = safeTitle(videoName(finalUrl))
                when {
                    type.startsWith("video/mp4") || mediaKind(finalUrl) == "mp4" ->
                        listOf(StreamChoice(title, "MP4", finalUrl, "mp4", url))
                    type.contains("mpegurl") || mediaKind(finalUrl) == "hls" ->
                        parseManifest(readText(it, 2_000_000), finalUrl, title, url)
                    else ->
                        inspectHtml(readText(it, 2_000_000), finalUrl, url)
                }
            }
        } catch (e: Exception) {
            if (siteError.isNotBlank()) throw IOException("AV01 API：" + siteError + "；網頁：" + e.message)
            throw e
        }
    }

    private fun inspectHtml(html: String, pageUrl: String, referer: String): List<StreamChoice> {
        val title = Regex("""(?is)<title[^>]*>(.*?)</title>""")
            .find(html)?.groupValues?.get(1)
            ?.replace(Regex("<[^>]+>"), "")
            ?.replace("&amp;", "&")?.trim()?.take(90)
            ?.ifBlank { null } ?: videoName(pageUrl)
        val normalized = html.replace("\\/", "/").replace("&amp;", "&")
            .replace("\\u002F", "/").replace("\\u0026", "&")
        val urls = linkedSetOf<String>()
        Regex("""https://[^\s"'<>\\]+?\.(?:m3u8|mp4)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
            .findAll(normalized).forEach { urls.add(it.value) }
        Regex("""(?i)(?:src|file|source|url)\s*[:=]\s*["']([^"']+)["']""")
            .findAll(normalized).forEach { m ->
                val candidate = m.groupValues[1]
                if (candidate.contains(".m3u8", true) || candidate.contains(".mp4", true)) {
                    runCatching { URL(URL(pageUrl), candidate).toString() }
                        .getOrNull()?.takeIf { it.startsWith("https://") }?.let(urls::add)
                }
            }
        val outputs = mutableListOf<StreamChoice>()
        for (target in urls.take(12)) {
            try {
                if (mediaKind(target) == "mp4") {
                    outputs += StreamChoice(safeTitle(title), "MP4", target, "mp4", referer)
                } else {
                    outputs += parseManifest(fetchText(target, referer), target, safeTitle(title), referer)
                }
            } catch (_: Exception) {
                // Skip expired links in source HTML.
            }
        }
        if (outputs.isEmpty()) throw IOException("找不到可下載的未加密 MP4 或 M3U8 串流")
        return outputs.distinctBy { it.url }
    }

    fun parseManifest(text: String, baseUrl: String, title: String, referer: String): List<StreamChoice> {
        if (!text.trimStart().startsWith("#EXTM3U")) throw IOException("不是有效的 M3U8")
        if (text.contains("#EXT-X-KEY:", true) || text.contains("#EXT-X-SESSION-KEY:", true)) {
            throw IOException("此來源使用加密串流，無法直接下載")
        }
        val lines = text.lines().map(String::trim)
        // #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",URI="..." -> separate audio playlist.
        val audioGroups = mutableMapOf<String, String>()
        for (line in lines) {
            if (!line.startsWith("#EXT-X-MEDIA:", true) ||
                !line.contains("TYPE=AUDIO", true)) continue
            val group = Regex("""GROUP-ID="([^"]*)"""", RegexOption.IGNORE_CASE)
                .find(line)?.groupValues?.get(1) ?: continue
            val uri = Regex("""URI="([^"]+)"""", RegexOption.IGNORE_CASE)
                .find(line)?.groupValues?.get(1) ?: continue
            val resolved = runCatching { URL(URL(baseUrl), uri).toString() }.getOrNull()
                ?.takeIf { it.startsWith("https://") } ?: continue
            if (group !in audioGroups || line.contains("DEFAULT=YES", true))
                audioGroups[group] = resolved
        }
        val variants = mutableListOf<StreamChoice>()
        for (i in lines.indices) {
            if (!lines[i].startsWith("#EXT-X-STREAM-INF:", true)) continue
            val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() } ?: continue
            if (next.startsWith("#")) continue
            val height = Regex("""RESOLUTION=\d+x(\d+)""")
                .find(lines[i])?.groupValues?.get(1)?.toIntOrNull()
            val bw = Regex("""BANDWIDTH=(\d+)""")
                .find(lines[i])?.groupValues?.get(1)?.toLongOrNull()
            // Prefer the average over the (higher) peak rate for size estimates.
            val averageBw = Regex("""AVERAGE-BANDWIDTH=(\d+)""")
                .find(lines[i])?.groupValues?.get(1)?.toLongOrNull()
            val label = when {
                height != null -> height.toString() + "P"
                bw != null -> (bw / 1000).toString() + " kbps"
                else -> "自動畫質"
            }
            val resolved = URL(URL(baseUrl), next).toString()
            val audioGroup = Regex("""AUDIO="([^"]*)"""", RegexOption.IGNORE_CASE)
                .find(lines[i])?.groupValues?.get(1)
            if (resolved.startsWith("https://")) variants +=
                StreamChoice(title, label, resolved, "hls", referer,
                    audioUrl = audioGroup?.let { audioGroups[it] }.orEmpty(),
                    bandwidth = averageBw ?: bw ?: 0L)
        }
        if (variants.isNotEmpty()) return variants.sortedByDescending {
            Regex("""\d+""").find(it.label)?.value?.toIntOrNull() ?: 0
        }.distinctBy { it.url }
        return listOf(StreamChoice(title, "HLS 原始畫質", baseUrl, "hls", referer))
    }

    private val sizeClient: OkHttpClient = client.newBuilder()
        .callTimeout(12, TimeUnit.SECONDS).build()

    /** A media playlist that is still growing (live): only its newest seconds are listed. */
    fun isLive(playlist: String): Boolean =
        !playlist.contains("#EXT-X-ENDLIST", true) &&
            !playlist.contains("#EXT-X-PLAYLIST-TYPE:VOD", true)

    /** Sum of #EXTINF segment durations, in seconds. */
    fun sumExtinf(playlist: String): Double {
        var total = 0.0
        for (line in playlist.lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("#EXTINF:", true)) continue
            total += trimmed.substringAfter(':').substringBefore(',').trim()
                .toDoubleOrNull() ?: 0.0
        }
        return total
    }

    /** Estimated bytes for [seconds] of a stream at [bandwidth] bits/s (+ separate audio). */
    fun estimateHlsBytes(seconds: Double, bandwidth: Long, separateAudio: Boolean): Long {
        if (seconds <= 0.0 || bandwidth <= 0L) return 0L
        // X serves audio as its own playlist (tens of kbit/s); add a typical rate.
        val bitsPerSecond = bandwidth + if (separateAudio) 96_000L else 0L
        return (seconds * bitsPerSecond / 8.0).toLong()
    }

    /** Total playlist duration in seconds, or null. One retry; never throws. */
    private fun fetchDuration(url: String, referer: String, userAgent: String): Double? {
        for (attempt in 0 until 2) {
            try {
                val request = BrowserMediaRequest.builder(url, referer, userAgent).build()
                val text = sizeClient.newCall(request).execute().use {
                    if (!it.isSuccessful) "" else readText(it, 2_000_000)
                }
                val seconds = sumExtinf(text)
                if (seconds > 0.0) return seconds
            } catch (_: Exception) {
                // retry once, then give up on this variant
            }
        }
        return null
    }

    /**
     * Adds an estimated size ("約 12.3 MB") to every HLS choice: the media
     * playlist's total duration times the quality's average bitrate. All qualities
     * of one video share the same duration, so a variant whose own playlist could
     * not be read borrows the duration from a sibling that could.
     */
    suspend fun withSizeEstimates(list: List<StreamChoice>): List<StreamChoice> =
        kotlinx.coroutines.coroutineScope {
            val durations = list.map { choice ->
                async(Dispatchers.IO) {
                    if (choice.kind != "hls") null
                    else fetchDuration(choice.url, choice.referer, choice.userAgent)
                }
            }.map { it.await() }
            val byVideo = HashMap<String, Double>()
            list.forEachIndexed { index, choice ->
                val seconds = durations[index] ?: return@forEachIndexed
                val key = MediaCandidateResolver.group(choice.url)
                byVideo[key] = maxOf(byVideo[key] ?: 0.0, seconds)
            }
            list.mapIndexed { index, choice ->
                if (choice.kind != "hls" || choice.bandwidth <= 0L) return@mapIndexed choice
                val seconds = durations[index]
                    ?: byVideo[MediaCandidateResolver.group(choice.url)]
                    ?: return@mapIndexed choice
                val bytes = estimateHlsBytes(
                    seconds, choice.bandwidth, choice.audioUrl.isNotBlank()
                )
                if (bytes <= 0L) return@mapIndexed choice
                val label = "約 " + Mp4Ranges.label(bytes)
                val detail = when {
                    choice.detail.contains("大小未知") ->
                        choice.detail.replace("大小未知", label)
                    choice.detail.isBlank() -> "HLS · $label"
                    else -> choice.detail + " · " + label
                }
                choice.copy(detail = detail, sizeBytes = bytes)
            }
        }

    fun fetchText(url: String, referer: String, userAgent: String = ""): String {
        val request = BrowserMediaRequest.builder(url, referer, userAgent).build()
        client.newCall(request).execute().use {
            if (!it.isSuccessful) throw IOException("讀取串流失敗 HTTP " + it.code)
            return readText(it, 4_000_000)
        }
    }

    private fun readText(response: okhttp3.Response, maxBytes: Int): String {
        val input = response.body?.byteStream() ?: throw IOException("空白網路回應")
        val output = java.io.ByteArrayOutputStream()
        val bytes = ByteArray(8192)
        while (true) {
            val n = input.read(bytes)
            if (n < 0) break
            if (output.size() + n > maxBytes) throw IOException("資料超過解析上限")
            output.write(bytes, 0, n)
        }
        return output.toString("UTF-8")
    }

    fun mediaKind(url: String): String {
        val path = URL(url).path.lowercase()
        return when {
            path.endsWith(".m3u8") -> "hls"
            path.endsWith(".mp4") || path.endsWith(".m4v") -> "mp4"
            else -> ""
        }
    }

    fun videoName(url: String): String = URL(url).path.substringAfterLast('/')
        .substringBeforeLast('.').ifBlank { "影片" }

    fun safeTitle(title: String): String =
        VideoTitle.cleanText(title).ifBlank { "影片" }
}
