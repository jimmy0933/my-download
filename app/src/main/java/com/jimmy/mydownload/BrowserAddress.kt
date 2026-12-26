package com.jimmy.mydownload

import java.net.URI

/** URL parsing shared by the browser UI and local unit tests. */
object BrowserAddress {
    const val DEFAULT_SITE = "https://www.av01.media/"
    const val BLANK_TAB = "about:blank"

    fun isWebUrl(url: String): Boolean = runCatching {
        val uri = URI(url)
        (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
            !uri.host.isNullOrBlank() && uri.userInfo == null
    }.getOrDefault(false)

    /** The first web address inside shared text ("title https://…"), as https; null if none. */
    fun sharedUrl(text: String): String? =
        Regex("https?://[A-Za-z0-9\\-._~:/?#\\[\\]@!$&'()*+,;=%]+", RegexOption.IGNORE_CASE)
            .find(text)?.value?.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '\'')
            ?.replaceFirst(Regex("^https?://", RegexOption.IGNORE_CASE), "https://")
            ?.takeIf(::isWebUrl)

    /** "/user/status/123" of a link to an X post, to open in the browser tab; else null. */
    fun xPostPath(url: String): String? = runCatching {
        val uri = URI(url)
        val host = uri.host.orEmpty().lowercase()
        if (host !in setOf("x.com", "www.x.com", "mobile.x.com",
                "twitter.com", "www.twitter.com", "mobile.twitter.com")) return null
        val post = Regex("^/(i/web|[A-Za-z0-9_]{1,15})/status/(\\d{1,22})(?:/.*)?$")
            .find(uri.path.orEmpty()) ?: return null
        "/" + post.groupValues[1].removeSuffix("/web") + "/status/" + post.groupValues[2]
    }.getOrNull()

    fun displayName(url: String): String = if (url == BLANK_TAB) "新分頁"
    else runCatching { URI(url).host.removePrefix("www.") }.getOrDefault(url)
}
