package com.jimmy.mydownload

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlin.math.abs

/** A stream picked from what X's own page player requested. */
data class NativeXStream(val video: String, val audio: String? = null)

/**
 * Trial: plays the viewer tab's clip with the phone's own player (Media3) on top of the
 * X page, which stays loaded underneath (muted / paused) for likes, bookmarks and the
 * list order. Single tap: controls; double tap left/right: -/+10s; double tap centre:
 * play/pause; vertical swipe: previous/next video of the list.
 */
@OptIn(UnstableApi::class)
@Composable
fun NativeXPlayer(
    stream: NativeXStream,
    userAgent: String,
    modifier: Modifier = Modifier,
    onSwipe: (Int) -> Unit,
    onShowWeb: () -> Unit,
    onFailed: () -> Unit
) {
    val context = LocalContext.current
    val swipe by rememberUpdatedState(onSwipe)
    val failed by rememberUpdatedState(onFailed)
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
        }
    }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    var feedback by remember { mutableStateOf("") }
    var feedbackAt by remember { mutableStateOf(0L) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                AppLog.log("原生播放", "錯誤 " + error.errorCodeName + " " + (error.message ?: ""))
                failed()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(stream) {
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(
                mapOf("Referer" to "https://x.com/", "Origin" to "https://x.com")
            )
        if (userAgent.isNotBlank()) http.setUserAgent(userAgent)
        fun source(url: String): MediaSource {
            val item = MediaItem.fromUri(url)
            return if (url.substringBefore('?').endsWith(".m3u8", ignoreCase = true))
                HlsMediaSource.Factory(http).createMediaSource(item)
            else ProgressiveMediaSource.Factory(http).createMediaSource(item)
        }
        val media = stream.audio?.let { MergingMediaSource(source(stream.video), source(it)) }
            ?: source(stream.video)
        player.setMediaSource(media)
        player.prepare()
        player.play()
        AppLog.log(
            "原生播放",
            "開始 " + stream.video.substringBefore('?').takeLast(60) +
                (if (stream.audio != null) " +音訊" else "")
        )
    }

    LaunchedEffect(feedbackAt) {
        if (feedbackAt == 0L) return@LaunchedEffect
        delay(600)
        feedback = ""
    }

    Box(modifier.background(Color.Black)) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    this.player = player
                    useController = true
                    controllerShowTimeoutMs = 2500
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    keepScreenOn = true
                    playerView = this
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        // Gesture layer over the picture; the bottom strip is left to the player's own
        // seek bar and buttons.
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(0.8f)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            playerView?.let { v ->
                                if (v.isControllerFullyVisible) v.hideController()
                                else v.showController()
                            }
                        },
                        onDoubleTap = { at ->
                            val side = when {
                                at.x < size.width * 0.4f -> -1
                                at.x > size.width * 0.6f -> 1
                                else -> 0
                            }
                            if (side == 0) {
                                if (player.isPlaying) player.pause() else player.play()
                            } else {
                                val duration = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                                player.seekTo(
                                    (player.currentPosition + side * 10_000L)
                                        .coerceIn(0L, duration)
                                )
                                feedback = if (side < 0) "↶ 10" else "10 ↷"
                                feedbackAt = System.currentTimeMillis()
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = {
                            if (abs(total) > size.height * 0.12f) swipe(if (total < 0) 1 else -1)
                        },
                        onVerticalDrag = { change, amount ->
                            total += amount
                            change.consume()
                        }
                    )
                }
        )
        if (feedback.isNotEmpty()) {
            Text(
                feedback,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center)
                    .background(Color(0x73000000), RoundedCornerShape(22.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
        IconButton(
            onClick = onShowWeb,
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                .background(Color(0x66000000), RoundedCornerShape(50))
        ) {
            Icon(Icons.Default.Language, contentDescription = "切回網頁播放", tint = Color.White)
        }
    }
}
