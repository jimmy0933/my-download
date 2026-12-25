package com.jimmy.mydownload

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import java.io.File

/**
 * Preview pictures for 我的收藏: X's poster image when known, otherwise one frame taken
 * from the mp4. Kept small on disk (cacheDir/fav_thumbs) and in memory.
 */
internal object FavoriteThumbs {
    private val memory = android.util.LruCache<String, ImageBitmap>(80)
    /**
     * Three at a time. Waiting ones are coroutines (dropped when scrolled away), not blocked
     * threads: fast scrolling used to fill the app's shared I/O pool with waiting threads.
     */
    @kotlin.OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val dispatcher = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(3)

    /** A poster of another clip (wrong card picked on the page) is ignored. */
    fun posterFor(f: Favorite): String {
        val t = f.thumb
        val clipThumb = Regex("(?:amplify_video_thumb|ext_tw_video_thumb)/(\\d+)").find(t)?.groupValues?.get(1)
        return if (clipThumb != null && clipThumb != f.mediaId) "" else t
    }

    /** Cache key: the clip AND its picture, so a re-added clip never shows an old picture. */
    fun key(f: Favorite): String = f.mediaId + "_" + Integer.toHexString(posterFor(f).hashCode())

    fun cached(f: Favorite): ImageBitmap? = memory.get(key(f))

    fun load(context: Context, f: Favorite, userAgent: String): ImageBitmap? {
        val key = key(f)
        memory.get(key)?.let { return it }
        val dir = File(context.cacheDir, "fav_thumbs2").apply { mkdirs() }
        val file = File(dir, key.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".jpg")
        // Present: the clip has no brighter picture, do not search again.
        val searched = File(dir, file.name + ".dark")
        val saved = if (file.isFile) BitmapFactory.decodeFile(file.path) else null
        if (saved != null && (searched.exists() || !BrightFrame.isBlack(saved))) {
            return saved.asImageBitmap().also { memory.put(key, it) }
        }
        var bitmap = saved ?: fromPoster(posterFor(f))
        if (bitmap == null || BrightFrame.isBlack(bitmap)) {
            // The clip opens with a black screen, and so does X's cover: look further in.
            val better = brighter(context, f, userAgent)
            if (better != null) {
                if (BrightFrame.isBlack(better)) runCatching { searched.createNewFile() }
                bitmap = better
            }
        }
        val scaled = scale(bitmap ?: return null)
        runCatching { file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 82, it) } }
        return scaled.asImageBitmap().also { memory.put(key, it) }
    }

    private fun fromPoster(url: String): Bitmap? {
        if (url.isBlank()) return null
        // X serves smaller renditions with name=small.
        val small = if (url.contains("pbs.twimg.com") && !url.contains("?")) "$url?name=small" else url
        return runCatching {
            openWithTimeout(small).use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }

    private fun brighter(context: Context, f: Favorite, userAgent: String): Bitmap? {
        val frame = fromVideo(f, userAgent)
        if (frame != null && !BrightFrame.isBlack(frame)) return frame
        val playlist = listOfNotNull(f.video, f.fallbackVideo).firstOrNull { it.contains(".m3u8") }
        return playlist?.let {
            runCatching { BrightFrame.fromPlaylist(context, it, userAgent) }.getOrNull()
        } ?: frame
    }

    private fun fromVideo(f: Favorite, userAgent: String): Bitmap? {
        val source = listOfNotNull(f.video, f.fallbackVideo).firstOrNull { it.contains(".mp4") } ?: return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(source, if (userAgent.isBlank()) emptyMap() else mapOf("User-Agent" to userAgent))
            BrightFrame.from(retriever)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scale(b: Bitmap): Bitmap {
        val max = 480
        val big = maxOf(b.width, b.height)
        if (big <= max) return b
        val r = max.toFloat() / big
        return Bitmap.createScaledBitmap(b, (b.width * r).toInt().coerceAtLeast(1), (b.height * r).toInt().coerceAtLeast(1), true)
    }
}

@Composable
internal fun FavoriteThumb(favorite: Favorite, userAgent: String, modifier: Modifier) {
    val context = LocalContext.current
    var image by remember(favorite.mediaId, favorite.thumb) { mutableStateOf(FavoriteThumbs.cached(favorite)) }
    LaunchedEffect(favorite.mediaId, favorite.thumb) {
        if (image != null) return@LaunchedEffect
        image = kotlinx.coroutines.withContext(FavoriteThumbs.dispatcher) {
            runCatching { FavoriteThumbs.load(context, favorite, userAgent) }.getOrNull()
        }
    }
    val current = image
    // Fade the picture in (already cached ones show at once, no flicker while scrolling).
    val alpha = remember(favorite.mediaId) {
        androidx.compose.animation.core.Animatable(if (current != null) 1f else 0f)
    }
    LaunchedEffect(current != null) {
        if (current != null) alpha.animateTo(1f, androidx.compose.animation.core.tween(220))
    }
    Box(modifier.background(Color(0xFF16181C))) {
        if (current != null) {
            Image(current, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
                    .graphicsLayer { this.alpha = alpha.value })
        }
    }
}
