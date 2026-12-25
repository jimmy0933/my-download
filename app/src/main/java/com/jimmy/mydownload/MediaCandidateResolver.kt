package com.jimmy.mydownload

import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

/** Reuses only cookies matching the media URL host; never forwards x.com cookies elsewhere. */
object BrowserMediaRequest {
    const val COOKIE_HOST = "X-Cookie-Host"
    fun builder(url: String, referer: String, userAgent: String = ""): Request.Builder {
        val request = Request.Builder().url(url)
            .header(
                "User-Agent",
                userAgent.takeIf { it.isNotBlank() && it.length < 1000 }
                    ?: StreamResolver.USER_AGENT
            ).header("Accept", "*/*")
        if (BrowserAddress.isWebUrl(referer)) request.header("Referer", referer)
        val cookies = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        if (!cookies.isNullOrBlank()) {
            request.header("Cookie", cookies)
            runCatching { java.net.URI(url).host }.getOrNull()
                ?.let { request.header(COOKIE_HOST, it) }
        }
        return request
    }
}

object MediaCandidateResolver {
    data class Result(val choices: List<StreamChoice>, val failures: List<String>)
    private val client = StreamResolver.client.newBuilder()
        .callTimeout(8, TimeUnit.SECONDS).build()

    fun resolution(url: String): String? {
        val path = runCatching { URI(url).path.orEmpty() }.getOrDefault(url)
        val size = Regex("""(?i)(\d{2,4})x(\d{2,4})""").find(path)
        if (size != null) return size.groupValues[1] + "×" + size.groupValues[2]
        return Regex("""(?i)(?:/|_)(360|480|540|720|1080|1440|2160)p(?:/|_|\.|$)""")
            .find(path)?.groupValues?.get(1)?.plus("P")
    }

    fun mediaId(url: String): String? {
        val path = runCatching { URI(url).path.orEmpty() }.getOrDefault("")
        return Regex("""/(?:ext_tw_video|amplify_video|tweet_video|tv_video)/(\d+)""")
            .find(path)?.groupValues?.get(1)
    }

    fun group(url: String): String {
        val id = mediaId(url)
        return if (id == null) runCatching { URI(url).host.orEmpty() }.getOrDefault("影片")
        else "影片 ID …" + id.takeLast(7)
    }

    private fun totalSize(response: Response): Long? =
        Mp4Ranges.totalForResponse(
            response.code,
            response.header("Content-Range"),
            response.body?.contentLength()?.takeIf { it > 0L }
        )

    private fun playlist(response: Response): String {
        val input = response.body?.byteStream() ?: throw IOException("播放清單為空")
        val output = java.io.ByteArrayOutputStream()
        input.use {
            val buffer = ByteArray(8192)
            while (true) {
                val count = it.read(buffer)
                if (count < 0) break
                if (output.size() + count > 2_000_000) throw IOException("播放清單過大")
                output.write(buffer, 0, count)
            }
        }
        return output.toString("UTF-8")
    }

    fun isConnectionProblem(e: Exception): Boolean =
        e is java.io.InterruptedIOException || e is java.net.SocketException ||
            e is java.net.UnknownHostException || e is javax.net.ssl.SSLException ||
            e.javaClass.name.startsWith("okhttp3.internal.http2")

    /** Directly downloadable sources, offered as they are when checking them was impossible. */
    fun unchecked(inputs: List<StreamChoice>, title: String, referer: String): List<StreamChoice> {
        val urls = inputs.map { it.url }.distinct()
        return urls.mapNotNull { url ->
            val quality = resolution(url) ?: return@mapNotNull null
            val kind = BrowserVideoDiscovery.kind(url) ?: return@mapNotNull null
            if (url.contains("/mp4a/", true)) return@mapNotNull null
            val audio = if (kind == "hls")
                urls.firstOrNull { it.contains("/mp4a/", true) && group(it) == group(url) } ?: return@mapNotNull null
            else ""
            StreamChoice(title, "$quality · " + kind.uppercase(), url, kind, referer,
                "連線不穩，未先檢查 · " + group(url),
                inputs.firstOrNull { it.url == url }?.userAgent.orEmpty(), audioUrl = audio)
        }
    }

    suspend fun inspect(inputs: List<StreamChoice>, referer: String): Result =
        withContext(Dispatchers.IO) {
            // Master playlists (the only source of the separate audio playlist and
            // bitrates) were requested first, i.e. are the OLDEST captured URLs and
            // were being cut off by take(). Look at them first.
            val urls = inputs.map { it.url }
                .filter { BrowserVideoDiscovery.kind(it) != null }
                .distinct()
                .sortedBy { if (it.contains("/avc1/") || it.contains("/mp4a/")) 1 else 0 }
                .take(14)
            val title = StreamResolver.safeTitle(inputs.firstOrNull()?.title ?: "影片")
            val started = System.nanoTime()
            fun elapsedMs() = (System.nanoTime() - started) / 1_000_000L
            val unreachable = java.util.concurrent.atomic.AtomicBoolean(false)
            class Probe(val choices: List<StreamChoice>, val failure: String? = null)
            fun probe(url: String, retry: Boolean): Probe {
                val kind = BrowserVideoDiscovery.kind(url) ?: return Probe(emptyList())
                val group = group(url)
                val choices = mutableListOf<StreamChoice>()
                try {
                    val sourceAgent = inputs.firstOrNull { it.url == url }
                        ?.userAgent.orEmpty()
                    val request = BrowserMediaRequest.builder(url, referer, sourceAgent).apply {
                        if (kind == "mp4") header("Range", "bytes=0-0")
                    }.build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw IOException(
                            "HTTP " + response.code + if (response.code in listOf(401, 403))
                                "（權限不足、來源過期或不允許下載）" else ""
                        )
                        val mime = response.header("Content-Type").orEmpty().lowercase()
                        if (mime.contains("text/html") || mime.contains("application/json"))
                            throw IOException("回傳網頁而非影片")
                        if (kind == "mp4") {
                            // Range probe is only one byte. Never report that
                            // one byte as the complete movie size.
                            if (response.code == 206 &&
                                Mp4Ranges.parse(response.header("Content-Range")) == null) {
                                throw IOException("影片伺服器未回傳可驗證的 Content-Range")
                            }
                            val size = totalSize(response)
                            if (!Mp4Ranges.isPlausibleVideoSize(size)) {
                                throw IOException(
                                    "來源只有 " + Mp4Ranges.label(size) +
                                    "，可能是影片初始化片段而非完整 MP4；請改選 HLS"
                                )
                            }
                            val quality = resolution(url) ?: "畫質未知"
                            choices += StreamChoice(
                                title, "$quality · MP4", url, "mp4", referer,
                                "MP4 · $quality · " + Mp4Ranges.label(totalSize(response)) + " · $group",
                                sourceAgent
                            )
                        } else {
                            val text = playlist(response)
                            if (!text.trimStart().startsWith("#EXTM3U"))
                                throw IOException("無效的 M3U8")
                            if (text.contains("#EXT-X-KEY:", true) ||
                                text.contains("#EXT-X-SESSION-KEY:", true))
                                throw IOException("加密串流不可直接下載")
                            val variants = StreamResolver.parseManifest(
                                text, url, title, referer
                            )
                            val audioSeparate = text.lines().any {
                                it.startsWith("#EXT-X-MEDIA:", true) &&
                                    it.contains("TYPE=AUDIO", true)
                            }
                            for (variant in variants) {
                                if (variant.url.contains("/mp4a/", true) ||
                                    variant.label.contains("audio", true)) continue
                                val quality = resolution(variant.url) ?:
                                    variant.label.takeIf { it != "HLS 原始畫質" } ?: "畫質未知"
                                choices += variant.copy(
                                    label = "$quality · HLS",
                                    detail = "HLS · $quality · 大小未知 · $group" +
                                        if (audioSeparate && variant.audioUrl.isBlank())
                                            " · 音訊可能獨立，建議 MP4" else "",
                                    userAgent = sourceAgent
                                )
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (isConnectionProblem(e)) {
                        // Possibly a dead pooled connection: once more on a new one.
                        client.connectionPool.evictAll()
                        if (retry && elapsedMs() < 10_000L) return probe(url, false)
                        unreachable.set(true)
                    }
                    return Probe(emptyList(), "$group · " + kind.uppercase() + "：" +
                        (e.message ?: "來源無法讀取"))
                }
                return Probe(choices)
            }
            // Side by side: one slow source must not hold up the others.
            val gate = Semaphore(5)
            val probes = coroutineScope {
                urls.map { url ->
                    async {
                        gate.withPermit {
                            currentCoroutineContext().ensureActive()
                            if (elapsedMs() > 14_000L) Probe(emptyList(), "檢查逾時")
                            else probe(url, true)
                        }
                    }
                }.awaitAll()
            }
            val choices = probes.flatMap { it.choices }.ifEmpty {
                // Could not be checked, but the page's player used these a moment ago.
                if (unreachable.get()) unchecked(inputs, title, referer) else emptyList()
            }
            val failures = probes.mapNotNull { it.failure }
            // The same quality can show up twice: once parsed from the master playlist
            // (with its bitrate and separate audio playlist) and once as a bare media
            // playlist the player requested on its own (with neither). Keep the most
            // informative one; plain distinctBy kept whichever came first, which
            // produced silent downloads and "size unknown" entries.
            val merged = choices.groupBy { it.url }.values.map { same ->
                same.maxByOrNull {
                    (if (it.audioUrl.isNotBlank()) 2 else 0) + (if (it.bandwidth > 0L) 1 else 0)
                } ?: same.first()
            }
            // Qualities of one video share the audio playlist.
            val audioByVideo = merged.filter { it.audioUrl.isNotBlank() }
                .associate { group(it.url) to it.audioUrl }
            // The player also requests the audio playlist itself (".../mp4a/..."); when the
            // master playlist was never captured, that is the only audio source we have.
            val playerAudio = urls.filter { it.contains("/mp4a/", true) }
                .groupBy { group(it) }.mapValues { it.value.last() }
            val completed = merged.filterNot { it.url.contains("/mp4a/", true) }.map { choice ->
                if (choice.kind == "hls" && choice.audioUrl.isBlank()) {
                    val g = group(choice.url)
                    (audioByVideo[g] ?: playerAudio[g])?.let { choice.copy(audioUrl = it) } ?: choice
                } else choice
            }
            Result(
                completed.sortedWith(
                    compareBy<StreamChoice> { if (it.kind == "mp4") 0 else 1 }
                        .thenByDescending {
                            val q = resolution(it.url) ?: it.label
                            Regex("""\d+×(\d+)""").find(q)
                                ?.groupValues?.get(1)?.toIntOrNull()
                                ?: Regex("""(\d+)[Pp]""").find(q)
                                    ?.groupValues?.get(1)?.toIntOrNull() ?: 0
                        }
                ),
                failures.distinct()
            )
        }
}
