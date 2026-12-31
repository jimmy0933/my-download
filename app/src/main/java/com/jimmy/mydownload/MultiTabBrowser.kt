package com.jimmy.mydownload

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.os.Message
import android.view.View
import android.view.ScaleGestureDetector
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.LinkedHashMap
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

/** [openRequest] value that reloads the current page instead of opening a path. */
internal const val RELOAD_REQUEST = "::reload"

/** Pause what plays; silent previews go on when the app is back, sound waits for a tap. */
private const val PAGE_PAUSE_SCRIPT = "(function(){var l=[];document.querySelectorAll('video,audio').forEach(function(v){" +
    "if(!v.paused){if(v.muted)l.push(v);try{v.pause()}catch(e){}}});window.__mdPaused=l;})()"
private const val PAGE_RESUME_SCRIPT = "(function(){var l=window.__mdPaused||[];window.__mdPaused=[];l.forEach(function(v){" +
    "if(v.isConnected&&v.muted){var p=v.play();if(p&&p.catch)p.catch(function(){});}});})()"

/** True when the page still shows the very same post as before going to [path]. */
private fun xNavStuckScript(path: String) =
    "(function(){var n=window.__mdNav;window.__mdNav=null;" +
        "return !!n&&n.p==='" + path + "'&&location.pathname===n.p&&n.l.isConnected&&" +
        "n.l.getAttribute('href')===n.h&&n.l.getClientRects().length>0;})()"

private class TabViewState(record: BrowserTabRecord) {
    val id: String = record.id
    var url by mutableStateOf(record.url)
    var title by mutableStateOf(record.title)
    var canBack by mutableStateOf(false)
    var progress by mutableIntStateOf(100)
    var scrollY: Int = 0
    val scrollByUrl = mutableMapOf<String, BrowserScrollPoint>()
    var restoreTarget: String? = null
    var restoreSequence: Int = 0
    /** Back from a media viewer: X restores its own list scroll; only fix a reset-to-top. */
    var restoreGentle: Boolean = false
    /** Set on a tab opened from an X list: closing it returns to that live list tab. */
    var parentTabId: String? = null
    var autoEnterStarted: Boolean = false
    /** X viewer (stacked cards) scroll offset, restored when the WebView is re-attached. */
    var viewerScrollTop: Int = -1
    var viewerRestoreUntil: Long = 0L
    /** The clip this viewer tab was showing before it went to an author's profile. */
    /**
     * Pages to return to on Back, newest last: the clip left for an author's profile, the
     * profile left for one of its clips, and so on. Reloaded with loadUrl because X replaces
     * its own history entries on these transitions.
     */
    val returnStack = ArrayList<ReturnPoint>()
    /** Post id -> the clip (media id) its list showed when it was tapped / stepped to. */
    val expectedClips = HashMap<String, String>()
    /** Viewer page whose clip is being looked up, and since when. */
    var resolvingUrl = ""
    /** Latest search for a new clip's stream; older ones stop. */
    var pollRun = 0
    /** Latest swipe in X's recommendations; the waiting of older ones stops. */
    var feedRun = 0
    /** That swipe still waits for the page. */
    var feedWaits = false
    /** Counts the waits for a post page to lead to its clip; an older one ends. */
    var postWatch = 0
    /** The page whose video could not be found, and what to tell about it. */
    var problem by mutableStateOf<Pair<String, String>?>(null)
    /** Direction of the last swipe: the clip prepared ahead is the one further that way. */
    var swipeDir = 1
    var resolvingSince = 0L
    /**
     * Viewer tab: the page on screen is browsed as a web page (an author's profile, and the
     * posts / pictures opened from it), so the built-in player must not cover it.
     */
    var webMode by mutableStateOf(false)
    var returnRestoreUntil: Long = 0L
    val mediaSources = mutableStateListOf<String>()
    fun record() = BrowserTabRecord(id, url, title)
}

/**
 * A list ([tabId]) being moved to the post that [viewerId] plays: from a 觀看書籤 ([bookmark]),
 * from where the app was ended, or because Android dropped the list to free memory
 * ([recovery]). While the clip plays nothing is shown until a swipe has to wait for it.
 */
private class ListSeek(
    val tabId: String, val viewerId: String, val postId: String, val handle: String, val url: String,
    val recovery: Boolean = false, val bookmark: Boolean = false
) {
    val clipName get() = if (bookmark) "書籤那部" else "這部影片"
    val status get() = when {
        recovery -> "正在重新載入清單…"
        bookmark -> "正在找書籤的位置…"
        else -> "正在找上次的位置…"
    }

    /** A swipe made meanwhile: done once the place is found. */
    var pendingDir = 0

    /** Checks without a network, and how many posts were looked at. */
    var offline = 0
    var posts = 0

    /** The same search once more, from where it stopped. */
    fun again() = ListSeek(tabId, viewerId, postId, handle, url, recovery, bookmark)

    /** The page that has not answered yet. */
    var asked: WebView? = null

    /** The browser's size when it was last on screen. */
    var width = 0
    var height = 0
}

private const val CLIP_NOT_FOUND = "載不到這部影片\n點一下重試，或上下滑換片"
private const val CLIP_NO_NETWORK = "沒有網路，恢復後會自動載入"

internal fun isOnline(context: android.content.Context): Boolean = runCatching {
    val manager = context.getSystemService(android.net.ConnectivityManager::class.java)
    manager.getNetworkCapabilities(manager.activeNetwork)
        ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}.getOrDefault(true)

/** A clip left for an author's profile, and that profile's place in the page history. */
private data class ReturnPoint(val url: String, val historyIndex: Int)


@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiTabBrowser(
    visible: Boolean,
    adBlockEnabled: Boolean,
    xDisplayOptions: XDisplayOptions,
    downloadButtonOpacityPercent: Int,
    modifier: Modifier = Modifier,
    onDownload: (String) -> Unit,
    onDetectedVideos: (List<StreamChoice>) -> Unit,
    /** Download was pressed: true = show the picker right away, false = nothing to offer. */
    onPreparingDownload: (Boolean) -> Unit = {},
    onDownloads: () -> Unit,
    onSettings: () -> Unit,
    onFavorites: () -> Unit = {},
    /** An X path (e.g. "/handle") to open in the main tab, from 我的收藏. */
    openRequest: String? = null,
    onOpenHandled: () -> Unit = {},
    /** A 觀看書籤: play its clip and go on in that author's videos from there. */
    resumeRequest: Favorite? = null,
    onResumeHandled: () -> Unit = {},
    /** "/i/history" or "/i/history/likes": import that X list into 我的收藏. */
    importRequest: String? = null,
    onImportHandled: () -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var browserVideoFullscreen by remember { mutableStateOf(false) }
    // A video in the X home feed does not mean the immersive viewer is open.
    var xImmersiveViewerOpen by remember { mutableStateOf(false) }
    val imageScope = rememberCoroutineScope()
    val currentDownload by rememberUpdatedState(onDownload)
    val currentDetectedVideos by rememberUpdatedState(onDetectedVideos)
    val currentPreparingDownload by rememberUpdatedState(onPreparingDownload)
    val currentDownloads by rememberUpdatedState(onDownloads)
    val currentSettings by rememberUpdatedState(onSettings)
    val currentFavorites by rememberUpdatedState(onFavorites)
    val blockAds by rememberUpdatedState(adBlockEnabled)
    val currentXOptions by rememberUpdatedState(xDisplayOptions)
    // Separate saved locations: rotation must not move the control offscreen.
    var fullscreenPortraitPosition by remember(context) {
        mutableStateOf(DownloadSettings.floatingFullscreenPosition(context, false))
    }
    var fullscreenLandscapePosition by remember(context) {
        mutableStateOf(DownloadSettings.floatingFullscreenPosition(context, true))
    }
    // The pill may have been moved on another page (我的收藏 / 下載管理 / 設定).
    LaunchedEffect(visible) {
        if (visible) {
            fullscreenPortraitPosition = DownloadSettings.floatingFullscreenPosition(context, false)
            fullscreenLandscapePosition = DownloadSettings.floatingFullscreenPosition(context, true)
        }
    }

    val session = remember(context) { BrowserStore.loadSession(context) }
    val tabs = remember(context) {
        mutableStateListOf<TabViewState>().apply {
            // X-only app with no tab switcher: viewer/popup tabs of an earlier run lost their
            // parent link and could never be closed, filling the 12-tab limit ("點影片沒反應").
            // Keep just the main page tab across restarts.
            val main = session.tabs.firstOrNull {
                !XMediaNavigation.isMediaViewer(it.url) && !VideoTitle.isXStatus(it.url)
            } ?: session.tabs.first()
            add(TabViewState(main))
        }
    }
    var activeId by remember(context) { mutableStateOf(tabs.first().id) }
    val selected = tabs.firstOrNull { it.id == activeId } ?: tabs.first()
    // Explicit fullscreen state is per active browser page, not a new tab.
    LaunchedEffect(selected.id) { browserVideoFullscreen = false }
    val host = remember(context) { FrameLayout(context) }
    // Access-order LRU. A maximum of four live WebViews prevents memory exhaustion.
    val webViews = remember(context) { LinkedHashMap<String, WebView>(16, 0.75f, true) }
    // Bumped when the active page's renderer died, so the page is created again.
    var webRevision by remember { mutableIntStateOf(0) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var fullscreenView by remember { mutableStateOf<View?>(null) }
    var fullscreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var viewportWidth by remember { mutableIntStateOf(0) }
    var viewportHeight by remember { mutableIntStateOf(0) }
    var videoElements by remember { mutableStateOf(VisibleVideos()) }
    var discoveryMessage by remember { mutableStateOf("") }

    fun saveSession() {
        BrowserStore.saveSession(context, tabs.map { it.record() }, activeId)
    }

    fun captureScroll(web: WebView, tab: TabViewState) {
        val page = tab.url
        if (!BrowserAddress.isWebUrl(page) || tab.restoreTarget == page) return
        val nativeY = web.scrollY.coerceAtLeast(0)
        web.evaluateJavascript(BrowserScroll.CAPTURE_SCRIPT) { response ->
            if (tab.url != page || tab.restoreTarget == page) return@evaluateJavascript
            val point = BrowserScroll.decode(response, nativeY)
            if (point.hasPosition() || tab.progress == 100) {
                tab.scrollByUrl[page] = point
                tab.scrollY = point.native
            }
        }
    }

    /** Back to a scroll offset; used where the post itself is not known (the page was loaded anew). */
    fun restoreByOffset(web: WebView, tab: TabViewState, url: String, point: BrowserScrollPoint, token: Int) {
        val delays = listOf(220L, 750L, 1700L)
        delays.forEachIndexed { index, millis ->
            web.postDelayed({
                if (tab.restoreSequence != token || tab.url != url) return@postDelayed
                if (web.url != url && web.url?.substringBefore('#') != url.substringBefore('#'))
                    return@postDelayed
                val last = index == delays.lastIndex
                // Never fight a position that is already (nearly) right.
                val nativeOff = kotlin.math.abs(web.scrollY - point.native) > 60
                if (point.native > 0 && nativeOff) web.scrollTo(0, point.native)
                if ((point.page > 0 || point.panel > 0)) {
                    web.evaluateJavascript(BrowserScroll.restoreScript(point), null)
                }
                if (last && tab.restoreTarget == url) tab.restoreTarget = null
            }, millis)
        }
    }

    fun restoreScroll(web: WebView, tab: TabViewState, url: String) {
        val point = tab.scrollByUrl[url] ?: return
        val token = ++tab.restoreSequence
        // Going back from X's video viewer to the list is a same-document
        // transition: X re-mounts and restores the list itself. Forcing our own
        // scrollTo three times on top of that made the list stutter and flash
        // as if it kept loading. In that case only act once, late, and only if
        // the list really came back at the top.
        val gentle = tab.restoreGentle
        if (!gentle && BrowserVideoDiscovery.isXPage(url)) {
            // The post that was on screen, not a number of pixels.
            val path = runCatching { java.net.URI(url).path.orEmpty() }.getOrDefault("")
            web.evaluateJavascript("window.__mdAnchor?window.__mdAnchor.restore(" + JSONObject.quote(path) + "," +
                point.page + "):'none'") { raw ->
                if (tab.restoreSequence != token || tab.url != url) return@evaluateJavascript
                if (raw?.contains("anchor") != true) restoreByOffset(web, tab, url, point, token)
                else {
                    // Until the page has found the post (X may draw its list late).
                    fun done(tries: Int) {
                        if (tab.restoreSequence != token || tab.restoreTarget != url) return
                        web.evaluateJavascript("!!(window.__mdAnchor&&window.__mdAnchor.busy)") { busy ->
                            if (tab.restoreSequence != token || tab.restoreTarget != url) return@evaluateJavascript
                            if (busy == "true" && tries < 40) web.postDelayed({ done(tries + 1) }, 500L)
                            else tab.restoreTarget = null
                        }
                    }
                    web.postDelayed({ done(0) }, 500L)
                }
            }
            return
        }
        tab.restoreGentle = false
        if (gentle) {
            // The list is hidden (alpha 0) by goBackPreservingScroll while X
            // rebuilds it. Poll briefly: as soon as it is back at the saved
            // position (X restored it, or we scroll it once from the top),
            // reveal it, so the intermediate "jump to top" is never visible.
            var tries = 0
            var stable = 0
            val step = object : Runnable {
                override fun run() {
                    val stale = tab.restoreSequence != token || tab.url != url
                    var done = stale
                    if (!stale) {
                        val y = web.scrollY
                        if (point.native <= 0) {
                            done = true
                        } else if (kotlin.math.abs(y - point.native) <= 300) {
                            // Right place. X keeps re-measuring the posts above after
                            // a back (the log showed it jumping ~2900px up around 1.5s
                            // and recovering ~2s later), so only reveal once it has
                            // stayed here for a while.
                            if (++stable >= 4) done = true
                        } else {
                            // Still at the top, or X pushed the list away: put it back.
                            stable = 0
                            web.scrollTo(0, point.native)
                        }
                        if (!done && ++tries >= 48) done = true
                    }
                    if (done) {
                        if (!stale && point.native > 0 &&
                            kotlin.math.abs(web.scrollY - point.native) <= 300 &&
                            (point.page > 0 || point.panel > 0)) {
                            web.evaluateJavascript(BrowserScroll.restoreScript(point), null)
                        }
                        web.alpha = 1f
                        if (!stale && tab.restoreTarget == url) tab.restoreTarget = null
                    } else web.postDelayed(this, 100L)
                }
            }
            web.postDelayed(step, 120L)
            return
        }
        restoreByOffset(web, tab, url, point, token)
    }

    fun selectTab(tab: TabViewState) {
        val oldTab = tabs.firstOrNull { it.id == activeId }
        val oldWeb = webViews[activeId]
        if (oldTab != null && oldWeb != null && oldTab.id != tab.id) {
            captureScroll(oldWeb, oldTab)
        }
        activeId = tab.id
        videoElements = VisibleVideos()
        saveSession()
    }

    fun addTab(url: String = BrowserAddress.BLANK_TAB, title: String = "新分頁"): TabViewState? {
        if (tabs.size >= BrowserStore.MAX_TABS) {
            Toast.makeText(context, "最多可同時開啟 12 個分頁", Toast.LENGTH_SHORT).show()
            return null
        }
        val record = BrowserStore.newTab(url, title)
        return TabViewState(record).also {
            tabs.add(it)
            selectTab(it)
        }
    }

    // Trial native player: viewer tab id -> (page url, stream) and pages switched back to web.
    val nativeStreams = remember(context) { mutableStateMapOf<String, NativeEntry>() }
    val nativeWaitLogged = remember(context) { HashSet<String>() }
    // Like / bookmark state of the clip on screen (null = button not found).
    val nativeLiked = remember(context) { mutableStateMapOf<String, Boolean?>() }
    val nativeBookmarked = remember(context) { mutableStateMapOf<String, Boolean?>() }
    // Author of the clip on screen: handle to avatar image URL.
    val nativeAvatar = remember(context) { mutableStateMapOf<String, Pair<String, String>>() }
    val nativeHidden = remember(context) { mutableStateMapOf<String, String>() }

    // Popup windows (e.g. X's third-party login) and the tab that opened them.
    val popupParents = remember(context) { HashMap<String, String>() }

    // "External link blocked" hint: shown for exactly one second, never stacked.
    val blockedToast = remember(context) { arrayOfNulls<Toast>(1) }
    fun showBlockedLinkToast() {
        blockedToast[0]?.cancel()
        val toast = Toast.makeText(context, "外部網站連結已封鎖", Toast.LENGTH_SHORT)
        blockedToast[0] = toast
        toast.show()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ toast.cancel() }, 1000L)
    }

    /**
     * List pages (Home / Bookmarks / Likes) must never lead to another website, even when
     * X's own script navigates there (ads), not only when a plain link is tapped.
     */
    fun isBlockedExternal(tab: TabViewState, target: String): Boolean {
        val scheme = target.substringBefore(':').lowercase()
        if (scheme != "http" && scheme != "https") return false
        val host = runCatching { java.net.URI(target).host.orEmpty().lowercase() }.getOrDefault("")
        if (host.isBlank()) return false
        if (host == "x.com" || host.endsWith(".x.com") || host == "twitter.com" ||
            host.endsWith(".twitter.com") || host == "twimg.com" || host.endsWith(".twimg.com")) return false
        val base = popupParents[tab.id]?.let { id -> tabs.firstOrNull { it.id == id } } ?: tab
        if (!BrowserVideoDiscovery.isXPage(base.url)) return false
        val path = runCatching { java.net.URI(base.url).path.orEmpty() }.getOrDefault("")
        return Regex("^/(?:home|i/bookmarks(?:/\\d+)?|i/history(?:/likes)?|[^/]+/likes)/?$").matches(path)
    }

    fun closeTab(id: String) {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0) return
        val old = webViews.remove(id)
        if (old != null) {
            (old.parent as? ViewGroup)?.removeView(old)
            old.stopLoading()
            old.onPause()
            old.destroy()
        }
        // The player was closed by the user: nothing to go on with after a restart.
        if (tabs[index].parentTabId != null) LastWatched.clear(context)
        nativeStreams.remove(id)
        nativeLiked.remove(id)
        nativeBookmarked.remove(id)
        nativeAvatar.remove(id)
        nativeHidden.remove(id)
        tabs.removeAt(index)
        if (tabs.isEmpty()) {
            addTab(BrowserAddress.DEFAULT_SITE)
        } else if (activeId == id) {
            selectTab(tabs[(index - 1).coerceIn(0, tabs.lastIndex)])
        } else saveSession()
    }

    /** The main page tab is always the first one; everything else is a viewer/popup tab. */
    fun closeStrayTabs(keep: Set<String>) {
        val main = tabs.first().id
        tabs.map { it.id }.filter { it != main && it !in keep }.forEach { closeTab(it) }
    }

    /** Like / bookmark buttons of the clip on screen in the (hidden) X page. */
    val nativeActionScript = """
(function(){
  function pick(re){var best=null;document.querySelectorAll('button,[role="button"]').forEach(function(b){
    if(best)return;var l=(b.getAttribute('aria-label')||'')+' '+(b.getAttribute('data-testid')||'');
    if(!re.test(l))return;var r=b.getBoundingClientRect();
    if(r.width<8||r.height<8||r.bottom<=0||r.top>=innerHeight||r.right<=0||r.left>=innerWidth)return;
    best={b:b,r:r};});return best;}
  function st(p,on){if(!p)return null;var l=(p.b.getAttribute('aria-label')||'')+' '+(p.b.getAttribute('data-testid')||'');
    return {x:p.r.left+p.r.width/2,y:p.r.top+p.r.height/2,on:on.test(l)};}
  var lk=pick(/喜歡|(^|\s)(un)?like/i),bm=pick(/書籤|bookmark/i);
  // The clip author's avatar: a small square profile link (with its image) on screen.
  var av=null;
  document.querySelectorAll('a[href]').forEach(function(a){
    if(av)return;var h=(a.getAttribute('href')||'').split('?')[0];
    if(!/^\/[A-Za-z0-9_]{1,15}\/?$/.test(h))return;
    var r=a.getBoundingClientRect();
    if(r.width<24||r.width>110||Math.abs(r.width-r.height)>10||r.bottom<=0||r.top>=innerHeight)return;
    var img=a.querySelector('img');var src=img&&(img.currentSrc||img.src)||'';
    if(!src){var bg=a.querySelector('[style*="background-image"]');
      var m=bg&&/url\(["']?([^"')]+)/.exec(bg.style.backgroundImage||'');if(m)src=m[1];}
    av={h:h.replace(/^\/|\/$/g,''),src:src};
  });
  return JSON.stringify({like:st(lk,/已喜歡|unlike|liked/i),bm:st(bm,/已加入書籤|移除書籤|removeBookmark|bookmarked/i),
    av:av,dpr:window.devicePixelRatio||1});
})()
""".trimIndent()

    fun refreshNativeActions(tab: TabViewState, web: WebView, delayMs: Long = 0L,
                             onDone: ((JSONObject?) -> Unit)? = null) {
        host.postDelayed({
            if (webViews[tab.id] !== web) return@postDelayed
            web.evaluateJavascript(nativeActionScript) { raw ->
                val json = runCatching { JSONObject(JSONArray("[" + raw + "]").getString(0)) }.getOrNull()
                nativeLiked[tab.id] = json?.optJSONObject("like")?.optBoolean("on")
                nativeBookmarked[tab.id] = json?.optJSONObject("bm")?.optBoolean("on")
                json?.optJSONObject("av")?.let { av ->
                    val handle = av.optString("h")
                    if (handle.isNotBlank()) nativeAvatar[tab.id] = handle to av.optString("src")
                }
                onDone?.invoke(json)
            }
        }, delayMs)
    }

    /**
     * Master playlist first (it carries audio), else the best MP4, else the best video
     * variant plus the audio playlist. [urls] must all belong to one clip.
     */
    fun pickNativeStream(urls: List<String>): NativeXStream? {
        fun pixels(u: String): Int = Regex("(\\d{2,4})[x×](\\d{2,4})")
            .find(MediaCandidateResolver.resolution(u) ?: "")
            ?.let { it.groupValues[1].toInt() * it.groupValues[2].toInt() } ?: 0
        val hls = urls.filter { BrowserVideoDiscovery.kind(it) == "hls" }
        val master = hls.firstOrNull {
            !it.contains("/avc1/", true) && !it.contains("/mp4a/", true) &&
                !it.contains("/hevc/", true)
        }
        val mp4 = urls.filter { BrowserVideoDiscovery.kind(it) == "mp4" }
            .let { all -> all.filter { pixels(it) in 1..3_700_000 }.ifEmpty { all } }
            .maxByOrNull { pixels(it) }
        val avc = hls.filter { it.contains("/avc1/", true) }
        // Phones may not decode 4K smoothly: prefer up to 1080p for the variant.
        val variant = avc.filter { pixels(it) in 1..2_100_000 }.maxByOrNull { pixels(it) }
            ?: avc.minByOrNull { pixels(it).takeIf { p -> p > 0 } ?: Int.MAX_VALUE }
        val audio = hls.firstOrNull { it.contains("/mp4a/", true) }
        // Masters under /pl/s0/ (clips with subtitles) never show a picture in the
        // player: go straight to the single-quality variant + audio.
        val subtitled = master?.contains("/pl/s", true) == true
        return when {
            subtitled && variant != null -> NativeXStream(variant, audio, master, null)
            subtitled && mp4 != null -> NativeXStream(mp4, null, master, null)
            master != null && variant == null -> NativeXStream(master, null, mp4, null)
            master != null -> NativeXStream(master, null, variant, audio)
            mp4 != null -> NativeXStream(mp4, null, variant, audio)
            variant != null && audio != null -> NativeXStream(variant, audio)
            variant != null -> NativeXStream(variant)
            else -> null
        }
    }

    /** Hand a clip to the player on screen (or to the external player chosen in settings). */
    fun publishNativeStream(tab: TabViewState, web: WebView?, entry: NativeEntry, note: String) {
        nativeStreams[tab.id] = entry
        if (web != null) refreshNativeActions(tab, web, 400L)
        AppLog.log("原生播放", "來源 影片ID=" + entry.mediaId + " " + note)
        val external = DownloadSettings.streamPlayer(context)
        if (external != VideoPlayerApps.BUILT_IN && entry.stream.audio == null) {
            // Another app plays this clip once; the tab shows X's page meanwhile.
            nativeHidden[tab.id] = entry.pageUrl
            runCatching { VideoPlayerApps.openStream(context, entry.stream.video, external) }
                .onSuccess { AppLog.log("原生播放", "交給外部播放器 " + external) }
                .onFailure { e ->
                    nativeHidden.remove(tab.id)
                    AppLog.log("原生播放", "外部播放器失敗 " + (e.message ?: ""))
                    Toast.makeText(context, e.message ?: "外部播放器無法開啟，改用內建播放器",
                        Toast.LENGTH_SHORT).show()
                }
        }
    }

    /** Where the clip in the player stands: its stream address and the time. */
    val playerPosition = remember(context) { arrayOf("" to 0L) }

    /** The post whose clip was on screen last: marked in X's lists. */
    val lastSeenPost = remember(context) { arrayOf("") }

    /**
     * The built-in player covers this page: a viewer tab, or the main page when X opened its
     * own viewer there (a tap our list script did not catch, the author's media grid...).
     */
    fun nativeHere(tab: TabViewState): Boolean =
        !tab.webMode && (tab.parentTabId != null ||
            (tab.id == tabs.firstOrNull()?.id && tab.url.contains("/mediaviewer", ignoreCase = true)))

    /**
     * The tapped clip usually played inline in its list already, so its stream is known:
     * start it at once instead of waiting for X to load the viewer page.
     */
    fun startKnownClip(tab: TabViewState): Boolean {
        val pageUrl = tab.url
        if (tab.webMode ||
            !pageUrl.contains("/mediaviewer", ignoreCase = true) ||
            nativeStreams[tab.id]?.pageUrl == pageUrl) return false
        val postId = Regex("/status/(\\d+)").find(pageUrl)?.groupValues?.get(1) ?: return false
        val expected = tab.expectedClips[postId]
        // Looked up ahead of the swipe, or played before.
        val known = XClipLookup.get(postId)?.takeIf { expected == null || it.mediaId == expected }
        val mediaId = known?.mediaId ?: expected ?: return false
        val sources = (tabs.firstOrNull { it.id == tab.parentTabId } ?: tab).mediaSources.toList()
        val urls = (sources.filter {
            BrowserVideoDiscovery.kind(it) != null && MediaCandidateResolver.mediaId(it) == mediaId
        } + known?.urls.orEmpty()).distinct()
        val stream = pickNativeStream(urls) ?: return false
        // A lone picture-only variant would play without sound: let the page provide the rest.
        if (stream.audio == null && stream.video.contains("/avc1/", ignoreCase = true)) return false
        // Downloads look for the clip among this tab's own sources.
        urls.forEach { if (it !in tab.mediaSources) tab.mediaSources.add(it) }
        // Never keep the previous clip's author on this one while the page loads.
        if (known != null && known.handle.isNotBlank() && known.avatar.isNotBlank())
            nativeAvatar[tab.id] = known.handle to known.avatar
        else nativeAvatar.remove(tab.id)
        publishNativeStream(tab, webViews[tab.id], NativeEntry(pageUrl, stream, mediaId),
            "候選=" + urls.size + " 依據=" + (if (known != null) "預先查好" else "清單已載入"))
        // The author's avatar needs the page, which is still loading.
        for (delayMs in longArrayOf(1_500L, 2_500L, 4_000L)) host.postDelayed({
            val web = webViews[tab.id]
            if (web != null && tab.url == pageUrl && nativeAvatar[tab.id] == null)
                refreshNativeActions(tab, web)
        }, delayMs)
        return true
    }

    // Set where the search for a clip is defined (further down).
    var lookForClip: (TabViewState) -> Unit = {}

    /**
     * The post page should lead back to the player: look for the clip there; nothing after 20 s
     * on that page -> say so. A slow connection may show the failed page's address for long.
     */
    fun watchPostPage(
        tab: TabViewState, web: WebView, seconds: Int = 0, onPost: Int = 0,
        looked: Boolean = false, run: Int = ++tab.postWatch
    ) {
        host.postDelayed({
            if (run != tab.postWatch || webViews[tab.id] !== web || tabs.none { it.id == tab.id } ||
                nativeStreams[tab.id] != null || tab.webMode) return@postDelayed
            if (tab.url.contains("/mediaviewer", true)) {
                val look = seconds >= 2 && !looked
                if (look) lookForClip(tab)
                if (seconds < 90) watchPostPage(tab, web, seconds + 1, 0, looked || look, run)
            } else if (onPost < 20) watchPostPage(tab, web, seconds + 1, onPost + 1, false, run)
            else {
                AppLog.log("原生播放", "貼文頁也沒有影片，停止等待")
                tab.problem = tab.url to if (isOnline(context)) CLIP_NOT_FOUND else CLIP_NO_NETWORK
            }
        }, 1_000L)
    }

    /**
     * X sometimes leaves its player route frozen on a cold load: no <video>, or a video that
     * never gets data / controls (the viewer then shows a still frame, no progress bar).
     * Check after a few seconds; reload once, then fall back to the post page (the viewer
     * auto-enter then taps the player for the user).
     */
    fun viewerNoVideoFallback(
        tab: TabViewState, web: WebView, postId: String,
        delayMs: Long = 5000L, retried: Boolean = false, checks: Int = 0
    ) {
        host.postDelayed({
            if (webViews[tab.id] !== web || tabs.none { it.id == tab.id }) return@postDelayed
            // The user already moved on to another clip: this check is stale. Acting on it
            // reloaded an OLD clip ("亂跳").
            if (!tab.url.contains(postId) || tab.webMode) return@postDelayed
            // Built-in player already has this clip: the page's own (paused) video is
            // irrelevant and would look "stuck". Only a page without any video matters: the
            // next swipe needs it.
            val playing = nativeStreams[tab.id]?.pageUrl == tab.url
            web.evaluateJavascript(
                "(function(){var v=document.querySelector('video');if(!v){" +
                "return " + X_PAGE_LOADING_JS + "?'novideo:loading':'novideo';}" +
                "var c=!!document.querySelector('button[aria-label*=\"暫停\"],button[aria-label*=\"播放\"]," +
                "button[aria-label*=\"Pause\" i],button[aria-label*=\"Play\" i],button[aria-label*=\"靜音\"]," +
                "button[aria-label*=\"Mute\" i]');" +
                (if (playing) "" else "if(v.paused&&v.currentTime===0){try{v.play()}catch(e){}}") +
                "return ((v.readyState>=2||v.currentTime>0)&&c)?'ok':'stuck:'+v.readyState+':'+c})()"
            ) { raw ->
                val seen = raw.orEmpty().trim('"')
                // The clip plays already: reloading a page that is still loading only starts
                // it all over, and swipes need that page.
                if (playing && seen == "novideo:loading" && checks < 10 && webViews[tab.id] === web) {
                    viewerNoVideoFallback(tab, web, postId, 2000L, retried, checks + 1)
                    return@evaluateJavascript
                }
                val state = seen.removeSuffix(":loading")
                if (state == "ok" || webViews[tab.id] !== web) return@evaluateJavascript
                if (playing) {
                    if (state == "novideo" && !retried) {
                        AppLog.log("返回", "影片已播放，但播放頁是空的，重新載入 " + postId)
                        web.reload()
                        viewerNoVideoFallback(tab, web, postId, 6000L, true)
                    }
                    return@evaluateJavascript
                }
                if (!retried && state != "novideo") {
                    AppLog.log("返回", "播放頁卡住（" + state + "），重新載入一次 " + postId)
                    web.reload()
                    viewerNoVideoFallback(tab, web, postId, 6000L, true)
                } else {
                    AppLog.log("返回", "播放頁沒有正常載入（" + state + "），改走貼文頁 " + postId)
                    tab.autoEnterStarted = false
                    web.loadUrl("https://x.com/i/status/" + postId)
                    watchPostPage(tab, web)
                }
            }
        }, delayMs)
    }

    /** Opens an X video from a list in a new tab; the list's WebView stays untouched. */
    fun openViewerTab(parent: TabViewState, parentWeb: WebView?, url: String, clip: String = "") {
        if (!BrowserAddress.isWebUrl(url) || !BrowserVideoDiscovery.isXPage(url)) return
        // Silence the list's inline video before the tab is hidden.
        parentWeb?.evaluateJavascript(
            "document.querySelectorAll('video').forEach(function(v){try{v.pause()}catch(e){}})",
            null
        )
        AppLog.log("返回", "點清單影片 → 開檢視分頁 " + AppLog.maskNames(url).takeLast(30))
        // Free the tab limit: keep only this parent and its own chain of ancestors.
        val chain = HashSet<String>()
        var cursor: TabViewState? = parent
        while (cursor != null && chain.add(cursor.id)) {
            cursor = cursor.parentTabId?.let { id -> tabs.firstOrNull { it.id == id } }
        }
        closeStrayTabs(chain)
        val child = addTab(url, "X 影片")
        if (child == null) {
            AppLog.log("返回", "開不了檢視分頁（分頁已滿） 目前分頁=" + tabs.size)
            return
        }
        // Direct player route skips the post page. If it shows no video within a few
        // seconds (X refused a cold load), fall back to the post page + auto-enter.
        val postId = Regex("/status/(\\d+)").find(url)?.groupValues?.get(1)
        if (postId != null && clip.isNotBlank()) child.expectedClips[postId] = clip
        if (postId != null && url.endsWith("/mediaviewer", ignoreCase = true)) {
            webViews[child.id]?.let { viewerNoVideoFallback(child, it, postId) }
                ?: host.postDelayed({
                    webViews[child.id]?.let { viewerNoVideoFallback(child, it, postId, 4000L) }
                }, 1000L)
        }
        child.parentTabId = parent.id
        startKnownClip(child)
    }

    /** Back on a viewer tab: close it and return to the untouched list tab. */
    fun closeViewerTab(): Boolean {
        val tab = tabs.firstOrNull { it.id == activeId } ?: return false
        val parentId = tab.parentTabId ?: return false
        val parent = tabs.firstOrNull { it.id == parentId }
        if (!tab.webMode && XMediaNavigation.isMediaViewer(tab.url))
            postIdOf(tab.url)?.let { lastSeenPost[0] = it }
        if (parent != null) selectTab(parent)
        if (lastSeenPost[0].isNotEmpty())
            webViews[parentId]?.evaluateJavascript(xSeenMarkScript(lastSeenPost[0]), null)
        closeTab(tab.id)
        return true
    }

    /** The Likes / Bookmarks lists, whose order the viewer's up/down swipe follows. */
    fun isOrderedListUrl(url: String): Boolean {
        val path = runCatching { java.net.URI(url).path.orEmpty() }.getOrDefault("")
        return Regex("^/(?:i/bookmarks(?:/\\d+)?|i/history(?:/likes)?|[^/]+/likes)/?$").matches(path)
    }

    /**
     * Up/down in this viewer tab follows the page it was opened from: the Likes / Bookmarks
     * lists, or an author's page (that author's videos only). Not after going on to another
     * author inside this tab: that page's clips are not in the list underneath.
     */
    fun followsList(tab: TabViewState): Boolean {
        val parent = tab.parentTabId?.let { id -> tabs.firstOrNull { it.id == id } } ?: return false
        return tab.returnStack.isEmpty() &&
            (isOrderedListUrl(parent.url) || XMediaNavigation.isProfile(parent.url))
    }

    // 觀看書籤: the author's page on its way to the bookmarked post, and the text shown meanwhile.
    val listSeek = remember(context) { arrayOfNulls<ListSeek>(1) }
    var seekStatus by remember(context) { mutableStateOf<String?>(null) }
    // 繼續上次觀看: read once, before anything is played in this run.
    var lastPlace by remember(context) { mutableStateOf(LastWatched.get(context)) }
    val seekVisible by rememberUpdatedState(visible)
    // While the browser is not on screen the list is searched on a screen nobody sees.
    val hiddenScreen = remember(context) { arrayOfNulls<HiddenScreen>(1) }
    val seekHandler = remember(context) { android.os.Handler(android.os.Looper.getMainLooper()) }
    // Set further down: a new page for a tab; what the player does once the place is found
    // (viewer, direction swiped meanwhile or 0).
    val makeWebView = remember(context) { arrayOfNulls<(TabViewState) -> WebView>(1) }
    val seekDone = remember(context) { arrayOfNulls<(TabViewState, Int) -> Unit>(1) }

    var listDeadEnds by remember(context) { mutableIntStateOf(0) }
    val lastListStep = remember(context) { LongArray(1) }

    /** Stopped before the place was found: the next swipe goes on looking. */
    val lostSeek = remember(context) { arrayOfNulls<ListSeek>(1) }

    fun appStarted() = lifecycleOwner.lifecycle.currentState
        .isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)

    fun closeHiddenScreen() {
        hiddenScreen[0]?.close()
        hiddenScreen[0] = null
    }

    /** Runs [action] now, or as soon as the user is back at the browser. */
    fun onceInFront(action: () -> Unit) {
        if (seekVisible && appStarted()) action()
        else imageScope.launch {
            lifecycleOwner.lifecycle.untilStarted()
            snapshotFlow { seekVisible }.first { it }
            action()
        }
    }

    /**
     * [message]: why the post was not reached, "" when nobody waits. [located]: the list stands at
     * the clip; only then a swipe made meanwhile leads to the right one. [goOn]: worth looking on
     * at the next swipe.
     */
    fun endSeek(seek: ListSeek, message: String, located: Boolean = false, goOn: Boolean = false) {
        if (listSeek[0] !== seek) return
        listSeek[0] = null
        lostSeek[0] = if (goOn) seek else null
        seekStatus = null
        closeHiddenScreen()
        SeekService.stop()
        if (activeId != seek.tabId || !appStarted()) webViews[seek.tabId]?.onPause()
        // Not while the user is elsewhere: this may start the next clip.
        onceInFront {
            if (message.isNotEmpty() && (!seek.recovery || seek.pendingDir != 0))
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            if (located) tabs.firstOrNull { it.id == seek.viewerId && it.id == activeId }
                ?.let { seekDone[0]?.invoke(it, seek.pendingDir) }
        }
    }

    fun seekTick(seek: ListSeek, tries: Int = 0) {
        if (listSeek[0] !== seek) return
        val list = tabs.firstOrNull { it.id == seek.tabId }
        val onList = list != null &&
            list.url.substringBefore('?').trimEnd('/').equals(seek.url, ignoreCase = true)
        // The user went somewhere else. Right after the start the page before it (the home page
        // still loading) may show up once more: under the player nobody can have left the list.
        if (list == null || (!onList && (tries > 60 || activeId != seek.viewerId)) ||
            (activeId != seek.tabId && activeId != seek.viewerId)) {
            endSeek(seek, "")
            return
        }
        // App in the background, or another page of it on screen: go on out of sight. Where that
        // is not possible (or Android is short of memory), sleep until the user is back.
        val inFront = seekVisible && appStarted()
        if (!inFront) {
            val page = webViews[list.id]
            if (hiddenScreen[0] == null && page != null && !seek.recovery && activeId == seek.viewerId &&
                (appStarted() || SeekService.wanted)) {
                hiddenScreen[0] = HiddenScreen.open(context, seek.width, seek.height)
                if (hiddenScreen[0] != null) AppLog.log("書籤", "在背景繼續找位置")
            }
            if (page == null || hiddenScreen[0] == null || !(appStarted() || SeekService.wanted)) {
                closeHiddenScreen()
                SeekService.stop()
                onceInFront { seekTick(seek, tries) }
                return
            }
            hiddenScreen[0]?.show(page)
        } else {
            closeHiddenScreen()
            seek.width = host.width
            seek.height = host.height
        }
        if (tries > 800) {
            AppLog.log("書籤", "找太久，停止")
            endSeek(seek, seek.clipName +
                "的位置太遠，還沒找到。上下滑會從目前找到的地方繼續找", goOn = true)
            return
        }
        // Without a network no more posts come: that is not the end of the list.
        if (!isOnline(context)) {
            if (++seek.offline > 300) {
                AppLog.log("書籤", "沒有網路，停止")
                endSeek(seek, "沒有網路，還沒找到" + seek.clipName + "的位置。上下滑會繼續找", goOn = true)
                return
            }
            if (seek.offline == 1) AppLog.log("書籤", "沒有網路，等恢復再找")
            if (seek.pendingDir != 0 || activeId == list.id) seekStatus = "沒有網路，恢復後繼續找位置"
            seekHandler.postDelayed({ seekTick(seek, tries) }, 2_000L)
            return
        }
        if (seek.offline > 0) {
            seek.offline = 0
            AppLog.log("書籤", "網路恢復，繼續找")
            // Not even the page itself had been loaded.
            if (seek.posts == 0) webViews[list.id]?.loadUrl(seek.url)
        }
        val web = webViews[list.id] ?: (makeWebView[0] ?: return)(list).also {
            webViews[list.id] = it
            // Moved to the clip here, not to where the list stood before.
            list.restoreTarget = null
        }
        // Behind the player, but awake, so that X loads more posts.
        if (web.parent == null) host.addView(web, 0, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        web.onResume()
        // One question at a time: a busy page would answer a pile of them at once, without having
        // had the time to load anything in between, and that looks like the end of the list.
        if (seek.asked !== web) web.evaluateJavascript(xListSeekScript(seek.postId, seek.handle,
            runCatching { java.net.URI(seek.url).path.orEmpty() }.getOrDefault(""), activeId != list.id)
            .also { seek.asked = web }) { raw ->
            if (seek.asked === web) seek.asked = null
            if (listSeek[0] !== seek) return@evaluateJavascript
            val state = raw.orEmpty().trim('"')
            if (state in setOf("found", "passed", "end")) {
                AppLog.log("書籤", "定位結果=" + state + " 次數=" + tries)
                endSeek(seek, when (state) {
                    "passed" -> seek.clipName + "已不在作者頁，從它原本的位置繼續"
                    "end" -> if (seek.bookmark) "作者頁裡找不到書籤的位置" else "清單裡找不到這部影片的位置，請按返回重新選影片"
                    else -> ""
                }, located = state != "end")
            } else state.toIntOrNull()?.let {
                seek.posts = it
                // The clip plays meanwhile: nothing in its way until a swipe has to wait.
                seekStatus = if (seek.pendingDir == 0 && activeId != list.id) null
                    else seek.status + (if (it > 0) " 已看過 " + it + " 則" else "")
            }
        }
        seekHandler.postDelayed({ seekTick(seek, tries + 1) }, 350L)
    }

    /**
     * Android drops X's pages when memory runs low. The clip plays on, but without the list
     * underneath a swipe led nowhere: load the list again and find the clip's place in it.
     */
    fun recoverList(tab: TabViewState): ListSeek? {
        val parent = tab.parentTabId?.let { id -> tabs.firstOrNull { it.id == id } } ?: return null
        if (listSeek[0] != null || webViews[parent.id] != null || !followsList(tab)) return null
        val postId = postIdOf(tab.url) ?: return null
        AppLog.log("返回", "清單已被系統清掉，重新載入並找回位置")
        val owner = if (isOrderedListUrl(parent.url)) "" else XMediaNavigation.profileOf(parent.url)
        return ListSeek(parent.id, tab.id, postId, owner,
            parent.url.substringBefore('?').trimEnd('/'), recovery = true).also {
            listSeek[0] = it
            seekTick(it)
        }
    }

    /** The list under this viewer is still being moved to the clip: swipe afterwards. */
    fun waitsForSeek(tab: TabViewState, dir: Int): Boolean {
        val seek = listSeek[0]?.takeIf { it.viewerId == tab.id }
            ?: lostSeek[0]?.takeIf { it.viewerId == tab.id && it.postId == postIdOf(tab.url) }?.again()?.also {
                lostSeek[0] = null
                listSeek[0] = it
                seekHandler.post { seekTick(it) }
            } ?: recoverList(tab) ?: return false
        seek.pendingDir = dir
        if (seekStatus == null) seekStatus = seek.status
        Toast.makeText(context, seek.status.trimEnd('…') + "，完成後自動換片（點一下畫面可取消）", Toast.LENGTH_SHORT).show()
        return true
    }

    /** Swipe in a viewer tab: show the previous/next video of the list tab underneath. */
    fun stepListVideo(tab: TabViewState, dir: Int) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastListStep[0] < 900L) return
        val parent = tab.parentTabId?.let { id -> tabs.firstOrNull { it.id == id } } ?: return
        if (!followsList(tab) || waitsForSeek(tab, dir)) return
        val ofAuthor = XMediaNavigation.isProfile(parent.url) && !isOrderedListUrl(parent.url)
        val parentWeb = webViews[parent.id]
        val viewerWeb = webViews[tab.id] ?: return
        val cur = Regex("/status/(\\d+)").find(tab.url)?.groupValues?.get(1) ?: return
        if (parentWeb == null) {
            AppLog.log("返回", "清單分頁已不在記憶體，無法上下切換")
            return
        }
        lastListStep[0] = now
        val run = ++tab.feedRun
        fun attempt(tries: Int) {
          parentWeb.evaluateJavascript(xListNeighborScript(cur, dir, tries == 0,
              XClipLookup.postsWithoutVideo())) { raw ->
            if (run != tab.feedRun) {
                // Cancelled by a tap (not by a newer swipe, which goes on in the same list).
                if (!tab.feedWaits && tries > 0 && webViews[parent.id] === parentWeb) {
                    parentWeb.evaluateJavascript(X_LIST_RETURN_JS, null)
                    if (activeId != parent.id) parentWeb.onPause()
                }
                return@evaluateJavascript
            }
            val text = raw.orEmpty().trim('"').replace("\\\"", "\"")
            val woken = tries > 0 || tab.feedWaits
            tab.feedWaits = false
            AppLog.log("返回", "清單" + (if (dir > 0) "下" else "上") + "一則 目前=" + cur + " 結果=" + AppLog.maskNames(text).take(60))
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (json == null && text == "more" && tries < 25) {
                tab.feedWaits = true
                // The paused, detached list tab cannot load more posts. Attach it (behind the
                // viewer, out of sight), let X fetch the next page, and try again.
                if (parentWeb.parent == null) {
                    host.addView(parentWeb, 0, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                }
                parentWeb.onResume()
                parentWeb.evaluateJavascript(
                    "document.querySelectorAll('video').forEach(function(v){v.muted=true;try{v.pause()}catch(e){}})", null)
                if (tries == 0) Toast.makeText(context,
                    (if (ofAuthor) "尋找這位作者的其他影片…" else "尋找清單中的其他影片…") + "（點一下畫面可取消）", Toast.LENGTH_SHORT).show()
                lastListStep[0] = android.os.SystemClock.elapsedRealtime()
                host.postDelayed({
                    if (webViews[tab.id] === viewerWeb && tabs.any { it.id == tab.id }) attempt(tries + 1)
                    // Closed while searching: the list goes back to where it was.
                    else {
                        tab.feedWaits = false
                        if (webViews[parent.id] === parentWeb) parentWeb.evaluateJavascript(X_LIST_RETURN_JS, null)
                    }
                }, 900L)
                return@evaluateJavascript
            }
            if (json == null) {
                if (tries > 0 && activeId != parent.id) {
                    parentWeb.evaluateJavascript(X_LIST_RETURN_JS, null)
                    parentWeb.onPause()
                }
                Toast.makeText(
                    context,
                    if (ofAuthor && text != "lost")
                        (if (dir > 0) "這位作者沒有更多影片了" else "已是這位作者的第一支影片")
                    else if (text == "more") "附近沒有找到其他影片"
                    else if (text == "none") (if (dir > 0) "已是清單最後一則" else "已是清單第一則")
                    else "找不到清單中的位置",
                    Toast.LENGTH_SHORT
                ).show()
                lastListStep[0] = 0L
                listDeadEnds++
                return@evaluateJavascript
            }
            // The list was woken up to load more: back to sleep (it kept running behind
            // the player), unless it is the page on screen by now.
            if (woken && activeId != parent.id) parentWeb.onPause()
            val id = json.optString("id")
            val handle = json.optString("h")
            if (id.isBlank() || webViews[tab.id] !== viewerWeb) return@evaluateJavascript
            json.optString("v").takeIf { it.isNotBlank() }?.let { tab.expectedClips[id] = it }
            viewerWeb.loadUrl("https://x.com/" + handle + "/status/" + id + "/mediaviewer")
            viewerNoVideoFallback(tab, viewerWeb, id)
          }
        }
        attempt(0)
    }

    /**
     * While a clip plays, find out the video of the next post in the list underneath, so a
     * swipe starts it at once. The list is only looked at, never scrolled (Back must return
     * to the same place); if X has not rendered the next post yet, the list is woken up
     * briefly behind the player.
     */
    fun prepareNextClip(tab: TabViewState, pageUrl: String, woken: Boolean = false, hops: Int = 0) {
        if (tab.id != activeId || tab.url != pageUrl || tab.webMode || !followsList(tab)) return
        if (listSeek[0]?.viewerId == tab.id) return
        if (DownloadSettings.streamPlayer(context) != VideoPlayerApps.BUILT_IN) return
        val parentId = tab.parentTabId ?: return
        val parentWeb = webViews[parentId] ?: return
        val cur = Regex("/status/(\\d+)").find(pageUrl)?.groupValues?.get(1) ?: return
        parentWeb.evaluateJavascript(xListNeighborScript(cur, tab.swipeDir, true,
            XClipLookup.postsWithoutVideo(), peek = true)) { raw ->
            if (tab.id != activeId || tab.url != pageUrl) return@evaluateJavascript
            val json = runCatching {
                JSONObject(raw.orEmpty().trim('"').replace("\\\"", "\""))
            }.getOrNull()
            val id = json?.optString("id").orEmpty()
            if (id.isNotBlank() && !XClipLookup.ready) {
                // The clip can start before X's page has loaded (and shown how to ask).
                if (hops < 4) host.postDelayed({ prepareNextClip(tab, pageUrl, woken, hops + 1) }, 1_500L)
            } else if (id.isNotBlank()) {
                XClipLookup.fetch(id, json?.optString("v").orEmpty()) {
                    // Only pictures there: look one post further.
                    if (hops < 4 && id in XClipLookup.postsWithoutVideo())
                        host.post { prepareNextClip(tab, pageUrl, woken, hops + 1) }
                }
            } else if (!woken && raw?.contains("none") == true) {
                if (parentWeb.parent == null) {
                    host.addView(parentWeb, 0, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                }
                parentWeb.onResume()
                val hush = "document.querySelectorAll('video').forEach(function(v){v.muted=true;try{v.pause()}catch(e){}})"
                parentWeb.evaluateJavascript(hush, null)
                host.postDelayed({
                    if (webViews[parentId] === parentWeb && activeId != parentId) {
                        parentWeb.evaluateJavascript(hush, null)
                        // A swipe that is loading more posts right now puts it to sleep itself.
                        if (tab.url == pageUrl &&
                            android.os.SystemClock.elapsedRealtime() - lastListStep[0] > 2_000L)
                            parentWeb.onPause()
                    }
                    prepareNextClip(tab, pageUrl, true, hops)
                }, 1_500L)
            }
        }
    }

    /**
     * Native player opened from Home: an up/down swipe follows X's own recommendations,
     * i.e. scrolls X's viewer underneath by one card; the URL change then makes the
     * native player pick up that clip.
     */
    fun stepXFeed(tab: TabViewState, dir: Int, tries: Int = 0, run: Int = ++tab.feedRun, reloaded: Boolean = false) {
        val web = webViews[tab.id] ?: return
        val fromUrl = tab.url
        // X stacks one full-height card per clip. Align the NEXT/PREVIOUS card exactly with
        // the top of the scroller (scrolling by the viewport height drifted a few pixels per
        // card and sometimes landed between two clips).
        web.evaluateJavascript(
            "(function(d){var vids=Array.prototype.slice.call(document.querySelectorAll('video'));" +
                "if(!vids.length)return " + X_PAGE_LOADING_JS + "?'novideo:loading':'novideo';" +
                "var sc=" + X_VIEWER_SCROLLER_JS + ";var sr=sc.getBoundingClientRect();" +
                "var top0=sc===document.scrollingElement||sc===document.documentElement?0:sr.top;" +
                "var h=sc.clientHeight||innerHeight;" +
                "function card(v){var el=v;while(el.parentElement&&el.parentElement!==sc&&" +
                "el.offsetHeight<h*0.9)el=el.parentElement;return el;}" +
                "var cards=[];vids.forEach(function(v){var c=card(v);if(cards.indexOf(c)<0)cards.push(c);});" +
                "cards.sort(function(a,b){return a.getBoundingClientRect().top-b.getBoundingClientRect().top;});" +
                "var cur=0,best=1e9;cards.forEach(function(c,i){var t=Math.abs(c.getBoundingClientRect().top-top0);" +
                "if(t<best){best=t;cur=i;}});" +
                // Ads: a promoted label, or no Like / Bookmark buttons on the card -> skip.
                "function isAd(c){var t=(c.innerText||'');" +
                "if(/(^|\\n)\\s*(推廣|廣告|贊助|Promoted|Sponsored|Ad)\\s*($|\\n)/i.test(t))return true;" +
                // Buttons may sit in an overlay outside the card element: match by position.
                "var r=c.getBoundingClientRect(),has=false;" +
                "document.querySelectorAll('[aria-label*=\"喜歡\"],[aria-label*=\"Like\" i],[aria-label*=\"書籤\"],[aria-label*=\"Bookmark\" i]').forEach(function(b){" +
                "var q=b.getBoundingClientRect();var cy=(q.top+q.bottom)/2;if(q.width>0&&cy>=r.top&&cy<=r.bottom)has=true;});" +
                "return !has;}" +
                "var k=cur+d,ads=0;while(cards[k]&&isAd(cards[k])&&ads<5){k+=d;ads++;}" +
                "var target=cards[k];" +
                "if(!target){var y0=sc.scrollTop;sc.scrollBy({top:d*h*(ads+1),behavior:'instant'});" +
                "return (Math.abs(sc.scrollTop-y0)<2?'end':'more')+' ads='+ads;}" +
                "sc.scrollBy({top:target.getBoundingClientRect().top-top0,behavior:'instant'});" +
                "return 'card '+k+'/'+cards.length+(ads?' 跳過廣告='+ads:'');})(" + dir + ")"
        ) { raw ->
            // The clip can start before X's page is ready (slow after coming back from an
            // author's page), or its next card is not there yet: go on as soon as it is.
            // One swipe waits at a time, or every swipe made meanwhile would skip a clip.
            val waits = raw?.contains("novideo") == true || (dir > 0 && raw?.contains("end ads") == true)
            if (!waits || tries == 0) AppLog.log("原生播放", "首頁推薦" + (if (dir > 0) "下" else "上") + "一則 " + raw +
                (if (tries > 0) " 等待=" + tries else ""))
            if (run != tab.feedRun) return@evaluateJavascript
            tab.feedWaits = waits
            if (!waits) return@evaluateJavascript
            var next = tries + 1
            var fresh = reloaded
            if (tries >= 40 && !(raw?.contains("loading") == true && tries < 100)) {
                val empty = raw?.contains("novideo") == true
                if (empty && !reloaded && isOnline(context)) {
                    // Loaded long ago and still empty: it does not come any more by itself.
                    AppLog.log("原生播放", "播放頁一直是空的，重新載入")
                    web.reload()
                    next = 1
                    fresh = true
                } else {
                    AppLog.log("原生播放", "首頁推薦一直沒載入，停止等待")
                    tab.feedWaits = false
                    listDeadEnds++
                    Toast.makeText(context, if (!isOnline(context)) "沒有網路，載不到下一部"
                        else if (empty) "下一部載不出來，請按返回重新選影片" else "沒有更多影片了", Toast.LENGTH_LONG).show()
                    return@evaluateJavascript
                }
            }
            if (tries == 2 && !reloaded)
                Toast.makeText(context, "下一部還在載入，好了會自動換（點一下畫面可取消）", Toast.LENGTH_SHORT).show()
            host.postDelayed({
                if (run != tab.feedRun) return@postDelayed
                if (webViews[tab.id] === web && tab.url == fromUrl && tab.id == activeId)
                    stepXFeed(tab, dir, next, run, fresh)
                else tab.feedWaits = false
            }, 500L)
        }
    }

    /** The user goes on with the clip on screen: forget a swipe that still waits for the page. True: there was one. */
    fun stayOnClip(tab: TabViewState): Boolean {
        // A swipe noted while the clip's place in the list is still being searched.
        val seek = listSeek[0]?.takeIf { it.viewerId == tab.id && it.pendingDir != 0 }
        if (seek != null) {
            seek.pendingDir = 0
            seekStatus = null
            AppLog.log("書籤", "取消換片，繼續找位置")
            Toast.makeText(context, "已取消換片", Toast.LENGTH_SHORT).show()
            return true
        }
        if (!tab.feedWaits) return false
        tab.feedWaits = false
        tab.feedRun++
        tab.pollRun++
        listDeadEnds++
        AppLog.log("原生播放", "取消等待下一部")
        Toast.makeText(context, "已取消換片", Toast.LENGTH_SHORT).show()
        return true
    }

    /** A real finger-like tap on the WebView at view-pixel coordinates. */
    fun tapWebView(web: WebView, x: Float, y: Float) {
        val down = android.os.SystemClock.uptimeMillis()
        val press = android.view.MotionEvent.obtain(
            down, down, android.view.MotionEvent.ACTION_DOWN, x, y, 0
        )
        web.dispatchTouchEvent(press)
        press.recycle()
        web.postDelayed({
            val up = android.os.SystemClock.uptimeMillis()
            val release = android.view.MotionEvent.obtain(
                down, up, android.view.MotionEvent.ACTION_UP, x, y, 0
            )
            web.dispatchTouchEvent(release)
            release.recycle()
        }, 70L)
    }

    /** Taps X's own Like ("like") or Bookmark ("bm") button with a real touch. */
    fun tapNativeAction(tab: TabViewState, which: String, onlyTurnOn: Boolean = false, tries: Int = 0) {
        val web = webViews[tab.id] ?: return
        val pageUrl = tab.url
        refreshNativeActions(tab, web, if (tries > 0) 800L else 0L) { json ->
            if (tab.url != pageUrl) return@refreshNativeActions
            val button = json?.optJSONObject(which)
            // Already liked / bookmarked on X: another tap would remove it.
            if (onlyTurnOn && button?.optBoolean("on") == true) return@refreshNativeActions
            if (button == null && tries < 6) {
                // The page may still be loading behind the player.
                tapNativeAction(tab, which, onlyTurnOn, tries + 1)
                return@refreshNativeActions
            }
            if (button == null) {
                Toast.makeText(context, "找不到 X 的" + (if (which == "like") "喜歡" else "書籤") +
                    "按鈕，請稍後再試", Toast.LENGTH_SHORT).show()
                return@refreshNativeActions
            }
            val dpr = json.optDouble("dpr", 1.0)
            tapWebView(web, (button.optDouble("x") * dpr).toFloat(), (button.optDouble("y") * dpr).toFloat())
            AppLog.log("原生播放", "按 " + which + " 原本=" + button.optBoolean("on"))
            refreshNativeActions(tab, web, 900L)
        }
    }

    /**
     * Native player: find the stream X's page player requested for the clip on screen
     * (same media-ID matching as downloads). Master playlist first (it carries audio),
     * else the best MP4, else the best video variant plus the audio playlist.
     */
    fun resolveNativeStream(tab: TabViewState, web: WebView) {
        if (startKnownClip(tab)) return
        val pageUrl = tab.url
        web.evaluateJavascript(BrowserVideoDiscovery.ACTIVE_VIDEO_SCAN_SCRIPT) { raw ->
            if (tab.url != pageUrl) return@evaluateJavascript
            val scanned = BrowserVideoDiscovery.decode(raw).videos.singleOrNull()
            val now = android.os.SystemClock.elapsedRealtime()
            if (tab.resolvingUrl != pageUrl) {
                tab.resolvingUrl = pageUrl
                tab.resolvingSince = now
            }
            // The clip that was tapped wins. X preloads the next one, so what the page is
            // downloading can be another clip; only if the tapped one never loads (e.g. the
            // second clip of a post) take what is on screen.
            val expected = Regex("/status/(\\d+)").find(pageUrl)?.groupValues?.get(1)
                ?.let { tab.expectedClips[it] }.orEmpty()
            val waited = now - tab.resolvingSince
            val seen = scanned?.mediaId.orEmpty()
            val sure = scanned?.mediaIdSure == true
            val useExpected = expected.isNotBlank() &&
                (seen.isBlank() || waited < (if (sure) 3_500L else 8_000L))
            val mediaId = if (useExpected) expected else seen
            val basis = when {
                useExpected -> "點擊"
                sure -> "畫面"
                else -> "推測"
            }
            if (mediaId.isBlank()) return@evaluateJavascript
            // Right after a swipe the previous clip can still be the "active" one in the DOM:
            // never re-play it for the new page.
            val previous = nativeStreams[tab.id]
            if (previous != null && previous.pageUrl != pageUrl && previous.mediaId == mediaId) {
                val post = Regex("/status/(\\d+)").find(pageUrl)?.groupValues?.get(1)
                if (post != null && post ==
                    Regex("/status/(\\d+)").find(previous.pageUrl)?.groupValues?.get(1)) {
                    // Same post, X only rewrote its address: keep playing.
                    nativeStreams[tab.id] = previous.copy(pageUrl = pageUrl)
                    return@evaluateJavascript
                }
                // Two posts can share one clip: believe it once the page has settled.
                if (!useExpected && (!sure || waited < 3_000L)) return@evaluateJavascript
            }
            web.evaluateJavascript(BrowserVideoDiscovery.RESOURCE_SCAN_SCRIPT) { res ->
                if (tab.url != pageUrl || webViews[tab.id] !== web) return@evaluateJavascript
                val urls = (tab.mediaSources + BrowserVideoDiscovery.decodeResourceList(res))
                    .filter { BrowserVideoDiscovery.kind(it) != null &&
                        MediaCandidateResolver.mediaId(it) == mediaId }
                    .distinct()
                // A busy page answers several questions at once: only the first answer counts
                // (each one would open an external player again).
                if (nativeStreams[tab.id]?.pageUrl == pageUrl) return@evaluateJavascript
                val stream = pickNativeStream(urls)
                if (stream == null) {
                    if (nativeWaitLogged.add(pageUrl)) {
                        AppLog.log("原生播放", "等待 X 載入影片來源 影片ID=" + mediaId + " 已捕捉=" + urls.size)
                    }
                    return@evaluateJavascript
                }
                // Swiping back to it later starts at once.
                if (useExpected || sure) Regex("/status/(\\d+)").find(pageUrl)?.groupValues?.get(1)
                    ?.let { XClipLookup.remember(it, XClip(mediaId, urls)) }
                publishNativeStream(tab, web, NativeEntry(pageUrl, stream, mediaId),
                    "候選=" + urls.size + " 依據=" + basis +
                        (if (seen.isNotBlank() && seen != mediaId) " 畫面判斷=" + seen else ""))
            }
        }
    }

    /** After a swipe: look for the new clip's stream every 300ms instead of every tick. */
    fun pollNativeStream(
        tab: TabViewState, fromUrl: String = tab.url, attempt: Int = 0,
        dir: Int = 0, skips: Int = 0, waited: Int = 0,
        run: Int = ++tab.pollRun
    ) {
        // [waited]: tries before the page moved on (a list may have to load more posts first).
        if (attempt == 0) tab.problem = null
        if (waited > 130) return
        if (attempt > 90) {
            val url = tab.url
            if (run == tab.pollRun && url.contains("/mediaviewer", true) && nativeStreams[tab.id]?.pageUrl != url) {
                AppLog.log("原生播放", "找不到影片來源，停止等待")
                tab.problem = url to if (isOnline(context)) CLIP_NOT_FOUND else CLIP_NO_NETWORK
            }
            return
        }
        host.postDelayed({
            val web = webViews[tab.id] ?: return@postDelayed
            // A newer swipe has its own search; two of them would skip cards twice.
            if (run != tab.pollRun || tabs.none { it.id == tab.id }) return@postDelayed
            // Still on the old clip's page: X has not moved yet, keep waiting.
            if (tab.url == fromUrl) {
                // As long as the swipe waits for the page (stepXFeed ends that), so does this.
                pollNativeStream(tab, fromUrl, 1, dir, skips, if (tab.feedWaits) waited else waited + 1, run)
                return@postDelayed
            } else {
                if (!tab.url.contains("/mediaviewer", true)) return@postDelayed
                if (nativeStreams[tab.id]?.pageUrl == tab.url) return@postDelayed
                // A card with nothing playable (an ad, a photo-only post...): after ~2.7s move
                // on in the same direction instead of spinning forever.
                val inList = followsList(tab)
                // A list step reloads the page (slower) -> wait ~5s there, ~2.7s in the feed.
                val limit = if (inList) 24 else 14
                // A clip that only loads slowly is not such a card: give it 15 seconds. Without a
                // network nothing can be told apart, so nothing is passed over.
                if (attempt >= limit && dir != 0 && skips < 3 && !isOnline(context)) {
                    tab.problem = tab.url to "沒有網路，恢復後會自動載入"
                    host.postDelayed({
                        if (run == tab.pollRun) pollNativeStream(tab, fromUrl, limit, dir, skips, waited, run)
                    }, 1_000L)
                    return@postDelayed
                }
                if (attempt >= limit && tab.problem != null) tab.problem = null
                if (attempt == limit && dir != 0 && skips < 3) {
                    web.evaluateJavascript(X_VIEWER_KIND_SCRIPT) { raw ->
                        if (run != tab.pollRun) return@evaluateJavascript
                        val kind = raw?.trim('"').orEmpty()
                        if (kind != "photo") AppLog.log("原生播放", "載入較慢，再等一下 " + kind)
                        // Nothing drawn yet: 6 more seconds. A picture: go on right away.
                        val from = when (kind) { "video" -> limit + 1; "photo" -> 75; else -> 45 }
                        pollNativeStream(tab, fromUrl, from, dir, skips, waited, run)
                    }
                    return@postDelayed
                }
                if (attempt >= 75 && dir != 0 && skips < 3) {
                    AppLog.log("原生播放", "這張沒有可播影片，自動跳過 " + AppLog.maskNames(tab.url).takeLast(40))
                    val here = tab.url
                    if (inList) {
                        lastListStep[0] = 0L
                        stepListVideo(tab, dir)
                    } else stepXFeed(tab, dir)
                    pollNativeStream(tab, here, 0, dir, skips + 1)
                    return@postDelayed
                }
                resolveNativeStream(tab, web)
            }
            pollNativeStream(tab, fromUrl, attempt + 1, dir, skips, waited, run)
        }, if (attempt == 0) 220L else 200L)
    }

    lookForClip = { tab ->
        pollNativeStream(tab, fromUrl = "")
        // The clip's address is known only once X's page loads it: a page that was loaded
        // again may wait for a tap.
        for (delayMs in longArrayOf(1_000L, 4_000L, 8_000L, 12_000L)) host.postDelayed({
            if (tab.url.contains("/mediaviewer", true) && nativeStreams[tab.id] == null && !tab.webMode)
                webViews[tab.id]?.evaluateJavascript(
                    "(function(){var v=document.querySelector('video');" +
                        "if(v&&v.paused&&v.currentTime===0){v.muted=true;v.play().catch(function(){})}})()", null)
        }, delayMs)
    }

    /** Tapped on "載不到這部影片": load its page again and look once more. */
    fun retryClip(tab: TabViewState) {
        val web = webViews[tab.id] ?: return
        if (!isOnline(context)) {
            // Loading again now would only replace X's page with an error page.
            Toast.makeText(context, "目前沒有網路", Toast.LENGTH_SHORT).show()
            return
        }
        AppLog.log("原生播放", "重試載入影片")
        tab.problem = null
        tab.webMode = false
        web.reload()
        if (tab.url.contains("/mediaviewer", true)) lookForClip(tab)
        else {
            tab.autoEnterStarted = false
            watchPostPage(tab, web)
        }
    }

    /**
     * A viewer page opened while browsing a profile in a viewer tab: X uses the same address
     * for videos and pictures, so look at what is shown. Video -> built-in player, picture ->
     * X's page stays visible.
     */
    fun decideViewer(tab: TabViewState, web: WebView, url: String, attempt: Int = 0) {
        if (attempt > 90) return
        // Neither found: show the page rather than a black screen, but keep looking (a slow
        // connection used to leave X's own player on screen for good).
        if (attempt == 25 && nativeStreams[tab.id]?.pageUrl != url) tab.webMode = true
        host.postDelayed({
            if (webViews[tab.id] !== web || tab.url != url) return@postDelayed
            web.evaluateJavascript(X_VIEWER_KIND_SCRIPT) { raw ->
                if (webViews[tab.id] !== web || tab.url != url) return@evaluateJavascript
                when (raw?.trim('"')) {
                    "video" -> {
                        if (tab.webMode) AppLog.log("原生播放", "這是影片，改用內建播放器 " + AppLog.maskNames(url).takeLast(40))
                        tab.webMode = false
                        web.evaluateJavascript(X_VIEWER_SILENCE_SCRIPT, null)
                        pollNativeStream(tab, fromUrl = "")
                        return@evaluateJavascript
                    }
                    "photo" -> if (!tab.webMode) {
                        AppLog.log("原生播放", "這是圖片，顯示網頁 " + AppLog.maskNames(url).takeLast(40))
                        tab.webMode = true
                    }
                }
                decideViewer(tab, web, url, attempt + 1)
            }
        }, if (attempt < 25) 200L else 1_000L)
    }

    /** Close a login/popup tab and return to the page that opened it. */
    fun closePopupTab(id: String): Boolean {
        val parentId = popupParents.remove(id) ?: return false
        val parent = tabs.firstOrNull { it.id == parentId }
        if (parent != null) selectTab(parent)
        closeTab(id)
        return true
    }

    /**
     * In a viewer tab, wait for the inline player and tap it (up to 3 times, until
     * X's playback viewer is open), doing the "second tap" for the user.
     */
    fun autoEnterViewer(tab: TabViewState, web: WebView, attempt: Int = 0, taps: Int = 0) {
        if (attempt > 45 || taps >= 3) return
        web.postDelayed({
            if (webViews[tab.id] !== web || tab.parentTabId == null || tab.id != activeId ||
                tab.webMode) {
                return@postDelayed
            }
            web.evaluateJavascript(X_VIEWER_PROBE_SCRIPT) { raw ->
                val json = runCatching {
                    JSONObject(JSONArray("[" + raw + "]").getString(0))
                }.getOrNull()
                if (json?.optBoolean("open") == true) return@evaluateJavascript
                if (json != null && json.optBoolean("ready")) {
                    val dpr = json.optDouble("dpr", 1.0)
                    tapWebView(
                        web,
                        (json.optDouble("x") * dpr).toFloat(),
                        (json.optDouble("y") * dpr).toFloat()
                    )
                    autoEnterViewer(tab, web, attempt + 1, taps + 1)
                } else autoEnterViewer(tab, web, attempt + 1, taps)
            }
        }, if (taps > 0) 1300L else 450L)
    }

    // Every WebView gets its own navigation state, cookies are shared normally
    // by Android WebView, and all navigation stays within the app.
    fun saveImages(urls: List<String>) {
        val ua = webViews[activeId]?.settings?.userAgentString.orEmpty()
        Toast.makeText(context, "圖片下載中…", Toast.LENGTH_SHORT).show()
        imageScope.launch {
            val n = XImageSaver.save(context, urls, ua)
            Toast.makeText(context,
                if (n > 0) "已存到相簿（Pictures/myX）" else "圖片下載失敗，請再試一次",
                Toast.LENGTH_SHORT).show()
        }
    }

    fun confirmSaveImage(url: String) {
        android.app.AlertDialog.Builder(context)
            .setTitle("下載圖片")
            .setMessage("以原始尺寸存到相簿（Pictures/myX）？")
            .setPositiveButton("下載") { _, _ -> saveImages(listOf(url)) }
            .setNegativeButton("取消", null)
            .show()
    }

    fun createWebView(tab: TabViewState, initialLoad: Boolean = true): WebView {
        val web = WebView(context)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.loadsImagesAutomatically = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        // Avoid WebView's page-level pinch zoom competing with the X media
        // pinch detector. Other websites retain their usual browser zoom.
        web.settings.setSupportZoom(!BrowserVideoDiscovery.isXPage(tab.url))
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        web.settings.setSupportMultipleWindows(true)
        web.settings.javaScriptCanOpenWindowsAutomatically = false
        web.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.settings.textZoom = if (BrowserVideoDiscovery.isXPage(tab.url))
            currentXOptions.fontSizePercent.coerceIn(80, 160) else 100

        fun updateUrl(url: String) {
            // X font-size setting follows SPA navigation and never affects other sites.
            val textZoom = if (BrowserVideoDiscovery.isXPage(url))
                currentXOptions.fontSizePercent.coerceIn(80, 160) else 100
            if (web.settings.textZoom != textZoom) web.settings.textZoom = textZoom
            web.settings.setSupportZoom(!BrowserVideoDiscovery.isXPage(url))
            if (!BrowserAddress.isWebUrl(url) && url != BrowserAddress.BLANK_TAB) return
            if (tab.url != url) {
                val previousWasX = BrowserVideoDiscovery.isXPage(tab.url)
                val oldPage = tab.url
                val gallerySwipe = XMediaNavigation.isMediaSwipe(oldPage, url)
                if (BrowserAddress.isWebUrl(oldPage) && tab.scrollY > 0) {
                    val saved = tab.scrollByUrl[oldPage]
                    if (saved == null || saved.native < tab.scrollY) {
                        tab.scrollByUrl[oldPage] = (saved ?: BrowserScrollPoint())
                            .copy(native = tab.scrollY)
                    }
                }
                if (!gallerySwipe) tab.scrollY = 0
                // X replaces the clip's history entry when going to a profile, so Back would
                // land on some other, earlier clip: remember the clip that was left. Pages
                // opened from the profile are in the normal history (Back keeps their place).
                val wasWeb = tab.webMode
                if (tab.parentTabId != null) {
                    if (XMediaNavigation.isProfile(url)) {
                        if (!wasWeb && XMediaNavigation.isMediaViewer(oldPage) &&
                            System.currentTimeMillis() > tab.returnRestoreUntil) {
                            tab.returnStack.add(ReturnPoint(oldPage,
                                web.copyBackForwardList().currentIndex))
                            if (tab.returnStack.size > 20) tab.returnStack.removeAt(0)
                        }
                        tab.webMode = true
                    } else if (wasWeb && Regex("/(?:mediaviewer|video/\\d+)/?$", RegexOption.IGNORE_CASE)
                            .containsMatchIn(url.substringBefore('?').substringBefore('#'))) {
                        // From a picture to the next card: keep showing the page until it is
                        // known to be a video. From a profile / post: covered until known.
                        if (!XMediaNavigation.isMediaViewer(oldPage)) tab.webMode = false
                        host.post { decideViewer(tab, web, url) }
                    }
                } else if (tab.id == tabs.firstOrNull()?.id) {
                    // Main page: X's page stays visible until its viewer is known to show a video.
                    if (url.contains("/mediaviewer", ignoreCase = true)) {
                        if (wasWeb || !oldPage.contains("/mediaviewer", ignoreCase = true)) {
                            tab.webMode = true
                            host.post { decideViewer(tab, web, url) }
                        }
                    } else {
                        tab.webMode = true
                        nativeStreams.remove(tab.id)
                        nativeAvatar.remove(tab.id)
                    }
                }
                tab.url = url
                // Viewer swipes should never trigger our saved-page scroll restoration.
                if (gallerySwipe) tab.restoreTarget = null
                else if (tab.restoreTarget == url) restoreScroll(web, tab, url)
                if (tab.id == activeId && !gallerySwipe) {
                    // Avoid showing the previous viewer's download shortcut
                    // during the next X list page while the DOM scan runs.
                    xImmersiveViewerOpen = false
                    // An X gallery swipe changes the URL but not the WebView/DOM.
                    // Keep the current media rendered until the next scan completes.
                    videoElements = VisibleVideos()
                }
                // X uses in-page navigation and may reuse a cached player
                // after changing the post URL. Keep recently observed media
                // requests within the same site so detection still works.
                if (!previousWasX || !BrowserVideoDiscovery.isXPage(url)) {
                    tab.mediaSources.clear()
                }
                saveSession()
            }
            tab.canBack = web.canGoBack()
        }

        web.webViewClient = object : WebViewClient() {
            /**
             * Android kills the page renderer when memory runs low (long X sessions). Without
             * this the whole app is killed with it. All tabs share one renderer: each dead
             * WebView is dropped, the one on screen is created again at the same page, the
             * others when they are next shown. A clip in the built-in player keeps playing.
             */
            override fun onRenderProcessGone(
                view: WebView?, detail: android.webkit.RenderProcessGoneDetail?
            ): Boolean {
                AppLog.log("網頁", "網頁程序被系統結束（當機=" + detail?.didCrash() + "），重新載入 " +
                    AppLog.maskNames(tab.url).takeLast(48))
                if (webViews[tab.id] === web) webViews.remove(tab.id)
                (web.parent as? ViewGroup)?.removeView(web)
                web.destroy()
                tab.autoEnterStarted = false
                if (tab.id == activeId) {
                    browserVideoFullscreen = false
                    fullscreenView = null
                    fullscreenCallback = null
                    webRevision++
                }
                return true
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?, request: WebResourceRequest?
            ): Boolean {
                if (request == null || !request.isForMainFrame) return false
                val url = request.url.toString()
                if (url.startsWith("mydownloadviewer://")) {
                    val clip = request.url.getQueryParameter("v").orEmpty()
                        .takeIf { it.matches(Regex("\\d{6,22}")) }.orEmpty()
                    request.url.getQueryParameter("u")?.let { target ->
                        web.post { openViewerTab(tab, web, target, clip) }
                    }
                    return true
                }
                if (isBlockedExternal(tab, url)) {
                    web.post {
                        AppLog.log("點擊", "擋下外部跳轉 " + url.take(60))
                        showBlockedLinkToast()
                        if (popupParents.containsKey(tab.id)) closePopupTab(tab.id)
                    }
                    return true
                }
                if (blockAds && AdPageFilter.blocks(url)) return true
                // Regular web navigation, including OAuth redirects, stays in this tab.
                return !BrowserAddress.isWebUrl(url) && url != BrowserAddress.BLANK_TAB
            }

            override fun shouldInterceptRequest(
                view: WebView?, request: WebResourceRequest?
            ): WebResourceResponse? {
                if (request == null) return null
                val resource = request.url.toString()
                if (XMediaNavigation.isXServer(request.url.scheme, request.url.host)) {
                    XActions.observe(request)
                    if (tab.parentTabId != null) Regex("/status/(\\d+)").find(tab.url)?.groupValues?.get(1)
                        ?.let { XClipLookup.observe(request, it) }
                    if (XImportCollector.active) XImportCollector.onRequest(request)
                }
                if (BrowserVideoDiscovery.kind(resource) != null &&
                    !AdPageFilter.blocks(resource)) {
                    // WebView invokes interception off the UI thread. Only store
                    // the URL on the WebView's UI thread, not from this callback.
                    web.post {
                        if (resource !in tab.mediaSources) {
                            tab.mediaSources.add(0, resource)
                            // Keep older captures too: the master playlist (audio, bitrates) is the oldest.
                            if (tab.mediaSources.size > 60) tab.mediaSources.removeAt(60)
                        }
                    }
                }
                if (!DownloadSettings.adBlockEnabled(context) ||
                    !AdPageFilter.blocks(resource)) return null
                return WebResourceResponse(
                    "text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0))
                )
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (url != null && isBlockedExternal(tab, url)) {
                    view?.stopLoading()
                    AppLog.log("點擊", "擋下外部頁面載入 " + url.take(60))
                    showBlockedLinkToast()
                    // Not inside its own callback: this destroys the WebView.
                    if (popupParents.containsKey(tab.id)) web.post { closePopupTab(tab.id) }
                    return
                }
                val mediaSwipe = url != null &&
                    XMediaNavigation.isMediaSwipe(tab.url, url)
                if (url != null) updateUrl(url)
                if (!mediaSwipe) tab.progress = 0
            }

            override fun doUpdateVisitedHistory(
                view: WebView?, url: String?, isReload: Boolean
            ) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (url != null) updateUrl(url)
                if (tab.parentTabId != null)
                    view?.evaluateJavascript(X_VIEWER_SILENCE_SCRIPT, null)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (url != null) updateUrl(url)
                val title = view?.title.orEmpty()
                if (title.isNotBlank()) tab.title = title.take(120)
                else if (url != null) tab.title = BrowserAddress.displayName(url)
                tab.progress = 100
                if (tab.parentTabId != null)
                    view?.evaluateJavascript(X_VIEWER_SILENCE_SCRIPT, null)
                if (tab.parentTabId != null && !tab.autoEnterStarted) {
                    tab.autoEnterStarted = true
                    autoEnterViewer(tab, web)
                }
                tab.canBack = web.canGoBack()
                if (url != null && tab.restoreTarget == url) {
                    restoreScroll(web, tab, url)
                }
                // X is a dynamic site: persistent CSS also hides compose buttons
                // added later by React, without removing other interactive elements.
                if (url != null && BrowserVideoDiscovery.isXPage(url)) {
                    view?.evaluateJavascript(xDisplayScript(currentXOptions), null)
                    view?.evaluateJavascript(X_MEDIA_PINCH_ZOOM_SCRIPT, null)
                    view?.evaluateJavascript(X_VIDEO_DOUBLE_TAP_SEEK_SCRIPT, null)
                    view?.evaluateJavascript(X_VIEW_IN_TAB_SCRIPT, null)
                    view?.evaluateJavascript(X_ANCHOR_SCRIPT, null)
                    if (browserVideoFullscreen) {
                        view?.evaluateJavascript(xVideoFullscreenScript(true), null)
                        view?.evaluateJavascript(xImmersiveFitScript(true), null)
                    }
                }
                saveSession()
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: android.webkit.ConsoleMessage?): Boolean {
                val text = message?.message().orEmpty()
                if (text.startsWith("[MDVIT]")) AppLog.log("點擊", text.removePrefix("[MDVIT]").trim())
                if (text.startsWith("[MDLIST]")) {
                    val dir = if (text.contains("next")) 1 else -1
                    if (tab.id == activeId) stepListVideo(tab, dir)
                }
                if (text.startsWith("[MDEXT]")) {
                    AppLog.log("點擊", "擋下外部連結 " + text.removePrefix("[MDEXT]").trim())
                    showBlockedLinkToast()
                }
                return super.onConsoleMessage(message)
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                tab.progress = newProgress
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    tab.title = title.take(120)
                    saveSession()
                }
            }

            override fun onCreateWindow(
                view: WebView?, isDialog: Boolean,
                isUserGesture: Boolean, resultMsg: Message?
            ): Boolean {
                // Block unsolicited popup ads, but open user-requested target=_blank
                // links as real in-app tabs. No need to launch an external browser.
                if (!isUserGesture || resultMsg == null) return false
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                val next = addTab() ?: return false
                popupParents[next.id] = tab.id
                // WebViewTransport requires a never-navigated WebView.
                val child = createWebView(next, initialLoad = false)
                webViews[next.id] = child
                transport.webView = child
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView?) {
                web.post { closePopupTab(tab.id) }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null || fullscreenView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                fullscreenView = view
                fullscreenCallback = callback
            }

            override fun onHideCustomView() {
                fullscreenView = null
                fullscreenCallback?.onCustomViewHidden()
                fullscreenCallback = null
            }
        }

        // Android sees two-finger gestures even when X swallows DOM touch
        // events. Forward incremental scale to the existing in-page media,
        // without reloading the WebView or scaling the whole page.
        val mediaScaleDetector = ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    if (!BrowserVideoDiscovery.isXPage(tab.url)) return false
                    val focusX = (detector.focusX / web.width.coerceAtLeast(1))
                        .coerceIn(0f, 1f)
                    val focusY = (detector.focusY / web.height.coerceAtLeast(1))
                        .coerceIn(0f, 1f)
                    web.evaluateJavascript(X_MEDIA_PINCH_ZOOM_SCRIPT, null)
                    web.evaluateJavascript(
                        "window.__mydownloadMediaZoom?.nativeStart($focusX,$focusY)", null
                    )
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    if (!BrowserVideoDiscovery.isXPage(tab.url)) return false
                    val factor = detector.scaleFactor.coerceIn(0.5f, 2f)
                    web.evaluateJavascript(
                        "window.__mydownloadMediaZoom?.nativeScale($factor)", null
                    )
                    return true
                }

                override fun onScaleEnd(detector: ScaleGestureDetector) {
                    if (BrowserVideoDiscovery.isXPage(tab.url)) {
                        web.evaluateJavascript(
                            "window.__mydownloadMediaZoom?.nativeEnd()", null
                        )
                    }
                }
            }
        )
        web.setOnTouchListener { _, event ->
            // The user scrolls already: do not pull the page back to its old place.
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN && tab.progress == 100 &&
                tab.restoreTarget != null && tab.restoreTarget == tab.url) {
                tab.restoreSequence++
                tab.restoreTarget = null
                web.alpha = 1f
            }
            // A finger on the list that is being searched: the user takes over.
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN && tab.id == activeId)
                listSeek[0]?.takeIf { it.tabId == tab.id }?.let { endSeek(it, "") }
            if (BrowserVideoDiscovery.isXPage(tab.url)) {
                // Keep the pre-existing two-finger media zoom, but forward
                // single-finger vertical swipes directly to X without any
                // injected Android carousel callbacks.
                mediaScaleDetector.onTouchEvent(event)
            }
            false
        }

        web.setOnScrollChangeListener { _, _, y, _, _ ->
            if (tab.restoreTarget != tab.url) {
                tab.scrollY = y.coerceAtLeast(0)
                if (y > 0 && BrowserAddress.isWebUrl(tab.url)) {
                    val existing = tab.scrollByUrl[tab.url] ?: BrowserScrollPoint()
                    tab.scrollByUrl[tab.url] = existing.copy(native = y)
                }
            }
        }
        web.setOnLongClickListener {
            val hit = web.hitTestResult
            val target = hit?.extra.orEmpty()
            if (hit?.type == WebView.HitTestResult.IMAGE_TYPE && XImageSaver.isPostImage(target)) {
                confirmSaveImage(target)
                true
            } else if (hit?.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                // A picture inside a link (X posts): ask the WebView for the image's own src.
                val handler = android.os.Handler(android.os.Looper.getMainLooper()) { msg ->
                    val src = msg.data?.getString("src").orEmpty()
                    if (XImageSaver.isPostImage(src)) confirmSaveImage(src)
                    true
                }
                web.requestFocusNodeHref(handler.obtainMessage())
                XImageSaver.isPostImage(target)
            } else false
        }
        web.setDownloadListener(DownloadListener { url, _, _, mimeType, _ ->
            if (BrowserAddress.isWebUrl(url) &&
                (mimeType.startsWith("video/", ignoreCase = true) ||
                    url.substringBefore('?').endsWith(".m3u8", true))) {
                currentDownload(url)
            } else {
                Toast.makeText(context, "目前下載管理支援影片檔案", Toast.LENGTH_SHORT).show()
            }
        })
        if (initialLoad) {
            if (tab.scrollByUrl[tab.url]?.hasPosition() == true) tab.restoreTarget = tab.url
            web.loadUrl(tab.url)
        }
        return web
    }

    fun currentWebView(): WebView? = webViews[activeId]

    fun setVideoFullscreen(enabled: Boolean) {
        if (browserVideoFullscreen == enabled) return
        val web = currentWebView() ?: return
        if (!BrowserVideoDiscovery.isXPage(selected.url)) return
        if (enabled) {
            // Native-carousel test: only clear legacy injected styling.
            web.evaluateJavascript(xImmersiveFitScript(false), null)
            web.evaluateJavascript(xVideoFullscreenScript(true)) { result ->
                if (result == "\"fullscreen\"") browserVideoFullscreen = true
                else Toast.makeText(context, "未偵測到可全螢幕播放的影片", Toast.LENGTH_SHORT).show()
            }
        } else {
            browserVideoFullscreen = false
            web.evaluateJavascript(xImmersiveFitScript(false), null)
            web.evaluateJavascript(xVideoFullscreenScript(false), null)
        }
    }

    fun goBackPreservingScroll() {
        // A viewer tab that wandered to an author's profile steps back to the clip first.
        var browsingFloor = -1
        run {
            val tab = tabs.firstOrNull { it.id == activeId } ?: return@run
            val web = webViews[tab.id] ?: return@run
            if (tab.parentTabId != null) {
                val now = web.copyBackForwardList().currentIndex
                while (tab.returnStack.lastOrNull()?.url == tab.url)
                    tab.returnStack.removeAt(tab.returnStack.size - 1)
                val point = tab.returnStack.lastOrNull()
                if (point != null && now > point.historyIndex && web.canGoBack()) {
                    // A post / picture / clip opened from the profile: one step back in the
                    // page itself, to the same place (handled below).
                    browsingFloor = point.historyIndex
                    tab.returnRestoreUntil = System.currentTimeMillis() + 3000L
                    return@run
                }
                if (point != null) {
                    tab.returnStack.removeAt(tab.returnStack.size - 1)
                    AppLog.log("返回", "回到上一頁 " + AppLog.maskNames(point.url).takeLast(48) + " 剩" + tab.returnStack.size)
                    tab.returnRestoreUntil = System.currentTimeMillis() + 3000L
                    tab.autoEnterStarted = false
                    tab.webMode = false
                    web.loadUrl(point.url)
                    Regex("/status/(\\d+)").find(point.url)?.groupValues?.get(1)
                        ?.let { viewerNoVideoFallback(tab, web, it) }
                    return
                }
            }
            if (tab.parentTabId != null && !XMediaNavigation.isMediaViewer(tab.url)) {
                if (web.canGoBack()) {
                    web.goBack()
                    return
                }
            }
        }
        if (browsingFloor < 0 && closeViewerTab()) return
        val web = currentWebView() ?: return
        if (!web.canGoBack()) {
            closePopupTab(selected.id)
            return
        }
        captureScroll(web, selected)
        val fromUrl = selected.url
        val list = web.copyBackForwardList()
        // Swiping between videos in X's viewer pushes one history entry per clip, so a
        // single Back landed on the previous clip instead of the list (the log showed
        // "back" ending on another /mediaviewer page). Skip every viewer entry.
        var steps = 1
        if (XMediaNavigation.isMediaViewer(fromUrl)) {
            var i = list.currentIndex - 1
            while (i > browsingFloor && i >= 0 &&
                XMediaNavigation.isMediaViewer(list.getItemAtIndex(i)?.url.orEmpty())) i--
            if (i >= 0) steps = list.currentIndex - i
        }
        val target = if (list.currentIndex - steps >= 0)
            list.getItemAtIndex(list.currentIndex - steps)?.url else null
        val savedY = target?.let { selected.scrollByUrl[it]?.native } ?: -1
        AppLog.log("返回", "按返回 從=" + AppLog.maskNames(fromUrl).takeLast(36) + " 退" + steps + "步到=" +
            AppLog.maskNames((target ?: "")).takeLast(30) + " 已存Y=" + savedY)
        for (delay in longArrayOf(500L, 1500L, 3000L)) {
            web.postDelayed({
                AppLog.log("返回", "現在=" + AppLog.maskNames((web.url ?: "")).takeLast(30) + " Y=" + web.scrollY +
                    " 目標Y=" + savedY + " 延遲=" + delay)
            }, delay)
        }
        selected.restoreTarget = target?.takeIf { BrowserAddress.isWebUrl(it) }
        selected.restoreGentle = XMediaNavigation.isMediaViewer(fromUrl)
        if (selected.restoreGentle &&
            target?.let { selected.scrollByUrl[it]?.hasPosition() } == true) {
            // Hide X's momentary jump-to-top while the list is rebuilt; it is
            // revealed again as soon as the position is right (hard cap 6s).
            web.alpha = 0f
            web.postDelayed({ web.alpha = 1f }, 6000L)
        } else selected.restoreGentle = false
        web.goBackOrForward(-steps)  // Reuse WebView's history: never loadUrl() for Back.
    }

    fun navigate(url: String) {
        if (url != BrowserAddress.BLANK_TAB && !BrowserAddress.isWebUrl(url)) {
            Toast.makeText(context, "請輸入有效的網站網址", Toast.LENGTH_SHORT).show()
            return
        }
        currentWebView()?.let { captureScroll(it, selected) }
        selected.restoreTarget = null
        selected.url = url
        selected.title = if (url == BrowserAddress.BLANK_TAB) "新分頁"
        else BrowserAddress.displayName(url)
        selected.scrollY = 0
        videoElements = VisibleVideos()
        saveSession()
        val browser = currentWebView()
        if (browser == null) {
            // The active tab will be initialized with its recorded URL.
        } else browser.loadUrl(url)
    }

    /**
     * Go to an X path (e.g. /home) inside the running page, like tapping X's own link,
     * so the app does not reload the whole site. Falls back to a normal load if the
     * page did not move there.
     */
    fun spaNavigate(path: String) {
        val web = currentWebView()
        if (web == null || !BrowserVideoDiscovery.isXPage(selected.url)) {
            navigate("https://x.com" + path)
            return
        }
        val js = "(function(){var p='" + path + "';" +
            "var a=document.querySelector('a[href=\"'+p+'\"]');" +
            "window.__mdNav=null;if(a){a.click();return 'click';}" +
            // What is on screen now: still there later means X did not follow.
            "var c=document.querySelector('[data-testid=\"primaryColumn\"]')||document.querySelector('main');" +
            "var l=c&&c.querySelector('a[href*=\"/status/\"]');" +
            "if(l&&location.pathname!==p)window.__mdNav={p:p,l:l,h:l.getAttribute('href')};" +
            "history.pushState({},'',p);" +
            "window.dispatchEvent(new PopStateEvent('popstate',{state:{}}));" +
            "return 'push';})()"
        web.evaluateJavascript(js, null)
        web.postDelayed({
            if (currentWebView() !== web) return@postDelayed
            web.evaluateJavascript("location.pathname") { raw ->
                val now = raw?.trim('"').orEmpty()
                if (!now.startsWith(path) && currentWebView() === web) {
                    navigate("https://x.com" + path)
                }
            }
        }, 1500L)
        // The address changes even when X ignores the request: look at the page itself.
        web.postDelayed({
            if (currentWebView() !== web) return@postDelayed
            web.evaluateJavascript(xNavStuckScript(path)) { raw ->
                if (raw == "true" && currentWebView() === web) {
                    AppLog.log("網頁", "X 沒有換頁，改用重新載入")
                    navigate("https://x.com" + path)
                }
            }
        }, 4000L)
    }

    /**
     * Home / Bookmarks buttons: from a video or profile tab, go back to the (untouched) main
     * page tab and close the extra tabs; navigate only when that page is not already there.
     */
    fun openMainPath(path: String) {
        val fromExtraTab = tabs.size > 1
        if (fromExtraTab) {
            val main = tabs.first()
            if (activeId != main.id) selectTab(main)
            closeStrayTabs(emptySet())
        }
        val here = runCatching { java.net.URI(tabs.first().url).path.orEmpty() }
            .getOrDefault("").trimEnd('/')
        if (fromExtraTab && here == path.trimEnd('/')) return
        if (fromExtraTab) {
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ spaNavigate(path) }, 350L)
        } else spaNavigate(path)
    }

    /** Up/down on the built-in player: the next clip of the list, or of X's recommendations. */
    fun swipeNative(tab: TabViewState, dir: Int) {
        tab.swipeDir = dir
        if (followsList(tab)) stepListVideo(tab, dir) else stepXFeed(tab, dir)
        pollNativeStream(tab, dir = dir)
    }

    makeWebView[0] = { createWebView(it) }
    seekDone[0] = { viewer, dir ->
        if (dir != 0) swipeNative(viewer, dir) else prepareNextClip(viewer, viewer.url)
    }

    // The pages were dropped while a clip plays (often with the app in the background): get
    // the list ready again before the next swipe.
    LaunchedEffect(webRevision, selected.id) {
        if (webRevision > 0) {
            delay(2_500L)
            tabs.firstOrNull { it.id == activeId }?.let { recoverList(it) }
        }
    }

    /**
     * 觀看書籤, or ([list]) the place where the app was ended: play the clip at once; the page
     * underneath (the author's, or that list) is moved to it meanwhile.
     */
    fun resumeClip(clip: Favorite, list: String? = null) {
        val postId = postIdOf(clip.postUrl)
        val main = tabs.firstOrNull()
        if (postId == null || clip.handle.isBlank() || main == null) return
        listSeek[0]?.let { endSeek(it, "") }
        lostSeek[0] = null
        if (activeId != main.id) selectTab(main)
        closeStrayTabs(emptySet())
        val web = webViews[main.id]
        val page = list ?: ("https://x.com/" + clip.handle)
        web?.let { captureScroll(it, main) }
        main.restoreTarget = null
        main.scrollY = 0
        main.webMode = true
        nativeStreams.remove(main.id)
        nativeAvatar.remove(main.id)
        main.url = page
        main.title = BrowserAddress.displayName(page)
        web?.loadUrl(page)
        XClipLookup.remember(postId, XClip(clip.mediaId, listOfNotNull(
            clip.video, clip.audio, clip.fallbackVideo, clip.fallbackAudio), clip.handle, clip.avatar))
        // Later in the same run the player itself knows best.
        for (url in listOfNotNull(clip.video, clip.fallbackVideo))
            if (clip.position > 0L && NativeResume.get(url) == 0L) NativeResume.put(url, clip.position, 0L)
        openViewerTab(main, web, "https://x.com/" + clip.handle + "/status/" + postId + "/mediaviewer", clip.mediaId)
        val viewer = tabs.firstOrNull { it.id == activeId && it.parentTabId == main.id } ?: return
        AppLog.log("書籤", if (list == null) "從書籤繼續" else "從上次關閉的位置繼續")
        // Bookmarks / Likes have no single author.
        val owner = if (isOrderedListUrl(page)) "" else XMediaNavigation.profileOf(page)
        val seek = ListSeek(main.id, viewer.id, postId, owner, page, bookmark = list == null)
        listSeek[0] = seek
        // After the player's own page has taken its place on screen.
        seekHandler.postDelayed({ seekTick(seek) }, 1_500L)
    }

    fun offerDetectedVideo(video: VisibleVideo? = null, strictActive: Boolean = false) {
        val page = selected.url
        if (strictActive && video == null) {
            discoveryMessage = "尚未找到目前正在播放的影片，請播放後再點下載。"
            return
        }
        val videoPostUrl = video?.postUrl.orEmpty()
            .takeIf { BrowserVideoDiscovery.isXPage(it) }
            ?: page
        // Use only the caption belonging to the chosen clip. The WebView's
        // title and a previous scan may belong to a different X post, especially
        // just after swiping. When the caption is unavailable, use the post ID.
        val postText = video?.postText.orEmpty().ifBlank {
            if (video == null && !strictActive && VideoTitle.isXStatus(page))
                videoElements.pageText
            else ""
        }
        val title = if (BrowserVideoDiscovery.isXPage(page)) {
            VideoTitle.preferred(
                postText,
                "",
                videoPostUrl,
                video?.mediaId.orEmpty()
            )
        } else StreamResolver.safeTitle(
            selected.title.ifBlank { BrowserAddress.displayName(page) }
        )
        val webUserAgent = currentWebView()?.settings?.userAgentString.orEmpty()
        val fromPlayer = video?.url?.takeIf { BrowserVideoDiscovery.kind(it) != null }
        if (fromPlayer != null) {
            val kind = BrowserVideoDiscovery.kind(fromPlayer) ?: "mp4"
            currentDetectedVideos(listOf(StreamChoice(
                title, if (kind == "mp4") "MP4" else "HLS",
                fromPlayer, kind, videoPostUrl,
                MediaCandidateResolver.group(fromPlayer), webUserAgent
            )))
            return
        }

        val active = currentWebView()
        if (active == null) {
            discoveryMessage = "網頁尚未載入，請先開啟影片。"
            return
        }

        val checkedId = selected.id
        active.evaluateJavascript(BrowserVideoDiscovery.RESOURCE_SCAN_SCRIPT) { result ->
            if (checkedId != activeId) return@evaluateJavascript
            val fromPerformance = BrowserVideoDiscovery.decodeResourceList(result)
            val lookedUp = Regex("/status/(\\d+)").find(page)?.groupValues?.get(1)
                ?.let { XClipLookup.get(it)?.urls }.orEmpty()
            val discovered = (selected.mediaSources + fromPerformance + lookedUp)
                .filter { BrowserVideoDiscovery.kind(it) != null }
                .distinct()
            val mediaId = video?.mediaId.orEmpty()
            val associated = if (mediaId.isNotBlank()) discovered.filter {
                MediaCandidateResolver.mediaId(it) == mediaId
            } else emptyList()
            // Strict mode is for the current X video after a swipe. Never use
            // historic resource entries belonging to earlier feed videos.
            val all = when {
                strictActive -> associated
                associated.isNotEmpty() -> associated
                else -> discovered
            }.sortedBy {
                // The master playlist (all qualities + sound) is the oldest capture: never cut it.
                when {
                    it.contains("/mp4a/", true) -> 1
                    it.contains("/avc1/", true) && BrowserVideoDiscovery.kind(it) == "hls" -> 2
                    else -> 0
                }
            }.take(14)
            AppLog.log(
                "偵測",
                "strict=" + strictActive + " 影片ID=" + mediaId.ifBlank { "無" } +
                    " 已捕捉=" + discovered.size + " 關聯=" + associated.size +
                    " 使用=" + all.size
            )
            if (all.isEmpty()) {
                discoveryMessage = if (strictActive)
                    "目前無法確認這部影片的下載來源，為避免下載上一部，請播放幾秒再試。"
                else if (BrowserVideoDiscovery.isXPage(page))
                    "已找到 X 影片播放器，但目前只看到網站內部串流（例如 blob:），沒有可直接下載的 MP4／M3U8。可以播放影片後再試；受 X 下載權限或保護限制的內容無法直接儲存。"
                else "目前網頁沒有提供可直接下載的 MP4／M3U8。請先播放影片再試。"
            } else {
                currentDetectedVideos(all.map { url ->
                    val kind = BrowserVideoDiscovery.kind(url) ?: "mp4"
                    StreamChoice(
                        title, kind.uppercase(), url, kind, videoPostUrl,
                        MediaCandidateResolver.group(url), webUserAgent
                    )
                })
            }
        }
    }

    /**
     * The live DOM is authoritative after a vertical swipe. Do not use
     * videoElements.videos.firstOrNull(): it may still refer to the previous clip.
     */
    fun downloadCurrentXVideo(tries: Int = 0, onResolved: (() -> Unit)? = null) {
        val browser = currentWebView()
        if (browser == null) {
            discoveryMessage = "尚未開啟瀏覽器。"
            return
        }
        val tabId = selected.id
        if (tries == 0) currentPreparingDownload(true)
        browser.evaluateJavascript(BrowserVideoDiscovery.ACTIVE_VIDEO_SCAN_SCRIPT) { response ->
            if (tabId != activeId || webViews[tabId] !== browser) return@evaluateJavascript
            // The built-in player knows which clip it is playing: download exactly that one.
            val playing = nativeStreams[tabId]
                ?.takeIf { it.pageUrl == selected.url && nativeHidden[tabId] != selected.url }?.mediaId
            val scanned = BrowserVideoDiscovery.decode(response).videos.singleOrNull()
            if (scanned == null && !playing.isNullOrBlank() && tries < 5) {
                // The page (it has the caption for the file name) is still loading.
                host.postDelayed({
                    if (tabId == activeId) downloadCurrentXVideo(tries + 1, onResolved)
                }, 600L)
                return@evaluateJavascript
            }
            val activeVideo = scanned ?: playing?.takeIf { it.isNotBlank() }
                ?.let { VisibleVideo("", 0f, 0f, mediaId = it, postUrl = selected.url) }
            if (activeVideo == null) {
                discoveryMessage = "目前畫面找不到影片，請播放影片後重試。"
                return@evaluateJavascript
            }
            // If the active clip source is still a blob, the media-ID filter
            // inside offerDetectedVideo prevents mixing resources between posts.
            offerDetectedVideo(
                if (playing.isNullOrBlank()) activeVideo
                else activeVideo.copy(
                    mediaId = playing,
                    url = activeVideo.url.takeIf { MediaCandidateResolver.mediaId(it) == playing }.orEmpty()
                ), strictActive = true)
            onResolved?.invoke()
        }
    }

    // ---- Import X Bookmarks / Likes into 我的收藏 (paged in the background) ----
    var importStatus by remember { mutableStateOf<String?>(null) }
    val importRun = remember { intArrayOf(0, 0, 0) } // run, saved count, added count
    val importReturn = remember { arrayOfNulls<String>(1) }

    /** Save what was found so far: it shows up in 我的收藏 while the import runs. */
    fun saveImported() {
        val fresh = XImportCollector.drain()
        if (fresh.isEmpty()) return
        val now = System.currentTimeMillis()
        val list = fresh.mapIndexed { i, f -> f.copy(addedAt = now - importRun[1] - i) }
        importRun[1] += fresh.size
        importRun[2] += FavoriteStore.addAllAtEnd(context, list)
    }

    fun restoreMainTab() {
        val back = importReturn[0] ?: return
        importReturn[0] = null
        // A clip was opened meanwhile: that page, and the list under it, are in use.
        if (activeId == tabs.firstOrNull()?.id) spaNavigate(back)
    }

    fun finishImport(run: Int, stopped: Boolean) {
        if (importRun[0] != run) return
        importRun[0]++
        if (stopped) XImportCollector.cancel()
        saveImported()
        XImportCollector.finish()
        restoreMainTab()
        importStatus = null
        val found = importRun[1]
        val added = importRun[2]
        val failure = if (stopped) "" else XImportCollector.failure
        AppLog.log("收藏", "從 X 匯入：找到 " + found + " 部，新增 " + added +
            (if (stopped) "（停止）" else if (failure.isNotEmpty()) "（中斷）" else ""))
        Toast.makeText(context,
            if (failure.isNotEmpty()) "匯入中斷，清單沒有讀完：" + failure + "。已新增 " + added +
                " 部，稍後可再匯入一次（已存在的會略過）"
            else if (found == 0) "沒有找到影片。請把診斷記錄的「收藏」行傳給開發者。"
            else (if (stopped) "已停止匯入：找到 " else "匯入完成：找到 ") + found + " 部，新增 " + added + " 部（已存在的略過）",
            Toast.LENGTH_LONG).show()
    }

    fun importTick(run: Int, ticks: Int, path: String) {
        if (importRun[0] != run) return
        saveImported()
        importStatus = if (XImportCollector.waitingForRequest) "正在連線 X…"
            else if (XImportCollector.waiting.isNotEmpty()) XImportCollector.waiting +
                "（已加入 " + importRun[2] + " 部）"
            else "背景匯入中… 已加入 " + importRun[2] + " 部（找到 " + importRun[1] + "）"
        // X's own list request was captured: the page can go back to where it was.
        if (!XImportCollector.waitingForRequest) restoreMainTab()
        // X shows the first page from its cache; scrolling makes it ask for the next page,
        // which is enough to learn its request.
        else if (ticks >= 2 && activeId == tabs.firstOrNull()?.id) currentWebView()?.evaluateJavascript(
            "window.scrollBy(0,innerHeight*2)", null)
        when {
            XImportCollector.done -> finishImport(run, false)
            XImportCollector.waitingForRequest && ticks == 15 && activeId == tabs.firstOrNull()?.id -> {
                AppLog.log("收藏", "匯入：15 秒沒取得清單請求，重新開一次清單")
                spaNavigate("/home")
                host.postDelayed({
                    if (importRun[0] == run && activeId == tabs.firstOrNull()?.id) spaNavigate(path)
                }, 1_500L)
                host.postDelayed({ importTick(run, ticks + 1, path) }, 1_000L)
            }
            XImportCollector.waitingForRequest && ticks >= 40 -> {
                AppLog.log("收藏", "匯入：40 秒內沒有取得 X 清單請求")
                finishImport(run, true)
            }
            else -> host.postDelayed({ importTick(run, ticks + 1, path) }, 1_000L)
        }
    }

    fun startImport(path: String) {
        val main = tabs.firstOrNull() ?: return
        if (activeId != main.id) selectTab(main)
        closeStrayTabs(emptySet())
        val run = ++importRun[0]
        importRun[1] = 0; importRun[2] = 0
        XImportCollector.start(likes = path.contains("like", true))
        importStatus = "正在連線 X…"
        AppLog.log("收藏", "開始從 X 匯入（背景） " + path)
        // Open the list briefly so X makes its own list request (headers + query ID);
        // after that the app pages through it alone and the page returns to where it was.
        val here = runCatching { java.net.URI(main.url).path.orEmpty() }.getOrDefault("")
        importReturn[0] = here.ifBlank { "/home" }.takeIf { it != path } ?: "/home"
        spaNavigate("/home")
        host.postDelayed({
            if (importRun[0] == run && activeId == main.id) spaNavigate(path)
        }, 1_500L)
        host.postDelayed({ importTick(run, 0, path) }, 1_000L)
    }

    LaunchedEffect(importRequest) {
        val path = importRequest ?: return@LaunchedEffect
        onImportHandled()
        startImport(path)
    }

    LaunchedEffect(resumeRequest) {
        val clip = resumeRequest ?: return@LaunchedEffect
        onResumeHandled()
        resumeClip(clip)
    }

    LaunchedEffect(openRequest) {
        val path = openRequest ?: return@LaunchedEffect
        onOpenHandled()
        if (path == RELOAD_REQUEST) currentWebView()?.reload()
        else if (tabs.isNotEmpty()) openMainPath(path)
    }

    DisposableEffect(context, host) {
        onDispose {
            listSeek[0] = null
            closeHiddenScreen()
            SeekService.stop()
            webViews.values.toList().forEach { web ->
                (web.parent as? ViewGroup)?.removeView(web)
                web.stopLoading()
                web.destroy()
            }
            webViews.clear()
            host.removeAllViews()
        }
    }

    // App in the background: the pages stop, sound and video included.
    val onScreen by rememberUpdatedState(visible)
    DisposableEffect(lifecycleOwner, webViews) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                webViews.values.forEach {
                    it.evaluateJavascript(PAGE_PAUSE_SCRIPT, null)
                    it.onPause()
                }
                listSeek[0]?.takeIf { !it.recovery && it.viewerId == activeId }
                    ?.let { SeekService.start(context, it.status) }
            } else if (event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                SeekService.stop()
                if (onScreen) webViews[activeId]?.let {
                    it.onResume()
                    it.evaluateJavascript(PAGE_RESUME_SCRIPT, null)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(selected.id, visible, webRevision) {
        if (visible) {
            val active = webViews[selected.id] ?: createWebView(selected).also {
                webViews[selected.id] = it
            }
            webViews.forEach { (id, view) ->
                if (id != selected.id) {
                    view.onPause()
                    view.pauseTimers()
                }
            }
            if (active.parent !== host) {
                (active.parent as? ViewGroup)?.removeView(active)
                host.removeAllViews()
                host.addView(active, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                ))
            }
            active.resumeTimers()
            active.onResume()
            // Leaving the browser (download picker, manager, settings) detaches the WebView;
            // on re-attach X's stacked viewer is clamped back to its FIRST card, so swipes
            // replayed old clips. Put it back where it was.
            val restoreTab = selected
            val savedTop = restoreTab.viewerScrollTop
            if ((restoreTab.parentTabId != null || nativeHere(restoreTab)) && savedTop > 0 &&
                restoreTab.url.contains("/mediaviewer", ignoreCase = true)) {
                restoreTab.viewerRestoreUntil = System.currentTimeMillis() + 3500L
                for (delayMs in longArrayOf(300L, 900L, 1800L)) {
                    active.postDelayed({
                        if (webViews[restoreTab.id] !== active) return@postDelayed
                        active.evaluateJavascript(xViewerScrollSetJs(savedTop)) { r ->
                            if (r != null && r.contains("set")) {
                                AppLog.log("返回", "還原播放頁位置 " + savedTop + " → " + r)
                            }
                        }
                    }, delayMs)
                }
            }
            // Only four expensive WebView instances remain resident. Old tabs
            // persist URL/title and reload lazily when opened again.
            while (webViews.size > 4) {
                // Pages Back leads to go last, and the main page (its place in the list) never
                // before the viewer tabs opened from it.
                val spare = webViews.keys.filter { it != selected.id && it != selected.parentTabId }
                val chain = HashSet<String>()
                var up = selected.parentTabId
                while (up != null && chain.add(up)) up = tabs.firstOrNull { it.id == up }?.parentTabId
                val victimId = spare.firstOrNull { it !in chain }
                    ?: spare.firstOrNull { it != tabs.first().id } ?: spare.firstOrNull() ?: break
                val victim = webViews.remove(victimId) ?: break
                (victim.parent as? ViewGroup)?.removeView(victim)
                victim.stopLoading()
                victim.onPause()
                victim.destroy()
            }
        } else {
            webViews.values.forEach { it.onPause() }
        }
    }

    LaunchedEffect(selected.id, selected.url) {
        xImmersiveViewerOpen = false
    }

    // Settings return without reloading X: refresh the stylesheet immediately.
    LaunchedEffect(visible, selected.id, selected.url, xDisplayOptions) {
        if (visible) {
            currentWebView()?.let { browser ->
                val textZoom = if (BrowserVideoDiscovery.isXPage(selected.url))
                    xDisplayOptions.fontSizePercent.coerceIn(80, 160) else 100
                if (browser.settings.textZoom != textZoom) {
                    browser.settings.textZoom = textZoom
                }
                if (BrowserVideoDiscovery.isXPage(selected.url)) {
                    browser.evaluateJavascript(xDisplayScript(xDisplayOptions), null)
                }
            }
        }
    }

    LaunchedEffect(visible, selected.id) {
        // The large X style/progress/action installers are idempotent and keep
        // themselves current through their own MutationObservers. Re-evaluating
        // them every tick re-parses tens of KB of JS and made the page janky,
        // so only refresh them every few ticks. Cheap scans still run each tick.
        var tick = 0
        var lastLayoutDiag = ""
        var lastLayoutDiagAt = 0L
        var fillWasOn = false
        var infoUrl = ""
        var infoBurst = 0
        while (visible) {
            // App in the background: no page scans (battery, and memory pressure there).
            lifecycleOwner.lifecycle.untilStarted()
            val heavyTick = tick++ % 5 == 0
            val browser = currentWebView()
            if (browser != null && selected.url != BrowserAddress.BLANK_TAB &&
                viewportWidth > 0) {
                val checkedId = selected.id
                // The built-in player already covers this page and the pill's buttons are
                // known: scan the hidden page every ~5s instead of every second, leaving
                // the CPU to the video.
                val covered = !heavyTick && nativeHere(selected) &&
                    selected.url.contains("/mediaviewer", ignoreCase = true) &&
                    nativeHidden[selected.id] != selected.url &&
                    nativeStreams[selected.id]?.pageUrl == selected.url &&
                    xImmersiveViewerOpen && videoElements.videos.isNotEmpty()
                if (!BrowserVideoDiscovery.isXPage(selected.url)) {
                    xImmersiveViewerOpen = false
                }
                // Dynamic X pages reuse the document while navigating posts.
                // Reinstate CSS if React recreates its head or mobile navigation.
                if (BrowserVideoDiscovery.isXPage(selected.url)) {
                    if (XMediaNavigation.isMediaViewer(selected.url)) {
                        if (nativeHere(selected)) postIdOf(selected.url)?.let { lastSeenPost[0] = it }
                    } else if (lastSeenPost[0].isNotEmpty()) {
                        browser.evaluateJavascript(xSeenMarkScript(lastSeenPost[0]), null)
                    }
                    if (!heavyTick && !covered) {
                        // Cheap safety net (after rotation/fade): re-run only the
                        // already-installed Like/Bookmark visibility scan.
                        browser.evaluateJavascript(
                            "window.__mydownloadXNativeVisibility?.schedule?.()", null)
                        // Fullscreen card sizing follows the WebView size; the throttle
                        // had slowed it to every ~5s, so re-check it every tick (cheap).
                        if (browserVideoFullscreen) {
                            browser.evaluateJavascript(
                                "window.__mydownloadLandscapeCarousel?.refresh?.()", null)
                        }
                    }
                    // Use the strip X reserves under the video in /mediaviewer.
                    if (browserVideoFullscreen) {
                        fillWasOn = true
                        browser.evaluateJavascript(xMediaviewerFillScript(true), null)
                    } else if (fillWasOn) {
                        fillWasOn = false
                        browser.evaluateJavascript(xMediaviewerFillScript(false), null)
                    }
                    // Full-page caption/name scan: its MutationObserver and the post-tap
                    // rescans keep things hidden, so the periodic safety net is every ~5s
                    // (and on the first ticks of a page), not every second.
                    if (selected.url != infoUrl) { infoUrl = selected.url; infoBurst = 3 }
                    if (selected.url.contains("/mediaviewer", ignoreCase = true) &&
                        !covered && (heavyTick || infoBurst-- > 0)) {
                        browser.evaluateJavascript(X_MEDIAVIEWER_INFO_SCRIPT, null)
                    }
                    if (selected.url.contains("/mediaviewer", ignoreCase = true) &&
                        selected.parentTabId != null &&
                        followsList(selected)) {
                        browser.evaluateJavascript(X_LIST_SWIPE_SCRIPT, null)
                    }
                    if ((selected.parentTabId != null || nativeHere(selected)) &&
                        selected.url.contains("/mediaviewer", ignoreCase = true) &&
                        System.currentTimeMillis() > selected.viewerRestoreUntil) {
                        val recordTab = selected
                        browser.evaluateJavascript(X_VIEWER_SCROLL_GET_JS) { raw ->
                            raw?.trim('"')?.toIntOrNull()?.let { top ->
                                if (System.currentTimeMillis() > recordTab.viewerRestoreUntil)
                                    recordTab.viewerScrollTop = top
                            }
                        }
                    }
                    if (nativeHere(selected) &&
                        selected.url.contains("/mediaviewer", ignoreCase = true) &&
                        nativeHidden[selected.id] != selected.url) {
                        if (nativeStreams[selected.id]?.pageUrl != selected.url) {
                            resolveNativeStream(selected, browser)
                        } else if (heavyTick) {
                            refreshNativeActions(selected, browser)
                        }
                        // The page stays loaded underneath (also while switching clips);
                        // keep its own player silent.
                        if (nativeStreams[selected.id] != null) {
                            // While a new clip is being found, only MUTE the page: pausing
                            // X's new card before it fetched its playlist meant X never
                            // requested the stream and the switch hung until another swipe.
                            val resolved = nativeStreams[selected.id]?.pageUrl == selected.url
                            browser.evaluateJavascript(
                                if (resolved)
                                    "document.querySelectorAll('video').forEach(function(v){" +
                                        "v.muted=true;if(!v.paused){try{v.pause()}catch(e){}}})"
                                else
                                    "document.querySelectorAll('video').forEach(function(v){v.muted=true;})",
                                null
                            )
                        }
                    }
                    // Diagnostics only: every ~15s is plenty (it walks computed styles).
                    // Not under the built-in player: nobody sees that page.
                    val hiddenPage = nativeHere(selected) && nativeHidden[selected.id] != selected.url &&
                        nativeStreams[selected.id]?.pageUrl == selected.url
                    if (tick % 15 == 1 && !hiddenPage && (browserVideoFullscreen || selected.url.contains("/mediaviewer", ignoreCase = true))) {
                        browser.evaluateJavascript(X_LAYOUT_DIAG_SCRIPT) { raw ->
                            val line = "web=" + browser.width + "x" + browser.height +
                                " 區域=" + viewportWidth + "x" + viewportHeight +
                                " " + AppLog.excerpt(raw.take(1800))
                            // Other counts and positions are not another layout.
                            val shape = line.replace(Regex("-?\\d+"), "#")
                            if (shape != lastLayoutDiag ||
                                System.currentTimeMillis() - lastLayoutDiagAt > 600_000) {
                                lastLayoutDiag = shape
                                lastLayoutDiagAt = System.currentTimeMillis()
                                AppLog.log("版面", line)
                            }
                        }
                    }
                    if (heavyTick) {
                        browser.evaluateJavascript(xDisplayScript(currentXOptions), null)
                        browser.evaluateJavascript(X_MEDIA_PINCH_ZOOM_SCRIPT, null)
                        browser.evaluateJavascript(X_VIDEO_DOUBLE_TAP_SEEK_SCRIPT, null)
                        browser.evaluateJavascript(X_VIEW_IN_TAB_SCRIPT, null)
                        browser.evaluateJavascript(X_ANCHOR_SCRIPT, null)
                    }
                    // A React video card on /home must not show download.
                    // Only a visible, open immersive viewer should do so.
                    val checkedUrl = selected.url
                    if (!covered) browser.evaluateJavascript(X_DEDICATED_X_VIDEO_VIEWER_SCRIPT) { result ->
                        if (activeId == checkedId && selected.url == checkedUrl &&
                            webViews[checkedId] === browser) {
                            xImmersiveViewerOpen = result == "true"
                        }
                    }
                    // Native-carousel test: no card alignment or scroll repair.
                    // Cleanup runs only once per document, even with polling.
                    if (heavyTick) {
                        browser.evaluateJavascript(xImmersiveFitScript(browserVideoFullscreen), null)
                    }
                }
                if (!covered) browser.evaluateJavascript(BrowserVideoDiscovery.SCAN_SCRIPT) { result ->
                    if (activeId == checkedId) {
                        videoElements = BrowserVideoDiscovery.decode(result)
                    }
                }
                if (heavyTick) captureScroll(browser, selected)
            } else {
                videoElements = VisibleVideos()
            }
            delay(950L)
        }
    }

    // X in-place fullscreen may hide the top status bar, but must ALWAYS
    // retain Android's bottom Back/Home/Recents navigation buttons.
    // Do not alter the video DOM or the swipe carousel.
    // Its full-screen video is a window of its own: it would cover the page opened instead
    // (下載管理, from a notification).
    LaunchedEffect(visible) {
        if (!visible && fullscreenView != null) currentWebView()?.webChromeClient?.onHideCustomView()
    }
    val fullscreenMode = visible && (browserVideoFullscreen || fullscreenView != null)
    DisposableEffect(context, fullscreenMode) {
        val window = (context as? Activity)?.window
        if (fullscreenMode && window != null) {
            val decor = window.decorView
            val controller = WindowCompat.getInsetsController(window, decor)
            fun applyFullscreenBars() {
                controller.show(WindowInsetsCompat.Type.navigationBars())
                controller.hide(WindowInsetsCompat.Type.statusBars())
            }
            applyFullscreenBars()
            val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
                if (hasFocus) applyFullscreenBars()
            }
            val observer = decor.viewTreeObserver
            observer.addOnWindowFocusChangeListener(focusListener)
            decor.post {
                if (decor.hasWindowFocus() && decor.isAttachedToWindow) applyFullscreenBars()
            }
            onDispose {
                if (observer.isAlive) observer.removeOnWindowFocusChangeListener(focusListener)
                // Restore status on exit; do not conceal bottom navigation.
                WindowCompat.getInsetsController(window, decor)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        } else {
            onDispose { }
        }
    }

    // Keep fullscreen bound to the same WebView across X's SPA route changes.
    // No player CSS/DOM changes or WebView reloads are performed.
    LaunchedEffect(visible, browserVideoFullscreen, selected.id, selected.url) {
        if (visible && BrowserVideoDiscovery.isXPage(selected.url)) {
            currentWebView()?.let { browser ->
                browser.evaluateJavascript(xVideoFullscreenScript(browserVideoFullscreen), null)
                browser.evaluateJavascript(xImmersiveFitScript(browserVideoFullscreen), null)
                browser.evaluateJavascript(xMediaviewerFillScript(browserVideoFullscreen), null)
            }
        }
    }

    // X-only app: a blank or non-X page left over from an older session opens X home.
    LaunchedEffect(Unit) {
        if (!BrowserVideoDiscovery.isXPage(selected.url)) navigate("https://x.com/home")
    }

    BackHandler(visible && (browserVideoFullscreen || fullscreenView != null ||
        selected.canBack || selected.parentTabId != null ||
            popupParents.containsKey(selected.id))) {
        when {
            fullscreenView != null -> currentWebView()?.webChromeClient?.onHideCustomView()
            browserVideoFullscreen -> setVideoFullscreen(false)
            else -> goBackPreservingScroll()
        }
    }

    fun clipOnScreen(nativeTab: TabViewState, entry: NativeEntry): Favorite {
        val avatar = nativeAvatar[nativeTab.id]
        return Favorite(
            mediaId = entry.mediaId,
            postUrl = nativeTab.url.replace(
                Regex("/(?:mediaviewer|video/\\d+|photo/\\d+)/?$", RegexOption.IGNORE_CASE), ""),
            handle = avatar?.first.orEmpty(),
            avatar = avatar?.second.orEmpty(),
            video = entry.stream.video, audio = entry.stream.audio,
            fallbackVideo = entry.stream.fallbackVideo,
            fallbackAudio = entry.stream.fallbackAudio,
            addedAt = System.currentTimeMillis()
        )
    }

    /** 觀看書籤 / 繼續上次觀看: null while the author is not known yet. */
    fun placeOnScreen(nativeTab: TabViewState, entry: NativeEntry): Favorite? {
        val clip = clipOnScreen(nativeTab, entry)
        val handle = XMediaNavigation.authorOf(nativeTab.url).ifBlank { clip.handle }
        if (handle.isBlank() || postIdOf(clip.postUrl) == null) return null
        return clip.copy(handle = handle,
            avatar = clip.avatar.takeIf { clip.handle.equals(handle, true) }.orEmpty(),
            position = playerPosition[0].takeIf { it.first == clip.video }?.second ?: 0L)
    }

    /** Remember the clip on screen, for when Android ends the app while it is watched. */
    fun noteLastWatched(nativeTab: TabViewState, entry: NativeEntry) {
        if (nativeTab.id != activeId || nativeTab.returnStack.isNotEmpty()) return
        val list = tabs.firstOrNull { it.id == nativeTab.parentTabId }?.url
        val place = placeOnScreen(nativeTab, entry)
        // Home has no lasting order to go on in.
        if (list == null || place == null || !followsList(nativeTab)) LastWatched.clear(context)
        else LastWatched.set(context, place, list.substringBefore('?').trimEnd('/'))
    }

    /** Preview picture: the video's poster on the page. */
    fun findThumb(nativeTab: TabViewState, mediaId: String, store: ClipStore) {
        webViews[nativeTab.id]?.evaluateJavascript(
            // Only a picture that belongs to THIS clip (the URL carries its media ID);
            // the viewer page also holds the neighbouring cards.
            "(function(id){var l=[];document.querySelectorAll('video[poster]').forEach(function(v){l.push(v.poster);});" +
                "document.querySelectorAll('img[src*=\"video_thumb\"]').forEach(function(i){l.push(i.src);});" +
                "for(var k=0;k<l.length;k++){if(l[k]&&l[k].indexOf(id)>=0)return l[k];}return '';})('" + mediaId + "')"
        ) { raw ->
            val poster = raw?.trim('"')?.replace("\\/", "/").orEmpty()
            if (poster.startsWith("http")) store.setThumb(context, mediaId, poster)
        }
    }

    /** 觀看書籤 at the clip on screen: set (the author's earlier one moves here) or removed. */
    fun toggleWatchBookmark(nativeTab: TabViewState, entry: NativeEntry) {
        if (WatchBookmarks.contains(context, entry.mediaId)) {
            WatchBookmarks.remove(context, entry.mediaId)
            Toast.makeText(context, "已移除觀看書籤", Toast.LENGTH_SHORT).show()
            return
        }
        val place = placeOnScreen(nativeTab, entry)
        if (place == null) {
            Toast.makeText(context, "還在讀取作者資料，請稍後再按一次", Toast.LENGTH_SHORT).show()
            return
        }
        val moved = WatchBookmarks.put(context, place)
        findThumb(nativeTab, entry.mediaId, WatchBookmarks)
        AppLog.log("書籤", if (moved) "移動觀看書籤" else "加入觀看書籤")
        Toast.makeText(context,
            if (moved) "這位作者的書籤已移到這裡" else "已加書籤，可從「我的收藏 → 觀看書籤」繼續看",
            Toast.LENGTH_SHORT).show()
    }

    fun toggleNativeFavorite(nativeTab: TabViewState) {
            val entry = nativeStreams[nativeTab.id]
            if (entry != null && entry.pageUrl == nativeTab.url) {
                if (FavoriteStore.contains(context, entry.mediaId)) {
                    val removed = FavoriteStore.all(context).firstOrNull { it.mediaId == entry.mediaId }
                    XActions.confirmRemoveFavorite(context, entry.mediaId,
                        removed?.postUrl ?: nativeTab.url,
                        currentWebView()?.settings?.userAgentString.orEmpty(),
                        onUndone = { like, bookmark ->
                            // Unless another clip is on screen by now.
                            if (nativeStreams[nativeTab.id]?.mediaId == entry.mediaId) {
                                if (like) nativeLiked[nativeTab.id] = false
                                if (bookmark) nativeBookmarked[nativeTab.id] = false
                            }
                        })
                } else {
                    FavoriteStore.add(context, clipOnScreen(nativeTab, entry))
                    findThumb(nativeTab, entry.mediaId, FavoriteStore)
                    AppLog.log("收藏", "加入我的收藏 " + entry.mediaId +
                        " X喜歡=" + nativeLiked[nativeTab.id] + " X書籤=" + nativeBookmarked[nativeTab.id])
                    // Also like + bookmark on X (only if not already on).
                    tapNativeAction(nativeTab, "like", onlyTurnOn = true)
                    host.postDelayed({
                        if (nativeTab.url == entry.pageUrl)
                            tapNativeAction(nativeTab, "bm", onlyTurnOn = true)
                    }, 1_300L)
                    Toast.makeText(context, "已加入我的收藏，並在 X 按喜歡＋書籤",
                        Toast.LENGTH_SHORT).show()
                }
            }
    }

    // Native player turned sideways: true fullscreen (no toolbar, no system bars).
    val nativeFull = visible && isLandscapeScreen() && nativeHere(selected) && nativeStreams[selected.id] != null &&
        nativeHidden[selected.id] != selected.url && !selected.webMode &&
        runCatching { java.net.URI(selected.url).path.orEmpty() }.getOrDefault("").let { path ->
            !(Regex("^/[A-Za-z0-9_]{1,15}(/(media|with_replies|likes|highlights|articles))?/?$").matches(path) &&
                !Regex("^/(home|explore|search|notifications|messages|i)(/.*)?$").matches(path))
        }
    ImmersiveWhile(nativeFull)

    Column(modifier.background(BrowserNavy)) {
        // Switching fullscreen only changes layout; AndroidView still owns the
        // same live host/WebView instance and retains playback state.
        if (!browserVideoFullscreen && !nativeFull) AppTopBar(
            page = 0,
            canBack = selected.canBack || selected.parentTabId != null ||
                popupParents.containsKey(selected.id),
            onBack = { goBackPreservingScroll() },
            onHome = { openMainPath("/home") },
            onBookmarks = { openMainPath("/i/bookmarks") },
            onRefresh = { currentWebView()?.reload() },
            onFavorites = { currentFavorites() },
            onDownloads = { currentDownloads() },
            onSettings = { currentSettings() }
        )
        if (!browserVideoFullscreen && !nativeFull && selected.progress in 1..99) {
            LinearProgressIndicator(
                progress = { selected.progress / 100f },
                modifier = Modifier.fillMaxWidth(), color = BrowserGreen
            )
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().onSizeChanged {
                viewportWidth = it.width
                viewportHeight = it.height
            }
        ) {
            AndroidView(factory = { host }, modifier = Modifier.fillMaxSize())
            // Native mode: a viewer tab never shows X's web page. Until the first stream is
            // found it is a black loading screen; after that, the built-in player.
            val nativeEntry = nativeStreams[selected.id]
            // Opened without a network: load the clip once there is one again (a tap does it too).
            val offline = !selected.webMode && selected.problem == selected.url to CLIP_NO_NETWORK
            LaunchedEffect(selected.id, offline, visible) {
                if (!offline || !visible) return@LaunchedEffect
                val waiting = selected
                do {
                    delay(1_000L)
                    lifecycleOwner.lifecycle.untilStarted()
                } while (!isOnline(context))
                // Just connected: the first request would often still fail.
                delay(1_000L)
                if (waiting.problem == waiting.url to CLIP_NO_NETWORK) retryClip(waiting)
            }
            // An author's profile opened from the player is browsed as a web page; Back
            // returns to the clip (returnStack).
            val onProfile = selected.webMode || runCatching { java.net.URI(selected.url).path.orEmpty() }
                .getOrDefault("").let { path ->
                    Regex("^/[A-Za-z0-9_]{1,15}(/(media|with_replies|likes|highlights|articles))?/?$").matches(path) &&
                        !Regex("^/(home|explore|search|notifications|messages|i)(/.*)?$").matches(path)
                }
            if (visible && nativeHere(selected) && !onProfile) {
                val nativeTab = selected
                if (nativeHidden[selected.id] == selected.url) {
                    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                        Text("已用外部播放器開啟，按返回回到清單", color = Color.White)
                    }
                } else if (nativeEntry == null) {
                    val problem = nativeTab.problem?.takeIf { it.first == nativeTab.url }?.second
                    Box(Modifier.fillMaxSize().background(Color.Black)
                        .clickable(enabled = problem != null) { retryClip(nativeTab) },
                        contentAlignment = Alignment.Center) {
                        // No clip underneath yet to swipe on.
                        if (problem != null) Text(problem.removeSuffix("，或上下滑換片"), color = Color.White,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        else CircularProgressIndicator(color = Color.White.copy(alpha = .8f))
                    }
                } else {
                    // While switching, the previous clip stays on screen (paused) until the next
                    // one is ready.
                    NativeXPlayer(
                        stream = nativeEntry.stream,
                        timelineLift = xDisplayOptions.nativeTimelineLift,
                        timelineThickness = xDisplayOptions.nativeTimelineThickness,
                        loading = nativeEntry.pageUrl != selected.url,
                        // Only the 我的收藏 ☆; X's own like/bookmark buttons are not shown.
                        liked = null,
                        bookmarked = null,
                        // Add/remove lives in the floating pill (heart).
                        favorite = null,
                        onLike = { tapNativeAction(nativeTab, "like") },
                        onBookmark = { tapNativeAction(nativeTab, "bm") },
                        avatarUrl = nativeAvatar[selected.id]?.second,
                        onAvatar = {
                            val handle = nativeAvatar[nativeTab.id]?.first
                            val web = webViews[nativeTab.id]
                            if (handle != null && web != null) {
                                AppLog.log("原生播放", "開作者主頁")
                                web.evaluateJavascript(
                                    "(function(h){var a=Array.prototype.slice.call(document.querySelectorAll('a[href]'))" +
                                        ".find(function(e){return (e.getAttribute('href')||'').toLowerCase()==='/'+h.toLowerCase();});" +
                                        "if(a){a.click();return 'click';}location.href='/'+h;return 'nav';})('" + handle + "')",
                                    null
                                )
                            }
                        },
                        userAgent = currentWebView()?.settings?.userAgentString.orEmpty(),
                        modifier = Modifier.fillMaxSize(),
                        onSwipe = { dir ->
                            if (waitsForSeek(nativeTab, dir)) false
                            else {
                                swipeNative(nativeTab, dir)
                                true
                            }
                        },
                        onStay = { stayOnClip(nativeTab) },
                        problem = nativeTab.problem?.takeIf { it.first == nativeTab.url }?.second.orEmpty(),
                        onRetry = { retryClip(nativeTab) },
                        pageBehind = true,
                        deadEnds = listDeadEnds,
                        onPosition = { clip, at, save ->
                            playerPosition[0] = clip.video to at
                            if (save) {
                                LastWatched.setPosition(context, clip.video, at)
                                WatchBookmarks.setPosition(context, clip.video, at)
                            }
                        }
                    )
                    // Once this clip has started, get the next one ready.
                    LaunchedEffect(nativeEntry.pageUrl, selected.url) {
                        if (nativeEntry.pageUrl == nativeTab.url) {
                            delay(1_200L)
                            noteLastWatched(nativeTab, nativeEntry)
                            prepareNextClip(nativeTab, nativeEntry.pageUrl)
                        }
                    }
                }
            }
            (importStatus ?: seekStatus)?.let { status ->
                Row(
                    Modifier.align(Alignment.TopCenter).padding(10.dp)
                        .background(Color(0xE616181C), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp,
                        color = Color(0xFFFFC83D))
                    Spacer(Modifier.width(10.dp))
                    Text(status, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(10.dp))
                    if (importStatus != null) TextButton(onClick = {
                        finishImport(importRun[0], true)
                    }) { Text("停止並儲存") }
                    else TextButton(onClick = { listSeek[0]?.let { endSeek(it, "", goOn = true) } }) { Text("停止") }
                }
            }
            // The app was ended while a clip was playing: go on there?
            if (selected.parentTabId != null) LaunchedEffect(Unit) { lastPlace = null }
            lastPlace?.takeIf { visible && importStatus == null && seekStatus == null &&
                selected.parentTabId == null && !nativeHere(selected) }?.let { place ->
                // Out of the way after 15 seconds; offered again at the next start.
                LaunchedEffect(place) {
                    repeat(15) {
                        lifecycleOwner.lifecycle.untilStarted()
                        delay(1_000L)
                    }
                    lastPlace = null
                }
                Row(
                    Modifier.align(Alignment.TopCenter).padding(10.dp)
                        .background(Color(0xF016181C), RoundedCornerShape(14.dp))
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("上次看到 @" + place.clip.handle + " 的影片", color = Color.White,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f, fill = false))
                    TextButton(onClick = {
                        lastPlace = null
                        resumeClip(place.clip, place.list)
                    }) { Text("繼續上次觀看") }
                    IconButton(onClick = {
                        lastPlace = null
                        LastWatched.clear(context)
                    }) { Icon(Icons.Default.Close, "不繼續", tint = Color(0xFF8B98A5)) }
                }
            }
            // Native download badges beside each visible HTML5 video. These
            // don't modify the site's DOM or intercept taps outside the badge.
            if (visible && viewportWidth > 0 && videoElements.viewportWidth > 0f &&
                !BrowserVideoDiscovery.isXPage(selected.url)) {
                val ratio = viewportWidth.toFloat() / videoElements.viewportWidth
                val badgeWidth = with(density) { 37.dp.roundToPx() }
                val badgeHeight = with(density) { 35.dp.roundToPx() }
                val margin = with(density) { 7.dp.roundToPx() }
                videoElements.videos.forEach { video ->
                    val x = (video.right * ratio - badgeWidth - margin).roundToInt()
                        .coerceIn(0, (viewportWidth - badgeWidth).coerceAtLeast(0))
                    val y = (video.top * ratio + margin).roundToInt()
                    if (y >= 0 && y + badgeHeight <= viewportHeight) {
                        Box(
                            Modifier.offset { IntOffset(x, y) }
                                .size(37.dp, 35.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xEA1D9BF0))
                                .alpha(downloadButtonOpacityPercent.coerceIn(10, 100) / 100f)
                                .clickable { offerDetectedVideo(video) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Download,
                                contentDescription = "偵測並下載這部影片",
                                tint = BrowserNavy,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
            // A single movable shortcut is shown for an opened X media
            // viewer/post or directly opened media URL.
            // Do not draw downloads over the X home/profile/search feed.
            val direct = selected.url
            val directDownload = BrowserAddress.isWebUrl(direct) &&
                direct.substringBefore('?').let {
                    it.endsWith(".mp4", true) || it.endsWith(".m3u8", true)
                }
            // Do not infer video-viewer state from URL or fullscreen flags.
            // Those can persist while X shows a normal multi-post list.
            val showXDownload = BrowserVideoDiscovery.isXPage(direct) &&
                xImmersiveViewerOpen
            // X's native page may omit a fullscreen control, especially in landscape, so
            // one is kept available on the video itself in both layouts.
            val xVideoVisible = BrowserVideoDiscovery.isXPage(direct) &&
                videoElements.videos.isNotEmpty()
            val showFullscreenControl = visible && (xVideoVisible || browserVideoFullscreen)
            // X's photo viewer (/status/…/photo/N): the pill saves the picture on screen.
            val photoPage = BrowserVideoDiscovery.isXPage(direct) &&
                (Regex("/status/\\d+/photo/\\d+", RegexOption.IGNORE_CASE).containsMatchIn(direct) ||
                    (selected.parentTabId != null && selected.webMode &&
                        direct.contains("/mediaviewer", ignoreCase = true)))
            val pillEntry = nativeEntry?.takeIf {
                visible && nativeHere(selected) && !onProfile &&
                    nativeHidden[selected.id] != selected.url && it.pageUrl == selected.url
            }
            val showDownloadControl = visible && (directDownload || showXDownload || photoPage || pillEntry != null)
            if (visible) {
                val landscape = viewportWidth > viewportHeight
                MovableVideoControls(
                    containerWidth = viewportWidth,
                    containerHeight = viewportHeight,
                    opacityPercent = downloadButtonOpacityPercent,
                    position = if (landscape) fullscreenLandscapePosition
                        else fullscreenPortraitPosition,
                    fullscreen = browserVideoFullscreen,
                    showDownload = showDownloadControl,
                    showFullscreen = showFullscreenControl,
                    showManager = true,
                    showFavorites = true,
                    onFavorites = { currentFavorites() },
                    favorite = pillEntry?.let {
                        FavoriteStore.version.intValue
                        FavoriteStore.contains(context, it.mediaId)
                    },
                    onFavorite = { toggleNativeFavorite(selected) },
                    bookmarked = pillEntry?.let {
                        WatchBookmarks.version.intValue
                        WatchBookmarks.contains(context, it.mediaId)
                    },
                    onBookmark = { pillEntry?.let { toggleWatchBookmark(selected, it) } },
                    onMove = { moved ->
                        if (landscape) fullscreenLandscapePosition = moved
                        else fullscreenPortraitPosition = moved
                    },
                    onMoveFinished = { saved ->
                        if (landscape) fullscreenLandscapePosition = saved
                        else fullscreenPortraitPosition = saved
                        DownloadSettings.setFloatingFullscreenPosition(context, landscape, saved)
                    },
                    onDownload = {
                        if (photoPage) {
                            currentWebView()?.evaluateJavascript(XImageSaver.VISIBLE_IMAGE_SCRIPT) { raw ->
                                val src = raw?.trim('"')?.replace("\\/", "/").orEmpty()
                                if (XImageSaver.isPostImage(src)) saveImages(listOf(src))
                                else Toast.makeText(context, "畫面上找不到圖片", Toast.LENGTH_SHORT).show()
                            }
                        } else if (directDownload) currentDownload(direct)
                        else if (BrowserVideoDiscovery.isXPage(direct)) {
                            downloadCurrentXVideo()
                        } else offerDetectedVideo(videoElements.videos.firstOrNull())
                    },
                    onFullscreen = { setVideoFullscreen(!browserVideoFullscreen) },
                    onManager = { currentDownloads() }
                )
            }
        }
    }

    LaunchedEffect(discoveryMessage) {
        if (discoveryMessage.isNotBlank()) currentPreparingDownload(false)
    }
    if (discoveryMessage.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { discoveryMessage = "" },
            title = { Text("影片偵測結果") },
            text = { Text(discoveryMessage) },
            confirmButton = {
                TextButton(onClick = { discoveryMessage = "" }) { Text("確定") }
            }
        )
    }

    if (fullscreenView != null) {
        Dialog(
            onDismissRequest = { currentWebView()?.webChromeClient?.onHideCustomView() },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                // The HTML5 dialog must reserve space for the Android nav bar.
                decorFitsSystemWindows = true
            )
        ) {
            // HTML5 fullscreen uses its own window; ensure Android's bottom
            // Back/Home/Recents bar is visible in this window as well.
            var ancestor = LocalView.current.parent
            while (ancestor != null && ancestor !is DialogWindowProvider) {
                ancestor = ancestor.parent
            }
            val dialogWindow = (ancestor as? DialogWindowProvider)?.window
            DisposableEffect(dialogWindow) {
                if (dialogWindow != null) {
                    val decor = dialogWindow.decorView
                    val controller = WindowCompat.getInsetsController(dialogWindow, decor)
                    fun showNavigationAndHideStatus() {
                        controller.show(WindowInsetsCompat.Type.navigationBars())
                        controller.hide(WindowInsetsCompat.Type.statusBars())
                    }
                    showNavigationAndHideStatus()
                    val observer = decor.viewTreeObserver
                    val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
                        if (hasFocus) showNavigationAndHideStatus()
                    }
                    observer.addOnWindowFocusChangeListener(focusListener)
                    decor.post {
                        if (decor.hasWindowFocus() && decor.isAttachedToWindow) {
                            showNavigationAndHideStatus()
                        }
                    }
                    onDispose {
                        if (observer.isAlive) {
                            observer.removeOnWindowFocusChangeListener(focusListener)
                        }
                        controller.show(WindowInsetsCompat.Type.systemBars())
                    }
                } else onDispose { }
            }
            val shown = fullscreenView
            if (shown != null) {
                var fullscreenWidth by remember { mutableIntStateOf(0) }
                var fullscreenHeight by remember { mutableIntStateOf(0) }
                Box(Modifier.fillMaxSize().background(Color.Black).onSizeChanged {
                    fullscreenWidth = it.width
                    fullscreenHeight = it.height
                }) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = {
                            FrameLayout(context).apply {
                                (shown.parent as? ViewGroup)?.removeView(shown)
                                addView(shown, FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.MATCH_PARENT
                                ))
                            }
                        },
                        onRelease = { it.removeAllViews() }
                    )
                    // X/HTML5 native fullscreen keeps an explicit exit action;
                    // the device back button remains available as well.
                    val landscape = fullscreenWidth > fullscreenHeight
                    MovableVideoControls(
                        containerWidth = fullscreenWidth,
                        containerHeight = fullscreenHeight,
                        opacityPercent = downloadButtonOpacityPercent,
                        position = if (landscape) fullscreenLandscapePosition
                            else fullscreenPortraitPosition,
                        fullscreen = true,
                        showDownload = BrowserVideoDiscovery.isXPage(selected.url),
                        showFullscreen = true,
                        onMove = { moved ->
                            if (landscape) fullscreenLandscapePosition = moved
                            else fullscreenPortraitPosition = moved
                        },
                        onMoveFinished = { saved ->
                            if (landscape) fullscreenLandscapePosition = saved
                            else fullscreenPortraitPosition = saved
                            DownloadSettings.setFloatingFullscreenPosition(context, landscape, saved)
                        },
                        onDownload = {
                            downloadCurrentXVideo {
                                currentWebView()?.webChromeClient?.onHideCustomView()
                            }
                        },
                        onFullscreen = { currentWebView()?.webChromeClient?.onHideCustomView() }
                    )
                }
            }
        }
    }
}
