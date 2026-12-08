package com.jimmy.mydownload

/** Scroll the list one step and report progress. */
internal const val X_IMPORT_STEP_JS =
    "(function(){var s=document.scrollingElement||document.documentElement;" +
        "window.scrollBy(0,innerHeight*1.5);var st=window.__mdImp||{items:[],responses:0};" +
        "return JSON.stringify({n:st.items.length,r:st.responses,h:s.scrollHeight," +
        "y:Math.round(scrollY+innerHeight)});})()"

/**
 * Import collector (used instead of the page hook: X keeps its own reference to fetch, so
 * a JS override never sees its requests). While an import runs, every GET to X's GraphQL
 * API that the page makes is repeated once by the app with the same headers + cookies,
 * and the videos in the JSON are collected in timeline order.
 */
internal object XImportCollector {
    @Volatile var active = false
    private val items = LinkedHashMap<String, Favorite>()
    private val seen = HashSet<String>()
    private val ops = HashSet<String>()
    @Volatile var responses = 0
        private set
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val skip = Regex("HomeTimeline|HomeLatestTimeline|TweetDetail|SearchTimeline|ExplorePage|" +
        "UserByScreenName|Viewer|DataSaver|getAltTextPromptPreference|useFetchProfile", RegexOption.IGNORE_CASE)

    @Synchronized fun start() { items.clear(); seen.clear(); ops.clear(); responses = 0; active = true }
    @Synchronized fun stop(): List<Favorite> { active = false; return items.values.toList() }
    @Synchronized fun count() = items.size

    fun onRequest(request: android.webkit.WebResourceRequest) {
        if (!active || !request.method.equals("GET", true)) return
        val url = request.url.toString()
        val path = request.url.path.orEmpty()
        if (!path.contains("/graphql/")) return
        val op = path.substringAfterLast('/')
        synchronized(this) {
            if (ops.add(op)) AppLog.log("收藏", "匯入：看到 X 資料 " + op)
            if (skip.containsMatchIn(op) || !seen.add(url)) return
        }
        val headers = HashMap(request.requestHeaders)
        executor.execute { fetch(url, headers, op) }
    }

    private fun fetch(url: String, headers: Map<String, String>, op: String) {
        if (!active) return
        runCatching {
            val builder = okhttp3.Request.Builder().url(url).get()
            headers.forEach { (k, v) ->
                if (!k.equals("Accept-Encoding", true) && !k.equals("Range", true)) builder.header(k, v)
            }
            android.webkit.CookieManager.getInstance().getCookie(url)?.let { builder.header("Cookie", it) }
            if (headers.keys.none { it.equals("Referer", true) }) builder.header("Referer", "https://x.com/")
            StreamResolver.client.newCall(builder.build()).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    AppLog.log("收藏", "匯入：" + op + " HTTP " + response.code)
                    return@use
                }
                val before = count()
                walk(org.json.JSONObject(body), 0)
                synchronized(this) { responses++ }
                AppLog.log("收藏", "匯入：" + op + " +" + (count() - before) + "（共 " + count() + "）")
            }
        }.onFailure { AppLog.log("收藏", "匯入：" + op + " 失敗 " + (it.message ?: "")) }
    }

    private fun walk(o: Any?, depth: Int) {
        if (depth > 80) return
        when (o) {
            is org.json.JSONArray -> for (i in 0 until o.length()) walk(o.opt(i), depth + 1)
            is org.json.JSONObject -> {
                val legacy = o.optJSONObject("legacy")
                val userResults = o.optJSONObject("core")?.optJSONObject("user_results")
                if (o.has("rest_id") && legacy != null && userResults != null) {
                    tweet(o.optString("rest_id"), legacy, userResults)
                    legacy.optJSONObject("retweeted_status_result")?.let { walk(it, depth + 1) }
                    return
                }
                val keys = o.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k != "quoted_status_result") walk(o.opt(k), depth + 1)
                }
            }
        }
    }

    private fun tweet(restId: String, legacy: org.json.JSONObject, userResults: org.json.JSONObject) {
        val user = userResults.optJSONObject("result")
        val handle = user?.optJSONObject("core")?.optString("screen_name").orEmpty()
            .ifBlank { user?.optJSONObject("legacy")?.optString("screen_name").orEmpty() }
        val avatar = user?.optJSONObject("avatar")?.optString("image_url").orEmpty()
            .ifBlank { user?.optJSONObject("legacy")?.optString("profile_image_url_https").orEmpty() }
        val media = legacy.optJSONObject("extended_entities")?.optJSONArray("media") ?: return
        for (i in 0 until media.length()) {
            val m = media.optJSONObject(i) ?: continue
            val variants = m.optJSONObject("video_info")?.optJSONArray("variants") ?: continue
            val id = m.optString("id_str")
            if (id.isBlank()) continue
            var mp4: String? = null
            var bitrate = -1
            var hls: String? = null
            for (j in 0 until variants.length()) {
                val v = variants.optJSONObject(j) ?: continue
                val type = v.optString("content_type")
                if (type == "video/mp4" && v.optInt("bitrate", 0) > bitrate) {
                    bitrate = v.optInt("bitrate", 0); mp4 = v.optString("url")
                } else if (type.contains("mpegurl", true)) hls = v.optString("url")
            }
            val video = mp4 ?: hls ?: continue
            synchronized(this) {
                if (!items.containsKey(id)) items[id] = Favorite(
                    mediaId = id,
                    postUrl = "https://x.com/" + handle.ifBlank { "i" } + "/status/" + restId,
                    handle = handle, avatar = avatar, video = video, audio = null,
                    fallbackVideo = if (mp4 != null) hls else null, fallbackAudio = null,
                    addedAt = 0L
                )
            }
        }
    }
}
