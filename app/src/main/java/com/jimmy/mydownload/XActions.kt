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

    /**
     * Ask, then take a clip out of 我的收藏 ([onRemoved]) and undo its like and bookmark on X.
     * What X answered is shown afterwards; [onUndone] gets (like undone, bookmark undone).
     */
    fun confirmRemoveFavorite(
        context: android.content.Context, mediaId: String, postUrl: String, userAgent: String,
        onRemoved: () -> Unit = {}, onUndone: (Boolean, Boolean) -> Unit = { _, _ -> }
    ) {
        val app = context.applicationContext
        android.app.AlertDialog.Builder(context)
            .setTitle("移出我的收藏？")
            .setMessage("也會取消這則貼文在 X 上的喜歡和書籤。")
            .setPositiveButton("移出") { _, _ ->
                FavoriteStore.remove(app, mediaId)
                AppLog.log("收藏", "移出我的收藏 " + mediaId)
                onRemoved()
                unlikeAndUnbookmark(postUrl, userAgent) { like, bookmark ->
                    onUndone(like, bookmark)
                    android.widget.Toast.makeText(app, undoneMessage(like, bookmark),
                        android.widget.Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    fun undoneMessage(like: Boolean, bookmark: Boolean): String {
        if (like && bookmark) return "已移出我的收藏，並取消 X 的喜歡、書籤"
        val open = listOfNotNull("喜歡".takeIf { !like }, "書籤".takeIf { !bookmark }).joinToString("、")
        return "已移出我的收藏，但 X 的" + open + "未確認取消（可能原本就沒有），請到 X 查看"
    }

    /** Remove the like and the bookmark of [postUrl]'s post on X; [onDone] runs on the UI thread. */
    private fun unlikeAndUnbookmark(postUrl: String, userAgent: String, onDone: (Boolean, Boolean) -> Unit) {
        val id = tweetId(postUrl) ?: run {
            AppLog.log("收藏", "X 取消喜歡/書籤：找不到貼文 ID"); onDone(false, false); return
        }
        executor.execute {
            val like = post("UnfavoriteTweet", id, userAgent, "喜歡")
            val bookmark = post("DeleteBookmark", id, userAgent, "書籤")
            android.os.Handler(android.os.Looper.getMainLooper()).post { onDone(like, bookmark) }
        }
    }

    private fun post(op: String, tweetId: String, userAgent: String, label: String): Boolean =
        runCatching {
            val qid = queryIds[op] ?: return false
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
                    " 失敗 HTTP " + r.code + " " + AppLog.excerpt(text.take(160))))
                ok
            }
        }.onFailure { AppLog.log("收藏", "X 取消" + label + " 失敗 " + (it.message ?: "")) }
            .getOrDefault(false)
}
