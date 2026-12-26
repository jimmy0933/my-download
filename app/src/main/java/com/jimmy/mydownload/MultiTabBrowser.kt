package com.jimmy.mydownload

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.LinkedHashMap
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

private val BrowserNavy = Color(0xFF000000)
private val BrowserPanel = Color(0xFF16181C)
private val BrowserGreen = Color(0xFF1D9BF0)


/**
 * One movable pill that groups the video shortcuts: Download (the primary, filled green
 * action) and Fullscreen. It is a native overlay, not part of the site's HTML. Taps run
 * the actions; an intentional drag moves the whole pill and saves the position per
 * orientation. Either action can be absent (e.g. no video to download yet).
 */
@Composable
internal fun BoxScope.MovableVideoControls(
    containerWidth: Int,
    containerHeight: Int,
    opacityPercent: Int,
    position: FloatingDownloadPosition?,
    fullscreen: Boolean,
    showDownload: Boolean,
    showFullscreen: Boolean,
    showManager: Boolean = false,
    showFavorites: Boolean = false,
    onFavorites: () -> Unit = {},
    /** null: nothing playing; else whether the clip on screen is in 我的收藏 (heart toggle). */
    favorite: Boolean? = null,
    onFavorite: () -> Unit = {},
    onMove: (FloatingDownloadPosition) -> Unit,
    onMoveFinished: (FloatingDownloadPosition) -> Unit,
    onDownload: () -> Unit,
    onFullscreen: () -> Unit,
    onManager: () -> Unit = {}
) {
    val density = LocalDensity.current
    val endMargin = with(density) { 16.dp.roundToPx() }
    val bottomMargin = with(density) { 72.dp.roundToPx() }
    var pillWidth by remember { mutableIntStateOf(0) }
    var pillHeight by remember { mutableIntStateOf(0) }
    val rangeX = (containerWidth - pillWidth).coerceAtLeast(0)
    val rangeY = (containerHeight - pillHeight).coerceAtLeast(0)
    val defaultPosition = FloatingDownloadPosition(
        if (rangeX > 0) ((rangeX - endMargin).coerceAtLeast(0).toFloat() / rangeX)
            .coerceIn(0f, 1f) else 1f,
        if (rangeY > 0) ((rangeY - bottomMargin).coerceAtLeast(0).toFloat() / rangeY)
            .coerceIn(0f, 1f) else 1f
    )
    val current = position ?: defaultPosition
    val posX = (current.xFraction.coerceIn(0f, 1f) * rangeX).roundToInt()
    val posY = (current.yFraction.coerceIn(0f, 1f) * rangeY).roundToInt()
    val currentPosition by rememberUpdatedState(position)
    val currentDefault by rememberUpdatedState(defaultPosition)
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnFinished by rememberUpdatedState(onMoveFinished)
    val shape = RoundedCornerShape(28.dp)

    Row(
        modifier = Modifier.align(Alignment.TopStart)
            .offset { IntOffset(posX, posY) }
            .alpha(opacityPercent.coerceIn(10, 100) / 100f)
            .onSizeChanged { size ->
                pillWidth = size.width
                pillHeight = size.height
            }
            .shadow(8.dp, shape)
            .clip(shape)
            .background(Color(0xE616181C))
            .border(1.dp, Color(0xFF2F3336), shape)
            .padding(horizontal = 5.dp, vertical = 5.dp)
            .pointerInput(rangeX, rangeY) {
                var dragPosition = currentPosition ?: currentDefault
                detectDragGestures(
                    onDragStart = { dragPosition = currentPosition ?: currentDefault },
                    onDragEnd = { currentOnFinished(dragPosition) },
                    onDragCancel = { currentOnFinished(dragPosition) }
                ) { change, dragAmount ->
                    change.consume()
                    dragPosition = dragPosition.movedBy(
                        dragAmount.x, dragAmount.y, rangeX, rangeY
                    )
                    currentOnMove(dragPosition)
                }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (showDownload) {
            Button(
                onClick = onDownload,
                modifier = Modifier.size(46.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrowserGreen, contentColor = Color.White
                ),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                contentPadding = PaddingValues(0.dp)
            ) {
                Icon(Icons.Default.Download, contentDescription = "下載或偵測影片",
                    modifier = Modifier.size(25.dp))
            }
        }
        if (favorite != null) {
            // Add / remove the clip on screen (a heart that fills in, with a small pop).
            val pop = remember { androidx.compose.animation.core.Animatable(1f) }
            LaunchedEffect(favorite) {
                pop.snapTo(0.7f)
                pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.4f, stiffness = 500f))
            }
            val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
            IconButton(onClick = {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                onFavorite()
            }, modifier = Modifier.size(46.dp)) {
                Icon(
                    if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = if (favorite) "移出我的收藏" else "加入我的收藏",
                    tint = if (favorite) Color(0xFFF91880) else Color(0xFFE7E9EA),
                    modifier = Modifier.size(26.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                )
            }
        }
        if (showFavorites) {
            // Opens the 我的收藏 page (a gallery, not a heart: the heart adds/removes).
            IconButton(onClick = onFavorites, modifier = Modifier.size(46.dp)) {
                Icon(Icons.Outlined.Collections, contentDescription = "我的收藏",
                    tint = Color(0xFFE7E9EA), modifier = Modifier.size(25.dp))
            }
        }
        if (showManager) {
            // Opens the download list. A different icon from the arrow-down "download this
            // video" button, so the two cannot be mixed up.
            IconButton(
                onClick = onManager,
                modifier = Modifier.size(46.dp)
            ) {
                Icon(
                    Icons.Outlined.VideoLibrary,
                    contentDescription = "下載管理（已下載的影片）",
                    tint = Color(0xFFE7E9EA), modifier = Modifier.size(25.dp)
                )
            }
        }
        if (showFullscreen) {
            IconButton(
                onClick = onFullscreen,
                modifier = Modifier.size(46.dp)
            ) {
                Icon(
                    if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    contentDescription = if (fullscreen) "退出全螢幕，拖曳可移動按鈕"
                        else "切換全螢幕，拖曳可移動按鈕",
                    tint = Color(0xFFE7E9EA), modifier = Modifier.size(27.dp)
                )
            }
        }
    }
}

/** [openRequest] value that reloads the current page instead of opening a path. */
internal const val RELOAD_REQUEST = "::reload"

private class TabViewState(record: BrowserTabRecord) {
    val id: String = record.id
    var url by mutableStateOf(record.url)
    var title by mutableStateOf(record.title)
    var canBack by mutableStateOf(false)
    var canForward by mutableStateOf(false)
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

/** A clip left for an author's profile, and that profile's place in the page history. */
private data class ReturnPoint(val url: String, val historyIndex: Int)

private data class VideoPosition(val url: String, val right: Float, val top: Float)
private data class VideoPositions(val width: Float = 1f, val tiles: List<VideoPosition> = emptyList())

/** Read-only scan: no event handlers or HTML in the site are modified. */
private val X_DISPLAY_SCRIPT = """
(() => {
  // Only restyle X/Twitter. No network hooks or changes to post/media handlers.
  if (!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname)) return;
  const flags = [__FLAGS__];
  const selectors = [
    '[data-testid="SideNav_NewTweet_Button"]',
    '[data-testid="FloatingActionButton"]',
    '[data-testid="FloatingActionButtonContainer"]',
    '[data-testid="FloatingActionButtons_Tweet_Button"]',
    'a[href="/compose/post"]', 'a[href^="/compose/post?"]',
    'a[href="/compose/tweet"]', 'a[href^="/compose/tweet?"]'
  ];
  // X-only app: X's own bottom navigation bar and the floating compose button
  // are always hidden (the app toolbar replaces them).
  selectors.push(
    'a[href^="/compose"]', '[data-testid*="NewTweet" i]',
    '[data-testid*="FloatingAction" i]',
    '[aria-label="發佈"]:is(a,button,[role="link"],[role="button"])',
    '[aria-label="Post" i]:is(a[href^="/compose"],button[data-testid*="Tweet" i])',
    '[data-testid="BottomBar"]', '[data-testid="BottomNav"]',
    'nav:has([data-testid^="AppTabBar_"])',
    'nav:has(a[href="/home"]):has(a[href^="/notifications"])',
    '[role="navigation"]:has(a[href="/home"]):has(a[href^="/notifications"])',
    'nav[aria-label="Bottom navigation" i]'
  );
  // X's /mediaviewer action buttons carry only an aria-label (no data-testid), so
  // the testid rules above/below never hid them there. Same switches, by label.
  const mv = 'html[data-mydownload-actions-route="1"] ';
  if (flags[0]) selectors.push(
    mv + ':is(button,[role="button"],a)[aria-label*="回覆"]',
    mv + ':is(button,[role="button"],a)[aria-label*="Repl" i]');
  if (flags[1]) selectors.push(
    mv + ':is(button,[role="button"],a)[aria-label*="轉貼"]',
    mv + ':is(button,[role="button"],a)[aria-label*="轉發"]',
    mv + ':is(button,[role="button"],a)[aria-label*="轉推"]',
    mv + ':is(button,[role="button"],a)[aria-label*="Repost" i]',
    mv + ':is(button,[role="button"],a)[aria-label*="Retweet" i]');
  if (flags[3] || flags[17]) selectors.push(
    mv + ':is(button,[role="button"],a)[aria-label*="分享"]',
    mv + ':is(button,[role="button"],a)[aria-label*="Share" i]');
  if (flags[2] || flags[16]) selectors.push(
    mv + ':is(button,[role="button"],a)[aria-label*="觀看"]',
    mv + ':is(button,[role="button"],a)[aria-label*="View" i]');
  // X's newer mobile web dropped data-testid on the feed's action buttons too (only an
  // aria-label like "12 回覆。回覆" is left), so the same switches also match by label.
  // Never the composer's own "回覆/Reply" submit button, never Like / Bookmark.
  const act = ':is(button,[role="button"],a):not([data-testid^="tweetButton"])' +
    ':not([aria-label*="喜歡"]):not([aria-label*="Like" i]):not([aria-label*="書籤"])' +
    ':not([aria-label*="Bookmark" i])';
  if (flags[0]) selectors.push(
    act + '[aria-label*="回覆"]:not([aria-label="回覆"][type="submit"])',
    act + '[aria-label*="Repl" i]');
  if (flags[1]) selectors.push(
    act + '[aria-label*="轉貼"]', act + '[aria-label*="轉發"]', act + '[aria-label*="轉推"]',
    act + '[aria-label*="Repost" i]', act + '[aria-label*="Retweet" i]');
  if (flags[2]) selectors.push(
    act + '[aria-label*="次觀看"]', act + '[aria-label*="觀看次數"]',
    act + '[aria-label*="查看貼文分析"]', act + '[aria-label*="post analytics" i]',
    act + '[aria-label*=" views" i]', 'a[href*="/status/"][href$="/analytics"]');
  if (flags[3]) selectors.push(
    act + '[aria-label="分享貼文"]', act + '[aria-label="分享"]',
    act + '[aria-label="Share post" i]', act + '[aria-label="Share" i]');
  // Diagnostic (once per page): what the first feed post's action buttons look like.
  if (!/\/status\//.test(location.pathname) && window.__mydownloadActDump !== location.pathname) {
    const art = document.querySelector('article');
    if (art) {
      window.__mydownloadActDump = location.pathname;
      const out = [];
      art.querySelectorAll('button,[role="button"],a[href$="/analytics"]').forEach(el => {
        const r = el.getBoundingClientRect();
        if (r.width < 2 || out.length >= 10) return;
        out.push((el.getAttribute('data-testid') || '-') + ':' +
          (el.getAttribute('aria-label') || '').slice(0, 24) + ':' + getComputedStyle(el).display);
      });
      console.log('[MDVIT] 貼文按鈕 ' + location.pathname + ' ' + out.join(' | '));
    }
  }
  if (flags[0]) selectors.push('[data-testid="reply"]');
  if (flags[1]) selectors.push('[data-testid="retweet"]', '[data-testid="unretweet"]');
  if (flags[2]) selectors.push(
    '[data-testid="tweet"] [data-testid="impressions"]',
    '[data-testid="tweet"] [data-testid="analyticsButton"]',
    '[data-testid="tweet"] [data-testid="analytics"]',
    '[data-testid="tweet"] [data-testid="viewCount"]',
    // Never hide an analytics parent. On X mobile that parent may also
    // contain Like and Bookmark in the same compact action group.
    '[data-testid="tweet"] a[href$="/analytics"]'
  );
  if (flags[3]) selectors.push(
    '[data-testid="share"]:not(:has([data-testid="like"],' +
    '[data-testid="unlike"],[data-testid*="bookmark" i]))'
  );
  if (flags[4]) selectors.push(
    // A generic BottomBar can also be X's immersive video action toolbar.
    // Only hide actual HOME/notifications navigation, never Like/Bookmark.
    '#layers nav:has(a[href="/home"]):has(a[href^="/notifications"])',
    '[data-testid="BottomBar"]:has(a[href="/home"],' +
      'a[data-testid="AppTabBar_Home_Link"])',
    'nav[aria-label="Bottom navigation"]:has(a[href="/home"])'
  );
  // Limit caption/title filtering to a media viewer dialog, never the feed.
  // CSS survives React's in-place gallery swipes without rebuilding the WebView.
  const mediaDialog = '#layers [role="dialog"]:has([data-testid="swipe-to-dismiss"],[data-testid="tweetPhoto"],[data-testid="videoPlayer"],video)';
  if (flags[5]) selectors.push(
    mediaDialog + ' [data-testid="tweetText"]'
  );
  if (flags[6]) selectors.push(
    mediaDialog + ' h1',
    mediaDialog + ' h2',
    mediaDialog + ' [role="heading"]'
  );
  // Mobile X uses AppTabBar anchors. Restrict these selectors to mobile
  // navigation containers so post links and the desktop side menu remain.
  const mobileBar = ':is([data-testid="BottomBar"],[data-testid="BottomNav"],' +
    '[data-testid="AppTabBar"],nav[aria-label="Bottom navigation"],' +
    'nav[aria-label="Bottom Navigation"],nav:has([data-testid^="AppTabBar_"]))';
  const mobileButtons = [];
  const hideInMobileBar = (enabled, matches) => {
    if (enabled) matches.forEach(match => mobileButtons.push(mobileBar + ' ' + match));
  };
  hideInMobileBar(flags[7], [
    'a[data-testid="AppTabBar_Home_Link"]', 'a[href="/home"]'
  ]);
  hideInMobileBar(flags[8], [
    'a[data-testid="AppTabBar_Explore_Link"]', 'a[href="/explore"]', 'a[href^="/search"]'
  ]);
  hideInMobileBar(flags[9], [
    'a[data-testid="AppTabBar_Grok_Link"]', 'a[href^="/i/grok"]', 'a[href^="/grok"]'
  ]);
  hideInMobileBar(flags[10], [
    'a[data-testid="AppTabBar_DirectMessage_Link"]',
    'a[data-testid="AppTabBar_Chat_Link"]',
    'a[href^="/messages"]', 'a[href^="/i/chat"]', 'a[href^="/i/dm"]'
  ]);
  hideInMobileBar(flags[11], [
    'a[data-testid="AppTabBar_Notifications_Link"]', 'a[href^="/notifications"]'
  ]);
  hideInMobileBar(flags[12], [
    '[data-testid="share"]', 'button[aria-label="Share"]',
    'button[aria-label="分享"]'
  ]);
  // Photo/video viewer share controls can appear outside AppTabBar.
  if (flags[12]) selectors.push(
    '#layers [role="dialog"]:has([data-testid="tweetPhoto"],video) ' +
    '[data-testid="share"]:not(:has([data-testid="like"],' +
    '[data-testid="unlike"],[data-testid*="bookmark" i]))'
  );
  // X's portrait / immersive video viewer often has neither a dialog nor
  // a native role=slider seekbar. Scope CSS to the active media viewer, rather
  // than requiring both markers (the old rule failed on these layouts).
  const videoNodes = Array.from(document.querySelectorAll('video'));
  const visibleVideos = videoNodes.filter(node => {
    const r = node.getBoundingClientRect();
    return r.width >= 120 && r.height >= 90 &&
      r.right > 0 && r.left < innerWidth &&
      r.bottom > 0 && r.top < innerHeight;
  });
  const immersiveRoot = document.querySelector(
    '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"]'
  );
  const modalRoot = document.querySelector(
    '#layers [role="dialog"]:has(video,[data-testid="videoPlayer"])'
  );
  const mediaRoute = /\/status\/\d+\/(?:(?:photo|video)\/\d+|mediaviewer)\/?$/i.test(location.pathname) ||
    /^\/i\/status\/\d+\/?$/.test(location.pathname);
  const seekbarVisible = Array.from(document.querySelectorAll(
    '[role="slider"],input[type="range"],[data-testid="videoPlayer"] [aria-valuenow]'
  )).some(node => {
    const rect = node.getBoundingClientRect();
    const css = getComputedStyle(node);
    return rect.width >= 80 && rect.height > 0 && rect.bottom > 0 &&
      rect.top < innerHeight && css.display !== 'none' &&
      css.visibility !== 'hidden';
  });
  const playingViewer = visibleVideos.length > 0 && !!(
    immersiveRoot || modalRoot ||
    (mediaRoute && seekbarVisible) ||
    (window.__mydownloadVideoFullscreen?.enabled && seekbarVisible)
  );
  document.documentElement.dataset.mydownloadXSeek =
    playingViewer ? '1' : '0';

  const scopeAttr = 'data-mydownload-video-details-root';
  document.querySelectorAll('[' + scopeAttr + '="1"]').forEach(el =>
    el.removeAttribute(scopeAttr));
  const markScope = el => {
    if (el && el.nodeType === 1) el.setAttribute(scopeAttr,'1');
  };
  if (playingViewer) {
    markScope(immersiveRoot);
    markScope(modalRoot);
    if (!immersiveRoot && !modalRoot) {
      // For X's full-page media route, find the smallest parent containing
      // both the visible player and its post details.
      const activeVideo = visibleVideos.sort((a,b) => {
        const ar=a.getBoundingClientRect(),br=b.getBoundingClientRect();
        return br.width*br.height-ar.width*ar.height;
      })[0];
      let container=activeVideo;
      for (let depth=0;container && depth<14;depth++) {
        if (container===document.body || container===document.documentElement)
          break;
        const caption=container.querySelector?.(
          '[data-testid="tweetText"],[data-testid="videoDescription"],' +
          '[data-testid^="immersive-tweet-ui-content-container"]'
        );
        if (caption) { markScope(container); break; }
        container=container.parentElement;
      }
      if (!document.querySelector('['+scopeAttr+'="1"]')) {
        markScope(activeVideo.closest('article[data-testid="tweet"]'));
      }
    }
  }

  // The full-screen / vertical X viewer uses its own bottom action strip.
  // Keep these two opt-in switches independent of the ordinary tweet controls.
  // Only the individual view-count and share actions are marked, never a
  // player/container node, video, seek bar, or gesture surface.
  const viewerViewAttribute = 'data-mydownload-hide-viewer-views';
  const viewerShareAttribute = 'data-mydownload-hide-viewer-share';
  const nextViewNodes = new Set();
  const nextShareNodes = new Set();
  const viewerActionScope = immersiveRoot || modalRoot;
  const viewerParent = viewerActionScope?.parentElement;
  const videoActionRoot = visibleVideos.length ?
    visibleVideos[0].closest('article[data-testid="tweet"]') : null;
  const actionIsInViewer = el => {
    if (viewerActionScope?.contains(el)) return true;
    if (viewerParent && viewerParent !== document.body &&
        viewerParent !== document.documentElement &&
        viewerParent.contains(el)) return true;
    if (modalRoot && el.closest('#layers')) return true;
    if (mediaRoute && videoActionRoot?.contains(el)) return true;
    // X sometimes renders its action strip in a separate portal. Its
    // fullscreen viewer must still be open and the control near the bottom.
    return !!(immersiveRoot && el.closest('#layers'));
  };
  // Like, Unlike and Bookmark must NEVER be hidden as a side effect of
  // hiding view counts or Share, even when X nests several actions together.
  const preservedActions =
    '[data-testid="like"],[data-testid="unlike"],' +
    '[data-testid*="bookmark" i],[aria-label*="bookmark" i],' +
    '[aria-label*="like" i],[aria-label*="unlike" i],' +
    '[aria-label*="收藏"],[aria-label*="書籤"],' +
    '[aria-label*="喜歡"],[aria-label*="讚"]';
  const markViewerAction = (candidate, attribute, next) => {
    const el = candidate.closest('button,[role="button"],a[href]') || candidate;
    if (el.closest('nav,[role="navigation"]') ||
        el.matches(preservedActions) || el.querySelector(preservedActions) ||
        el.querySelector('video') ||
        el.querySelector('[data-testid="videoPlayer"]')) return;
    const r = el.getBoundingClientRect();
    if (r.width < 12 || r.height < 10 ||
        r.width > Math.max(210,innerWidth*0.58) || r.height > 88 ||
        r.top < innerHeight*0.63 || r.bottom > innerHeight+12 ||
        r.left < -8 || r.right > innerWidth+12) return;
    if (!actionIsInViewer(el)) return;
    el.setAttribute(attribute,'1');
    next.add(el);
  };
  if (playingViewer && (flags[16] || flags[17])) {
    if (flags[16]) {
      document.querySelectorAll(
        '[data-testid="impressions"],[data-testid="analyticsButton"],' +
        '[data-testid="analytics"],[data-testid="viewCount"],' +
        'a[href$="/analytics"],a[href*="/analytics?"],' +
        '[aria-label*="views" i],[aria-label*="觀看次數"],' +
        '[aria-label*="次觀看"],[aria-label*="瀏覽次數"],' +
        '[title*="views" i]'
      ).forEach(el=>markViewerAction(el,viewerViewAttribute,nextViewNodes));
    }
    if (flags[17]) {
      document.querySelectorAll(
        '[data-testid="share"],[data-testid*="shareButton" i],' +
        'button[aria-label*="share" i],button[aria-label*="分享"],' +
        '[role="button"][aria-label*="share" i],' +
        '[role="button"][aria-label*="分享"],' +
        'svg[data-testid*="share" i]'
      ).forEach(el=>markViewerAction(el,viewerShareAttribute,nextShareNodes));
    }
  }
  for (const el of document.querySelectorAll(
    '['+viewerViewAttribute+'],['+viewerShareAttribute+']'
  )) {
    if (!nextViewNodes.has(el)) el.removeAttribute(viewerViewAttribute);
    if (!nextShareNodes.has(el)) el.removeAttribute(viewerShareAttribute);
  }

  const playbackScope = '['+scopeAttr+'="1"]';
  const detailSelectors = [
    '[data-testid="tweetText"]',
    '[data-testid="media-caption"]',
    '[data-testid="video-caption"]',
    '[data-testid="videoDescription"]',
    '[data-testid="videoTitle"]'
  ];
  const authorSelectors = [
    '[data-testid="User-Name"]',
    '[data-testid="UserName"]',
    '[data-testid="User-Names"]',
    '[data-testid^="UserAvatar-Container"]',
    '[data-testid="Tweet-User-Avatar"]'
  ];
  // The combined switch hides caption + author with a single action.
  // Independent switches below it still work when the combined switch is off.
  if (flags[13] || flags[15]) detailSelectors.forEach(sel =>
    selectors.push(playbackScope+' '+sel));
  if (flags[14] || flags[15]) authorSelectors.forEach(sel =>
    selectors.push(playbackScope+' '+sel));
  if (flags[13] || flags[15]) selectors.push(
    // X reuses [lang] and [dir=auto] in action groups too. Target only
    // non-interactive text leaves, never parent rows containing actions.
    playbackScope+' [data-testid^="immersive-tweet-ui-content-container"] ' +
      'span[lang]:not(:has(button,a,[role="button"],[role="group"]))',
    playbackScope+' [data-testid^="immersive-tweet-ui-content-container"] ' +
      'span[dir="auto"]:not(:has(button,a,[role="button"],[role="group"]))'
  );
  const id = 'mydownload-x-display';
  let style = document.getElementById(id);
  if (!style) {
    style = document.createElement('style');
    style.id = id;
    (document.head || document.documentElement).appendChild(style);
  }
  const css = selectors.join(',\n') + ' { display: none !important; }' +
    (mobileButtons.length ?
      '\n@media (max-width: 900px) { ' + mobileButtons.join(',\n') +
      ' { display: none !important; } }' : '') +
    '\n[data-mydownload-fab="1"] { display: none !important; }' +
    '\n['+viewerViewAttribute+'="1"],['+viewerShareAttribute+'="1"]' +
    ' { visibility: hidden !important; pointer-events: none !important; }';
  if (style.textContent !== css) style.textContent = css;

  // X's floating compose button has no stable selector. Find any small fixed
  // element near the bottom-right corner instead and mark it for the CSS above.
  // Skipped on video viewer routes, whose own controls may also be fixed.
  if (!/\/status\/\d+\/(?:mediaviewer|video\/\d+|photo\/\d+)\/?$/.test(location.pathname) &&
      !document.querySelector('[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"]')) {
    const fabNow = performance.now();
    const marked = document.querySelector('[data-mydownload-fab]');
    if (!marked && fabNow - (window.__mydownloadFabProbeAt || 0) > 15000) {
      window.__mydownloadFabProbeAt = fabNow;
    } else {
      return;
    }
    const seen = new Set();
    for (let dx = 10; dx <= 110; dx += 25) {
      for (let dy = 30; dy <= 190; dy += 25) {
        const hit = document.elementFromPoint(innerWidth - dx, innerHeight - dy);
        if (!hit || hit.closest('article,header,nav,[role="navigation"]')) continue;
        // Outermost small ancestor around the hit: the button itself or its wrapper.
        let best = null;
        for (let el = hit; el && el !== document.body; el = el.parentElement) {
          const r = el.getBoundingClientRect();
          if (r.width > 100 || r.height > 100) break;
          if (r.width > 20 && r.height > 20 && r.right > innerWidth - 130 &&
              r.bottom > innerHeight - 210) best = el;
        }
        if (!best || seen.has(best)) continue;
        seen.add(best);
        const label = (best.getAttribute('aria-label') || '') +
          (best.getAttribute('href') || '') + (best.getAttribute('data-testid') || '');
        const interactive = best.matches('a,button,[role="button"],[role="link"]') ||
          !!best.querySelector('a,button,[role="button"],[role="link"]');
        if (interactive && !best.querySelector('video,input,textarea,img[src]') &&
            !/like|bookmark|喜歡|書籤|share|分享/i.test(label))
          best.setAttribute('data-mydownload-fab', '1');
      }
    }
  }
})()
""".trimIndent()

private fun xDisplayScript(options: XDisplayOptions): String {
    // The bottom navigation, media-viewer text and below-progress-info switches were
    // removed from Settings (the app now always hides them), so stored values of those
    // old options must never take effect: they are passed as false.
    val flags = listOf(
        options.hideReply, options.hideRepost, options.hideViews,
        options.hideShare, false,
        false, false,
        false, false,
        false, false,
        false, false,
        false, false,
        false,
        options.hideViewerViews, options.hideViewerShare
    ).joinToString(",") { it.toString() }
    // Optional seekbar options are separate from the X cosmetic CSS.
    // Neither switch is enabled by default. No video DOM reparenting.
    return X_DISPLAY_SCRIPT.replace("__FLAGS__", flags) +
        ";\n" + xVideoProgressScript(options) +
        ";\n" + xVideoNativeActionsScript(options)
}

/**
 * Only show/hide the REAL X Like and Bookmark controls. Never create another
 * button or proxy a click: X must own all actions, colors and saved states.
 * Reapplies safe visibility to the active native controls after React swaps
 * video cards without changing X's carousel, footer or video DOM.
 */
private val X_VIDEO_NATIVE_ACTION_VISIBILITY_SCRIPT = """
(() => {
  if(!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname))
    return 'not-x';
  const likeAttr='data-mydownload-native-like';
  const bookmarkAttr='data-mydownload-native-bookmark';
  const keepAttr='data-mydownload-native-actions-keep-visible';
  const keepDisplayAttr='data-mydownload-native-actions-keep-display';
  const styleId='mydownload-x-native-actions-css';
  const state=window.__mydownloadXNativeVisibility ||
    (window.__mydownloadXNativeVisibility={
      savedDisplays:new WeakMap(),orientation:null,rotatedAt:0,
      lastVerified:0,scheduled:false,observer:null,listenerInstalled:false,
      timerIds:[],refresh:null
    });
  state.showLike=__SHOW_LIKE__;
  state.showBookmark=__SHOW_BOOKMARK__;

  // Never create replacement buttons. Remove v244's ineffective proxies.
  const replica=window.__mydownloadXActionButtons;
  if(replica){
    replica.refresh=()=>{};
    replica.root?.remove();
    replica.root=null;
    for(const el of replica.marks||[])
      el?.removeAttribute?.('data-mydownload-x-action-native');
    replica.marks?.clear?.();
  }
  document.getElementById('mydownload-x-video-actions')?.remove();
  document.getElementById('mydownload-x-video-actions-css')?.remove();
  document.getElementById('mydownload-x-action-hint')?.remove();
  for(const el of document.querySelectorAll(
    '[data-mydownload-x-action-native]'))
    el.removeAttribute('data-mydownload-x-action-native');

  let sheet=document.getElementById(styleId);
  if(!sheet){
    sheet=document.createElement('style');
    sheet.id=styleId;
    (document.head||document.documentElement).appendChild(sheet);
  }
  // The earlier layout forced flex on every ancestor. After rotating X may
  // rebuild those rows as grid/contents, so a blanket flex rule breaks them.
  // Only a genuinely display:none parent receives the display override.
  const css='['+likeAttr+'="hide"],['+bookmarkAttr+'="hide"]{'+
    'display:none!important;pointer-events:none!important;}' +
    '['+likeAttr+'="show"],['+bookmarkAttr+'="show"]{'+
    'display:var(--mydownload-x-original-display,inline-flex)!important;'+
    'visibility:visible!important;opacity:1!important;'+
    'pointer-events:auto!important;}' +
    '['+keepAttr+'="1"]{visibility:visible!important;'+
    'opacity:1!important;pointer-events:auto!important;}' +
    '['+keepDisplayAttr+'="1"]{'+
    'display:var(--mydownload-x-original-display,flex)!important;}' +
    // /mediaviewer has no vss-scroll-view/immersive-viewer root, so the scan
    // below never finds it and X's idle fade (opacity:0 on the action row, as
    // with the seek bar) left Like/Bookmark invisible in portrait. Keep the
    // action row and the buttons themselves opaque on that route; ancestors
    // that contain the video are excluded so the player is untouched.
    // The diagnostic log showed X's /mediaviewer Like/Bookmark buttons carry only an
    // aria-label (no data-testid), and the layer that fades them out on idle also
    // contains the video, so the ancestors are forced opaque too.
    'html[data-mydownload-actions-route="1"] :is(' +
      '[data-testid="like"],[data-testid="unlike"],[data-testid="bookmark"],' +
      '[data-testid="removeBookmark"],[aria-label*="喜歡"],[aria-label*="書籤"],' +
      '[aria-label*="Like" i],[aria-label*="Bookmark" i]),' +
    'html[data-mydownload-actions-route="1"] ' +
      ':is(div,span,section,footer,nav):has(' +
      '[data-testid="like"],[data-testid="unlike"],[data-testid="bookmark"],' +
      '[data-testid="removeBookmark"],[aria-label*="喜歡"],[aria-label*="書籤"],' +
      '[aria-label*="Like" i],[aria-label*="Bookmark" i]){' +
      'opacity:1!important;visibility:visible!important;}';
  if(sheet.textContent!==css)sheet.textContent=css;
  if(/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname))
    document.documentElement.setAttribute('data-mydownload-actions-route','1');
  else document.documentElement.removeAttribute('data-mydownload-actions-route');

  const clearAll=()=>{
    document.querySelectorAll('['+likeAttr+'],['+bookmarkAttr+'],'+
      '['+keepAttr+'],['+keepDisplayAttr+']').forEach(el=>{
      el.removeAttribute(likeAttr);
      el.removeAttribute(bookmarkAttr);
      el.removeAttribute(keepAttr);
      el.removeAttribute(keepDisplayAttr);
      el.style.removeProperty('--mydownload-x-original-display');
    });
  };
  const orientation=()=>innerWidth>innerHeight;
  const isVisibleGeometry=(el)=>{
    if(!el || el.closest('[aria-hidden="true"],[inert]'))return false;
    const r=el.getBoundingClientRect();
    if(r.width<120||r.height<65||r.right<=0||r.bottom<=0||
       r.left>=innerWidth||r.top>=innerHeight)return false;
    const css=getComputedStyle(el);
    // Opacity is deliberately NOT checked here. During X's rotation fade,
    // a visible open viewer may temporarily be opacity:0.
    return css.display!=='none'&&css.visibility!=='hidden';
  };
  const viewerRoots=()=>Array.from(document.querySelectorAll(
    '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],' +
    '#layers [role="dialog"]:has(video,[data-testid="videoPlayer"])'
  )).filter(el=>{
    if(!isVisibleGeometry(el))return false;
    const r=el.getBoundingClientRect();
    return r.width>=innerWidth*.48&&r.height>=innerHeight*.60&&
      r.top<innerHeight*.30&&r.bottom>innerHeight*.72;
  });
  const videoScore=video=>{
    if(!isVisibleGeometry(video))return -Infinity;
    const r=video.getBoundingClientRect();
    const w=Math.max(0,Math.min(r.right,innerWidth)-Math.max(r.left,0));
    const h=Math.max(0,Math.min(r.bottom,innerHeight)-Math.max(r.top,0));
    return w*h-Math.abs((r.top+r.bottom)/2-innerHeight/2)*400+
      (video.paused?0:100000);
  };
  const activeVideo=scope=>Array.from(scope.querySelectorAll('video'))
    .sort((a,b)=>videoScore(b)-videoScore(a))
    .find(v=>videoScore(v)>0)||null;
  const candidateViewer=()=>{
    for(const root of viewerRoots()){
      const video=activeVideo(root);
      if(!video)continue;
      // X may keep an ordinary feed rooted inside the same DOM container.
      let visiblePosts=0;
      for(const article of root.querySelectorAll('article[data-testid="tweet"]')){
        if(isVisibleGeometry(article) && ++visiblePosts>=2)break;
      }
      if(visiblePosts>=2)continue;
      return {root,video};
    }
    return null;
  };
  const likeSelector=[
    '[data-testid="like"]','[data-testid="unlike"]',
    'button[aria-label="Like" i]','button[aria-label="Unlike" i]',
    '[role="button"][aria-label="Like" i]',
    '[role="button"][aria-label="Unlike" i]',
    '[aria-label="喜歡"]','[aria-label="取消喜歡"]',
    '[aria-label="讚"]','[aria-label="收回讚"]'
  ].join(',');
  const bookmarkSelector=[
    '[data-testid="bookmark"]','[data-testid="removeBookmark"]',
    '[data-testid="unbookmark"]','[data-testid="bookmarkButton"]',
    'button[aria-label="Bookmark" i]',
    'button[aria-label="Remove Bookmark" i]',
    '[role="button"][aria-label="Bookmark" i]',
    '[role="button"][aria-label="Remove Bookmark" i]',
    '[aria-label="加入書籤"]','[aria-label="移除書籤"]',
    '[aria-label="收藏"]','[aria-label="取消收藏"]'
  ].join(',');
  const saveDisplay=(el,fallback)=>{
    if(!el.style)return;
    const display=getComputedStyle(el).display;
    const marked=el.hasAttribute(likeAttr)||el.hasAttribute(bookmarkAttr)||
      el.hasAttribute(keepDisplayAttr);
    if(display!=='none' && !marked)
      state.savedDisplays.set(el,display);
    const original=state.savedDisplays.get(el)||fallback;
    if(el.style.getPropertyValue('--mydownload-x-original-display')!==original)
      el.style.setProperty('--mydownload-x-original-display',original);
  };
  const findButtons=(selector,root,article)=>{
    const found=new Set();
    for(const child of document.querySelectorAll(selector)){
      const el=child.closest('button,[role="button"],a[href]')||
        (child.matches('button,[role="button"]')?child:null);
      if(!el||!el.isConnected||found.has(el)||
         el.closest('#mydownload-optional-x-progress')||
         el.closest('nav:has(a[href="/home"]),' +
           '[role="navigation"]:has(a[href="/home"])')||
         el.querySelector('video,[data-testid="videoPlayer"]')||
         el.querySelectorAll('button,[role="button"],a[href]').length>1||
         el.closest('[role="menu"],[role="menuitem"]'))continue;
      const owner=el.closest('article[data-testid="tweet"]');
      if(article&&owner&&owner!==article)continue;
      if(!root&&(!article||owner!==article))continue;
      if(root&&!root.contains(el)){
        // Allow native X portal actions, but not an adjacent feed post.
        if(owner||!el.closest('#layers'))continue;
        const r=el.getBoundingClientRect();
        if(r.bottom<innerHeight*.30||r.top>innerHeight)continue;
      }
      found.add(el);
    }
    return found;
  };
  const scan=()=>{
    const physicalOrientation=orientation();
    const rotated=state.orientation!==null&&
      state.orientation!==physicalOrientation;
    state.orientation=physicalOrientation;
    if(rotated){
      // Do NOT clear the markers: the CSS keeps the real Like/Bookmark visible
      // through X's rebuild. Wiping them left the buttons hidden until the new
      // layout was rediscovered. Only forget stale per-layout display values.
      state.savedDisplays=new WeakMap();
      state.rotatedAt=Date.now();
    }

    const nativeVerified=__DEDICATED_VIEWER__;
    if(nativeVerified){
      state.lastVerified=Date.now();
      state.verifiedHref=location.href;
    }
    const candidate=candidateViewer();
    // React briefly fades/remounts its immersive root on rotation, and X also
    // fades its whole control layer (opacity:0) when idle, together with the
    // seek bar. The strict viewer check rejects opacity:0, so without a
    // tolerance every marker (and Like/Bookmark) was cleared on each fade.
    // While the geometry-only candidate still exists, stay in the same viewer
    // (same URL) or within a generous grace window.
    const sinceVerified=Date.now()-Math.max(state.rotatedAt,state.lastVerified);
    const rotationGrace=sinceVerified<8000 ||
      (state.verifiedHref===location.href && sinceVerified<10*60*1000);
    if(!nativeVerified && !(candidate&&rotationGrace)){
      clearAll();
      return 'not-viewer';
    }
    if(!candidate){
      // Native X has not mounted the next card yet. Keep current markers;
      // the resize retries / DOM observer will discover the new card.
      return 'waiting-for-native-card';
    }
    const root=candidate.root;
    const video=candidate.video;
    const article=video.closest('article[data-testid="tweet"]');
    const likes=findButtons(likeSelector,root,article);
    const bookmarks=findButtons(bookmarkSelector,root,article);
    for(const el of likes)if(bookmarks.has(el)){
      likes.delete(el);bookmarks.delete(el);
    }
    const previouslyMarked=Array.from(document.querySelectorAll(
      '['+likeAttr+'],['+bookmarkAttr+']'));
    const previouslyKept=Array.from(document.querySelectorAll(
      '['+keepAttr+'],['+keepDisplayAttr+']'));
    for(const el of previouslyMarked){
      if(!likes.has(el))el.removeAttribute(likeAttr);
      if(!bookmarks.has(el))el.removeAttribute(bookmarkAttr);
      if(!likes.has(el)&&!bookmarks.has(el))
        el.style.removeProperty('--mydownload-x-original-display');
    }
    const apply=(elements,attr,enabled)=>{
      for(const el of elements){
        if(enabled)saveDisplay(el,'inline-flex');
        else el.style.removeProperty('--mydownload-x-original-display');
        if(el.getAttribute(attr)!==(enabled?'show':'hide'))
          el.setAttribute(attr,enabled?'show':'hide');
      }
    };
    apply(likes,likeAttr,state.showLike);
    apply(bookmarks,bookmarkAttr,state.showBookmark);

    // An invisible ancestor hides the child even with opacity:1 on that
    // child. Preserve only compact native action wrappers, never the
    // carousel root, video surface or whole tweet.
    const kept=new Set(), keptDisplay=new Set();
    const keepParents=button=>{
      for(let el=button.parentElement,depth=0;
          el&&depth<12;el=el.parentElement,depth++){
        if(el===document.body||el===document.documentElement||
           el===root||el===article||el.querySelector('video,canvas'))break;
        const r=el.getBoundingClientRect();
        if(r.height>innerHeight*.65&&r.width>innerWidth*.65)break;
        kept.add(el);
        const display=getComputedStyle(el).display;
        if(display==='none'||el.hasAttribute(keepDisplayAttr)){
          saveDisplay(el,el.tagName==='SPAN'?'inline-flex':'flex');
          keptDisplay.add(el);
        }else if(!el.hasAttribute(keepAttr)){
          state.savedDisplays.set(el,display);
        }
      }
    };
    if(state.showLike)for(const el of likes)keepParents(el);
    if(state.showBookmark)for(const el of bookmarks)keepParents(el);
    for(const el of previouslyKept){
      if(!kept.has(el)){
        el.removeAttribute(keepAttr);
        el.removeAttribute(keepDisplayAttr);
        el.style.removeProperty('--mydownload-x-original-display');
      }else if(!keptDisplay.has(el)){
        el.removeAttribute(keepDisplayAttr);
        el.style.removeProperty('--mydownload-x-original-display');
      }
    }
    for(const el of kept){
      if(!el.hasAttribute(keepAttr))el.setAttribute(keepAttr,'1');
      if(keptDisplay.has(el) && !el.hasAttribute(keepDisplayAttr))
        el.setAttribute(keepDisplayAttr,'1');
    }
    return 'native-actions-protected:'+likes.size+'/'+bookmarks.size;
  };
  // Every 950ms WebView refresh replaces this function with current
  // preferences. Observers/listeners always call the newest scan closure.
  state.refresh=scan;
  // X mutates class/style on the feed constantly while scrolling. Scanning the whole
  // DOM for viewer buttons on every burst made list scrolling choppy, so do nothing
  // unless a video viewer (route or dialog) can actually be open.
  const viewerPossible=()=>
    /\/status\/\d+\/(?:mediaviewer|video\/\d+|photo\/\d+)\/?$/.test(location.pathname) ||
    !!document.querySelector('[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],' +
      '#layers [role="dialog"]');
  const schedule=()=>{
    if(state.scheduled)return;
    if(!viewerPossible()){
      if(state.hadViewer){state.hadViewer=false;clearAll();}
      return;
    }
    state.hadViewer=true;
    state.scheduled=true;
    // The carousel rewrites style/class on every animation frame while the
    // user swipes between posts. Scanning each frame (querySelectorAll +
    // getComputedStyle) made swiping stutter, so run at most every ~140ms.
    const wait=Math.max(0,140-(performance.now()-(state.lastScanAt||0)));
    const run=()=>requestAnimationFrame(()=>{
      state.scheduled=false;
      state.lastScanAt=performance.now();
      state.refresh?.();
    });
    if(wait>0)setTimeout(run,wait);else run();
  };
  state.schedule=schedule;
  const postRotation=()=>{
    for(const id of state.timerIds)clearTimeout(id);
    state.timerIds=[];
    for(const ms of [80,220,480,900,1600,2800,4500]){
      state.timerIds.push(setTimeout(()=>state.schedule?.(),ms));
    }
  };
  if(!state.listenerInstalled){
    state.listenerInstalled=true;
    const changed=()=>{state.schedule?.();postRotation();};
    window.addEventListener('orientationchange',changed,{passive:true});
    window.addEventListener('resize',changed,{passive:true});
  }
  if(!state.observer){
    state.observer=new MutationObserver(mutations=>{
      // Attribute changes (class/style) drive X's fade; childList changes
      // indicate React replaced a clip or footer after orientation changes.
      if(mutations.some(m=>
        m.type==='childList' ? m.addedNodes.length||m.removedNodes.length :
        ['class','style','aria-hidden','inert'].includes(m.attributeName)))
        state.schedule?.();
    });
    state.observer.observe(document.body||document.documentElement,{
      subtree:true,childList:true,attributes:true,
      attributeFilter:['class','style','aria-hidden','inert']
    });
  }
  return scan();
})()
""".trimIndent()

private fun xVideoNativeActionsScript(options: XDisplayOptions): String =
    X_VIDEO_NATIVE_ACTION_VISIBILITY_SCRIPT
        .replace("__SHOW_LIKE__", options.showViewerLike.toString())
        .replace("__SHOW_BOOKMARK__", options.showViewerBookmark.toString())
        .replace("__DEDICATED_VIEWER__", X_DEDICATED_X_VIDEO_VIEWER_SCRIPT)

/**
 * Two-finger media zoom is implemented inside the existing X document. This
 * leaves one-finger gallery/video swipes to X, so the page never has to reload
 * and the native browser toolbar and download overlay stay at their size.
 */
private val X_MEDIA_PINCH_ZOOM_SCRIPT = """
(() => {
  if (!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname)) return;
  const existing = window.__mydownloadMediaZoom;
  if (existing) { existing.ensure(); return; }

  const state = {
    path: location.pathname, media: null, scale: 1, x: 0, y: 0,
    startDistance: 0, startScale: 1, startX: 0, startY: 0,
    startPanX: 0, startPanY: 0, mode: '', nativePinch: false, singleStart: null,
    originalScale: '', originalTranslate: '', originalOrigin: '',
    originalScalePriority: '', originalTranslatePriority: ''
  };
  const clamp = (n,lo,hi) => Math.min(hi,Math.max(lo,n));
  const dist = (a,b) => Math.hypot(a.clientX-b.clientX,a.clientY-b.clientY);
  const visible = rect => rect.width>90 && rect.height>65 &&
    rect.right>0 && rect.left<innerWidth &&
    rect.bottom>0 && rect.top<innerHeight;
  const videoViewer = () => !!window.__mydownloadVideoFullscreen?.enabled ||
    !!document.querySelector('[data-testid="vss-scroll-view"]') ||
    !!document.querySelector('#layers [role="dialog"]:has(video,[data-testid="videoPlayer"])');
  const viewer = () => {
    if (/\/status\/\d+/.test(location.pathname) ||
        /^\/i\/status\/\d+/.test(location.pathname) ||
        window.__mydownloadVideoFullscreen?.enabled) return true;
    if (document.querySelector(
        '#layers [role="dialog"]:has(video,[data-testid="tweetPhoto"])'
      )) return true;
    // X may open videos in an inline immersive viewer with no /video/1 path.
    // A large visible video is a safe signal when the user pinches on it.
    return [...document.querySelectorAll('video')].some(v => {
      const r=v.getBoundingClientRect();
      return visible(r) && r.width>=innerWidth*0.44 &&
        r.height>=innerHeight*0.30;
    });
  };
  const reset = () => {
    if (state.media) {
      const media=state.media;
      media.style.setProperty('scale',state.originalScale,
        state.originalScalePriority);
      media.style.setProperty('translate',state.originalTranslate,
        state.originalTranslatePriority);
      media.style.transformOrigin=state.originalOrigin;
    }
    state.media=null;
    state.scale=1;state.x=0;state.y=0;state.mode='';
    state.startDistance=0;state.nativePinch=false;state.singleStart=null;
  };
  const ensure = () => {
    if (state.path!==location.pathname ||
        (state.media && (!state.media.isConnected ||
          (document.querySelector('[data-testid="vss-scroll-view"]') &&
           !visible(state.media.getBoundingClientRect()))))) {
      reset();
      state.path=location.pathname;
    }
  };
  const chooseMedia = (x,y) => {
    const candidates=[...document.querySelectorAll('video,img,div[style*="background-image"]')]
      .map(media=>({media,rect:media.getBoundingClientRect()}))
      .filter(({rect})=>visible(rect) && rect.width>=120 && rect.height>=80)
      .map(item=>{
        const r=item.rect;
        const inside=x>=r.left && x<=r.right && y>=r.top && y<=r.bottom;
        const overlap=Math.max(0,Math.min(r.right,innerWidth)-Math.max(0,r.left))*
          Math.max(0,Math.min(r.bottom,innerHeight)-Math.max(0,r.top));
        const dx=(r.left+r.right)/2-x,dy=(r.top+r.bottom)/2-y;
        return {...item,inside,overlap,distance:Math.hypot(dx,dy)};
      });
    if (!candidates.length) return null;
    // Video first, never a poster/image overlay that happens to cover it.
    // A second video above or below the swipe must not be selected.
    candidates.sort((a,b)=>
      Number(b.inside)-Number(a.inside) ||
      Number(b.media.tagName==='VIDEO')-Number(a.media.tagName==='VIDEO') ||
      a.distance-b.distance || b.overlap-a.overlap);
    const chosen=candidates[0];
    if (!chosen.inside && chosen.distance>Math.max(innerWidth,innerHeight)*0.48)
      return null;
    return chosen.media;
  };
  const capture = media => {
    if (!media) return false;
    if (state.media!==media) {
      reset();
      state.media=media;
      state.originalScale=media.style.getPropertyValue('scale');
      state.originalTranslate=media.style.getPropertyValue('translate');
      state.originalOrigin=media.style.transformOrigin;
      state.originalScalePriority=media.style.getPropertyPriority('scale');
      state.originalTranslatePriority=media.style.getPropertyPriority('translate');
    }
    return true;
  };
  const render = () => {
    if (!state.media) return;
    state.media.style.transformOrigin='center center';
    // Keep X's original transform/scroll logic. Scale and translate are
    // individual properties, so we never reparent or force the video fixed.
    state.media.style.setProperty('scale',String(state.scale),'important');
    state.media.style.setProperty('translate',
      state.x+'px '+state.y+'px','important');
  };
  const applyScale = factor => {
    if (!state.media || !Number.isFinite(factor) || factor<=0) return;
    state.scale=clamp(state.scale*factor,1,5);
    if (state.scale<=1.005) {state.scale=1;state.x=0;state.y=0;}
    render();
  };
  const movePan = p => {
    if (!state.media) return;
    const rect=state.media.getBoundingClientRect();
    const maxX=Math.max(0,rect.width*(state.scale-1)/(2*state.scale));
    const maxY=Math.max(0,rect.height*(state.scale-1)/(2*state.scale));
    state.x=clamp(state.startPanX+p.clientX-state.startX,-maxX,maxX);
    state.y=clamp(state.startPanY+p.clientY-state.startY,-maxY,maxY);
    render();
  };
  const nativeStart = (xFraction,yFraction) => {
    ensure();
    if (!viewer()) return false;
    const x=innerWidth*clamp(xFraction,0,1);
    const y=innerHeight*clamp(yFraction,0,1);
    if (!capture(chooseMedia(x,y))) return false;
    state.startX=x;state.startY=y;
    state.startPanX=state.x;state.startPanY=state.y;
    state.mode='native';
    state.nativePinch=true;
    return true;
  };
  const nativeScale = factor => {
    if (!state.nativePinch || !state.media) return false;
    applyScale(factor);
    return true;
  };
  const nativeEnd = () => {
    state.nativePinch=false;
    if (state.mode==='native') state.mode='';
  };
  document.addEventListener('touchstart',e=>{
    ensure();
    if (!viewer()) return;
    if (e.touches.length===2) {
      const x=(e.touches[0].clientX+e.touches[1].clientX)/2;
      const y=(e.touches[0].clientY+e.touches[1].clientY)/2;
      const media=chooseMedia(x,y);
      if (!capture(media)) return;
      state.startDistance=Math.max(1,dist(e.touches[0],e.touches[1]));
      state.startScale=state.scale;
      state.startX=x;state.startY=y;
      state.startPanX=state.x;state.startPanY=state.y;
      state.singleStart=null;
      if (!state.nativePinch) state.mode='pinch';
      if (e.cancelable) e.preventDefault();
      e.stopImmediatePropagation();
    } else if (e.touches.length===1 && state.media && state.media.tagName!=='VIDEO' &&
               state.scale>1.01) {
      // A zoomed PHOTO is dragged with one finger (X would swipe to the next photo).
      state.mode='pan1';
      state.startX=e.touches[0].clientX;state.startY=e.touches[0].clientY;
      state.startPanX=state.x;state.startPanY=state.y;
      if (e.cancelable) e.preventDefault();
      e.stopImmediatePropagation();
    } else if (e.touches.length===1 && videoViewer()) {
      // One finger may select the next/previous clip, never pan the zoomed media.
      state.singleStart={x:e.touches[0].clientX,y:e.touches[0].clientY};
    }
  },{capture:true,passive:false});
  document.addEventListener('touchmove',e=>{
    // This must run BEFORE the zoomed-media check: a video is usually not
    // captured until the first pinch, but sideways one-finger drags are
    // forbidden during normal playback too.
    if(e.touches.length===1 && state.singleStart && videoViewer()) {
      const dx=e.touches[0].clientX-state.singleStart.x;
      const dy=e.touches[0].clientY-state.singleStart.y;
      const slider=e.target?.closest?.(
        '[role="slider"],input[type="range"],[data-testid*="seek"],[data-testid*="progress"]');
      if(!slider && Math.abs(dx)>12 && Math.abs(dx)>Math.abs(dy)*1.25) {
        if(e.cancelable)e.preventDefault();
        e.stopImmediatePropagation();
        return;
      }
    }
    if (!state.media || !viewer()) return;
    if (e.touches.length===1 && state.mode==='pan1') {
      movePan({clientX:e.touches[0].clientX,clientY:e.touches[0].clientY});
      if(e.cancelable)e.preventDefault();
      e.stopImmediatePropagation();
      return;
    }
    if (e.touches.length===2 &&
        (state.mode==='pinch' || state.nativePinch)) {
      if (!state.nativePinch && state.startDistance>0) {
        const ratio=dist(e.touches[0],e.touches[1])/state.startDistance;
        state.scale=clamp(state.startScale*ratio,1,5);
        if(state.scale<=1.005){state.scale=1;state.x=0;state.y=0;}
        render();
      }
      // Panning and zooming both require two active fingers.
      if(state.scale>1.01) movePan({
        clientX:(e.touches[0].clientX+e.touches[1].clientX)/2,
        clientY:(e.touches[0].clientY+e.touches[1].clientY)/2
      });
      if(e.cancelable)e.preventDefault();
      e.stopImmediatePropagation();
    }
  },{capture:true,passive:false});
  const end=e=>{
    state.singleStart=null;
    // Lifting one finger after a pinch must not enable one-finger dragging.
    if(e.touches.length<2 && !state.nativePinch) state.mode='';
  };
  document.addEventListener('touchend',end,{capture:true,passive:true});
  document.addEventListener('touchcancel',end,{capture:true,passive:true});
  document.addEventListener('dblclick',e=>{
    if (state.media && state.scale>1.01 && viewer()) {
      e.preventDefault();e.stopImmediatePropagation();reset();
    }
  },{capture:true});
  window.__mydownloadMediaZoom={
    ensure, isZoomed:()=>state.scale>1.01,
    nativeStart,nativeScale,nativeEnd,reset
  };
})()
""".trimIndent()

/**
 * X fullscreen is the same inline player as portrait: only Android chrome and
 * system bars are hidden. Never force a fixed-position video overlay because
 * it can black out Android's hardware-accelerated video surface in landscape.
 */
private val X_VIDEO_FULLSCREEN_SCRIPT = """
(() => {
  if (!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname)) return 'not-x';
  const enabled = __ENABLED__;
  const state = window.__mydownloadVideoFullscreen ||
    (window.__mydownloadVideoFullscreen = { enabled: false });

  // Restore styles from older fullscreen implementations, if any. X owns its
  // original player DOM, video surface, swipe gestures and playback controls.
  // Do not force the video container to position:fixed: this can produce an
  // entirely black compositor layer on Android landscape playback.
  if (state.player) {
    if (state.playerStyle === null) state.player.removeAttribute('style');
    else if (state.playerStyle !== undefined)
      state.player.setAttribute('style', state.playerStyle);
    state.player.removeAttribute('data-mydownload-fullscreen');
  }
  if (state.video) {
    if (state.videoStyle === null) state.video.removeAttribute('style');
    else if (state.videoStyle !== undefined)
      state.video.setAttribute('style', state.videoStyle);
  }
  state.player = null;
  state.video = null;
  if (!enabled) {
    state.enabled = false;
    return 'exited';
  }

  const playingVideo = Array.from(document.querySelectorAll('video')).some(video => {
    const rect = video.getBoundingClientRect();
    return rect.width >= 80 && rect.height >= 60 &&
      rect.right > 0 && rect.left < innerWidth &&
      rect.bottom > 0 && rect.top < innerHeight;
  });
  if (!playingVideo) {
    // On a swipe X may temporarily have no visible video while the next frame
    // mounts. Preserve an already-enabled fullscreen session in that gap.
    return state.enabled ? 'fullscreen' : 'no-video';
  }
  // Only a UI/immersive-mode flag. No video.pause(), play(), seek(), reload()
  // or DOM re-parenting, so landscape behaves like portrait.
  state.enabled = true;
  return 'fullscreen';
})()
""".trimIndent()

private fun xVideoFullscreenScript(enabled: Boolean): String =
    X_VIDEO_FULLSCREEN_SCRIPT.replace("__ENABLED__", enabled.toString())

/**
 * Lightweight landscape fix. X still owns touch handling, video playback and
 * the scroll animation. Only the carousel's outer slide sizing and CSS snap
 * are adjusted, at mount/resize rather than at each swipe.
 */
private val X_LANDSCAPE_CAROUSEL_SCRIPT = """
(() => {
  if (!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname))
    return 'not-x';

  const state=window.__mydownloadLandscapeCarousel ||
    (window.__mydownloadLandscapeCarousel={});
  const trackAttr='data-mydownload-landscape-track';
  const scrollAttr='data-mydownload-landscape-scroll';
  const styleId='mydownload-landscape-track-css';

  // The rotation-only implementation removed the original full-height
  // carousel snap. Its replacement required 2 visible media cards, while X
  // often virtualizes to just one. That is why the next post can remain
  // partially above the current video after a landscape swipe.
  if(state.repairVersion!==2){
    for(const id of ['mydownload-landscape-fit-css',
      'mydownload-landscape-track-css'])document.getElementById(id)?.remove();
    state.fitTrack?.removeAttribute('data-mydownload-landscape-fit');
    document.querySelectorAll('[data-mydownload-landscape-fit],'+
      '[data-mydownload-landscape-track],'+
      '[data-mydownload-landscape-scroll]').forEach(el=>{
        el.removeAttribute('data-mydownload-landscape-fit');
        el.removeAttribute('data-mydownload-landscape-track');
        el.removeAttribute('data-mydownload-landscape-scroll');
      });
    for(const timer of state.restoreTimers||[])clearTimeout(timer);
    clearTimeout(state.rotationTimer);
    state.track=null;
    state.scroll=null;
    state.height=0;
    state.repairVersion=2;
  }
  // Remove pre-native-carousel experimental styles and scroll handlers.
  if(!window.__mydownloadNativeCarouselCleaned){
    const old=window.__mydownloadImmersiveFit;
    if(old){
      old.active=false;
      old.gesture=null;
      old.restoreToken=(old.restoreToken||0)+1;
      clearTimeout(old.timer);
      clearTimeout(old.playbackTimer);
      clearTimeout(old.healthTimer);
      old.scrollObserver?.disconnect?.();
      if(old.prepareRaf)cancelAnimationFrame(old.prepareRaf);
      if(old.settleRaf)cancelAnimationFrame(old.settleRaf);
      if(old.boundScroller){
        old.boundScroller.removeEventListener('scroll',old.scrollHandler);
        old.boundScroller.removeEventListener('scrollend',old.scrollEndHandler);
        old.boundScroller=null;
      }
      old.handleResize=()=>{};
      old.onScroll=()=>{};
      old.onScrollEnd=()=>{};
      old.healthCheck=()=>{};
      old.prepareSlides=()=>{};
      old.attachScroller=()=>{};
      old.nativeStart=()=>{};
      old.nativeFinish=()=>{};
      old.nativeCancel=()=>{};
    }
    document.getElementById('mydownload-immersive-layout-repair')?.remove();
    document.getElementById('mydownload-fullscreen-card-size')?.remove();
    document.querySelectorAll('[data-mydownload-immersive-slide],'+
      '[data-mydownload-fullscreen-card],'+
      '[data-mydownload-fullscreen-scroll]').forEach(el=>{
      el.removeAttribute('data-mydownload-immersive-slide');
      el.removeAttribute('data-mydownload-fullscreen-card');
      el.removeAttribute('data-mydownload-fullscreen-scroll');
    });
    window.__mydownloadNativeCarouselCleaned=true;
  }

  const landscape=()=>innerWidth>innerHeight*1.12;
  const clear=()=>{
    state.track?.removeAttribute(trackAttr);
    state.scroll?.removeAttribute(scrollAttr);
    document.getElementById(styleId)?.remove();
    state.track=null;
    state.scroll=null;
    state.height=0;
  };
  const layout=()=>{
    const scroll=document.querySelector('[data-testid="vss-scroll-view"]');
    if(!scroll||scroll.closest('[aria-hidden="true"],[inert]'))return null;
    const rect=scroll.getBoundingClientRect();
    if(rect.width<120||rect.height<150||rect.right<=0||rect.bottom<=0||
       rect.left>=innerWidth||rect.top>=innerHeight)return null;
    const css=getComputedStyle(scroll);
    if(css.display==='none'||css.visibility==='hidden')return null;
    // Find the parent of FULL carousel slides. This supports X's one-card
    // virtualization as well as multiple visible tweet/video cards.
    let track=scroll.firstElementChild;
    let cards=0;
    for(let depth=0;track&&depth<7;depth++){
      const children=Array.from(track.children).filter(el=>el instanceof HTMLElement);
      if(!children.length)return null;
      const media=children.filter(el=>el.querySelector(
        'video,[data-testid^="immersive-tweet-ui-content-container"]'));
      if(media.length>1 || (media.length===1&&children.length>1)){
        cards=media.length;break;
      }
      if(media.length===1&&children.length===1&&
         media[0].querySelectorAll('video').length<=1){
        // X only mounted the active card. Style its outer container rather
        // than refusing to repair the carousel, as recent versions did.
        cards=1;break;
      }
      if(children.length!==1)return null;
      track=children[0];
    }
    if(!track||!cards)return null;
    const height=Math.round(Math.min(rect.height||scroll.clientHeight,innerHeight));
    return height>=150?{scroll,track,height}:null;
  };
  const activeCard=geometry=>{
    if(!geometry)return null;
    const {scroll,track}=geometry,rr=scroll.getBoundingClientRect();
    let best=null,score=-Infinity;
    for(const video of track.querySelectorAll('video')){
      const r=video.getBoundingClientRect();
      const w=Math.max(0,Math.min(r.right,rr.right,innerWidth)-
        Math.max(r.left,rr.left,0));
      const h=Math.max(0,Math.min(r.bottom,rr.bottom,innerHeight)-
        Math.max(r.top,rr.top,0));
      if(w<100||h<50)continue;
      const rank=w*h-Math.abs((r.top+r.bottom-rr.top-rr.bottom)/2)*500+
        (video.paused?0:20000);
      if(rank>score){
        let card=video;
        while(card&&card.parentElement!==track)card=card.parentElement;
        if(card&&card!==track){
          score=rank;
          // Identity (post id) and position (in viewport heights) let a
          // rotation restore the SAME clip even if X rebuilds its card DOM.
          const link=card.querySelector('a[href*="/status/"]');
          const idMatch=/\/status\/(\d+)/.exec(link?.getAttribute('href')||'');
          best={card,video,source:video.currentSrc||video.src||'',
            id:idMatch?idMatch[1]:'',
            ratio:scroll.scrollTop/Math.max(1,scroll.clientHeight)};
        }
      }
    }
    return best;
  };
  const apply=geometry=>{
    if(!geometry){clear();return false;}
    const {scroll,track,height}=geometry;
    if(state.track!==track||state.scroll!==scroll){
      clear();
      state.track=track;
      state.scroll=scroll;
      track.setAttribute(trackAttr,'1');
      scroll.setAttribute(scrollAttr,'1');
    }
    if(state.height===height&&document.getElementById(styleId))return false;
    // Restore the known-working 2026-11-07 outer-card sizing and snap:
    // no video reparenting, direct playback control or swipe interception.
    // One stylesheet per track/size change, never per 950ms DOM scan.
    const css='['+trackAttr+'="1"] > * {'+
      'min-height:'+height+'px !important;'+
      'scroll-snap-align:start !important;box-sizing:border-box !important;'+
      '} ['+scrollAttr+'="1"] {'+
      'scroll-snap-type:y mandatory !important;'+
      'scroll-padding-top:0 !important;}';
    let sheet=document.getElementById(styleId);
    if(!sheet){
      sheet=document.createElement('style');
      sheet.id=styleId;
      (document.head||document.documentElement).appendChild(sheet);
    }
    sheet.textContent=css;
    state.height=height;
    return true;
  };
  const restoreRotatedCard=anchor=>{
    if(!anchor)return;
    const geometry=layout();
    if(!geometry)return;
    const {scroll}=geometry;
    if(scroll.scrollHeight<=scroll.clientHeight+2)return;
    const rr=scroll.getBoundingClientRect();
    // 1) the same card element, 2) the same post id, 3) the same position
    // measured in viewport heights. Rotation changes the viewport height, and
    // X keeps the old pixel scrollTop, which is how playback skipped ahead
    // to the 2nd/3rd next clip.
    let card=anchor.card?.isConnected&&geometry.track.contains(anchor.card)
      ? anchor.card : null;
    if(!card&&anchor.id){
      for(const child of geometry.track.children){
        if(child.querySelector('a[href*="/status/'+anchor.id+'"]')){card=child;break;}
      }
    }
    let delta;
    if(card)delta=card.getBoundingClientRect().top-rr.top;
    else if(Number.isFinite(anchor.ratio))
      delta=Math.round(anchor.ratio)*scroll.clientHeight-scroll.scrollTop;
    else return;
    // Rotation can leave the list several cards away (e.g. two clips ahead),
    // so allow a large correction; only ignore sub-pixel noise.
    if(Math.abs(delta)<18||Math.abs(delta)>Math.max(rr.height,innerHeight)*12)return;
    // Rotation only. Never snap manually after a native user swipe.
    const oldSnap=scroll.style.scrollSnapType,oldBehavior=scroll.style.scrollBehavior;
    scroll.style.scrollSnapType='none';
    scroll.style.scrollBehavior='auto';
    scroll.scrollTop+=delta;
    requestAnimationFrame(()=>{
      scroll.style.scrollSnapType=oldSnap;
      scroll.style.scrollBehavior=oldBehavior;
    });
  };
  const scheduleRotation=()=>{
    const anchor=state.anchor;
    clearTimeout(state.rotationTimer);
    for(const t of state.restoreTimers||[])clearTimeout(t);
    state.restoreTimers=[];
    state.rotating=true;
    const token=++state.rotationToken;
    // Wait for X/Android to settle the WebView resize before changing card
    // heights; doing so mid-rotation caused the older "skip two clips" bug.
    state.rotationTimer=setTimeout(()=>{
      if(token!==state.rotationToken)return;
      state.rotating=false;
      const geometry=layout();
      if(state.enabled&&landscape())apply(geometry);
      // Return to the clip that was playing, in BOTH directions and whether
      // or not in-app fullscreen is on. X keeps the old pixel scrollTop after
      // the resize, which landed two clips ahead. Retry as X's layout settles.
      if(anchor){
        for(const delay of [0,420,1000,1900,3200]){
          state.restoreTimers.push(setTimeout(()=>{
            if(token!==state.rotationToken||state.touching)return;
            requestAnimationFrame(()=>restoreRotatedCard(anchor));
          },delay));
        }
      }
      state.anchor=anchor||activeCard(geometry);
    },240);
  };
  const refresh=()=>{
    const nowLandscape=landscape();
    const didRotate=state.orientation!==undefined&&
      state.orientation!==nowLandscape;
    state.orientation=nowLandscape;
    if(didRotate)scheduleRotation();
    if(!state.enabled||!nowLandscape){
      if(state.track)clear();
      if(!nowLandscape)state.anchor=activeCard(layout());
      return 'native';
    }
    if(state.rotating)return 'rotation-pending';
    const geometry=layout();
    if(!geometry)return 'no-cards';
    if(!state.touching)apply(geometry);
    if(!state.touching)state.anchor=activeCard(geometry);
    return 'landscape-snapped';
  };

  state.enabled=__ENABLED__;
  state.refresh=refresh;
  if(!state.listenerInstalledV2){
    state.listenerInstalledV2=true;
    state.rotationToken=0;
    state.touching=false;
    // Keep the remembered clip current after momentum/snap scrolling and
    // autoplay-advance, but never while a rotation is changing the layout.
    document.addEventListener('scroll',()=>{
      clearTimeout(state.anchorTimer);
      state.anchorTimer=setTimeout(()=>{
        if(state.rotating||state.touching||
            state.orientation!==landscape())return;
        const geometry=layout();
        const current=geometry&&activeCard(geometry);
        if(current)state.anchor=current;
      },160);
    },{passive:true,capture:true});
    window.addEventListener('resize',()=>refresh(),{passive:true});
    window.addEventListener('orientationchange',()=>refresh(),{passive:true});
    document.addEventListener('touchstart',()=>{
      state.touching=true;
      // A deliberate swipe wins over any pending rotation restore.
      for(const t of state.restoreTimers||[])clearTimeout(t);
      state.restoreTimers=[];
      clearTimeout(state.touchEndTimer);
    },{passive:true,capture:true});
    const finishTouch=()=>{
      clearTimeout(state.touchEndTimer);
      state.touchEndTimer=setTimeout(()=>{
        state.touching=false;
        if(state.enabled&&!state.rotating&&landscape())refresh();
      },180);
    };
    document.addEventListener('touchend',finishTouch,{passive:true,capture:true});
    document.addEventListener('touchcancel',finishTouch,{passive:true,capture:true});
  }
  return refresh();
})()
""".trimIndent()

private fun xImmersiveFitScript(enabled: Boolean): String =
    X_LANDSCAPE_CAROUSEL_SCRIPT.replace("__ENABLED__", enabled.toString())

/**
 * Detect an open X immersive/media viewer without treating every video card
 * on the /home feed as a viewer. Read-only: do not navigate, alter layout or
 * touch video playback.
 */
internal val X_DEDICATED_X_VIDEO_VIEWER_SCRIPT = """
(() => {
  if(!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname))
    return false;
  const visible=(el,w,h)=>{
    if(!el||el.closest('[aria-hidden="true"],[inert]'))return false;
    const r=el.getBoundingClientRect();
    if(r.width<w||r.height<h||r.right<=0||r.bottom<=0||
       r.left>=innerWidth||r.top>=innerHeight)return false;
    const style=getComputedStyle(el);
    return style.display!=='none'&&style.visibility!=='hidden'&&
      style.opacity!=='0';
  };
  const visibleVideo=(root)=>{
    for(const video of root.querySelectorAll('video')){
      if(visible(video,120,75))return true;
    }
    return false;
  };
  const immersiveRoots=document.querySelectorAll(
    '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],' +
    '#layers [role="dialog"]:has(video,[data-testid="videoPlayer"])'
  );
  // A real immersive viewer occupies most of the screen. An inline
  // video/card inside the X feed is NOT a dedicated viewer, even if
  // a stale fullscreen flag or media URL remains in browser history.
  for(const root of immersiveRoots){
    if(!visible(root,innerWidth*.54,innerHeight*.65))continue;
    const r=root.getBoundingClientRect();
    if(r.top>innerHeight*.23||r.bottom<innerHeight*.77)continue;
    // Some X builds reuse a large DOM container for the ordinary timeline.
    // More than one visible tweet card means this is a feed, not the
    // dedicated one-video viewer, even if its wrapper resembles a dialog.
    let visibleCards=0;
    for(const article of root.querySelectorAll('article[data-testid="tweet"]')){
      if(visible(article,120,55) && ++visibleCards>=2)break;
    }
    if(visibleCards>=2)continue;
    if(visibleVideo(root))return true;
  }

  // Standalone /status/id/video/1 pages can omit all immersive testids.
  // Check the visible page, not merely the URL: a returning user may still
  // have a /status/... route while scrolling multiple feed/reply cards.
  const videoRoute=/\/status\/\d{6,22}\/(?:(?:video|photo)\/\d+|mediaviewer)\/?$/i.test(
    location.pathname);
  if(!videoRoute)return false;
  let visiblePosts=0;
  for(const article of document.querySelectorAll('article[data-testid="tweet"]')){
    if(!visible(article,120,55))continue;
    if(++visiblePosts>=2)return false;
  }
  // A genuine standalone player dominates the viewport, unlike an
  // embedded 16:9 thumbnail in a scrolling list.
  for(const video of document.querySelectorAll('video')){
    if(!visible(video,innerWidth*.48,innerHeight*.56))continue;
    const r=video.getBoundingClientRect();
    if(r.top<innerHeight*.27&&r.bottom>innerHeight*.71)return true;
  }
  return false;
})()
""".trimIndent()

/**
 * Opening a video from an X list (Home, Bookmarks, Likes) makes X's single-page
 * app tear the list down and rebuild it on Back, which looked like jumping and
 * flashing. A tap on a list video is therefore sent to the app, which opens the
 * video in a NEW tab and keeps this list's WebView untouched. Closing that tab
 * returns to the exact, still-live list. Everything else is left to X.
 */
private val X_VIEW_IN_TAB_SCRIPT = """
(() => {
  if (!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname)) return;
  if (window.__mydownloadViewInTab) return;
  window.__mydownloadViewInTab = true;
  try{console.log('[MDVIT] 點擊攔截已安裝 path='+location.pathname);}catch(_){}

  const MAX_TAP_MS=500, MAX_MOVE=14;
  let start=null, swallowClickUntil=0;
  const clipIdOf=__CLIP__;
  // An author's profile timeline counts as a list too: its clips open in the built-in
  // player in their own tab, so the profile stays exactly where it was.
  const profilePage=()=>
    /^\/[A-Za-z0-9_]{1,15}(?:\/(?:media|with_replies|highlights))?\/?$/.test(location.pathname)&&
    !/^\/(?:home|explore|search|notifications|messages|i|settings|compose|login|logout|tos|privacy)(?:\/|$)/i
      .test(location.pathname);
  const listPage=()=>/^\/(?:home|i\/bookmarks(?:\/\d+)?|i\/history(?:\/likes)?|[^\/]+\/likes)\/?$/.test(
    location.pathname);
  const clipListPage=()=>listPage()||profilePage();
  const interactive=el=>!!el.closest(
    'button,a,input,textarea,select,[role="button"],[role="link"],'+
    '[role="slider"],[role="menuitem"],[role="menu"],[role="switch"],'+
    '#mydownload-optional-x-progress,[data-testid="User-Name"],'+
    '[data-testid="Tweet-User-Avatar"],[data-testid="socialContext"]');
  // X now lays a "view media" button over the video, which used to count as some
  // other interactive element and made this handler skip the tap.
  const mediaButton=el=>el.closest(
    'button[aria-label*="查看媒體"],button[aria-label*="View media" i],'+
    'button[aria-label*="媒體"],button[aria-label*="media" i]');
  let curHandle='';
  const grab=href=>{const m=/^\/([^\/?#]+)\/status\/(\d+)/.exec(href||'');
    if(m){curHandle=m[1];return m[2];}
    const n=/\/status\/(\d+)/.exec(href||'');return n?n[1]:null;};
  let lastDbg=0;
  const dbg=m=>{const n=performance.now();if(n-lastDbg<400)return;lastDbg=n;
    try{console.log('[MDVIT] '+m);}catch(_){}};
  // A picture tile (also in a post that has a video next to it): left to X's photo viewer.
  const pictureAt=(article,e)=>{
    const t=e.touches&&e.touches[0];if(!t)return false;
    const x=t.clientX,y=t.clientY;
    let pic=null;
    for(const el of article.querySelectorAll(
        'img[src*="pbs.twimg.com/media/"],[style*="pbs.twimg.com/media/"]')){
      const q=el.getBoundingClientRect();
      if(q.width>60&&q.height>60&&x>=q.left&&x<=q.right&&y>=q.top&&y<=q.bottom){pic=q;break;}
    }
    if(!pic)return false;
    // A video whose cover is such a picture has its player / play button on the same tile.
    for(const el of article.querySelectorAll('video,[data-testid="videoPlayer"],'+
        '[data-testid="videoComponent"],[data-testid="playButton"],[aria-label*="播放"],[aria-label^="Play" i],'+
        '[aria-label="影片"],[aria-label="Video" i],[role="slider"]')){
      const q=el.getBoundingClientRect();
      if(q.width>0&&q.left<pic.right-4&&q.right>pic.left+4&&q.top<pic.bottom-4&&q.bottom>pic.top+4)return false;
    }
    return true;
  };
  const statusId=e=>{
    if(!clipListPage()||!(e.target instanceof Element))return null;
    const article=e.target.closest('article');
    if(!article)return null;
    if(pictureAt(article,e)){dbg('略過:點到圖片');return null;}
    const mb=mediaButton(e.target);
    const hasVideo=!!article.querySelector('[data-testid="videoPlayer"],[data-testid="videoComponent"],'+
      'video,[data-testid="playButton"],[aria-label*="播放"],[aria-label*="Play" i]');
    let player=null;
    if(mb&&article.contains(mb)&&hasVideo){
      player=mb;
    }else{
      if(interactive(e.target)){
        dbg('略過:點到其他可點元素 '+e.target.tagName+' mb='+(!!mb)+' 影片='+hasVideo);
        return null;
      }
      player=e.target.closest('[data-testid="videoPlayer"],'+
        '[data-testid="videoComponent"]')||
        (e.target.tagName==='VIDEO'?e.target:null);
    }
    if(!player||!article.contains(player)){
      dbg('略過:不是影片區 '+e.target.tagName+' mb='+(!!mb)+' 影片='+hasVideo);
      return null;
    }
    // Tapped the clip inside a quoted post: that post's clip, when its link is there.
    const quote=player.closest('[role="link"][tabindex]:not(a)');
    if(quote&&quote!==article&&article.contains(quote)){
      const own=player.closest('a[href*="/status/"]')||quote.querySelector('a[href*="/status/"]');
      const id=own&&grab(own.getAttribute('href'));
      if(id){dbg('命中引用貼文的影片 id='+id);return id;}
    }
    // The post's own timestamp link, never a quoted post's.
    for(const time of article.querySelectorAll('a[href*="/status/"] time')){
      const a=time.closest('a');
      if(!a||a.closest('[role="link"][tabindex]:not(a)'))continue;
      const id=grab(a.getAttribute('href'));
      if(id){dbg('命中影片 id='+id);return id;}
    }
    // New X markup: no usable <time> link. Take any link to a post. A quoted post is a
    // link-role wrapper INSIDE this article; wrappers outside it are fine.
    const hrefs=[];
    for(const a of article.querySelectorAll('a[href*="/status/"]')){
      const href=a.getAttribute('href')||'';
      hrefs.push(href.slice(0,40));
      const wrap=a.closest('[role="link"][tabindex]:not(a)');
      if(wrap&&article.contains(wrap)&&wrap!==article)continue;
      const id=grab(href);
      if(id){dbg('命中影片(備用連結) id='+id);return id;}
    }
    dbg('略過:找不到貼文連結 '+hrefs.join(' | '));
    return null;
  };
  // Raw diagnostics: do touch events reach this script at all, and does it throw?
  const rawAt={};
  const raw=(kind,e)=>{const n=performance.now();if(n-(rawAt[kind]||0)<700)return;rawAt[kind]=n;
    try{const t=e.target;console.log('[MDVIT] 原始 '+kind+' path='+location.pathname+
      ' 目標='+(t&&t.tagName)+' 在貼文內='+(!!(t&&t.closest&&t.closest('article')))+
      ' 手指='+(e.touches?e.touches.length:'-'));}catch(_){}};
  window.addEventListener('error',ev=>{
    try{console.log('[MDVIT] 腳本錯誤 '+ev.message+' @'+(ev.lineno||''));}catch(_){}
  },true);
  document.addEventListener('click',e=>raw('click',e),{capture:true});
  document.addEventListener('pointerdown',e=>raw('pointerdown',e),{capture:true});
  document.addEventListener('touchstart',e=>{
    raw('touchstart',e);
    start=null;
    if(e.touches.length!==1)return;
    let id=null;
    try{id=statusId(e);}catch(err){
      try{console.log('[MDVIT] statusId 出錯 '+(err&&err.message));}catch(_){}
    }
    if(!id)return;
    const t=e.touches[0];
    let clip='';
    try{clip=clipIdOf(e.target.closest('article'),t.clientX,t.clientY);}catch(_){}
    start={x:t.clientX,y:t.clientY,time:performance.now(),id,clip,handle:curHandle};
  },{capture:true,passive:true});
  document.addEventListener('touchmove',e=>{
    if(!start)return;
    const t=e.touches[0];
    if(e.touches.length!==1||
        Math.hypot(t.clientX-start.x,t.clientY-start.y)>MAX_MOVE)start=null;
  },{capture:true,passive:true});
  document.addEventListener('touchend',e=>{
    const s=start;start=null;
    if(!s)return;
    if(e.touches.length!==0||performance.now()-s.time>MAX_TAP_MS){
      try{console.log('[MDVIT] 略過:按太久 '+Math.round(performance.now()-s.time)+'ms');}catch(_){}
      return;
    }
    try{console.log('[MDVIT] 攔截成功 → 開分頁 '+s.id+' 影片='+(s.clip||'未知'));}catch(_){}
    if(e.cancelable)e.preventDefault();
    e.stopImmediatePropagation();
    swallowClickUntil=performance.now()+700;
    // Handled natively (WebViewClient): opens a new tab, leaves this page as is.
    // Straight to X's player route when the author is known, skipping the post page.
    const target=s.handle&&s.handle!=='i'?
      'https://x.com/'+s.handle+'/status/'+s.id+'/mediaviewer':
      'https://x.com/i/status/'+s.id;
    location.href='mydownloadviewer://open?u='+encodeURIComponent(target)+
      '&v='+s.clip;
  },{capture:true,passive:false});
  // List pages: links that lead to other websites are not allowed to open.
  const xHost=h=>/(?:^|\.)(?:x\.com|twitter\.com|twimg\.com)$/i.test(h);
  document.addEventListener('click',e=>{
    if(!listPage()||!(e.target instanceof Element))return;
    const a=e.target.closest('a[href]');
    if(!a)return;
    let u;
    try{u=new URL(a.getAttribute('href'),location.href);}catch(_){return;}
    if(u.protocol!=='http:'&&u.protocol!=='https:')return;
    if(xHost(u.hostname))return;
    e.preventDefault();e.stopImmediatePropagation();
    try{console.log('[MDEXT] '+u.hostname);}catch(_){}
  },{capture:true});
  document.addEventListener('click',e=>{
    if(performance.now()<swallowClickUntil&&e.target instanceof Element&&
        (mediaButton(e.target)||!interactive(e.target))){
      e.preventDefault();e.stopImmediatePropagation();
    }
  },{capture:true});
})()
""".trimIndent().replace("__CLIP__", X_CLIP_ID_JS)

/** What fills the screen in X's viewer: "video", "photo", or "" (still loading). */
private const val X_VIEWER_KIND_SCRIPT = "(function(){var w=innerWidth,h=innerHeight;" +
    "function on(e){var r=e.getBoundingClientRect();return (r.width>=w*.85||r.height>=h*.85)&&" +
    "r.left<=w/2&&r.right>=w/2&&r.top<=h/2&&r.bottom>=h/2;}" +
    "function any(q){return Array.prototype.some.call(document.querySelectorAll(q),on);}" +
    "if(any('video,[data-testid=\"videoPlayer\"],[data-testid=\"videoComponent\"]'))return 'video';" +
    "return any('img[src*=\"pbs.twimg.com/media/\"],[style*=\"pbs.twimg.com/media/\"]')?'photo':'';})()"

/** The X viewer's scroll container: the scrollable ancestor of the most visible video. */
private const val X_VIEWER_SCROLLER_JS =
    "(function(){var best=null,score=-1;document.querySelectorAll('video').forEach(function(v){" +
        "var r=v.getBoundingClientRect();var vis=Math.max(0,Math.min(r.bottom,innerHeight)-Math.max(0,r.top));" +
        "if(vis>score){score=vis;best=v;}});var el=best;while(el&&el!==document.body){" +
        "var cs=getComputedStyle(el);if(/(auto|scroll)/.test(cs.overflowY)&&el.scrollHeight>el.clientHeight+10)break;" +
        "el=el.parentElement;}return (el&&el!==document.body)?el:(document.scrollingElement||document.documentElement);})()"

private const val X_VIEWER_SCROLL_GET_JS =
    "(function(){var sc=" + X_VIEWER_SCROLLER_JS + ";return Math.round(sc.scrollTop);})()"

private fun xViewerScrollSetJs(top: Int): String =
    "(function(){var sc=" + X_VIEWER_SCROLLER_JS + ";if(Math.abs(sc.scrollTop-" + top + ")>40){" +
        "sc.scrollTop=" + top + ";return 'set:'+Math.round(sc.scrollTop);}return 'ok';})()"

/**
 * Viewer tabs opened from the Likes / Bookmarks lists: an up/down swipe must not scroll
 * X's recommendations; it asks the app for the previous / next video of THAT list
 * (console message "[MDLIST] next|prev"). Idempotent.
 */
private val X_LIST_SWIPE_SCRIPT = """
(() => {
  if(window.__mydownloadListSwipe)return;
  window.__mydownloadListSwipe=true;
  let s=null,vertical=false,fired=false;
  const route=()=>/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname);
  const bad=e=>e.target instanceof Element&&!!e.target.closest(
    '#mydownload-optional-x-progress,[role="slider"],input,[data-testid="playButton"]');
  const zoomed=()=>{try{return !!(window.__mydownloadMediaZoom&&
    window.__mydownloadMediaZoom.isZoomed&&window.__mydownloadMediaZoom.isZoomed());}catch(_){return false;}};
  window.addEventListener('touchstart',e=>{
    s=null;vertical=false;fired=false;
    if(e.touches.length!==1||!route()||bad(e)||zoomed())return;
    const t=e.touches[0];s={x:t.clientX,y:t.clientY};
  },{capture:true,passive:true});
  window.addEventListener('touchmove',e=>{
    if(!s)return;
    if(e.touches.length!==1){s=null;vertical=false;return;}
    const t=e.touches[0],dx=t.clientX-s.x,dy=t.clientY-s.y;
    if(!vertical){
      if(Math.abs(dy)>6&&Math.abs(dy)>Math.abs(dx)*1.4)vertical=true;
      else if(Math.abs(dx)>14){s=null;return;}
    }
    if(vertical){if(e.cancelable)e.preventDefault();e.stopImmediatePropagation();}
  },{capture:true,passive:false});
  window.addEventListener('touchend',e=>{
    if(!s)return;
    const t=e.changedTouches[0],dy=t.clientY-s.y,was=vertical;
    s=null;vertical=false;
    if(!was)return;
    if(e.cancelable)e.preventDefault();
    e.stopImmediatePropagation();
    if(Math.abs(dy)>60&&!fired){
      fired=true;
      try{console.log('[MDLIST] '+(dy<0?'next':'prev'));}catch(_){}
    }
  },{capture:true,passive:false});
})()
""".trimIndent()

/** Viewer page under the built-in player: its own videos never make a sound. Idempotent. */
private const val X_VIEWER_SILENCE_SCRIPT = "(function(){if(window.__mdSilence)return;window.__mdSilence=1;" +
    "function f(e){var v=e.target;if(v&&v.tagName==='VIDEO'&&!v.muted&&" +
    "/\\/status\\/\\d+\\/mediaviewer\\/?$/i.test(location.pathname))v.muted=true;}" +
    "['play','playing','volumechange'].forEach(function(n){document.addEventListener(n,f,true);});" +
    "document.querySelectorAll('video').forEach(function(v){f({target:v});});})()"

/**
 * X lists: the post watched last stands out (blue frame + tint). X drops and re-creates posts
 * while scrolling, so the mark is put back whenever the list changes. Idempotent.
 */
private fun xSeenMarkScript(postId: String): String = """
(() => {
  const own=a=>{
    for(const l of a.querySelectorAll('a[href*="/status/"]')){
      const w=l.closest('[role="link"][tabindex]:not(a)');
      if(w&&w!==a&&a.contains(w))continue;
      const m=/^\/[^\/?#]+\/status\/(\d+)/.exec(l.getAttribute('href')||'');
      if(m)return m[1];
    }
    return '';
  };
  let S=window.__mdSeen;
  if(!S){
    S=window.__mdSeen={id:'',timer:0};
    S.apply=()=>{
      S.timer=0;
      if(!document.getElementById('md-seen-style')){
        const c=document.createElement('style');c.id='md-seen-style';
        c.textContent='article[data-md-seen]{background-color:rgba(29,155,240,.22)!important;'+
          'box-shadow:inset 0 0 0 3px #1d9bf0,inset 9px 0 0 0 #1d9bf0!important;border-radius:10px!important}';
        (document.head||document.documentElement).appendChild(c);
      }
      const list=!/\/status\/\d+/.test(location.pathname);
      document.querySelectorAll('article').forEach(a=>{
        const on=list&&!!S.id&&own(a)===S.id;
        if(on!==a.hasAttribute('data-md-seen'))a.toggleAttribute('data-md-seen',on);
      });
    };
    new MutationObserver(()=>{if(!S.timer)S.timer=setTimeout(S.apply,200);})
      .observe(document.documentElement,{childList:true,subtree:true});
  }
  if(S.id!=='__ID__'){S.id='__ID__';S.apply();}
})()
""".trimIndent().replace("__ID__", postId)

private fun postIdOf(url: String): String? =
    Regex("/status/(\\d+)").find(url)?.groupValues?.get(1)

/** JS: the media id of the clip shown in a post (at a point if given), "" if not certain. */
private const val X_CLIP_ID_JS = "(function(a,x,y){var re=/(?:ext_tw_video|amplify_video|tweet_video)(?:_thumb)?\\/(\\d{6,22})/;" +
    "var all={},hit='';a.querySelectorAll('video,img[src*=\"_thumb/\"],[style*=\"_thumb/\"]').forEach(function(e){" +
    "var m=re.exec(e.poster||'')||re.exec(e.currentSrc||e.src||'')||re.exec(e.getAttribute('style')||'');if(!m)return;" +
    "all[m[1]]=1;var r=e.getBoundingClientRect();" +
    "if(!hit&&x!=null&&r.width>0&&x>=r.left&&x<=r.right&&y>=r.top&&y<=r.bottom)hit=m[1];});" +
    "var k=Object.keys(all);return hit||(k.length===1?k[0]:'');})"

/** Runs in the (paused, still loaded) list tab: the previous/next VIDEO post around __ID__. */
/** [peek]: only look at what is loaded, without moving the list. [skip]: posts known to have no video. */
private fun xListNeighborScript(
    currentId: String, dir: Int, first: Boolean, skip: List<String> = emptyList(), peek: Boolean = false
): String = """
(() => {
  const cur='__ID__',dir=__DIR__,peek=__PEEK__,skip=new Set([__SKIP__]);
  const hasVid=a=>!!a.querySelector('video,[data-testid="videoPlayer"],[data-testid="videoComponent"],'+
    '[data-testid="playButton"],button[aria-label*="查看媒體"],button[aria-label*="View media" i]');
  const info=a=>{
    for(const t of a.querySelectorAll('a[href*="/status/"] time')){
      const l=t.closest('a');
      if(!l||l.closest('[role="link"][tabindex]:not(a)'))continue;
      const m=/^\/([^\/?#]+)\/status\/(\d+)/.exec(l.getAttribute('href')||'');
      if(m)return {h:m[1],id:m[2]};
    }
    for(const l of a.querySelectorAll('a[href*="/status/"]')){
      const w=l.closest('[role="link"][tabindex]:not(a)');
      if(w&&a.contains(w)&&w!==a)continue;
      const m=/^\/([^\/?#]+)\/status\/(\d+)/.exec(l.getAttribute('href')||'');
      if(m)return {h:m[1],id:m[2]};
    }
    return null;
  };
  // An author's page: only this author's own videos (no reposts, ads, pictures or quoted
  // clips). There may be many posts without a video in between, and X removes posts that are
  // far off screen, so remember what was already looked at while loading further.
  const profileStep=owner=>{
    const ownVid=a=>Array.from(a.querySelectorAll('video,[data-testid="videoPlayer"],'+
      '[data-testid="videoComponent"],[data-testid="playButton"],img[src*="_thumb/"],[style*="_thumb/"],'+
      '[aria-label="播放"],[aria-label="Play" i]')).some(v=>{
        const q=v.closest('[role="link"][tabindex]:not(a)');
        return !(q&&q!==a&&a.contains(q));
      });
    const items=Array.from(document.querySelectorAll('article'))
      .map(a=>({a:a,i:info(a)})).filter(x=>x.i);
    let W=peek?null:window.__mdWalk;
    if(peek)W={seen:{}};
    else if(__FIRST__||!W||W.cur!==cur||W.dir!==dir)W=window.__mdWalk={cur:cur,dir:dir,seen:{},still:0,edge:''};
    const at=items.findIndex(x=>x.i.id===cur);
    const older=(x,y)=>x.length!==y.length?x.length<y.length:x<y;
    let todo;
    if(at>=0){
      todo=dir>0?items.slice(at+1):items.slice(0,at).reverse();
      (dir>0?items.slice(0,at+1):items.slice(at)).forEach(x=>{W.seen[x.i.id]=1;});
    }else{
      todo=dir>0?items:items.slice().reverse();
      // The current post is no longer on the page: an author's posts are in time order.
      if(!Object.keys(W.seen).length)
        todo=todo.filter(x=>dir>0?older(x.i.id,cur):older(cur,x.i.id));
    }
    for(const x of todo){
      if(W.seen[x.i.id])continue;
      W.seen[x.i.id]=1;
      if(x.i.h.toLowerCase()!==owner||skip.has(x.i.id)||!ownVid(x.a))continue;
      if(!peek)try{x.a.scrollIntoView({block:'center'});}catch(_){}
      try{x.i.v=__CLIP__(x.a);}catch(_){}
      return JSON.stringify(x.i);
    }
    if(peek)return 'none';
    const root=document.scrollingElement||document.documentElement;
    if(dir<0&&root.scrollTop<=0)return 'none';
    const edge=(items.length?items[dir>0?items.length-1:0].i.id:'')+'/'+Math.round(root.scrollTop);
    W.still=edge===W.edge?W.still+1:0;W.edge=edge;
    if(W.still>=5)return 'none';
    if(items.length){
      try{items[dir>0?items.length-1:0].a.scrollIntoView({block:dir>0?'end':'start'});}catch(_){}
    }
    window.scrollBy(0,dir*innerHeight*0.6);
    return 'more';
  };
  const own=(/^\/([A-Za-z0-9_]{1,15})(?:\/(?:media|with_replies|highlights))?\/?$/.exec(location.pathname)||[])[1];
  if(own&&!/^(?:home|explore|search|notifications|messages|i|settings)$/i.test(own))return profileStep(own.toLowerCase());
  const list=Array.from(document.querySelectorAll('article')).map(a=>({a:a,i:info(a)}));
  const idx=list.findIndex(x=>x.i&&x.i.id===cur);
  if(idx<0)return 'lost';
  for(let k=idx+dir;k>=0&&k<list.length;k+=dir){
    const x=list[k];
    if(x.i&&!skip.has(x.i.id)&&hasVid(x.a)){
      if(!peek)try{x.a.scrollIntoView({block:'center'});}catch(_){}
      try{x.i.v=__CLIP__(x.a);}catch(_){}
      return JSON.stringify(x.i);
    }
  }
  // Forward past the loaded part: bring the last post into view so X loads the next page
  // (the current post stays rendered next to it). The app retries afterwards.
  if(!peek&&dir>0&&list.length){
    try{list[list.length-1].a.scrollIntoView({block:'end'});}catch(_){}
    window.scrollBy(0,innerHeight*0.6);
    return 'more';
  }
  return 'none';
})()
""".trimIndent().replace("__ID__", currentId).replace("__DIR__", dir.toString())
    .replace("__CLIP__", X_CLIP_ID_JS).replace("__FIRST__", first.toString())
    .replace("__PEEK__", peek.toString())
    .replace("__SKIP__", skip.joinToString(",") { "'" + it + "'" })

/**
 * Viewer tabs only. The post page opened from a list shows the video inline and
 * needs one more real tap to enter X's own playback viewer. X ignores scripted
 * clicks, so this only REPORTS where the player is; the app then sends a genuine
 * touch there (see autoEnterViewer).
 */
private val X_VIEWER_PROBE_SCRIPT = """
(() => {
  const open=/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname)||!!document.querySelector(
    '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],'+
    '#layers [role="dialog"]:has(video)');
  const post=/^\/[^\/]+\/status\/\d+\/?$/.test(location.pathname);
  const player=document.querySelector('article [data-testid="videoPlayer"]')||
    document.querySelector('[data-testid="videoPlayer"]');
  const video=(player&&player.querySelector('video'))||
    document.querySelector('article video');
  const target=video||player;
  if(!target)return JSON.stringify({open:open,ready:false});
  const r=target.getBoundingClientRect();
  const cy=(r.top+r.bottom)/2;
  return JSON.stringify({
    open:open,
    ready:post&&r.width>80&&r.height>60&&cy>0&&cy<innerHeight,
    x:r.left+r.width/2,y:cy,w:r.width,dpr:window.devicePixelRatio||1
  });
})()
""".trimIndent()

/** Describes what sits in the bottom-right corner of X pages (the compose button). */
private val X_CORNER_DIAG_SCRIPT = """
(() => {
  const out=[];
  for(const [dx,dy] of [[45,100],[40,130],[60,90]]){
    const chain=[];
    for(let el=document.elementFromPoint(innerWidth-dx,innerHeight-dy);
        el&&el!==document.body&&chain.length<6;el=el.parentElement){
      const r=el.getBoundingClientRect();
      chain.push([el.tagName,(el.getAttribute('data-testid')||'').slice(0,24),
        (el.getAttribute('aria-label')||'').slice(0,12),
        getComputedStyle(el).position,Math.round(r.width)+'x'+Math.round(r.height),
        el.getAttribute('data-mydownload-fab')||'']);
    }
    out.push(chain);
  }
  return JSON.stringify({path:location.pathname.slice(0,40),iw:innerWidth,ih:innerHeight,
    fab:document.querySelectorAll('[data-mydownload-fab]').length,c:out});
})()
""".trimIndent()

/**
 * X's player page overlays the author name, handle, caption and "show more" on the
 * video. Keep only the avatar (and the buttons): hide every other text in the lower part
 * of the screen. X's new markup has no stable test ids, so this goes by text and
 * position, not by selector. Idempotent; runs on the /mediaviewer route only.
 */
private val X_MEDIAVIEWER_INFO_SCRIPT = """
(() => {
  if(!/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname))return 'no';
  if(!document.getElementById('mydownload-hide-info-css')){
    const st=document.createElement('style');
    st.id='mydownload-hide-info-css';
    st.textContent='[data-mydownload-hide-info="1"]{visibility:hidden!important;pointer-events:none!important}';
    (document.head||document.documentElement).appendChild(st);
  }
  // Tapping the author avatar opens the author's profile (the page path names the author
  // of the clip on screen). Hit-tested by coordinates because X layers overlays on top.
  if(!window.__mydownloadAvatarTap){
    window.__mydownloadAvatarTap=true;
    document.addEventListener('click',e=>{
      const m=/^\/([^\/?#]+)\/status\/\d+\/mediaviewer\/?$/i.exec(location.pathname);
      if(!m||m[1]==='i')return;
      const x=e.clientX,y=e.clientY;
      // Whatever is under the finger: a small square image (or background image) in the
      // lower part of the screen is the avatar. Not tied to the image URL, which is a
      // placeholder on a freshly loaded first clip.
      // Landscape is wide and short: the overlay starts higher and spreads further right.
      const land=innerWidth>innerHeight*1.12;
      const lower=y>innerHeight*(land?0.25:0.45);
      const leftZone=x<innerWidth*(land?0.5:0.4);
      let hit=false;
      const seen=[];
      for(const c of document.elementsFromPoint(x,y)){
        const r=c.getBoundingClientRect();
        const sq=r.width>=24&&r.width<=90&&r.height>=24&&r.height<=90&&
          Math.abs(r.width-r.height)<=8;
        const css=getComputedStyle(c);
        const img=c.tagName==='IMG'||/url\(/.test(css.backgroundImage||'');
        if(lower&&leftZone)seen.push(c.tagName+(sq?'□':'')+(img?'●':''));
        if(sq&&img){hit=true;break;}
      }
      // X turns the avatar link pointer-events:none while its controls are hidden (and
      // after a rotation), so hit-testing misses it. Fall back to the link's own box.
      if(!hit){
        for(const a of document.querySelectorAll('a[href]')){
          const h=(a.getAttribute('href')||'').split('?')[0].toLowerCase().replace(/\/$/,'');
          if(h!=='/'+m[1].toLowerCase())continue;
          const r=a.getBoundingClientRect();
          if(r.width<24||r.width>110||r.height<24||r.height>110||Math.abs(r.width-r.height)>10)continue;
          if(x>=r.left-8&&x<=r.right+8&&y>=r.top-8&&y<=r.bottom+8){hit=true;seen.push('A□盒');break;}
        }
      }
      if(lower&&leftZone){
        try{console.log('[MDVIT] 頭像探測 '+(land?'橫 ':'直 ')+(hit?'命中':'沒中')+' '+seen.join('>'));}catch(_){}
      }
      if(!hit||!lower||!leftZone)return;
      e.preventDefault();e.stopImmediatePropagation();
      const handle=m[1];
      const a=Array.from(document.querySelectorAll('a[href]')).find(el=>
        (el.getAttribute('href')||'').toLowerCase()==='/'+handle.toLowerCase());
      if(a){a.click();return;}
      try{
        history.pushState({},'','/'+handle);
        window.dispatchEvent(new PopStateEvent('popstate',{state:{}}));
      }catch(_){location.href='/'+handle;}
    },{capture:true});
  }
  // Tapping where the hidden author name / caption was must not open the post page:
  // swallow the click there (buttons, like/bookmark and the avatar still work).
  if(!window.__mydownloadHiddenTapGuard){
    window.__mydownloadHiddenTapGuard=true;
    document.addEventListener('click',e=>{
      if(!/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname))return;
      const x=e.clientX,y=e.clientY;
      let inside=false;
      for(const h of document.querySelectorAll('[data-mydownload-hide-info]')){
        const r=h.getBoundingClientRect();
        if(r.width>1&&x>=r.left-6&&x<=r.right+6&&y>=r.top-6&&y<=r.bottom+6){inside=true;break;}
      }
      if(!inside)return;
      for(const c of document.elementsFromPoint(x,y)){
        if(c.closest&&c.closest('button,[role="button"],#mydownload-optional-x-progress,[aria-label*="喜歡"],[aria-label*="書籤"],[aria-label*="Like" i],[aria-label*="Bookmark" i]'))return;
      }
      e.preventDefault();e.stopImmediatePropagation();
    },{capture:true});
  }
  // The player page is a dead end by design: any tap on a link (post page, profile, ads,
  // "view post" overlays) is swallowed. Our own avatar handler clicks programmatically
  // (not trusted), which is let through.
  if(!window.__mydownloadViewerLinkGuard){
    window.__mydownloadViewerLinkGuard=true;
    document.addEventListener('click',e=>{
      if(!e.isTrusted)return;
      if(!/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname))return;
      const t=e.target&&e.target.closest?e.target:null;
      const link=t&&t.closest('a[href],[role="link"]');
      if(!link)return;
      if(t.closest('button,[role="button"],#mydownload-optional-x-progress'))return;
      e.preventDefault();e.stopImmediatePropagation();
      try{console.log('[MDVIT] 擋下連結點擊 '+(link.getAttribute('href')||link.getAttribute('aria-label')||link.tagName).slice(0,80));}catch(_){}
    },{capture:true});
  }
  const keep='button,[role="button"],#mydownload-optional-x-progress,video,'+
    '[aria-label*="喜歡"],[aria-label*="書籤"],[aria-label*="Like" i],[aria-label*="Bookmark" i]';
  const more=/^(?:顯示更多|显示更多|Show more|…|\.\.\.|翻譯自.*|翻译自.*|Translated from.*|顯示原文|显示原文|Show original)$/i;
  const follow=/^(?:跟隨|跟随|關注|关注|Follow|Following|正在跟隨|正在跟随|已跟隨|已跟随)$/i;
  const scan=root=>{
  // The blue verified tick next to the author name.
  let n=0;
  for(const badge of (root||document).querySelectorAll(
      '[data-testid="icon-verified"],svg[aria-label*="認證"],svg[aria-label*="已驗證"],'+
      'svg[aria-label*="Verified" i]')){
    if(badge.hasAttribute('data-mydownload-hide-info'))continue;
    const r=badge.getBoundingClientRect();
    const card=Math.floor((r.top+r.bottom)/2/innerHeight);
    const within=((r.top+r.bottom)/2)-card*innerHeight;
    if(r.width<2||within<innerHeight*(innerWidth>innerHeight*1.12?0.2:0.35))continue;
    badge.setAttribute('data-mydownload-hide-info','1');
    n++;
  }
  const walker=document.createTreeWalker(root||document.body,NodeFilter.SHOW_TEXT);
  let node;
  while((node=walker.nextNode())){
    const text=(node.nodeValue||'').trim();
    if(!text)continue;
    const el=node.parentElement;
    if(!el||el.hasAttribute('data-mydownload-hide-info'))continue;
    if(el.closest('script,style,noscript'))continue;
    const isMore=more.test(text);
    const isFollow=follow.test(text);
    if(!isMore&&!isFollow&&el.closest(keep))continue;
    if((isMore||isFollow)&&el.closest('#mydownload-optional-x-progress'))continue;
    const r=el.getBoundingClientRect();
    // The overlay sits in the lower part of a card; ignore the top bar area.
    const card=Math.floor((r.top+r.bottom)/2/innerHeight);
    const within=((r.top+r.bottom)/2)-card*innerHeight;
    if(r.width<2||r.height<2||within<innerHeight*(innerWidth>innerHeight*1.12?0.2:0.35))continue;
    // The Follow button goes too: hide the whole button, not just its label.
    const target=isFollow?(el.closest('button,[role="button"]')||el):el;
    target.setAttribute('data-mydownload-hide-info','1');
    const link=target.closest('a[href],[role="link"]');
    if(link&&!link.querySelector('video,button,[role="button"],img')){
      const lr=link.getBoundingClientRect();
      if(lr.height<140)link.setAttribute('data-mydownload-hide-info','1');
    }
    n++;
  }
    return n;
  };
  window.__mydownloadHideInfoScan=scan;
  // X rebuilds the overlay (first clip loading, tapping the video) faster than the app's
  // polling; re-hide on every DOM change and shortly after every tap.
  if(!window.__mydownloadHideInfoObs){
    let timer=0,full=false;
    const pending=new Set();
    const later=(ms,all)=>{
      if(all)full=true;
      if(timer)return;
      timer=setTimeout(()=>{
        timer=0;
        const roots=Array.from(pending),doFull=full||roots.length>40;
        pending.clear();full=false;
        if(!/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname))return;
        const f=window.__mydownloadHideInfoScan;
        if(!f)return;
        try{
          if(doFull)f();
          else for(const r of roots)if(r.isConnected)f(r);
        }catch(_){}
      },ms);
    };
    // Only newly ADDED nodes matter (X rebuilding the overlay). Counter / clock text updates
    // and removals are ignored, and only the added subtrees are scanned: scanning the whole
    // page on every mutation made the player stutter.
    window.__mydownloadHideInfoObs=new MutationObserver(list=>{
      for(const m of list){
        if(!m.addedNodes||!m.addedNodes.length)continue;
        for(const n of m.addedNodes){
          const el=n.nodeType===1?n:n.parentElement;
          if(!el||!el.closest||el.closest('#mydownload-optional-x-progress,video,button,[role="slider"]'))continue;
          pending.add(el);
        }
      }
      if(pending.size)later(160,false);
    });
    window.__mydownloadHideInfoObs.observe(document.body,{childList:true,subtree:true});
    for(const ev of ['touchend','click']){
      document.addEventListener(ev,()=>{later(0,true);setTimeout(()=>later(0,true),150);setTimeout(()=>later(0,true),500);},{capture:true,passive:true});
    }
  }
  return 'hid:'+scan();
})()
""".trimIndent()

/** One compact JSON line describing the fullscreen layout, for the diagnostic log. */
private val X_LAYOUT_DIAG_SCRIPT = """
(() => {
  const rect=e=>{
    if(!e)return null;
    const b=e.getBoundingClientRect();
    return [Math.round(b.left),Math.round(b.top),Math.round(b.width),Math.round(b.height)];
  };
  const q=s=>document.querySelector(s);
  const videos=Array.from(document.querySelectorAll('video')).sort((a,b)=>{
    const A=a.getBoundingClientRect(),B=b.getBoundingClientRect();
    return B.width*B.height-A.width*A.height;
  });
  const bar=document.getElementById('mydownload-optional-x-progress');
  const carousel=window.__mydownloadLandscapeCarousel||{};
  const vv=window.visualViewport;
  return JSON.stringify({
    path:location.pathname,
    iw:innerWidth,ih:innerHeight,dpr:window.devicePixelRatio,
    vv:vv?[Math.round(vv.width),Math.round(vv.height),vv.scale]:null,
    attrs:Array.from(document.documentElement.attributes)
      .filter(a=>a.name.indexOf('data-mydownload')===0)
      .map(a=>a.name.replace('data-mydownload-','')+'='+a.value).join(','),
    video:rect(videos[0]),
    acts:Array.from(document.querySelectorAll(
      '[data-testid="like"],[data-testid="unlike"],[data-testid="bookmark"],[data-testid="removeBookmark"],'+
      '[data-testid="reply"],[data-testid="retweet"],[role="group"],'+
      '[aria-label*="Like" i],[aria-label*="Bookmark" i],[aria-label*="喜歡"],[aria-label*="書籤"],[aria-label*="讚"]'))
      .slice(0,8).map(e=>{
        const c=getComputedStyle(e);
        let hid='';
        for(let p=e;p&&p!==document.body;p=p.parentElement){
          const k=getComputedStyle(p);
          if(k.display==='none'||k.visibility==='hidden'||k.opacity==='0'){
            hid=(p.getAttribute('data-testid')||p.tagName)+':'+k.display+'/'+k.visibility+'/'+k.opacity;break;
          }
        }
        return [(e.getAttribute('data-testid')||e.getAttribute('aria-label')||e.tagName).slice(0,24),rect(e),e.getAttribute('data-mydownload-native-like')||
          e.getAttribute('data-mydownload-native-bookmark')||'',hid];
      }),
    viewer:rect(q('[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"]')),
    dialog:rect(q('#layers [role="dialog"]')),
    bar:bar?[bar.style.display,rect(bar)]:null,
    carousel:{h:carousel.height,on:carousel.enabled,rot:carousel.rotating,track:!!carousel.track},
    zoomed:window.__mydownloadMediaZoom&&window.__mydownloadMediaZoom.isZoomed?
      window.__mydownloadMediaZoom.isZoomed():null
  });
})()
""".trimIndent()

/**
 * X's /mediaviewer page always reserves a fixed strip (~92 CSS px) under the video for
 * its own controls. In the app's fullscreen mode that strip is just black, so the
 * video never fills the screen. Scale the video column up to use it, but only as far
 * as the picture still fits the width (never crop the sides). Idempotent; "off"
 * removes everything it added.
 */
private fun xMediaviewerFillScript(on: Boolean): String = """
(() => {
  const attr='data-mydownload-fill';
  const release=el=>{
    el.removeAttribute(attr);
    el.style.removeProperty('transform');
    el.style.removeProperty('transform-origin');
  };
  const clearAll=()=>{for(const el of document.querySelectorAll('['+attr+']'))release(el);};
  if(!__ON__||!/\/status\/\d+\/mediaviewer\/?$/i.test(location.pathname)){
    clearAll();return 'off';
  }
  const ih=innerHeight,iw=innerWidth;
  // X stacks one card per video vertically and swipes between them, so EVERY card
  // gets its own scale (picking just the "current" one left the next card unscaled).
  const targets=new Map();
  for(const video of document.querySelectorAll('video')){
    const vh=video.offsetHeight,vw=video.offsetWidth;
    if(!vh||!vw)continue;
    // The column: the highest ancestor that is still only as tall as the video.
    let col=video;
    for(let p=video.parentElement;p&&p!==document.body;p=p.parentElement){
      if(p.offsetHeight>vh+3)break;
      col=p;
    }
    const holder=col.parentElement;
    const free=ih-col.offsetHeight;
    if(!holder||holder.offsetHeight<ih*0.9||free<20||free>220)continue;
    // Displayed picture inside the (object-fit: contain) element.
    const ratio=(video.videoWidth&&video.videoHeight)?video.videoWidth/video.videoHeight:vw/vh;
    const pictureW=Math.min(vw,vh*ratio);
    const scale=Math.min(ih/col.offsetHeight,iw/Math.max(1,pictureW));
    if(scale<1.02)continue;
    targets.set(col,scale);
  }
  for(const el of document.querySelectorAll('['+attr+']'))if(!targets.has(el))release(el);
  for(const [col,scale] of targets){
    col.setAttribute(attr,'1');
    col.style.setProperty('transform-origin','50% 0','important');
    col.style.setProperty('transform','scale('+scale.toFixed(4)+')','important');
  }
  return 'scaled:'+targets.size;
})()
""".trimIndent().replace("__ON__", on.toString())

private val X_VIDEO_DOUBLE_TAP_SEEK_SCRIPT = """
(() => {
  if (!/^(?:www\.)?(?:x\.com|twitter\.com)$/.test(location.hostname)) return;
  // Exactly one gesture listener set per live X document.
  if (window.__mydownloadVideoSeek) return;
  window.__mydownloadVideoSeek = true;

  const PAIR_MS=390, MAX_TAP_MS=300, MAX_MOVE=24, MAX_PAIR_DISTANCE=78;
  let tapStart=null, lastTap=null, recentSideTap=null;
  let pointerStart=null, lastSeek=null;
  const distance=(a,b)=>Math.hypot(a.x-b.x,a.y-b.y);
  const viewer=()=>__DEDICATED_VIEWER__;
  const validTarget=e=>{
    if(!(e.target instanceof Element))return true;
    if(e.target.closest(
      '#mydownload-optional-x-progress,button,input,'+
      '[role="button"],[role="slider"],[data-testid="playButton"]'))return false;
    // Large link overlays (author/post links laid over the picture) are not controls:
    // excluding them let X's own, unguarded double-tap seek run and jump far.
    // Small links (the avatar) stay excluded.
    const a=e.target.closest('a');
    if(a){
      const r=a.getBoundingClientRect();
      if(r.width<=110&&r.height<=110)return false;
    }
    return true;
  };
  const sideAt=x=>x<innerWidth*.40?'left':x>innerWidth*.60?'right':'';
  const visibleVideo=video=>{
    const r=video.getBoundingClientRect();
    return r.width>=120&&r.height>=75&&r.right>0&&r.left<innerWidth&&
      r.bottom>0&&r.top<innerHeight&&
      !video.closest('[aria-hidden="true"],[inert]');
  };
  const activeVideo=()=>{
    const root=Array.from(document.querySelectorAll(
      '[data-testid="vss-scroll-view"],[data-testid="immersive-viewer"],'+
      '#layers [role="dialog"]:has(video,[data-testid="videoPlayer"])'
    )).find(el=>{
      const r=el.getBoundingClientRect();
      return r.width>=innerWidth*.40&&r.height>=innerHeight*.40&&
        r.right>0&&r.left<innerWidth&&r.bottom>0&&r.top<innerHeight;
    });
    const candidates=Array.from((root||document).querySelectorAll('video'))
      .filter(video=>visibleVideo(video)&&Number.isFinite(video.duration)&&
        video.duration>0);
    if(!candidates.length)return null;
    // One foreground clip wins, not a previous/next carousel card.
    candidates.sort((a,b)=>{
      const score=video=>{
        const r=video.getBoundingClientRect();
        const w=Math.max(0,Math.min(r.right,innerWidth)-Math.max(0,r.left));
        const h=Math.max(0,Math.min(r.bottom,innerHeight)-Math.max(0,r.top));
        const y=Math.abs((r.top+r.bottom)/2-innerHeight/2);
        return (video.paused?0:100000000)+w*h-y*500;
      };
      return score(b)-score(a);
    });
    return candidates[0];
  };
  const sameRegion=(a,b)=>!!(a&&b&&a.side===b.side&&
    a.video===b.video&&distance(a,b)<=MAX_PAIR_DISTANCE);
  const block=e=>{
    if(e.cancelable)e.preventDefault();
    e.stopImmediatePropagation();
  };
  const feedback=(side)=>{
    const id='mydownload-seek-feedback';
    let el=document.getElementById(id);
    if(!el){
      el=document.createElement('div');
      el.id=id;
      Object.assign(el.style,{
        position:'fixed',top:'36%',zIndex:'2147483647',
        padding:'8px 11px',borderRadius:'22px',pointerEvents:'none',
        color:'white',background:'rgba(0,0,0,0.45)',
        font:'600 15px sans-serif',transition:'opacity 120ms'
      });
      (document.body||document.documentElement).appendChild(el);
    }
    el.style.left=side==='left'?'11%':'auto';
    el.style.right=side==='right'?'11%':'auto';
    el.textContent=side==='left'?'↶ 10':'10 ↷';
    el.style.opacity='1';
    clearTimeout(el.__hideTimer);
    el.__hideTimer=setTimeout(()=>{el.style.opacity='0';},360);
  };
  const seekOnce=(video,side,now)=>{
    const duration=video.duration;
    if(!Number.isFinite(duration)||duration<=0)return;
    const prior=lastSeek;
    // Android WebView/X may report a stale currentTime while a previous
    // asynchronous seek is still settling. Accumulate on the last target.
    // Guard: a stale target (slow buffering, or X moved the playhead itself)
    // must never be extended. If it is far from the real position, start over
    // from the real position so one tap pair can never jump a long way.
    const current=video.currentTime;
    const useTarget=prior?.video===video &&
      (video.seeking||now-prior.at<2500) &&
      Number.isFinite(current) && Math.abs(prior.target-current)<=25;
    const base=useTarget ? prior.target : current;
    if(!Number.isFinite(base))return;
    const next=Math.max(0,Math.min(
      base+(side==='left'?-10:10),Math.max(0,duration-.1)));
    const record={video,target:next,at:now};
    lastSeek=record;
    if(Math.abs(next-base)<.01)return; // Already at start/end.
    try {
      video.currentTime=next; // Exactly one seek for each complete tap pair.
      window.__mydownloadOptionalXSeek?.updateClock?.();
      feedback(side);
      // If X's own double-tap handler ALSO moved the playhead, undo only the
      // overshoot in the seek direction (never touch a stall or a newer tap).
      const dir=side==='left'?-1:1;
      for(const delay of [300,750]){
        setTimeout(()=>{
          if(lastSeek!==record||video.seeking||!video.isConnected)return;
          const expected=next+(video.paused?0:(performance.now()-record.at)/1000);
          if((video.currentTime-expected)*dir>2.5){
            try{video.currentTime=Math.max(0,Math.min(expected,
              Math.max(0,video.duration-.1)));}catch(_){}
          }
        },delay);
      }
    }catch(_) { lastSeek=null; }
  };
  // X's own double-tap tracker can also pair a video tap with a PREVIOUS tap
  // (e.g. on Like/Bookmark) and seek by itself, which looked like random long
  // jumps. After any side tap that we did not turn into a seek, undo a big
  // unexpected playhead move.
  const guardNativeSeek=(video,from,at)=>{
    if(!Number.isFinite(from))return;
    const paused=video.paused;
    for(const delay of [300,800]){
      setTimeout(()=>{
        if(!video.isConnected||video.seeking||activeVideo()!==video)return;
        // We seeked on purpose shortly before or after this tap: the playhead may still be
        // settling (currentTime can be stale), so never "undo" anything around our own seeks.
        if(lastSeek&&lastSeek.video===video&&lastSeek.at>=at-8000)return;
        const expected=from+(paused||video.paused?0:(performance.now()-at)/1000);
        if(Math.abs(video.currentTime-expected)>3){
          try{video.currentTime=Math.max(0,Math.min(expected,
            Math.max(0,video.duration-.1)));}catch(_){}
        }
      },delay);
    }
  };
  const avatarAt=(x,y)=>{
    for(const a of document.querySelectorAll('a[href]')){
      const h=(a.getAttribute('href')||'').split('?')[0];
      if(!/^\/[A-Za-z0-9_]{1,15}\/?$/.test(h))continue;
      const r=a.getBoundingClientRect();
      if(r.width<24||r.width>110||r.height<24||r.height>110||Math.abs(r.width-r.height)>10)continue;
      if(x>=r.left-8&&x<=r.right+8&&y>=r.top-8&&y<=r.bottom+8)return true;
    }
    return false;
  };
  const candidate=(x,y,now)=>{
    if(!viewer())return null;
    if(avatarAt(x,y))return null; // the avatar opens the author's profile, not a seek
    const side=sideAt(x),video=side?activeVideo():null;
    return video?{x,y,time:now,side,video}:null;
  };

  // Let X see touch movement (native vertical swipes), but capture the
  // completed short tap so X never applies its own second seek.
  window.addEventListener('touchstart',e=>{
    tapStart=null;
    // Zoomed or not, a stationary two-tap on the left/right side seeks. A pan or pinch
    // moves more than MAX_MOVE (or uses two fingers), so it never counts as a tap.
    if(e.touches.length!==1||!validTarget(e)){
      // A Like/Bookmark/button tap must not chain into the next seek: X's own
      // tap tracker can pair it with the following video tap.
      lastTap=null;lastSeek=null;return;
    }
    const t=e.touches[0];
    const tap=candidate(t.clientX,t.clientY,performance.now());
    if(!tap){lastTap=null;return;}
    tapStart=tap;
    // The site must not interpret the second down as another double-tap.
    if(lastTap&&sameRegion(tap,lastTap)&&
       tap.time-lastTap.time<=PAIR_MS)block(e);
  },{capture:true,passive:false});
  window.addEventListener('touchmove',e=>{
    if(!tapStart)return;
    if(e.touches.length!==1||
        distance(tapStart,{x:e.touches[0].clientX,
          y:e.touches[0].clientY})>MAX_MOVE){
      tapStart=null;
      lastTap=null;
      lastSeek=null; // A real swipe is navigation, not another seek pair.
    }
  },{capture:true,passive:true});
  window.addEventListener('touchend',e=>{
    const start=tapStart;
    tapStart=null;
    if(!start||e.touches.length!==0||e.changedTouches.length!==1)return;
    const t=e.changedTouches[0],now=performance.now();
    const tap={...start,x:t.clientX,y:t.clientY,time:now};
    if(now-start.time>MAX_TAP_MS||
       distance(tap,start)>MAX_MOVE||!viewer()||
       !start.video.isConnected){
      lastTap=null;return;
    }
    // Stop X's touchend AND its synthesized click for each video-side tap.
    // No arbitrary 680ms lock: four taps = two deliberate 10s seeks.
    recentSideTap=tap;
    guardNativeSeek(tap.video,start.video.currentTime,now);
    // A single tap must still reveal the optional progress controls even
    // though we swallow X's native touchend to prevent duplicate seeking.
    window.__mydownloadOptionalXSeek?.revealBar?.();
    block(e);
    if(lastTap&&sameRegion(tap,lastTap)&&
       now-lastTap.time<=PAIR_MS){
      lastTap=null;
      seekOnce(tap.video,tap.side,now);
    }else lastTap=tap;
  },{capture:true,passive:false});
  window.addEventListener('touchcancel',()=>{
    tapStart=null;lastTap=null;pointerStart=null;
  },{capture:true,passive:true});

  // X can also listen to PointerEvents rather than TouchEvents. Only block
  // a completed stationary touch; pointermoves remain native for scrolling.
  window.addEventListener('pointerdown',e=>{
    pointerStart=null;
    if(e.pointerType!=='touch'||!validTarget(e))return;
    pointerStart=candidate(e.clientX,e.clientY,performance.now());
  },{capture:true,passive:true});
  window.addEventListener('pointermove',e=>{
    if(pointerStart && (e.pointerType!=='touch'||
       distance(pointerStart,{x:e.clientX,y:e.clientY})>MAX_MOVE))
      pointerStart=null;
  },{capture:true,passive:true});
  window.addEventListener('pointerup',e=>{
    const start=pointerStart;
    pointerStart=null;
    if(!start||e.pointerType!=='touch'||!validTarget(e))return;
    if(performance.now()-start.time<=MAX_TAP_MS&&
       distance(start,{x:e.clientX,y:e.clientY})<=MAX_MOVE)
      block(e);
  },{capture:true,passive:false});
  window.addEventListener('pointercancel',()=>{pointerStart=null;},
    {capture:true,passive:true});

  const blockSynthetic=e=>{
    if(!recentSideTap||performance.now()-recentSideTap.time>750||
       !viewer()||!validTarget(e))return;
    const point={x:e.clientX,y:e.clientY,
      side:sideAt(e.clientX),video:recentSideTap.video};
    if(sameRegion(point,recentSideTap))block(e);
  };
  window.addEventListener('click',blockSynthetic,{capture:true});
  window.addEventListener('dblclick',blockSynthetic,{capture:true});
})()
""".trimIndent().replace(
    "__DEDICATED_VIEWER__", X_DEDICATED_X_VIDEO_VIEWER_SCRIPT
)

private val AV01_TILE_SCAN = """
(() => {
  let result = {width: innerWidth, tiles: []};
  if (/\/video\/\d+(?:\/|$)/.test(location.pathname)) return JSON.stringify(result);
  let seen = new Set();
  for (const anchor of document.querySelectorAll('a[href*="/video/"]')) {
    try {
      const uri = new URL(anchor.href, location.href);
      if (!/^(www\.)?av01\.(media|tv)$/.test(uri.hostname) ||
          uri.protocol !== 'https:' || !/\/video\/\d+(?:\/|$)/.test(uri.pathname)) continue;
      const rect = (anchor.querySelector('img') || anchor).getBoundingClientRect();
      if (rect.width < 65 || rect.height < 55) continue;
      if (rect.right < 0 || rect.left > innerWidth || rect.top > innerHeight || rect.bottom < 0) continue;
      const key = Math.round(rect.left) + ':' + Math.round(rect.top);
      if (seen.has(key)) continue;
      seen.add(key);
      result.tiles.push({url: uri.href, right: rect.right, top: rect.top});
      if (result.tiles.length >= 45) break;
    } catch (ignored) {}
  }
  return JSON.stringify(result);
})()
""".trimIndent()

private fun decodeVideoPositions(raw: String): VideoPositions = runCatching {
    val text = JSONArray("[" + raw + "]").getString(0)
    val json = JSONObject(text)
    val width = json.optDouble("width").toFloat()
    if (width <= 0) return@runCatching VideoPositions()
    val positions = json.optJSONArray("tiles") ?: return@runCatching VideoPositions(width)
    VideoPositions(width, buildList {
        for (i in 0 until positions.length()) {
            val entry = positions.optJSONObject(i) ?: continue
            val url = entry.optString("url")
            if (Av01BrowserLinks.isVideoLink(url)) add(VideoPosition(
                url, entry.optDouble("right").toFloat(), entry.optDouble("top").toFloat()
            ))
        }
    })
}.getOrDefault(VideoPositions())

private enum class BrowserLibrary { BOOKMARKS, HISTORY }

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
    var floatingDownloadPosition by remember(context) {
        mutableStateOf(DownloadSettings.floatingDownloadPosition(context))
    }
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
    var addressInput by remember { mutableStateOf("") }
    var selectedSheet by remember { mutableStateOf<BrowserLibrary?>(null) }
    var sheetSearch by remember { mutableStateOf("") }
    var bookmarkCategory by remember { mutableStateOf("全部") }
    var bookmarkSortByName by remember { mutableStateOf(false) }
    var editingBookmark by remember { mutableStateOf<BrowserBookmark?>(null) }
    var editTitle by remember { mutableStateOf("") }
    var editCategory by remember { mutableStateOf("") }
    var bookmarks by remember { mutableStateOf(BrowserStore.bookmarks(context)) }
    var history by remember { mutableStateOf(BrowserStore.history(context)) }
    var fullscreenView by remember { mutableStateOf<View?>(null) }
    var fullscreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var scanResults by remember { mutableStateOf(VideoPositions()) }
    var viewportWidth by remember { mutableIntStateOf(0) }
    var viewportHeight by remember { mutableIntStateOf(0) }
    var videoElements by remember { mutableStateOf(VisibleVideos()) }
    var showTabs by remember { mutableStateOf(false) }
    var showBrowserMenu by remember { mutableStateOf(false) }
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

    fun restoreScroll(web: WebView, tab: TabViewState, url: String) {
        val point = tab.scrollByUrl[url] ?: return
        val token = ++tab.restoreSequence
        // Going back from X's video viewer to the list is a same-document
        // transition: X re-mounts and restores the list itself. Forcing our own
        // scrollTo three times on top of that made the list stutter and flash
        // as if it kept loading. In that case only act once, late, and only if
        // the list really came back at the top.
        val gentle = tab.restoreGentle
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
        val delays = listOf(220L, 750L, 1700L)
        delays.forEachIndexed { index, millis ->
            web.postDelayed({
                if (tab.restoreSequence != token || tab.url != url) return@postDelayed
                if (web.url != url && web.url?.substringBefore('#') != url.substringBefore('#'))
                    return@postDelayed
                val last = index == delays.lastIndex
                val skip = false
                // Never fight a position that is already (nearly) right.
                val nativeOff = kotlin.math.abs(web.scrollY - point.native) > 60
                if (!skip && point.native > 0 && nativeOff) web.scrollTo(0, point.native)
                if (!skip && (point.page > 0 || point.panel > 0)) {
                    web.evaluateJavascript(BrowserScroll.restoreScript(point), null)
                }
                if (last && tab.restoreTarget == url) tab.restoreTarget = null
            }, millis)
        }
    }

    fun selectTab(tab: TabViewState) {
        val oldTab = tabs.firstOrNull { it.id == activeId }
        val oldWeb = webViews[activeId]
        if (oldTab != null && oldWeb != null && oldTab.id != tab.id) {
            captureScroll(oldWeb, oldTab)
        }
        activeId = tab.id
        scanResults = VideoPositions()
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
        nativeStreams.remove(id)
        nativeLiked.remove(id)
        nativeBookmarked.remove(id)
        nativeAvatar.remove(id)
        nativeHidden.remove(id)
        tabs.removeAt(index)
        if (tabs.isEmpty()) {
            addTab()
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

    /** The post whose clip was on screen last: marked in X's lists. */
    val lastSeenPost = remember(context) { arrayOf("") }

    /**
     * The built-in player covers this page: a viewer tab, or the main page when X opened its
     * own viewer there (a tap our list script did not catch, the author's media grid...).
     */
    fun nativeHere(tab: TabViewState): Boolean =
        currentXOptions.useNativePlayer && !tab.webMode && (tab.parentTabId != null ||
            (tab.id == tabs.firstOrNull()?.id && tab.url.contains("/mediaviewer", ignoreCase = true)))

    /**
     * The tapped clip usually played inline in its list already, so its stream is known:
     * start it at once instead of waiting for X to load the viewer page.
     */
    fun startKnownClip(tab: TabViewState): Boolean {
        val pageUrl = tab.url
        if (!currentXOptions.useNativePlayer || tab.webMode ||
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

    /**
     * X sometimes leaves its player route frozen on a cold load: no <video>, or a video that
     * never gets data / controls (the viewer then shows a still frame, no progress bar).
     * Check after a few seconds; reload once, then fall back to the post page (the viewer
     * auto-enter then taps the player for the user).
     */
    fun viewerNoVideoFallback(
        tab: TabViewState, web: WebView, postId: String,
        delayMs: Long = 5000L, retried: Boolean = false
    ) {
        host.postDelayed({
            if (webViews[tab.id] !== web || tabs.none { it.id == tab.id }) return@postDelayed
            // The user already moved on to another clip: this check is stale. Acting on it
            // reloaded an OLD clip ("亂跳").
            if (!tab.url.contains(postId) || tab.webMode) return@postDelayed
            // Built-in player already has this clip: the page's own (paused) video is
            // irrelevant and would look "stuck". Only a page without any video matters: the
            // next swipe needs it.
            val playing = currentXOptions.useNativePlayer && nativeStreams[tab.id]?.pageUrl == tab.url
            web.evaluateJavascript(
                "(function(){var v=document.querySelector('video');if(!v)return 'novideo';" +
                "var c=!!document.querySelector('button[aria-label*=\"暫停\"],button[aria-label*=\"播放\"]," +
                "button[aria-label*=\"Pause\" i],button[aria-label*=\"Play\" i],button[aria-label*=\"靜音\"]," +
                "button[aria-label*=\"Mute\" i]');" +
                (if (playing) "" else "if(v.paused&&v.currentTime===0){try{v.play()}catch(e){}}") +
                "return ((v.readyState>=2||v.currentTime>0)&&c)?'ok':'stuck:'+v.readyState+':'+c})()"
            ) { raw ->
                val state = raw.orEmpty().trim('"')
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
        AppLog.log("返回", "點清單影片 → 開檢視分頁 " + url.takeLast(30))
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

    val lastListStep = remember(context) { LongArray(1) }

    /** Swipe in a viewer tab: show the previous/next video of the list tab underneath. */
    fun stepListVideo(tab: TabViewState, dir: Int) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastListStep[0] < 900L) return
        val parent = tab.parentTabId?.let { id -> tabs.firstOrNull { it.id == id } } ?: return
        if (!followsList(tab)) return
        val ofAuthor = XMediaNavigation.isProfile(parent.url) && !isOrderedListUrl(parent.url)
        val parentWeb = webViews[parent.id]
        val viewerWeb = webViews[tab.id] ?: return
        val cur = Regex("/status/(\\d+)").find(tab.url)?.groupValues?.get(1) ?: return
        if (parentWeb == null) {
            AppLog.log("返回", "清單分頁已不在記憶體，無法上下切換")
            return
        }
        lastListStep[0] = now
        fun attempt(tries: Int) {
          parentWeb.evaluateJavascript(xListNeighborScript(cur, dir, tries == 0,
              XClipLookup.postsWithoutVideo())) { raw ->
            val text = raw.orEmpty().trim('"').replace("\\\"", "\"")
            AppLog.log("返回", "清單" + (if (dir > 0) "下" else "上") + "一則 目前=" + cur + " 結果=" + text.take(60))
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (json == null && text == "more" && tries < (if (ofAuthor) 25 else 12)) {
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
                    if (ofAuthor) "尋找這位作者的下一支影片…" else "載入更多清單內容…", Toast.LENGTH_SHORT).show()
                lastListStep[0] = android.os.SystemClock.elapsedRealtime()
                host.postDelayed({
                    if (webViews[tab.id] === viewerWeb && tabs.any { it.id == tab.id }) attempt(tries + 1)
                }, 900L)
                return@evaluateJavascript
            }
            if (json == null) {
                if (tries > 0 && activeId != parent.id) parentWeb.onPause()
                Toast.makeText(
                    context,
                    if (ofAuthor && text != "lost")
                        (if (dir > 0) "這位作者沒有更多影片了" else "已是這位作者的第一支影片")
                    else if (text == "none" || text == "more") (if (dir > 0) "已是清單最後一則" else "已是清單第一則")
                    else "找不到清單中的位置",
                    Toast.LENGTH_SHORT
                ).show()
                lastListStep[0] = 0L
                return@evaluateJavascript
            }
            // The list was woken up to load more: back to sleep (it kept running behind
            // the player), unless it is the page on screen by now.
            if (tries > 0 && activeId != parent.id) parentWeb.onPause()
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
    fun stepXFeed(tab: TabViewState, dir: Int, tries: Int = 0) {
        val web = webViews[tab.id] ?: return
        val fromUrl = tab.url
        // X stacks one full-height card per clip. Align the NEXT/PREVIOUS card exactly with
        // the top of the scroller (scrolling by the viewport height drifted a few pixels per
        // card and sometimes landed between two clips).
        web.evaluateJavascript(
            "(function(d){var vids=Array.prototype.slice.call(document.querySelectorAll('video'));" +
                "if(!vids.length)return 'novideo';" +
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
                "if(!target){sc.scrollBy({top:d*h*(ads+1),behavior:'instant'});return 'more ads='+ads;}" +
                "sc.scrollBy({top:target.getBoundingClientRect().top-top0,behavior:'instant'});" +
                "return 'card '+k+'/'+cards.length+(ads?' 跳過廣告='+ads:'');})(" + dir + ")"
        ) { raw ->
            AppLog.log("原生播放", "首頁推薦" + (if (dir > 0) "下" else "上") + "一則 " + raw)
            // The clip can start before X's page is ready: swipe as soon as it is.
            if (raw?.contains("novideo") == true && tries < 12) host.postDelayed({
                if (webViews[tab.id] === web && tab.url == fromUrl && tab.id == activeId)
                    stepXFeed(tab, dir, tries + 1)
            }, 500L)
        }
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
                    "按鈕，請點地球鈕切回網頁操作", Toast.LENGTH_SHORT).show()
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
        if (attempt > 45 || waited > 130) return
        host.postDelayed({
            val web = webViews[tab.id] ?: return@postDelayed
            // A newer swipe has its own search; two of them would skip cards twice.
            if (run != tab.pollRun || tabs.none { it.id == tab.id }) return@postDelayed
            // Still on the old clip's page: X has not moved yet, keep waiting.
            if (tab.url == fromUrl) {
                pollNativeStream(tab, fromUrl, 1, dir, skips, waited + 1, run)
                return@postDelayed
            } else {
                if (!tab.url.contains("/mediaviewer", true)) return@postDelayed
                if (nativeStreams[tab.id]?.pageUrl == tab.url) return@postDelayed
                // A card with nothing playable (an ad, a photo-only post...): after ~2.7s move
                // on in the same direction instead of spinning forever.
                val inList = followsList(tab)
                // A list step reloads the page (slower) -> wait ~5s there, ~2.7s in the feed.
                val limit = if (inList) 24 else 14
                if (attempt >= limit && dir != 0 && skips < 3) {
                    AppLog.log("原生播放", "這張沒有可播影片，自動跳過 " + tab.url.takeLast(40))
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
                        if (tab.webMode) AppLog.log("原生播放", "這是影片，改用內建播放器 " + url.takeLast(40))
                        tab.webMode = false
                        if (currentXOptions.useNativePlayer)
                            web.evaluateJavascript(X_VIEWER_SILENCE_SCRIPT, null)
                        pollNativeStream(tab, fromUrl = "")
                        return@evaluateJavascript
                    }
                    "photo" -> if (!tab.webMode) {
                        AppLog.log("原生播放", "這是圖片，顯示網頁 " + url.takeLast(40))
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
                } else if (currentXOptions.useNativePlayer && tab.id == tabs.firstOrNull()?.id) {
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
                    scanResults = VideoPositions()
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
            tab.canForward = web.canGoForward()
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
                    tab.url.takeLast(48))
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
                // Unlike the previous AV01-only browser, allow all regular web
                // navigation, including x.com and OAuth redirects, in this tab.
                return !BrowserAddress.isWebUrl(url) && url != BrowserAddress.BLANK_TAB
            }

            override fun shouldInterceptRequest(
                view: WebView?, request: WebResourceRequest?
            ): WebResourceResponse? {
                if (request == null) return null
                val resource = request.url.toString()
                XActions.observe(request)
                if (tab.parentTabId != null) Regex("/status/(\\d+)").find(tab.url)?.groupValues?.get(1)
                    ?.let { XClipLookup.observe(request, it) }
                if (XImportCollector.active) XImportCollector.onRequest(request)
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
                if (tab.parentTabId != null && currentXOptions.useNativePlayer)
                    view?.evaluateJavascript(X_VIEWER_SILENCE_SCRIPT, null)
                if (url != null && BrowserAddress.isWebUrl(url) && !isReload) {
                    BrowserStore.recordVisit(context, url, tab.title)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (url != null) updateUrl(url)
                val title = view?.title.orEmpty()
                if (title.isNotBlank()) tab.title = title.take(120)
                else if (url != null) tab.title = BrowserAddress.displayName(url)
                tab.progress = 100
                if (tab.parentTabId != null && currentXOptions.useNativePlayer)
                    view?.evaluateJavascript(X_VIEWER_SILENCE_SCRIPT, null)
                if (tab.parentTabId != null && !tab.autoEnterStarted) {
                    tab.autoEnterStarted = true
                    autoEnterViewer(tab, web)
                }
                tab.canBack = web.canGoBack()
                tab.canForward = web.canGoForward()
                if (url != null && BrowserAddress.isWebUrl(url)) {
                    BrowserStore.recordVisit(context, url, tab.title)
                }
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
            if (Av01BrowserLinks.isVideoLink(target)) {
                currentDownload(target)
                true
            } else if (hit?.type == WebView.HitTestResult.IMAGE_TYPE && XImageSaver.isPostImage(target)) {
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
                    AppLog.log("返回", "回到上一頁 " + point.url.takeLast(48) + " 剩" + tab.returnStack.size)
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
        val fromY = web.scrollY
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
        AppLog.log("返回", "按返回 從=" + fromUrl.takeLast(36) + " 退" + steps + "步到=" +
            (target ?: "").takeLast(30) + " 已存Y=" + savedY)
        for (delay in longArrayOf(500L, 1500L, 3000L)) {
            web.postDelayed({
                AppLog.log("返回", "現在=" + (web.url ?: "").takeLast(30) + " Y=" + web.scrollY +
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
        scanResults = VideoPositions()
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
            "if(a){a.click();return 'click';}" +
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

    fun navigateInput() {
        val normalized = BrowserAddress.navigateInput(addressInput)
        if (normalized == null) {
            Toast.makeText(context, "網址不正確，請輸入 http 或 https 網址", Toast.LENGTH_SHORT).show()
        } else navigate(normalized)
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
        spaNavigate(back)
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
        else if (ticks >= 2) currentWebView()?.evaluateJavascript(
            "window.scrollBy(0,innerHeight*2)", null)
        when {
            XImportCollector.done -> finishImport(run, false)
            XImportCollector.waitingForRequest && ticks == 15 -> {
                AppLog.log("收藏", "匯入：15 秒沒取得清單請求，重新開一次清單")
                spaNavigate("/home")
                host.postDelayed({ spaNavigate(path) }, 1_500L)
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
        host.postDelayed({ if (importRun[0] == run) spaNavigate(path) }, 1_500L)
        host.postDelayed({ importTick(run, 0, path) }, 1_000L)
    }

    LaunchedEffect(importRequest) {
        val path = importRequest ?: return@LaunchedEffect
        onImportHandled()
        startImport(path)
    }

    LaunchedEffect(openRequest) {
        val path = openRequest ?: return@LaunchedEffect
        onOpenHandled()
        if (path == RELOAD_REQUEST) currentWebView()?.reload()
        else if (tabs.isNotEmpty()) openMainPath(path)
    }

    DisposableEffect(context, host) {
        onDispose {
            webViews.values.toList().forEach { web ->
                (web.parent as? ViewGroup)?.removeView(web)
                web.stopLoading()
                web.destroy()
            }
            webViews.clear()
            host.removeAllViews()
        }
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
        // Keep the address bar in sync without clearing media on each gallery swipe.
        // updateUrl() and selectTab() already reset the scan for real navigation.
        addressInput = if (selected.url == BrowserAddress.BLANK_TAB) "" else selected.url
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
        var lastCornerDiag = ""
        var lastCornerDiagAt = 0L
        var fillWasOn = false
        var infoUrl = ""
        var infoBurst = 0
        while (visible) {
            // App in the background: no page scans (battery, and memory pressure there).
            if (!lifecycleOwner.lifecycle.currentState
                    .isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                delay(950L)
                continue
            }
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
                if (Av01BrowserLinks.isSiteLink(selected.url) &&
                    !Av01BrowserLinks.isVideoLink(selected.url)) {
                    browser.evaluateJavascript(AV01_TILE_SCAN) { result ->
                        if (activeId == checkedId) scanResults = decodeVideoPositions(result)
                    }
                } else scanResults = VideoPositions()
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
                    if (tick % 15 == 1 && (browserVideoFullscreen || selected.url.contains("/mediaviewer", ignoreCase = true))) {
                        browser.evaluateJavascript(X_LAYOUT_DIAG_SCRIPT) { raw ->
                            val line = "web=" + browser.width + "x" + browser.height +
                                " 區域=" + viewportWidth + "x" + viewportHeight +
                                " " + raw.take(1800)
                            if (line != lastLayoutDiag ||
                                System.currentTimeMillis() - lastLayoutDiagAt > 20_000) {
                                lastLayoutDiag = line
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
                scanResults = VideoPositions()
                videoElements = VisibleVideos()
            }
            delay(950L)
        }
    }

    // X in-place fullscreen may hide the top status bar, but must ALWAYS
    // retain Android's bottom Back/Home/Recents navigation buttons.
    // Do not alter the video DOM or the swipe carousel.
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
                    val avatar = nativeAvatar[nativeTab.id]
                    FavoriteStore.add(context, Favorite(
                        mediaId = entry.mediaId,
                        postUrl = nativeTab.url.replace(
                            Regex("/(?:mediaviewer|video/\\d+|photo/\\d+)/?$", RegexOption.IGNORE_CASE), ""),
                        handle = avatar?.first.orEmpty(),
                        avatar = avatar?.second.orEmpty(),
                        video = entry.stream.video, audio = entry.stream.audio,
                        fallbackVideo = entry.stream.fallbackVideo,
                        fallbackAudio = entry.stream.fallbackAudio,
                        addedAt = System.currentTimeMillis()
                    ))
                    // Preview picture: the video's poster on the page.
                    webViews[nativeTab.id]?.evaluateJavascript(
                        // Only a picture that belongs to THIS clip (the URL carries its media ID);
                        // the viewer page also holds the neighbouring cards.
                        "(function(id){var l=[];document.querySelectorAll('video[poster]').forEach(function(v){l.push(v.poster);});" +
                            "document.querySelectorAll('img[src*=\"video_thumb\"]').forEach(function(i){l.push(i.src);});" +
                            "for(var k=0;k<l.length;k++){if(l[k]&&l[k].indexOf(id)>=0)return l[k];}return '';})('" + entry.mediaId + "')"
                    ) { raw ->
                        val poster = raw?.trim('"')?.replace("\\/", "/").orEmpty()
                        if (poster.startsWith("http")) FavoriteStore.setThumb(context, entry.mediaId, poster)
                    }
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
                    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White.copy(alpha = .8f))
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
                                AppLog.log("原生播放", "開作者主頁 " + handle)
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
                            nativeTab.swipeDir = dir
                            if (followsList(nativeTab)) stepListVideo(nativeTab, dir)
                            else stepXFeed(nativeTab, dir)
                            pollNativeStream(nativeTab, dir = dir)
                        }
                    )
                    // Once this clip has started, get the next one ready.
                    LaunchedEffect(nativeEntry.pageUrl, selected.url) {
                        if (nativeEntry.pageUrl == nativeTab.url) {
                            delay(1_200L)
                            prepareNextClip(nativeTab, nativeEntry.pageUrl)
                        }
                    }
                }
            }
            importStatus?.let { status ->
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
                    TextButton(onClick = {
                        finishImport(importRun[0], true)
                    }) { Text("停止並儲存") }
                }
            }
            if (selected.url == BrowserAddress.BLANK_TAB) {
                Column(
                    Modifier.fillMaxSize().background(BrowserNavy)
                        .verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("開啟網站", style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold)
                    Text("從常用網站開始，或在上方輸入網址與搜尋文字。",
                        color = Color(0xFF8B98A5))
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Button(onClick = { navigate("https://x.com/") }) { Text("X") }
                        Button(onClick = { navigate(BrowserAddress.DEFAULT_SITE) }) { Text("AV01") }
                        OutlinedButton(onClick = { navigate("https://www.google.com/") }) {
                            Text("Google")
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("我的書籤", style = MaterialTheme.typography.titleMedium)
                        // Opens X's own bookmarks timeline (needs the user to be
                        // logged in to X in this browser).
                        OutlinedButton(onClick = { navigate("https://x.com/i/bookmarks") }) {
                            Icon(Icons.Default.Bookmark, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("X 收藏")
                        }
                    }
                    bookmarks.take(12).forEach { bookmark ->
                        Card(
                            onClick = { navigate(bookmark.url) },
                            colors = CardDefaults.cardColors(containerColor = BrowserPanel)
                        ) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text(bookmark.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(bookmark.url, color = Color(0xFF8B98A5),
                                    maxLines = 1, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            // Existing AV01 direct video badges remain intact, but there is no
            // injection into site DOM and all other websites are untouched.
            if (visible && Av01BrowserLinks.isSiteLink(selected.url) &&
                !Av01BrowserLinks.isVideoLink(selected.url) && viewportWidth > 0
            ) {
                val scale = viewportWidth.toFloat() / scanResults.width
                val width = with(density) { 36.dp.roundToPx() }
                val height = with(density) { 34.dp.roundToPx() }
                val margin = with(density) { 4.dp.roundToPx() }
                scanResults.tiles.forEach { tile ->
                    val x = (tile.right * scale - width - margin).roundToInt()
                        .coerceIn(0, (viewportWidth - width).coerceAtLeast(0))
                    val y = (tile.top * scale + margin).roundToInt()
                    if (y >= 0 && y + height < viewportHeight) {
                        Box(
                            Modifier.offset { IntOffset(x, y) }
                                .size(width = 36.dp, height = 34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xEA1D9BF0))
                                .alpha(downloadButtonOpacityPercent.coerceIn(10, 100) / 100f)
                                .clickable { currentDownload(tile.url) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Download,
                                contentDescription = "下載影片",
                                tint = BrowserNavy, modifier = Modifier.size(21.dp)
                            )
                        }
                    }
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
            // viewer/post, AV01 detail page or directly opened media URL.
            // Do not draw downloads over the X home/profile/search feed.
            val direct = selected.url
            val directDownload = Av01BrowserLinks.isVideoLink(direct) ||
                (BrowserAddress.isWebUrl(direct) &&
                    direct.substringBefore('?').let {
                        it.endsWith(".mp4", true) || it.endsWith(".m3u8", true)
                    })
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

    if (showTabs) {
        ModalBottomSheet(
            onDismissRequest = { showTabs = false },
            containerColor = BrowserPanel
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "分頁 (" + tabs.size + ")",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Button(onClick = {
                        addTab()?.let { showTabs = false }
                    }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(5.dp))
                        Text("新增")
                    }
                }
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 490.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    items(tabs, key = { it.id }) { tab ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (activeId == tab.id) Color(0xFF2F3336)
                                    else Color(0xFF2F3336)
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                Modifier.weight(1f).clickable {
                                    selectTab(tab)
                                    showTabs = false
                                }.padding(13.dp)
                            ) {
                                Text(
                                    tab.title.ifBlank { BrowserAddress.displayName(tab.url) },
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    tab.url,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF8B98A5),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { closeTab(tab.id) }) {
                                Icon(Icons.Default.Close, "關閉分頁")
                            }
                        }
                    }
                }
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

    if (selectedSheet != null) {
        ModalBottomSheet(
            onDismissRequest = { selectedSheet = null },
            containerColor = BrowserPanel
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 17.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (selectedSheet == BrowserLibrary.BOOKMARKS) "我的書籤" else "瀏覽紀錄",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f)
                    )
                    if (selectedSheet == BrowserLibrary.HISTORY && history.isNotEmpty()) {
                        TextButton(onClick = {
                            BrowserStore.clearHistory(context)
                            history = emptyList()
                        }) { Text("清除全部紀錄") }
                    }
                }
                OutlinedTextField(
                    value = sheetSearch, onValueChange = { sheetSearch = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("搜尋網站名稱或網址") },
                    singleLine = true
                )
                val term = sheetSearch.trim()
                if (selectedSheet == BrowserLibrary.BOOKMARKS) {
                    val categories = listOf("全部") +
                        bookmarks.map { it.category }.distinct().sorted()
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        categories.forEach { category ->
                            FilterChip(
                                selected = bookmarkCategory == category,
                                onClick = { bookmarkCategory = category },
                                label = { Text(category) }
                            )
                        }
                    }
                    TextButton(
                        onClick = { bookmarkSortByName = !bookmarkSortByName }
                    ) {
                        Text(if (bookmarkSortByName) "排序：名稱 ↑" else "排序：最近加入 ↓")
                    }
                    val filtered = bookmarks.filter {
                        (bookmarkCategory == "全部" || it.category == bookmarkCategory) &&
                            (term.isEmpty() || it.title.contains(term, true) ||
                                it.url.contains(term, true) || it.category.contains(term, true))
                    }
                    val matches = if (bookmarkSortByName)
                        filtered.sortedBy { it.title.lowercase() }
                    else filtered.sortedByDescending { it.createdAt }
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 450.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        items(matches, key = { it.url }) { bookmark ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF2F3336)),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    Modifier.weight(1f).clickable {
                                        selectedSheet = null
                                        navigate(bookmark.url)
                                    }.padding(13.dp)
                                ) {
                                    Text(bookmark.title, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                    Text(bookmark.category + " · " + bookmark.url,
                                        color = Color(0xFF8B98A5),
                                        maxLines = 1, style = MaterialTheme.typography.bodySmall)
                                }
                                IconButton(onClick = {
                                    editingBookmark = bookmark
                                    editTitle = bookmark.title
                                    editCategory = bookmark.category
                                }) { Icon(Icons.Default.Edit, "編輯書籤名稱及分類") }
                                IconButton(onClick = {
                                    BrowserStore.toggleBookmark(context, bookmark.url, bookmark.title)
                                    bookmarks = BrowserStore.bookmarks(context)
                                }) { Icon(Icons.Default.Delete, "刪除書籤") }
                            }
                        }
                    }
                } else {
                    val matches = history.filter { term.isEmpty() ||
                        it.title.contains(term, true) || it.url.contains(term, true) }
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 450.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        items(matches, key = { it.url }) { visit ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF2F3336)),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    Modifier.weight(1f).clickable {
                                        selectedSheet = null
                                        navigate(visit.url)
                                    }.padding(13.dp)
                                ) {
                                    Text(visit.title.ifBlank { BrowserAddress.displayName(visit.url) },
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(visit.url, color = Color(0xFF8B98A5),
                                        maxLines = 1, style = MaterialTheme.typography.bodySmall)
                                }
                                IconButton(onClick = {
                                    BrowserStore.removeHistory(context, visit.url)
                                    history = BrowserStore.history(context)
                                }) { Icon(Icons.Default.Delete, "刪除這筆紀錄") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (editingBookmark != null) {
        AlertDialog(
            onDismissRequest = { editingBookmark = null },
            title = { Text("編輯書籤") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editTitle, onValueChange = { editTitle = it },
                        label = { Text("名稱") }, singleLine = true
                    )
                    OutlinedTextField(
                        value = editCategory, onValueChange = { editCategory = it },
                        label = { Text("分類，例如：影片、社群、常用") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    editingBookmark?.let { bookmark ->
                        BrowserStore.updateBookmark(
                            context, bookmark.url, editTitle, editCategory
                        )
                    }
                    bookmarks = BrowserStore.bookmarks(context)
                    editingBookmark = null
                }) { Text("儲存") }
            },
            dismissButton = {
                TextButton(onClick = { editingBookmark = null }) { Text("取消") }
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
