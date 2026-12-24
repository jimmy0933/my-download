package com.jimmy.mydownload

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import org.json.JSONArray
import org.json.JSONObject

/** One post's video: every address X offers for it, and its author. */
internal data class XClip(
    val mediaId: String,
    val urls: List<String>,
    val handle: String = "",
    val avatar: String = ""
)

/**
 * Finds the video of the post the user will probably swipe to next, before the swipe.
 * It repeats the request X's own viewer page makes for the post on screen, for the next
 * post instead (same headers and cookies). Nothing is asked until X itself made such a
 * request, and any failure simply leaves the normal way: wait for X's page.
 */
internal object XClipLookup {
    private class Template(val url: String, val op: String, val key: String, val headers: Map<String, String>)

    private const val MAX = 300
    private val lock = Any()
    private val clips = LinkedHashMap<String, XClip>()
    private val withoutVideo = LinkedHashMap<String, Boolean>()
    private val busy = HashSet<String>()
    private val templates = LinkedHashMap<String, Template>()
    private val useless = HashSet<String>()
    private val misses = HashMap<String, Int>()
    private var pausedUntil = 0L
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** X's viewer has shown how to ask. */
    val ready: Boolean get() = synchronized(lock) { templates.isNotEmpty() }

    fun get(postId: String): XClip? = synchronized(lock) { clips[postId] }

    /** Posts known to hold no video (pictures only): a swipe can pass over them. */
    fun postsWithoutVideo(): List<String> = synchronized(lock) { withoutVideo.keys.toList() }

    fun remember(postId: String, clip: XClip) = synchronized(lock) {
        val old = clips[postId]
        clips[postId] = if (old != null && old.mediaId == clip.mediaId) old.copy(
            urls = (old.urls + clip.urls).distinct(),
            handle = old.handle.ifBlank { clip.handle }, avatar = old.avatar.ifBlank { clip.avatar }
        ) else clip
        while (clips.size > MAX) clips.remove(clips.keys.first())
    }

    /** Learn the request X's viewer makes for the post on screen ([postId]). */
    fun observe(request: WebResourceRequest, postId: String) {
        if (!request.method.equals("GET", true)) return
        val path = request.url.path.orEmpty()
        if (!path.contains("/graphql/")) return
        val op = path.substringAfterLast('/')
        if (Regex("Retweeters|Favoriters|Analytics|Translat|Likes|UserBy", RegexOption.IGNORE_CASE)
                .containsMatchIn(op)) return
        val key = runCatching {
            idKey(JSONObject(request.url.getQueryParameter("variables") ?: return), postId)
        }.getOrNull() ?: return
        synchronized(lock) {
            if (op in useless) return
            if (op !in templates) AppLog.log("換片", "取得查詢範本 " + op)
            templates[op] = Template(request.url.toString(), op, key, HashMap(request.requestHeaders))
        }
    }

    /** The variable that names the post on screen. */
    fun idKey(variables: JSONObject, postId: String): String? {
        val keys = variables.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (variables.opt(key)?.toString() == postId) return key
        }
        return null
    }

    /** Look [postId] up in the background; [onDone] (on that thread) once something is known. */
    fun fetch(postId: String, wantedMedia: String, onDone: () -> Unit) {
        synchronized(lock) {
            if (clips.containsKey(postId) || withoutVideo.containsKey(postId) ||
                templates.isEmpty() || System.currentTimeMillis() < pausedUntil || !busy.add(postId)) return
        }
        executor.execute {
            try {
                val candidates = synchronized(lock) { templates.values.toList() }
                for (template in candidates) {
                    val body = request(template, postId) ?: break
                    val result = parse(body, postId, wantedMedia)
                    if (!result.found) {
                        // A deleted post, or (repeatedly) a request X uses for something else.
                        synchronized(lock) {
                            val count = (misses[template.op] ?: 0) + 1
                            misses[template.op] = count
                            if (count >= 3) { useless.add(template.op); templates.remove(template.op) }
                        }
                        AppLog.log("換片", "查詢沒有這則貼文 " + template.op + " " + postId)
                        continue
                    }
                    synchronized(lock) { misses.remove(template.op) }
                    val clip = result.clip
                    if (clip != null) remember(postId, clip)
                    else if (!result.hasVideo) synchronized(lock) {
                        withoutVideo[postId] = true
                        while (withoutVideo.size > MAX) withoutVideo.remove(withoutVideo.keys.first())
                    }
                    AppLog.log("換片", "預先查好 " + postId + " 影片=" + (clip?.mediaId ?: "無"))
                    onDone()
                    break
                }
            } catch (e: Exception) {
                AppLog.log("換片", "預先查詢失敗 " + (e.message ?: ""))
            } finally {
                synchronized(lock) { busy.remove(postId) }
            }
        }
    }

    private fun request(template: Template, postId: String): String? {
        val uri = android.net.Uri.parse(template.url)
        val variables = JSONObject(uri.getQueryParameter("variables") ?: return null)
        variables.put(template.key, postId)
        variables.remove("cursor")
        val target = uri.buildUpon().clearQuery()
        uri.queryParameterNames.forEach { name ->
            target.appendQueryParameter(name,
                if (name == "variables") variables.toString() else uri.getQueryParameter(name))
        }
        val url = target.build().toString()
        val builder = okhttp3.Request.Builder().url(url).get()
        template.headers.forEach { (k, v) ->
            if (!k.equals("Accept-Encoding", true) && !k.equals("Range", true)) builder.header(k, v)
        }
        CookieManager.getInstance().getCookie(url)?.let { builder.header("Cookie", it) }
        if (template.headers.keys.none { it.equals("Referer", true) }) builder.header("Referer", "https://x.com/")
        StreamResolver.client.newCall(builder.build()).execute().use { response ->
            if (response.isSuccessful) return response.body?.string()
            // Too many requests / refused: leave X alone for a while, the page still works.
            val minutes = if (response.code == 429) 15 else 3
            synchronized(lock) { pausedUntil = System.currentTimeMillis() + minutes * 60_000L }
            AppLog.log("換片", "預先查詢 HTTP " + response.code + "，暫停 " + minutes + " 分鐘")
            return null
        }
    }

    class Result(val found: Boolean, val hasVideo: Boolean, val clip: XClip?)

    /** Find post [postId] in X's answer and its (wanted, else first) video. */
    fun parse(body: String, postId: String, wantedMedia: String = ""): Result {
        var found = false
        var hasVideo = false
        var handle = ""
        var avatar = ""
        val videos = LinkedHashMap<String, MutableList<String>>()

        fun author(o: Any?, depth: Int) {
            if (depth > 8 || (handle.isNotBlank() && avatar.isNotBlank())) return
            when (o) {
                is JSONArray -> for (i in 0 until o.length()) author(o.opt(i), depth + 1)
                is JSONObject -> {
                    if (handle.isBlank()) handle = o.optString("screen_name")
                    if (avatar.isBlank()) avatar = o.optString("profile_image_url_https")
                        .ifBlank { o.optString("image_url") }
                    val keys = o.keys()
                    while (keys.hasNext()) author(o.opt(keys.next()), depth + 1)
                }
            }
        }

        fun media(info: JSONObject) {
            hasVideo = true
            val variants = info.optJSONArray("variants") ?: return
            for (i in 0 until variants.length()) {
                val url = variants.optJSONObject(i)?.optString("url").orEmpty()
                if (BrowserVideoDiscovery.kind(url) == null) continue
                val id = MediaCandidateResolver.mediaId(url) ?: continue
                val list = videos.getOrPut(id) { ArrayList() }
                if (url !in list) list.add(url)
            }
        }

        fun walk(o: Any?, inside: Boolean, depth: Int) {
            if (depth > 90) return
            when (o) {
                is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i), inside, depth + 1)
                is JSONObject -> {
                    var here = inside
                    val restId = o.optString("rest_id")
                    if (restId.isNotBlank() && o.has("core")) {
                        here = restId == postId
                        if (here) {
                            found = true
                            author(o.opt("core"), 0)
                        }
                    }
                    if (here) (o.optJSONObject("video_info") ?: o.optJSONObject("videoInfo"))?.let { media(it) }
                    val keys = o.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        // A quoted or reposted post's video is not this post's.
                        if (here && (key.startsWith("quoted_") || key.startsWith("retweeted_"))) continue
                        walk(o.opt(key), here, depth + 1)
                    }
                }
            }
        }

        walk(JSONObject(body), false, 0)
        val id = if (videos.containsKey(wantedMedia)) wantedMedia else videos.keys.firstOrNull()
        return Result(found, hasVideo, id?.let { XClip(it, videos.getValue(it), handle, avatar) })
    }
}
