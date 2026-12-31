package com.jimmy.mydownload

import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/** A stream picked from what X's own page player requested. */
data class NativeXStream(
    val video: String,
    val audio: String? = null,
    /** Used when the first choice never shows a picture (e.g. a 4K / odd master playlist). */
    val fallbackVideo: String? = null,
    val fallbackAudio: String? = null
)

/** The stream found for one viewer page, and the X media ID it belongs to. */
data class NativeEntry(val pageUrl: String, val stream: NativeXStream, val mediaId: String)

private val PlayerAccent = Color(0xFF1D9BF0)

/**
 * One disk cache shared by every native player: going back to a clip (上一則 / Back from a
 * profile) replays the already-downloaded segments instantly instead of fetching them again.
 */
@OptIn(UnstableApi::class)
internal object NativePlayerCache {
    @Volatile private var cache: SimpleCache? = null
    fun get(context: android.content.Context): SimpleCache? = cache ?: synchronized(this) {
        cache ?: runCatching {
            SimpleCache(
                java.io.File(context.applicationContext.cacheDir, "native_player"),
                LeastRecentlyUsedCacheEvictor(300L * 1024 * 1024),
                StandaloneDatabaseProvider(context.applicationContext)
            )
        }.onFailure { AppLog.log("原生播放", "快取無法使用 " + (it.message ?: "")) }
            .getOrNull().also { cache = it }
    }
}

/** Sleeps, without waking up in between, while the app is in the background. */
internal suspend fun Lifecycle.untilStarted() {
    if (!currentState.isAtLeast(Lifecycle.State.STARTED))
        currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
}

/** Where each clip was left this session (by stream URL), to continue from there. */
internal object NativeResume {
    private val positions = android.util.LruCache<String, Long>(300)
    fun get(url: String): Long = positions.get(url) ?: 0L
    fun put(url: String, position: Long, duration: Long) {
        if (url.isBlank()) return
        val at = worth(position, duration)
        if (at == 0L) positions.remove(url) else positions.put(url, at)
    }
    /** 0: not worth resuming (the first seconds, or a clip that was (almost) finished). */
    fun worth(position: Long, duration: Long): Long =
        if (position < 3_000L || (duration > 0L && position > duration - 4_000L)) 0L else position
}

/**
 * Runs blocking [work]; [stop] is called the moment the caller is cancelled. (A job's
 * invokeOnCompletion comes only after the blocking call has returned by itself.)
 */
internal suspend fun runCancellable(stop: () -> Unit, work: () -> Unit) =
    kotlinx.coroutines.coroutineScope {
        val job = launch(kotlinx.coroutines.Dispatchers.IO) { work() }
        try {
            job.join()
        } catch (e: kotlinx.coroutines.CancellationException) {
            stop()
            throw e
        }
    }

/** Downloads the first part of upcoming clips into [NativePlayerCache] (mp4 only). */
@OptIn(UnstableApi::class)
internal object NativePrefetch {
    private val done = java.util.Collections.synchronizedSet(HashSet<String>())
    suspend fun run(context: android.content.Context, urls: List<String>, userAgent: String) {
        val cache = NativePlayerCache.get(context) ?: return
        for (url in urls) {
            if (!url.startsWith("https://", true) || !url.substringBefore('?').endsWith(".mp4", true)) continue
            if (!done.add(url)) continue
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
                    .setDefaultRequestProperties(mapOf("Referer" to "https://x.com/", "Origin" to "https://x.com"))
                if (userAgent.isNotBlank()) http.setUserAgent(userAgent)
                val source = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(http)
                    .createDataSource()
                val spec = androidx.media3.datasource.DataSpec.Builder()
                    .setUri(android.net.Uri.parse(url)).setLength(1_500_000L).build()
                val writer = androidx.media3.datasource.cache.CacheWriter(source, spec, null, null)
                runCancellable({ writer.cancel() }) {
                    try {
                        writer.cache()
                    } catch (e: Exception) {
                        done.remove(url)
                    }
                }
            }
        }
    }
}

/** Gesture / timeline math, the same as the My Player project's PlayerMath. */
internal object NativePlayerMath {
    fun durationLabel(milliseconds: Long): String {
        val seconds = milliseconds.coerceAtLeast(0) / 1000
        return if (seconds >= 3600)
            "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
        else "%02d:%02d".format(seconds / 60, seconds % 60)
    }
    fun seek(base: Long, deltaPx: Float, duration: Long): Long {
        if (duration <= 0) return base.coerceAtLeast(0)
        return (base + (deltaPx * 65f).toLong()).coerceIn(0, duration)
    }
    fun centerTap(x: Float, y: Float, width: Float, height: Float): Boolean =
        width > 0 && height > 0 && x in (width * .25f)..(width * .75f) &&
            y in (height * .28f)..(height * .64f)
    /** Wait before trying a stream again: 4, 8, 16, then every 30 seconds. */
    fun networkRetryMs(tries: Int): Long = (4_000L shl tries.coerceIn(0, 3)).coerceAtMost(30_000L)

    /** The trouble is over: the clip was ready since the last error, and that a minute ago. */
    fun recovered(readyAt: Long, lastErrorAt: Long, now: Long): Boolean =
        readyAt > lastErrorAt && now - readyAt > 60_000L

    /** -1 = rewind (left 30%), +1 = forward (right 30%), 0 = centre. */
    fun doubleTapSeekSide(x: Float, width: Float): Int = when {
        !x.isFinite() || !width.isFinite() || width <= 0f || x < 0f || x > width -> 0
        x < width * .30f -> -1
        x >= width * .70f -> 1
        else -> 0
    }
    fun doubleTapSeekPosition(currentMs: Long, side: Int, durationMs: Long): Long {
        val target = (currentMs.coerceAtLeast(0L) + side.coerceIn(-1, 1) * 10_000L)
            .coerceAtLeast(0L)
        return if (durationMs > 0L) target.coerceAtMost(durationMs) else target
    }
}

private const val SLOW_NETWORK = "網路較慢，載入中…"
private const val NO_NETWORK = "網路中斷，恢復後會自動接著播"

/**
 * Plays the viewer tab's X clip with the My Player viewer (Media3) on top of the X page,
 * which stays loaded underneath (muted / paused) for likes, bookmarks and the list order.
 *
 * My Player gestures: tap wakes the timeline, centre tap play/pause, double tap on the
 * left/right 30% = -/+10s, horizontal drag = scrub, vertical swipe = previous/next clip,
 * two fingers = zoom/pan, double tap in the middle while zoomed = reset (side double
 * taps still seek ±10s and keep the zoom). Controls hide after 3s.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativeXPlayer(
    stream: NativeXStream,
    userAgent: String,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    timelineLift: Int = 0,
    timelineThickness: Int = 4,
    liked: Boolean? = null,
    bookmarked: Boolean? = null,
    /** The app's own favourite ("我的收藏"); null hides the button. */
    favorite: Boolean? = null,
    onFavorite: () -> Unit = {},
    onLike: () -> Unit = {},
    onBookmark: () -> Unit = {},
    avatarUrl: String? = null,
    onAvatar: () -> Unit = {},
    /** False: there is nothing that way, stay on this clip. */
    onSwipe: (Int) -> Boolean,
    onFailed: () -> Unit = {},
    /** Clips the user will likely swipe to next: their first MB are fetched ahead of time. */
    prefetch: List<String> = emptyList(),
    /** X's page is loaded underneath; a clip starting there can take the sound away. */
    pageBehind: Boolean = false,
    /** Counts swipes that turned out to lead nowhere: this clip comes back at once. */
    deadEnds: Int = 0,
    /** Where the clip stands (0: nothing to resume); true = write it down now. */
    onPosition: (NativeXStream, Long, Boolean) -> Unit = { _, _, _ -> },
    /** A tap or a scrub on the clip: the user wants this one, not the one still loading. True: that ended a swipe. */
    onStay: () -> Boolean = { false },
    /** While [loading]: why nothing comes; shown instead of the spinner, a tap calls [onRetry]. */
    problem: String = "",
    onRetry: () -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val isLandscape = LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val swipe by rememberUpdatedState(onSwipe)
    val stay by rememberUpdatedState(onStay)
    val retryClip by rememberUpdatedState(onRetry)
    val stuck by rememberUpdatedState(if (loading) problem else "")
    val haptic = LocalHapticFeedback.current
    val currentStream by rememberUpdatedState(stream)
    val isLoading by rememberUpdatedState(loading)
    // Swipe feel: the picture follows the finger, slides out on a switch and the next
    // clip fades in (the old clip's frame is never shown while the next one is found).
    val dragY = remember { Animatable(0f) }
    val videoAlpha = remember { Animatable(1f) }
    val failed by rememberUpdatedState(onFailed)
    val player = remember {
        // Start as soon as ~0.6s is buffered (default waits 2.5s) -> clips appear faster
        // after a swipe; after a stall resume at 1.5s instead of 5s.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 600, 1_500)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(context).setLoadControl(loadControl)
            .build().apply {
            applySound(DownloadSettings.playerMuted(context))
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
        }
    }

    // Shown on the player itself; the app never falls back to X's web page.
    var errorText by remember { mutableStateOf("") }
    /** The clip cannot go on for now: more of it has to come first. */
    var needsData by remember { mutableStateOf(false) }
    // Counts rendered first frames; the black-screen watchdog compares against it.
    var frames by remember { mutableIntStateOf(0) }
    var muted by remember { mutableStateOf(DownloadSettings.playerMuted(context)) }
    val clipStartedAt = remember { longArrayOf(0L) }
    val soundTakenBack = remember { intArrayOf(0) }
    val swipeBack = remember { arrayOfNulls<Job>(1) }
    val playedBeforeSwipe = remember { booleanArrayOf(false) }
    val coversPage by rememberUpdatedState(pageBehind)
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            private var retries = 0
            private var lastErrorAt = 0L
            private var readyAt = 0L
            private var waiting: Job? = null
            private var waits = 0
            private var failing: NativeXStream? = null

            /** A longer drop (tunnel, lift): go on by itself once there is a network again. */
            private fun waitForNetwork() {
                waiting?.cancel()
                val clip = currentStream
                // "Online" without a way out (a Wi-Fi with a login page): ask less and less often.
                val pause = NativePlayerMath.networkRetryMs(waits++)
                waiting = scope.launch {
                    var waited = 0L
                    while (isActive) {
                        delay(1_000L)
                        waited += 1_000L
                        lifecycleOwner.lifecycle.untilStarted()
                        if (player.playerError == null || currentStream != clip || isLoading) return@launch
                        // The network was really gone: go on as soon as it is back.
                        if (!isOnline(context)) { waited = pause; waits = 0; continue }
                        if (waited < pause) continue
                        AppLog.log("原生播放", "網路中斷後再試一次")
                        // Failing again starts this anew.
                        player.prepare()
                        return@launch
                    }
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                AppLog.log("原生播放", "錯誤 " + error.errorCodeName + " " + (error.message ?: ""))
                val network = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                val now = android.os.SystemClock.elapsedRealtime()
                // Not by the time since the last error: one try on a dead connection takes long.
                if (failing != currentStream || NativePlayerMath.recovered(readyAt, lastErrorAt, now)) {
                    failing = currentStream; retries = 0; waits = 0
                }
                lastErrorAt = now
                // A short network drop (Wi-Fi <-> mobile): pick up where it stopped.
                if (network && retries < 4) {
                    retries++
                    scope.launch {
                        delay(800L * retries)
                        // null: another clip was started meanwhile.
                        if (player.playerError != null) player.prepare()
                    }
                    return
                }
                if (network) waitForNetwork()
                errorText = if (network) NO_NETWORK else "這支影片無法播放，上下滑換下一支"
                failed()
            }
            // X's page, still loading underneath, may start its own copy of the clip with
            // sound before it is silenced; that is not another app: carry on.
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady || reason != Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) return
                val early = android.os.SystemClock.elapsedRealtime() - clipStartedAt[0] < 12_000L
                val again = coversPage && early && soundTakenBack[0] < 2
                AppLog.log("原生播放", "聲音被其他播放取走" + (if (again) "（網頁），繼續播放" else "，暫停"))
                if (!again) return
                soundTakenBack[0]++
                val clip = currentStream
                scope.launch {
                    delay(400L)
                    if (currentStream === clip && !isLoading && !player.playWhenReady &&
                        lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) player.play()
                }
            }
            // A picture arrived (e.g. slow network, or the fallback worked): no error to show.
            override fun onPlaybackStateChanged(playbackState: Int) {
                needsData = player.mediaItemCount > 0 &&
                    (playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE)
                if (playbackState == Player.STATE_READY && readyAt <= lastErrorAt)
                    readyAt = android.os.SystemClock.elapsedRealtime()
                if (playbackState == Player.STATE_READY &&
                    (errorText == SLOW_NETWORK || errorText == NO_NETWORK)) errorText = ""
            }
            override fun onRenderedFirstFrame() { frames++; errorText = "" }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width > 0) {
                    AppLog.log("原生播放", "畫面 " + videoSize.width + "x" + videoSize.height +
                        " " + (player.videoFormat?.sampleMimeType ?: ""))
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    val reportPosition by rememberUpdatedState(onPosition)
    fun report(clip: NativeXStream, save: Boolean) {
        // Between two clips the player may still hold the other one.
        val loaded = player.currentMediaItem?.localConfiguration?.uri?.toString() ?: return
        if (loaded == clip.video || loaded == clip.fallbackVideo)
            reportPosition(clip, NativeResume.worth(player.currentPosition, player.duration), save)
    }
    // Remember where this clip was left (used when coming back to it).
    DisposableEffect(player, stream) {
        onDispose {
            report(stream, true)
            NativeResume.put(stream.video, player.currentPosition, player.duration)
        }
    }
    // Fetch the start of the likely next clips into the cache, after this one is showing.
    LaunchedEffect(prefetch, frames > 0) {
        if (frames <= 0) return@LaunchedEffect
        delay(1_200L)
        NativePrefetch.run(context, prefetch.take(2), userAgent)
    }
    DisposableEffect(player, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                player.pause()
                // Android may end the app from here on.
                report(currentStream, true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var zoom by remember(stream) { mutableFloatStateOf(1f) }
    var translation by remember(stream) { mutableStateOf(Offset.Zero) }
    var currentMs by remember(stream) { mutableLongStateOf(0L) }
    var durationMs by remember(stream) { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(true) }
    // Keep the screen on while a clip plays (it used to dim during long videos).
    val hostView = androidx.compose.ui.platform.LocalView.current
    val keepOn = playing && errorText.isEmpty()
    DisposableEffect(hostView, keepOn) {
        hostView.keepScreenOn = keepOn
        onDispose { hostView.keepScreenOn = false }
    }
    var controlsVisible by remember(stream) { mutableStateOf(true) }
    var interaction by remember(stream) { mutableIntStateOf(0) }
    var switchHint by remember { mutableStateOf<Int?>(null) }
    var seekHint by remember { mutableStateOf("") }
    var lastTapTime by remember(stream) { mutableLongStateOf(-1L) }
    var lastTapPoint by remember(stream) { mutableStateOf(Offset.Zero) }
    var lastTapSide by remember(stream) { mutableIntStateOf(0) }
    var pendingTap by remember(stream) { mutableStateOf<Job?>(null) }
    val scrubber = remember(player, stream) { NativeScrubber(player) }
    // The avatar's gesture block is created once: always call the latest callback.
    val openAvatar by rememberUpdatedState(onAvatar)

    fun showControls() { controlsVisible = true; interaction++ }
    fun togglePlayback() {
        if (player.playerError != null) {
            errorText = ""
            player.prepare()
            player.play()
        } else if (player.playWhenReady) player.pause() else {
            if (player.duration > 0 && player.currentPosition >= player.duration - 250)
                player.seekTo(0)
            player.play()
        }
        showControls()
    }

    // While the next clip is still being found, never (re)start the previous clip's stream:
    // returning from a profile used to play a bit of the OLD clip first.
    LaunchedEffect(stream, loading) {
        if (loading) {
            player.pause()
            return@LaunchedEffect
        }
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(
                mapOf("Referer" to "https://x.com/", "Origin" to "https://x.com")
            )
        if (userAgent.isNotBlank()) http.setUserAgent(userAgent)
        val cache = NativePlayerCache.get(context)
        val factory: androidx.media3.datasource.DataSource.Factory = if (cache != null)
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(http)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        else http
        // Downloaded videos (content:// / file://) are read directly, not cached.
        val local = androidx.media3.datasource.DefaultDataSource.Factory(context, http)
        fun source(url: String): MediaSource {
            val item = MediaItem.fromUri(url)
            if (!url.startsWith("http", ignoreCase = true))
                return ProgressiveMediaSource.Factory(local).createMediaSource(item)
            return if (url.substringBefore('?').endsWith(".m3u8", ignoreCase = true))
                HlsMediaSource.Factory(factory).createMediaSource(item)
            else ProgressiveMediaSource.Factory(factory).createMediaSource(item)
        }
        // Never start (or judge "no picture") while the app is in the background.
        suspend fun untilOnScreen(): Boolean {
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return false
            lifecycleOwner.lifecycle.untilStarted()
            return true
        }
        fun start(video: String, audio: String?) {
            player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.DEFAULT)
            val media = audio?.let { MergingMediaSource(source(video), source(it)) } ?: source(video)
            // Back to a clip watched earlier in this session: continue where it was left.
            val resume = NativeResume.get(video)
            if (resume > 0L) {
                player.setMediaSource(media, resume)
                AppLog.log("原生播放", "從 " + NativePlayerMath.durationLabel(resume) + " 繼續")
            } else player.setMediaSource(media)
            player.prepare()
            player.play()
            AppLog.log(
                "原生播放",
                "開始 " + AppLog.maskNames(video.substringBefore('?')).takeLast(60) + (if (audio != null) " +音訊" else "")
            )
        }
        errorText = ""
        val framesAtStart = frames
        untilOnScreen()
        clipStartedAt[0] = android.os.SystemClock.elapsedRealtime()
        soundTakenBack[0] = 0
        start(stream.video, stream.audio)
        // Black-screen watchdog: no picture after a few seconds -> the single-quality
        // variant (+ audio); still nothing -> back to X's own page player.
        delay(4_500L)
        if (untilOnScreen()) delay(2_000L)
        if (frames != framesAtStart) return@LaunchedEffect
        val fallback = stream.fallbackVideo
        if (fallback != null && fallback != stream.video) {
            AppLog.log("原生播放", "4.5 秒沒有畫面（狀態=" + player.playbackState + "），改用單一畫質")
            val before = frames
            start(fallback, stream.fallbackAudio)
            delay(6_000L)
            if (untilOnScreen()) delay(2_000L)
            if (frames != before) return@LaunchedEffect
        }
        // Only slow, not broken: say so and wait for the picture.
        val soFar = frames
        // Ready for some seconds and still no picture: that is a broken one.
        var ready = 0
        while (ready < 9) {
            lifecycleOwner.lifecycle.untilStarted()
            if (frames != soFar) return@LaunchedEffect
            // Between two tries there is an error for a moment; one that stays has its own text.
            if (errorText == NO_NETWORK) ready = 0
            else if (player.playerError != null && errorText.isNotEmpty() && errorText != SLOW_NETWORK)
                return@LaunchedEffect
            else if (player.playbackState == Player.STATE_READY) ready++
            else { ready = 0; errorText = SLOW_NETWORK }
            delay(300L)
        }
        AppLog.log("原生播放", "仍沒有畫面（狀態=" + player.playbackState + "）")
        errorText = "這支影片沒有畫面，上下滑換下一支"
        failed()
    }
    LaunchedEffect(stream, loading) {
        if (!loading) {
            dragY.snapTo(0f)
            videoAlpha.animateTo(1f, tween(180))
        }
    }
    LaunchedEffect(player, stream) {
        var savedAt = android.os.SystemClock.elapsedRealtime()
        while (isActive) {
            lifecycleOwner.lifecycle.untilStarted()
            // While scrubbing, the finger decides the shown time, not the lagging player.
            if (!scrubber.active) currentMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.takeIf { it > 0L } ?: 0L
            playing = player.playWhenReady
            val now = android.os.SystemClock.elapsedRealtime()
            val save = playing && now - savedAt > 15_000L
            if (save) savedAt = now
            report(stream, save)
            // Smooth timeline while it is on screen; cheap when hidden.
            delay(if (controlsVisible) 100L else 400L)
        }
    }
    LaunchedEffect(stream, controlsVisible, interaction) {
        if (controlsVisible) {
            delay(3_000L)
            controlsVisible = false
        }
    }
    fun returnToClip() {
        scope.launch { videoAlpha.animateTo(1f, tween(180)) }
        scope.launch { dragY.animateTo(0f, tween(180)) }
        if (playedBeforeSwipe[0] && lifecycleOwner.lifecycle.currentState
                .isAtLeast(Lifecycle.State.RESUMED)) player.play()
    }
    LaunchedEffect(deadEnds) {
        if (deadEnds > 0 && !isLoading && swipeBack[0]?.isActive == true) {
            swipeBack[0]?.cancel()
            returnToClip()
        }
    }
    // Stuck for a second (slow network, or trying again after a drop): show that it is loading.
    val stalled = needsData && playing && !loading && errorText.isEmpty()
    var showStalled by remember { mutableStateOf(false) }
    LaunchedEffect(stalled) {
        if (stalled) delay(1_000L)
        showStalled = stalled
    }
    LaunchedEffect(switchHint) {
        if (switchHint != null) { delay(520); switchHint = null }
    }
    LaunchedEffect(seekHint) {
        if (seekHint.isNotEmpty()) { delay(600); seekHint = "" }
    }

    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.view_native_player, null, false)
                    as PlayerView).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    this.player = player
                }
            },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom; scaleY = zoom
                translationX = translation.x; translationY = translation.y + dragY.value
                alpha = videoAlpha.value
            }
        )
        // One finger vertical: next/previous clip (also when zoomed). Horizontal: scrub.
        // Two fingers: zoom and move the zoomed picture.
        Box(Modifier.fillMaxSize().pointerInput(stream) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var dx = 0f
                var dy = 0f
                var transformed = false
                var origin: Long? = null
                var wasSeek = false
                do {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    when {
                        pressed.size >= 2 -> {
                            transformed = true
                            val a = pressed[0]; val b = pressed[1]
                            val before = (a.previousPosition - b.previousPosition).getDistance()
                            val after = (a.position - b.position).getDistance()
                            if (before > 1f && after > 1f) zoom = (zoom * after / before).coerceIn(1f, 5f)
                            val previousCenter = (a.previousPosition + b.previousPosition) / 2f
                            val newCenter = (a.position + b.position) / 2f
                            translation = boundedPan(translation + newCenter - previousCenter,
                                zoom, size.width.toFloat(), size.height.toFloat())
                            if (zoom <= 1.01f) translation = Offset.Zero
                            event.changes.forEach { it.consume() }
                        }
                        pressed.size == 1 -> {
                            val pointer = pressed[0]
                            val delta = pointer.position - pointer.previousPosition
                            if (!transformed) { dx += delta.x; dy += delta.y }
                            val threshold = with(density) { 18.dp.toPx() }
                            if (!transformed &&
                                (wasSeek || (abs(dx) > threshold && abs(dx) > abs(dy) * 1.15f))) {
                                if (!wasSeek) showControls()
                                wasSeek = true
                                val start = origin ?: player.currentPosition
                                origin = start
                                val target = NativePlayerMath.seek(start, dx, durationMs)
                                scrubber.move(target)
                                currentMs = target
                                pointer.consume()
                            } else if (!transformed &&
                                abs(dy) > threshold && abs(dy) > abs(dx) * 1.2f) {
                                // One finger always changes clips, zoomed or not; moving a
                                // zoomed picture is done with two fingers.
                                val follow = dy * .55f
                                scope.launch { dragY.snapTo(follow) }
                                pointer.consume()
                            }
                        }
                    }
                } while (event.changes.any { it.pressed })
                scrubber.end()

                val tapLimit = with(density) { 10.dp.toPx() }
                val verticalLimit = with(density) { 85.dp.toPx() }
                val isTap = !transformed && !wasSeek && abs(dx) < tapLimit && abs(dy) < tapLimit
                var switched = false
                val cancelled = (isTap || wasSeek) && stay()
                if (!transformed && !wasSeek &&
                    abs(dy) > verticalLimit && abs(dy) > abs(dx) * 1.2f) {
                    pendingTap?.cancel(); pendingTap = null; lastTapTime = -1
                    val direction = if (dy < 0) 1 else -1
                    // A second swipe while the first one is still pending: keep what it noted.
                    if (swipeBack[0]?.isActive != true) playedBeforeSwipe[0] = player.playWhenReady
                    val before = currentStream
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    // Nothing that way: the clip plays on and springs back.
                    switched = swipe(direction)
                    if (switched) {
                        player.pause()
                        switchHint = direction
                    }
                    val height = size.height.toFloat()
                    if (switched) swipeBack[0]?.cancel()
                    if (switched) swipeBack[0] = scope.launch {
                        launch { videoAlpha.animateTo(0f, tween(160)) }
                        dragY.animateTo(-direction * height * .35f, tween(160))
                        // Nothing came (end of list...): bring the current clip back.
                        delay(2_500L)
                        if (currentStream === before && !isLoading) returnToClip()
                    }
                } else if (isTap && cancelled) {
                    // This tap only ended the swipe; it is not a pause as well.
                    pendingTap?.cancel(); pendingTap = null
                    lastTapTime = -1; lastTapSide = 0
                    showControls()
                } else if (isTap && stuck.isNotEmpty()) {
                    retryClip()
                } else if (isTap) {
                    val side = NativePlayerMath.doubleTapSeekSide(down.position.x, size.width.toFloat())
                    // Play / pause only for a tap in the screen's centre box (middle half across,
                    // 28%-64% down): taps near the timeline, the top or the edges only show controls.
                    val central = NativePlayerMath.centerTap(
                        down.position.x, down.position.y, size.width.toFloat(), size.height.toFloat())
                    fun singleTap() { if (central) togglePlayback() else showControls() }
                    val now = down.uptimeMillis
                    val doubleTap = lastTapTime >= 0 && now - lastTapTime in 0L..330L &&
                        (down.position - lastTapPoint).getDistance() <= with(density) { 48.dp.toPx() }
                    // Double tap on the left / right side seeks ±10s and KEEPS the zoom;
                    // a double tap elsewhere while zoomed resets the zoom.
                    if (doubleTap && zoom > 1.01f && !(side != 0 && side == lastTapSide)) {
                        pendingTap?.cancel(); pendingTap = null
                        lastTapTime = -1; lastTapSide = 0
                        zoom = 1f; translation = Offset.Zero; showControls()
                    } else if (doubleTap && side != 0 && side == lastTapSide) {
                        pendingTap?.cancel(); pendingTap = null
                        lastTapTime = -1; lastTapSide = 0
                        val target = NativePlayerMath.doubleTapSeekPosition(
                            player.currentPosition, side, durationMs)
                        player.seekTo(target)
                        currentMs = target
                        seekHint = if (side < 0) "↶ 10" else "10 ↷"
                        showControls()
                    } else if (zoom > 1.01f) {
                        pendingTap?.cancel()
                        lastTapTime = now; lastTapPoint = down.position; lastTapSide = side
                        pendingTap = scope.launch {
                            delay(310)
                            singleTap()
                            lastTapTime = -1; lastTapSide = 0; pendingTap = null
                        }
                    } else if (side != 0) {
                        // Left / right 30%: a single tap only shows the controls, never pauses;
                        // a second tap there seeks ±10s. Play / pause is the middle area only.
                        pendingTap?.cancel(); pendingTap = null
                        lastTapTime = now; lastTapPoint = down.position; lastTapSide = side
                        showControls()
                    } else {
                        pendingTap?.cancel(); pendingTap = null
                        lastTapTime = -1; lastTapSide = 0; singleTap()
                    }
                } else {
                    pendingTap?.cancel(); pendingTap = null
                    lastTapTime = -1; lastTapSide = 0
                }
                // A vertical drag that did not switch: spring back.
                if (!switched && dragY.targetValue != 0f) {
                    scope.launch { dragY.animateTo(0f, tween(160)) }
                }
            }
        })
        switchHint?.let { direction ->
            Box(Modifier.align(Alignment.Center)
                .background(Color.Black.copy(alpha = .32f), CircleShape)
                .padding(7.dp), contentAlignment = Alignment.Center) {
                Icon(
                    if (direction > 0) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    if (direction > 0) "下一則" else "上一則",
                    tint = Color.White.copy(alpha = .87f),
                    modifier = Modifier.size(32.dp)
                )
            }
        }
        if (errorText.isNotEmpty() && !loading) {
            Text(
                errorText, color = Color.White,
                modifier = Modifier.align(Alignment.Center)
                    .background(Color(0x99000000), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
        if (loading && problem.isNotEmpty()) {
            Text(
                problem, color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.align(Alignment.Center)
                    .background(Color(0x99000000), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            )
        } else if (loading || (stalled && showStalled)) {
            CircularProgressIndicator(
                color = Color.White.copy(alpha = .8f),
                modifier = Modifier.align(Alignment.Center).size(42.dp)
            )
        }
        // The author's avatar, as on X's viewer: tap opens the author's profile.
        if (avatarUrl != null) {
            val avatarBottom by animateDpAsState(
                (if (controlsVisible) 128 else 40).dp + timelineLift.dp, label = "avatar")
            Box(
                Modifier.align(Alignment.BottomStart)
                    .padding(start = 14.dp, bottom = avatarBottom)
                    .size(46.dp)
                    .background(Color(0x55000000), CircleShape)
                    .pointerInput(Unit) { detectTapGestures(onTap = { openAvatar() }) },
                contentAlignment = Alignment.Center
            ) {
                RemoteAvatar(avatarUrl, Modifier.size(44.dp))
            }
        }
        // X's Like / Bookmark for the clip on screen (tapped on the page underneath).
        // Landscape: higher and away from the right edge, where Android's own
        // Back/Home/Recents buttons appear.
        Column(
            Modifier.align(if (isLandscape) androidx.compose.ui.BiasAlignment(1f, -0.55f) else Alignment.CenterEnd)
                .padding(end = if (isLandscape) 52.dp else 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (favorite != null) {
                IconButton(
                    onClick = onFavorite,
                    modifier = Modifier.background(Color(0x55000000), CircleShape)
                ) {
                    Icon(
                        if (favorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = if (favorite) "移出我的收藏" else "加入我的收藏",
                        tint = if (favorite) Color(0xFFFFC83D) else Color.White
                    )
                }
                Spacer(Modifier.height(14.dp))
            }
            if (liked != null) {
                IconButton(
                    onClick = onLike,
                    modifier = Modifier.background(Color(0x55000000), CircleShape)
                ) {
                    Icon(
                        if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = if (liked) "取消喜歡" else "喜歡",
                        tint = if (liked) Color(0xFFF91880) else Color.White
                    )
                }
                Spacer(Modifier.height(14.dp))
            }
            if (bookmarked != null) {
                IconButton(
                    onClick = onBookmark,
                    modifier = Modifier.background(Color(0x55000000), CircleShape)
                ) {
                    Icon(
                        if (bookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = if (bookmarked) "移除書籤" else "加入書籤",
                        tint = if (bookmarked) Color(0xFF1D9BF0) else Color.White
                    )
                }
            }
        }
        if (seekHint.isNotEmpty()) {
            Text(
                seekHint, color = Color.White,
                modifier = Modifier.align(Alignment.Center)
                    .background(Color(0x73000000), RoundedCornerShape(22.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(tween(150)), exit = fadeOut(tween(250)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .padding(horizontal = if (isLandscape) 8.dp else 10.dp)
                    .padding(top = 2.dp,
                        bottom = (if (isLandscape) 6 else 10).dp + timelineLift.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(NativePlayerMath.durationLabel(currentMs), color = Color.White,
                        style = MaterialTheme.typography.labelSmall)
                    Text(NativePlayerMath.durationLabel(durationMs), color = Color.White,
                        style = MaterialTheme.typography.labelSmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Play / pause in front of the timeline (as in My Player's option).
                    IconButton(onClick = {
                        // As on the picture: it first ends a swipe that still waits.
                        if (stay()) showControls() else togglePlayback()
                    }) {
                        Icon(
                            if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (playing) "暫停" else "播放",
                            tint = Color.White
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        // Read here (not in the player's body): only the controls recompose
                        // on every progress tick.
                        NativeTimeline(
                            value = if (durationMs > 0L)
                                (currentMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                            onChange = { target ->
                                if (durationMs > 0) {
                                    stay()
                                    currentMs = (target.coerceIn(0f, 1f) * durationMs).toLong()
                                    scrubber.move(currentMs)
                                    showControls()
                                }
                            },
                            onDone = { scrubber.end() },
                            touchHeight = if (isLandscape) 64.dp else 80.dp,
                            thickness = timelineThickness
                        )
                    }
                    IconButton(onClick = {
                        muted = !muted
                        DownloadSettings.setPlayerMuted(context, muted)
                        player.applySound(muted)
                        showControls()
                    }) {
                        Icon(
                            if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = if (muted) "開啟聲音" else "靜音",
                            tint = if (muted) PlayerAccent else Color.White
                        )
                    }
                }
            }
        }
    }
}

/**
 * With sound: other apps' sound stops while a clip plays, a call pauses the clip, and so does
 * unplugging the headphones. Muted: other apps play on.
 */
private fun ExoPlayer.applySound(muted: Boolean) {
    volume = if (muted) 0f else 1f
    setAudioAttributes(
        androidx.media3.common.AudioAttributes.Builder()
            .setUsage(androidx.media3.common.C.USAGE_MEDIA)
            .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(),
        !muted)
    setHandleAudioBecomingNoisy(!muted)
}

/** My Player's thin timeline: a line ([thickness] dp, set in 設定) with a large touch target. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NativeTimeline(
    value: Float, onChange: (Float) -> Unit, onDone: () -> Unit, touchHeight: Dp, thickness: Int = 4
) {
    val line = thickness.coerceIn(2, 12).dp
    val knob = (thickness.coerceIn(2, 12) * 2 + 6).dp
    val played = PlayerAccent
    val unplayed = Color.White.copy(alpha = .28f)
    Slider(
        value = value.coerceIn(0f, 1f),
        onValueChange = onChange,
        onValueChangeFinished = onDone,
        modifier = Modifier.fillMaxWidth().height(touchHeight),
        colors = SliderDefaults.colors(
            thumbColor = played, activeTrackColor = played, inactiveTrackColor = unplayed
        ),
        thumb = { Box(Modifier.size(knob).background(played, CircleShape)) },
        track = { state ->
            Box(Modifier.fillMaxWidth().height(line).background(unplayed, CircleShape)) {
                Box(
                    Modifier.fillMaxWidth(state.value.coerceIn(0f, 1f)).fillMaxHeight()
                        .background(played, CircleShape)
                )
            }
        }
    )
}

/**
 * Seeking on every touch event (100+/s) restarted decoding each time and the picture froze
 * while dragging. While the finger moves: at most ~8 seeks a second, to the nearest key
 * frame; on release one exact seek.
 */
@OptIn(UnstableApi::class)
private class NativeScrubber(private val player: ExoPlayer) {
    private var lastAt = 0L
    private var pending = 0L
    var active = false
        private set

    fun move(position: Long) {
        if (!active) {
            active = true
            player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC)
        }
        pending = position
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastAt >= 120L) {
            lastAt = now
            player.seekTo(position)
        }
    }

    fun end() {
        if (!active) return
        active = false
        player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.DEFAULT)
        player.seekTo(pending)
    }
}

private fun boundedPan(pan: Offset, zoom: Float, width: Float, height: Float): Offset {
    val dx = (zoom - 1f).coerceAtLeast(0f) * width / 2f
    val dy = (zoom - 1f).coerceAtLeast(0f) * height / 2f
    return Offset(pan.x.coerceIn(-dx, dx), pan.y.coerceIn(-dy, dy))
}

/** Recently shown avatars, so swiping back to an author shows the picture at once. */
private object AvatarCache {
    private val map = android.util.LruCache<String, ImageBitmap>(48)
    fun get(url: String): ImageBitmap? = if (url.isBlank()) null else map.get(url)
    fun put(url: String, image: ImageBitmap) { map.put(url, image) }
}

/** URL.openStream() waits forever on a dead connection; this gives up. */
internal fun openWithTimeout(url: String): java.io.InputStream =
    java.net.URL(url).openConnection().apply {
        connectTimeout = 10_000
        readTimeout = 15_000
    }.getInputStream()

/** Small network image (the author's avatar) without an image library. */
@Composable
internal fun RemoteAvatar(url: String, modifier: Modifier) {
    var bitmap by remember(url) { mutableStateOf(AvatarCache.get(url)) }
    LaunchedEffect(url) {
        if (url.isBlank() || bitmap != null) return@LaunchedEffect
        bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                openWithTimeout(url).use { input ->
                    android.graphics.BitmapFactory.decodeStream(input)?.asImageBitmap()
                }
            }.getOrNull()
        }?.also { AvatarCache.put(url, it) }
    }
    val image = bitmap
    if (image != null) {
        Image(image, contentDescription = "作者主頁", contentScale = ContentScale.Crop,
            modifier = modifier.clip(CircleShape))
    } else {
        Box(modifier.clip(CircleShape).background(Color(0x66FFFFFF)))
    }
}

/** Hides the status and navigation bars while [enabled] (swipe from an edge shows them briefly). */
@Composable
internal fun ImmersiveWhile(enabled: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.DisposableEffect(context, enabled) {
        val window = (context as? android.app.Activity)?.window
        if (!enabled || window == null) return@DisposableEffect onDispose { }
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose { controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable
internal fun isLandscapeScreen(): Boolean =
    androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
