package com.jimmy.mydownload

import android.webkit.WebSettings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 我的收藏: the app's own saved clips. Played straight from the saved stream with the
 * built-in player (no X page), up/down swipes go through the list in order.
 */
@Composable
fun FavoritesScreen(
    onOpenProfile: (String) -> Unit,
    onBack: () -> Unit,
    onPlaying: (Favorite?) -> Unit = {}
) {
    val context = LocalContext.current
    val version = FavoriteStore.version.intValue
    val favorites = remember(version) { FavoriteStore.all(context) }
    var playing by rememberSaveable { mutableIntStateOf(-1) }
    val userAgent = remember {
        runCatching { WebSettings.getDefaultUserAgent(context) }.getOrDefault("")
    }

    // Kept above the player branch so the list keeps its place while a clip plays.
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    // Back from the player: the list stops at the clip that was on screen (after up/down
    // swipes too), also after a trip to an author's profile.
    androidx.compose.runtime.LaunchedEffect(playing) {
        if (playing >= 0) {
            FavoritesListMemory.lastIndex = playing
        } else if (FavoritesListMemory.lastIndex >= 0) {
            val target = FavoritesListMemory.lastIndex.coerceAtMost((favorites.size - 1).coerceAtLeast(0))
            FavoritesListMemory.lastIndex = -1
            if (favorites.isNotEmpty()) {
                androidx.compose.runtime.withFrameNanos { }
                gridState.scrollToItem(target + 1) // +1: the title row
            }
        }
    }
    val current = favorites.getOrNull(playing)
    ImmersiveWhile(current != null && isLandscapeScreen())
    androidx.compose.runtime.LaunchedEffect(current) {
        onPlaying(current)
        if (current != null) FavoritesListMemory.lastId = current.mediaId
        // The last clip was removed (heart in the pill): back to the list.
        if (current == null && playing >= 0) playing = -1
    }
    if (current != null) {
        BackHandler { playing = -1 }
        NativeXPlayer(
            stream = current.stream,
            userAgent = userAgent,
            modifier = Modifier.fillMaxSize(),
            timelineLift = DownloadSettings.xDisplayOptions(context).nativeTimelineLift,
            timelineThickness = DownloadSettings.xDisplayOptions(context).nativeTimelineThickness,
            avatarUrl = current.avatar.ifBlank { null },
            onAvatar = {
                if (current.handle.isNotBlank()) {
                    playing = -1
                    onOpenProfile("/" + current.handle)
                }
            },
            prefetch = listOfNotNull(favorites.getOrNull(playing + 1)?.video, favorites.getOrNull(playing - 1)?.video),
            onSwipe = { dir ->
                val next = playing + dir
                if (next in favorites.indices) playing = next
                else Toast.makeText(context,
                    if (dir > 0) "已是最後一則收藏" else "已是第一則收藏", Toast.LENGTH_SHORT).show()
            }
        )
        return
    }

    BackHandler { onBack() }
    val dateFormat = remember { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()) }
    val prefs = remember { context.getSharedPreferences("favorites_ui", android.content.Context.MODE_PRIVATE) }
    var columns by remember { mutableIntStateOf(prefs.getInt("columns", 3).let { if (it == 1) 1 else 3 }) }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        modifier = Modifier.fillMaxSize().background(Color(0xFF000000)),
        contentPadding = PaddingValues(10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PageTitle("我的收藏", favorites.size, Modifier.weight(1f))
                    IconButton(onClick = {
                        columns = if (columns == 3) 1 else 3
                        prefs.edit().putInt("columns", columns).apply()
                    }) {
                        Icon(if (columns == 3) Icons.Default.ViewAgenda else Icons.Default.GridView,
                            contentDescription = if (columns == 3) "切換成單排" else "切換成 3 欄",
                            tint = Color(0xFF8B98A5))
                    }
                }
            }
        }
        itemsIndexed(favorites, key = { _, f -> f.mediaId }) { index, favorite ->
            val seen = favorite.mediaId == FavoritesListMemory.lastId
            Box(
                Modifier.animateItem().fillMaxWidth()
                    .aspectRatio(if (columns == 1) 1f else 0.75f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF16181C))
                    .clickable { playing = index }
                    .lastSeenFrame(seen, RoundedCornerShape(10.dp))
            ) {
                FavoriteThumb(favorite, userAgent, Modifier.fillMaxSize())
                Box(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Text(if (favorite.handle.isNotBlank()) "@" + favorite.handle else dateFormat.format(Date(favorite.addedAt)),
                        color = Color.White, fontSize = if (columns == 1) 15.sp else 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (seen) LastSeenBadge(Modifier.align(Alignment.TopStart).padding(6.dp))
                IconButton(
                    onClick = {
                        FavoriteStore.remove(context, favorite.mediaId)
                        AppLog.log("收藏", "移出我的收藏 " + favorite.mediaId)
                        XActions.unlikeAndUnbookmark(favorite.postUrl, userAgent)
                        Toast.makeText(context, "已移出，並取消 X 的喜歡、書籤", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.align(Alignment.TopEnd).size(32.dp)
                ) {
                    Icon(Icons.Default.Delete, "移出收藏", tint = Color(0xDDFFFFFF),
                        modifier = Modifier.size(18.dp).background(Color(0x66000000), CircleShape).padding(2.dp))
                }
            }
        }
    }
}

/** The clip last played from 我的收藏, so the list returns to it. */
internal object FavoritesListMemory {
    @Volatile var lastIndex = -1
    /** Stays marked in the list until another clip is played. */
    var lastId by androidx.compose.runtime.mutableStateOf("")
}

private val SeenBlue = Color(0xFF1D9BF0)

/** Thick blue frame around the clip watched last. */
internal fun Modifier.lastSeenFrame(on: Boolean, shape: androidx.compose.ui.graphics.Shape): Modifier =
    if (on) border(4.dp, SeenBlue, shape) else this

@Composable
internal fun LastSeenBadge(modifier: Modifier = Modifier) {
    Text("上次看到", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = modifier.background(SeenBlue, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp))
}
