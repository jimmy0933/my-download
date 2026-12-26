package com.jimmy.mydownload

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Import X Bookmarks / Likes into 我的收藏, in the background.
 * A hidden WebView opens the list once only to learn X's own timeline request (URL with
 * the current query ID + headers). The app then pages through the list itself with the
 * same headers + cookies (cursor by cursor), so nothing scrolls on screen.
 */
internal object XImportCollector {
    @Volatile var active = false
        private set
    @Volatile var done = false
        private set
    @Volatile var status = ""
        private set
    /** Why the import stopped before the end of the list; "" when it did reach the end. */
    @Volatile var failure = ""
        private set
    /** Shown instead of the count while waiting to ask X again. */
    @Volatile var waiting = ""
        private set
    @Volatile private var wanted = Regex("Bookmark", RegexOption.IGNORE_CASE)
    @Volatile private var captured = false
    @Volatile private var cancelled = false
    @Volatile private var generation = 0
    private val items = LinkedHashMap<String, Favorite>()
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** [likes]: the Likes list (operation name contains "Like"), else Bookmarks. */
    @Synchronized fun start(likes: Boolean) {
        generation++
        items.clear(); drained = 0; captured = false; cancelled = false; done = false
        failure = ""; waiting = ""
        wanted = Regex(if (likes) "Like" else "Bookmark", RegexOption.IGNORE_CASE)
        status = "正在連線 X…"
        active = true
    }
    @Synchronized fun cancel() { cancelled = true }
    private var drained = 0
    /** Items found since the last call (saved to 我的收藏 as the import goes). */
    @Synchronized fun drain(): List<Favorite> {
        val all = items.values.toList()
        val fresh = all.drop(drained)
        drained = all.size
        return fresh
    }
    @Synchronized fun finish() { active = false }
    @Synchronized fun count() = items.size
    val waitingForRequest get() = active && !captured

    fun onRequest(request: WebResourceRequest) {
        if (!active || captured || !request.method.equals("GET", true)) return
        val path = request.url.path.orEmpty()
        if (!path.contains("/graphql/")) return
        val op = path.substringAfterLast('/')
        if (!wanted.containsMatchIn(op)) return
        synchronized(this) { if (captured) return; captured = true }
        val headers = HashMap(request.requestHeaders)
        AppLog.log("收藏", "匯入：取得 X 清單請求 " + op)
        val gen = generation
        executor.execute { page(request.url.toString(), headers, op, gen) }
    }

    /** Fetch every page of the timeline, following the bottom cursor. */
    private fun page(firstUrl: String, headers: Map<String, String>, op: String, gen: Int) {
        // The captured request may already be a later page (X serves the first page from
        // its cache and only asks for more on scroll): start from the top, without a cursor.
        val startUrl = withCursor(firstUrl, null) ?: firstUrl
        var url = startUrl
        var pages = 0
        var emptyPages = 0
        var withoutVideo = 0
        var problem = ""
        val usedCursors = HashSet<String>()
        try {
            while (!cancelled && gen == generation) {
                if (pages >= 2_000) { problem = "清單太長"; break }
                val body = get(url, headers, gen)
                pages++
                val json = JSONObject(body)
                val before = count()
                if (gen != generation) break
                walk(json, null, 0)
                val added = count() - before
                status = "背景匯入中… 已找到 " + count() + " 部影片（第 " + pages + " 頁）"
                AppLog.log("收藏", "匯入：" + op + " 第 " + pages + " 頁 +" + added + "（共 " + count() + "）")
                if (pages == 1 && added == 0) describe(body)
                // The end of the list: pages without posts. Posts without a video are not the end.
                emptyPages = if (body.contains("\"rest_id\"")) 0 else emptyPages + 1
                withoutVideo = if (added == 0) withoutVideo + 1 else 0
                if (emptyPages >= 3) { AppLog.log("收藏", "匯入：連續 3 頁沒有貼文，結束"); break }
                if (withoutVideo >= 30) { problem = "連續 30 頁沒有新影片"; break }
                val cursor = bottomCursor(json) ?: bottomCursorText(body)
                if (cursor == null) {
                    if (json.has("errors")) problem = "X 回傳錯誤"
                    AppLog.log("收藏", "匯入：第 " + pages + " 頁沒有下一頁游標 " + cursorHint(body))
                    break
                }
                if (!usedCursors.add(cursor)) { AppLog.log("收藏", "匯入：游標重複，結束"); break }
                url = withCursor(startUrl, cursor) ?: run {
                    problem = "無法讀取下一頁"; null
                } ?: break
                Thread.sleep(700)
            }
        } catch (e: Exception) {
            problem = when (e) {
                is ImportStopped -> e.message.orEmpty()
                is java.io.IOException -> "網路連線中斷"
                else -> "無法解析 X 的回應"
            }
            AppLog.log("收藏", "匯入：" + op + " 失敗 " + (e.message ?: ""))
        }
        synchronized(this) {
            if (gen != generation) return
            waiting = ""
            failure = problem
            status = (if (problem.isEmpty()) "匯入完成" else "匯入中斷") + "，已找到 " + count() + " 部"
            done = true
        }
        if (problem.isNotEmpty()) AppLog.log("收藏", "匯入中斷：" + problem)
    }

    private class ImportStopped(message: String) : Exception(message)

    /** Milliseconds to wait before asking again after [failures] failures; null: give up. */
    fun retryDelay(code: Int, failures: Int, resetAtSeconds: Long?, nowMs: Long): Long? = when {
        // Too many requests: X says when it accepts them again (normally within 15 minutes).
        code == 429 -> if (failures > 3) null else
            ((resetAtSeconds?.let { it * 1000L - nowMs + 2_000L }) ?: (failures * 60_000L))
                .coerceIn(5_000L, 16 * 60_000L)
        // 0: no connection.
        code == 0 || code >= 500 -> if (failures > 5) null else failures * failures * 2_000L
        else -> null
    }

    /** Wait in short steps, so 停止 (or a new import) ends it at once. */
    private fun pause(millis: Long, reason: String, gen: Int) {
        val until = System.nanoTime() + millis * 1_000_000L
        while (true) {
            val left = (until - System.nanoTime()) / 1_000_000L
            if (cancelled || gen != generation) throw ImportStopped("已停止")
            if (left <= 0L) break
            waiting = reason + "，" + (left / 1000L + 1L) + " 秒後繼續…"
            Thread.sleep(left.coerceAtMost(500L))
        }
        waiting = ""
    }

    /** One page; retries after a dropped connection or X's rate limit, else [ImportStopped]. */
    private fun get(url: String, headers: Map<String, String>, gen: Int): String {
        var failures = 0
        while (true) {
            var code = 0
            var resetAt: Long? = null
            try {
                request(url, headers).use { response ->
                    code = response.code
                    resetAt = response.header("x-rate-limit-reset")?.toLongOrNull()
                    if (response.isSuccessful) {
                        return response.body?.string() ?: throw java.io.IOException("空白回應")
                    }
                }
            } catch (e: java.io.IOException) {
                code = 0
                AppLog.log("收藏", "匯入：連線失敗 " + e.javaClass.simpleName)
            }
            failures++
            if (code != 0) AppLog.log("收藏", "匯入：HTTP " + code)
            val reason = when {
                code == 0 -> "網路連線中斷"
                code == 429 -> "X 暫時限制讀取次數"
                else -> "X 拒絕讀取（HTTP " + code + "）"
            }
            val wait = retryDelay(code, failures, resetAt, System.currentTimeMillis())
                ?: throw ImportStopped(reason)
            pause(wait, reason, gen)
        }
    }

    private fun request(url: String, headers: Map<String, String>): okhttp3.Response {
        val builder = okhttp3.Request.Builder().url(url).get()
        headers.forEach { (k, v) ->
            if (!k.equals("Accept-Encoding", true) && !k.equals("Range", true)) builder.header(k, v)
        }
        CookieManager.getInstance().getCookie(url)?.let { builder.header("Cookie", it) }
        if (headers.keys.none { it.equals("Referer", true) }) builder.header("Referer", "https://x.com/")
        return StreamResolver.client.newCall(builder.build()).execute()
    }

    private fun withCursor(url: String, cursor: String?): String? = runCatching {
        val uri = android.net.Uri.parse(url)
        val variables = JSONObject(uri.getQueryParameter("variables") ?: return null)
        if (cursor == null) variables.remove("cursor") else variables.put("cursor", cursor)
        val builder = uri.buildUpon().clearQuery()
        uri.queryParameterNames.forEach { name ->
            builder.appendQueryParameter(name,
                if (name == "variables") variables.toString() else uri.getQueryParameter(name))
        }
        builder.build().toString()
    }.getOrNull()

    private fun bottomCursor(o: Any?): String? {
        when (o) {
            is JSONArray -> for (i in 0 until o.length()) bottomCursor(o.opt(i))?.let { return it }
            is JSONObject -> {
                val type = o.optString("cursorType").ifBlank { o.optString("cursor_type") }
                if (type.equals("Bottom", true) && o.optString("value").isNotBlank())
                    return o.optString("value")
                if (o.optString("entryId").startsWith("cursor-bottom")) {
                    anyValue(o.opt("content"), 0)?.let { return it }
                }
                val keys = o.keys()
                while (keys.hasNext()) bottomCursor(o.opt(keys.next()))?.let { return it }
            }
        }
        return null
    }

    private fun anyValue(o: Any?, depth: Int): String? {
        if (depth > 6) return null
        when (o) {
            is JSONArray -> for (i in 0 until o.length()) anyValue(o.opt(i), depth + 1)?.let { return it }
            is JSONObject -> {
                o.optString("value").takeIf { it.isNotBlank() }?.let { return it }
                val keys = o.keys()
                while (keys.hasNext()) anyValue(o.opt(keys.next()), depth + 1)?.let { return it }
            }
        }
        return null
    }

    /** Last resort: the "value" right after a bottom-cursor marker in the raw text. */
    private fun bottomCursorText(body: String): String? {
        val value = Regex("\"value\"\\s*:\\s*\"([^\"]{8,})\"")
        val entry = body.indexOf("cursor-bottom")
        if (entry >= 0) value.find(body.substring(entry, (entry + 800).coerceAtMost(body.length)))
            ?.let { return it.groupValues[1] }
        val bottom = body.indexOf("\"Bottom\"")
        if (bottom < 0) return null
        return value.findAll(body.substring((bottom - 800).coerceAtLeast(0), bottom)).lastOrNull()?.groupValues?.get(1)
    }

    private fun cursorHint(body: String): String {
        val at = body.indexOf("cursor", ignoreCase = true)
        return "長度=" + body.length + " cursor=" + Regex("cursor", RegexOption.IGNORE_CASE).findAll(body).count() +
            (if (at >= 0) " 片段=" + AppLog.excerpt(body.substring((at - 150).coerceAtLeast(0), (at + 250).coerceAtMost(body.length))) else "")
    }

    private class Ctx(val restId: String, val handle: String, val avatar: String)

    /** Any object carrying video variants counts, under the nearest enclosing post. */
    private fun walk(o: Any?, ctx: Ctx?, depth: Int) {
        if (depth > 90) return
        when (o) {
            is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i), ctx, depth + 1)
            is JSONObject -> {
                var here = ctx
                val restId = o.optString("rest_id")
                if (restId.isNotBlank() && (o.has("legacy") || o.has("core")) && o.has("core")) {
                    val user = findUser(o.optJSONObject("core"))
                    here = Ctx(restId, user.first, user.second)
                }
                val videoInfo = o.optJSONObject("video_info") ?: o.optJSONObject("videoInfo")
                if (videoInfo != null && here != null) addMedia(o, videoInfo, here)
                val keys = o.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k != "quoted_status_result" && k != "video_info") walk(o.opt(k), here, depth + 1)
                }
            }
        }
    }

    private fun findUser(core: JSONObject?): Pair<String, String> {
        var handle = ""
        var avatar = ""
        fun scan(o: Any?, depth: Int) {
            if (depth > 8 || (handle.isNotBlank() && avatar.isNotBlank())) return
            when (o) {
                is JSONArray -> for (i in 0 until o.length()) scan(o.opt(i), depth + 1)
                is JSONObject -> {
                    if (handle.isBlank()) handle = o.optString("screen_name")
                    if (avatar.isBlank()) avatar = o.optString("profile_image_url_https")
                        .ifBlank { o.optString("image_url") }
                    val keys = o.keys()
                    while (keys.hasNext()) scan(o.opt(keys.next()), depth + 1)
                }
            }
        }
        scan(core, 0)
        return handle to avatar
    }

    private fun addMedia(m: JSONObject, info: JSONObject, ctx: Ctx) {
        val variants = info.optJSONArray("variants") ?: return
        var mp4: String? = null
        var bitrate = -1
        var hls: String? = null
        for (j in 0 until variants.length()) {
            val v = variants.optJSONObject(j) ?: continue
            val type = v.optString("content_type").ifBlank { v.optString("contentType") }
            val url = v.optString("url")
            val rate = v.optInt("bitrate", 0)
            if ((type == "video/mp4" || url.contains(".mp4")) && rate > bitrate) { bitrate = rate; mp4 = url }
            else if (type.contains("mpegurl", true) || url.contains(".m3u8")) hls = url
        }
        val video = mp4 ?: hls ?: return
        val id = m.optString("id_str").ifBlank {
            Regex("(?:amplify_video|ext_tw_video|tweet_video)/([A-Za-z0-9_-]+)").find(video)?.groupValues?.get(1).orEmpty()
        }
        if (id.isBlank()) return
        synchronized(this) {
            if (!items.containsKey(id)) items[id] = Favorite(
                mediaId = id,
                postUrl = "https://x.com/" + ctx.handle.ifBlank { "i" } + "/status/" + ctx.restId,
                handle = ctx.handle, avatar = ctx.avatar, video = video, audio = null,
                fallbackVideo = if (mp4 != null) hls else null, fallbackAudio = null, addedAt = 0L,
                thumb = m.optString("media_url_https").ifBlank { m.optString("media_url") }
            )
        }
    }

    /** Diagnostics when a page yields nothing: what the JSON looks like. */
    private fun describe(body: String) {
        fun count(word: String) = Regex(Regex.escape(word)).findAll(body).count()
        val at = body.indexOf("variants")
        AppLog.log("收藏", "匯入：內容 長度=" + body.length + " rest_id=" + count("\"rest_id\"") +
            " video_info=" + count("video_info") + " variants=" + count("variants") +
            " mp4=" + count(".mp4") + " m3u8=" + count(".m3u8") +
            " 開頭=" + AppLog.excerpt(body.take(300)).replace('\n', ' ') +
            (if (at >= 0) " 片段=" + AppLog.excerpt(body.substring((at - 200).coerceAtLeast(0), (at + 200).coerceAtMost(body.length))) else ""))
    }
}
