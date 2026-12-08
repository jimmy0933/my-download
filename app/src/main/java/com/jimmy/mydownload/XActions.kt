package com.jimmy.mydownload

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Un-like / un-bookmark a post on X directly (no page needed), used when a clip is
 * removed from 我的收藏. Uses the signed-in WebView's cookies, X's web bearer token and
 * the query IDs X's own page used (learned from its requests), with known defaults.
 */
internal object XActions {
    private const val WEB_BEARER =
        "Bearer AAAAAAAAAAAAAAAAAAAAANRILgAAAAAAnNwIzUejRCOuH5E6I8xnZz4puTs%3D1Zv7ttfk8LF81IUq16cHjhLTvJu4FA33AGWWjCpTnA"
    private val queryIds = java.util.concurrent.ConcurrentHashMap(mapOf(
        "UnfavoriteTweet" to "ZYKSe-w7KEslx3JhSIk5LA",
        "DeleteBookmark" to "Wlmlj2-xzyS1GN3a6cj-mQ"
    ))
    @Volatile private var bearer = WEB_BEARER
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** Remember the current query IDs / token from X's own GraphQL requests. */
    fun observe(request: WebResourceRequest) {
        val path = request.url.path.orEmpty()
        val at = path.indexOf("/graphql/")
        if (at < 0) return
        val parts = path.substring(at + 9).split('/')
        if (parts.size >= 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) queryIds[parts[1]] = parts[0]
        request.requestHeaders.entries.firstOrNull { it.key.equals("authorization", true) }
            ?.value?.takeIf { it.startsWith("Bearer ") }?.let { bearer = it }
    }

    fun tweetId(postUrl: String): String? = Regex("/status(?:es)?/(\\d+)").find(postUrl)?.groupValues?.get(1)

    /** Remove the like and the bookmark of [postUrl]'s post on X, in the background. */
    fun unlikeAndUnbookmark(postUrl: String, userAgent: String) {
        val id = tweetId(postUrl) ?: run {
            AppLog.log("收藏", "X 取消喜歡/書籤：找不到貼文 ID " + postUrl); return
        }
        executor.execute {
            post("UnfavoriteTweet", id, userAgent, "喜歡")
            post("DeleteBookmark", id, userAgent, "書籤")
        }
    }

    private fun post(op: String, tweetId: String, userAgent: String, label: String) {
        runCatching {
            val qid = queryIds[op] ?: return
            val url = "https://x.com/i/api/graphql/$qid/$op"
            val cookie = CookieManager.getInstance().getCookie("https://x.com").orEmpty()
            val csrf = Regex("(?:^|;\\s*)ct0=([^;]+)").find(cookie)?.groupValues?.get(1).orEmpty()
            val body = JSONObject().put("variables", JSONObject().put("tweet_id", tweetId))
                .put("queryId", qid).toString()
            val builder = okhttp3.Request.Builder().url(url)
                .post(body.toRequestBody("application/json".toMediaType()))
                .header("Authorization", bearer)
                .header("Cookie", cookie)
                .header("x-csrf-token", csrf)
                .header("x-twitter-auth-type", "OAuth2Session")
                .header("x-twitter-active-user", "yes")
                .header("Origin", "https://x.com")
                .header("Referer", "https://x.com/")
            if (userAgent.isNotBlank()) builder.header("User-Agent", userAgent)
            StreamResolver.client.newCall(builder.build()).execute().use { r ->
                val text = r.body?.string().orEmpty()
                val ok = r.isSuccessful && !text.contains("\"errors\"")
                AppLog.log("收藏", "X 取消" + label + " " + tweetId + (if (ok) " 完成" else
                    " 失敗 HTTP " + r.code + " " + text.take(160)))
            }
        }.onFailure { AppLog.log("收藏", "X 取消" + label + " 失敗 " + (it.message ?: "")) }
    }
}
