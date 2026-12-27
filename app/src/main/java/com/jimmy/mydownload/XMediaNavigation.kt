package com.jimmy.mydownload

import java.net.URI

/**
 * X switches images horizontally and videos vertically using in-page navigation.
 * Keep the existing Android WebView and its media/scroll state for those transitions.
 * This class only identifies navigation: it never intercepts site links or reloads.
 */
internal object XMediaNavigation {
    private val mediaPath = Regex("""^(/[^/]+/status/[0-9]+)/(?:(?:photo|video)/[0-9]+|mediaviewer)/?$""", RegexOption.IGNORE_CASE)
    private val verticalVideoPath = Regex("""^/i/status/[0-9]+/?$""")
    private val xHosts = setOf("x.com", "www.x.com", "twitter.com", "www.twitter.com")

    private val profilePath =
        Regex("^/[A-Za-z0-9_]{1,15}(/(media|with_replies|likes|highlights|articles))?/?$")
    private val notProfile = Regex(
        "^/(home|explore|search|notifications|messages|i|settings|compose|login|logout|tos|privacy)(/.*)?$",
        RegexOption.IGNORE_CASE)

    /** One of X's own servers (x.com, api.x.com...): only their requests show how to ask X. */
    fun isXServer(scheme: String?, host: String?): Boolean {
        val name = host.orEmpty().lowercase()
        return scheme.equals("https", ignoreCase = true) &&
            listOf("x.com", "twitter.com").any { name == it || name.endsWith(".$it") }
    }

    /** An author's page (posts, replies, media...), not one of X's own pages. */
    fun isProfile(url: String): Boolean = runCatching {
        val uri = URI(url)
        val path = uri.path.orEmpty()
        uri.host?.lowercase() in xHosts && profilePath.matches(path) && !notProfile.matches(path)
    }.getOrDefault(false)

    /** The author whose page this is, "" for any other page. */
    fun profileOf(url: String): String = if (!isProfile(url)) "" else
        runCatching { URI(url).path.orEmpty().trim('/').substringBefore('/') }.getOrDefault("")

    /** The author in a post's address, "" when X left it out (/i/status/...). */
    fun authorOf(url: String): String =
        Regex("^https://(?:www\\.)?(?:x|twitter)\\.com/([A-Za-z0-9_]{1,15})/status/\\d+", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.get(1)?.takeUnless { it.equals("i", true) }.orEmpty()

    fun isMediaViewer(url: String): Boolean = runCatching {
        val uri = URI(url)
        uri.scheme?.lowercase() == "https" && uri.host?.lowercase() in xHosts &&
            (mediaPath.matches(uri.path.orEmpty()) ||
                verticalVideoPath.matches(uri.path.orEmpty()))
    }.getOrDefault(false)

    /**
     * Preserve the browser/media overlay state even when vertically advancing
     * to a different post. Matching media-viewer paths are required on both ends
     * so a normal timeline/post navigation still resets discovery as before.
     */
    fun isMediaSwipe(before: String, after: String): Boolean {
        if (before == after) return false
        if (!isMediaViewer(before) || !isMediaViewer(after)) return false
        return runCatching {
            val previous = URI(before)
            val next = URI(after)
            previous.host.equals(next.host, ignoreCase = true)
        }.getOrDefault(false)
    }
}
