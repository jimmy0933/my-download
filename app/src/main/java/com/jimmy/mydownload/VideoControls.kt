package com.jimmy.mydownload

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.FavoriteBorder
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal val BrowserNavy = Color(0xFF000000)
internal val BrowserGreen = Color(0xFF1D9BF0)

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
    /** null: no clip of an author on screen; else whether the author's 觀看書籤 is at this clip. */
    bookmarked: Boolean? = null,
    onBookmark: () -> Unit = {},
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
        if (bookmarked != null) {
            IconButton(onClick = onBookmark, modifier = Modifier.size(46.dp)) {
                Icon(
                    if (bookmarked) Icons.Default.BookmarkAdded else Icons.Outlined.BookmarkAdd,
                    contentDescription = if (bookmarked) "移除這裡的觀看書籤" else "在這裡加觀看書籤",
                    tint = if (bookmarked) Color(0xFFFFC83D) else Color(0xFFE7E9EA),
                    modifier = Modifier.size(26.dp)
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
