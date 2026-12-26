package com.jimmy.mydownload

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import java.io.File
import java.net.URI

/** Preview pictures for clips that open with a black screen: look further into the clip. */
internal object BrightFrame {
    /** Average brightness 0..255 of ARGB pixels. */
    fun brightness(pixels: IntArray): Int {
        if (pixels.isEmpty()) return 0
        var sum = 0L
        for (p in pixels) sum += luma(p)
        return (sum / pixels.size).toInt()
    }

    private fun luma(p: Int): Int =
        ((p shr 16 and 0xFF) * 299 + (p shr 8 and 0xFF) * 587 + (p and 0xFF) * 114) / 1000

    /** (Nearly) black: dark on average and hardly any part that can be made out (small logos). */
    fun isBlack(pixels: IntArray): Boolean =
        pixels.isEmpty() || brightness(pixels) < 26 && pixels.count { luma(it) > 48 } < pixels.size * 8 / 100

    private fun sample(b: Bitmap): IntArray {
        val small = Bitmap.createScaledBitmap(b, 32, 32, true)
        return IntArray(32 * 32).also { small.getPixels(it, 0, 32, 0, 0, 32, 32) }
    }

    fun isBlack(b: Bitmap): Boolean = isBlack(sample(b))

    /** A frame that fits in 480 x 480: a full 4K picture takes over 30 MB of memory. */
    private fun small(retriever: MediaMetadataRetriever, at: Long, option: Int): Bitmap? =
        runCatching { retriever.getScaledFrameAtTime(at, option, 480, 480) }.getOrNull()

    /** The usual frame at 1 s; when that is black, the first clear one further on (else the brightest). */
    fun from(retriever: MediaMetadataRetriever): Bitmap? {
        val sync = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        val first = small(retriever, 1_000_000L, sync) ?: retriever.frameAtTime
        if (first != null && !isBlack(first)) return first
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 0L
        var best = first
        var bestLight = first?.let { brightness(sample(it)) } ?: -1
        for (percent in intArrayOf(10, 25, 45, 65, 85)) {
            val at = duration * percent / 100L
            if (at <= 1_000L) continue
            val frame = small(retriever, at * 1_000L, sync) ?: continue
            val pixels = sample(frame)
            if (!isBlack(pixels)) return frame
            val light = brightness(pixels)
            if (light > bestLight) { best = frame; bestLight = light }
        }
        return best
    }

    /** The smallest quality of a master playlist; null when [text] already lists the pieces. */
    fun smallestVariant(text: String, url: String): String? {
        val lines = text.lines().map { it.trim() }
        return lines.indices.filter { lines[it].startsWith("#EXT-X-STREAM-INF", true) }
            .mapNotNull { i ->
                val next = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                val rate = Regex("[:,]BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.get(1)?.toLongOrNull()
                next?.let { (rate ?: Long.MAX_VALUE) to it }
            }.minByOrNull { it.first }?.let { URI(url).resolve(it.second).toString() }
    }

    class Pieces(val init: String?, val parts: List<String>)

    /** Pieces of a media playlist at about 15 / 40 / 70 % of the clip; null when unusable. */
    fun pieces(text: String, url: String): Pieces? {
        if (text.contains("#EXT-X-KEY", true) || text.contains("BYTERANGE", true)) return null
        val lines = text.lines().map { it.trim() }
        val parts = lines.filter { it.isNotEmpty() && !it.startsWith("#") }
        if (parts.isEmpty()) return null
        val init = lines.firstOrNull { it.startsWith("#EXT-X-MAP", true) }
            ?.let { Regex("URI=\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
        val base = URI(url)
        return Pieces(init?.let { base.resolve(it).toString() },
            listOf(15, 40, 70).map { parts[(parts.size * it / 100).coerceAtMost(parts.size - 1)] }
                .distinct().map { base.resolve(it).toString() })
    }

    private fun bytes(url: String, userAgent: String): ByteArray {
        val request = BrowserMediaRequest.builder(url, "https://x.com/", userAgent).build()
        return StreamResolver.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("HTTP " + response.code)
            val body = response.body ?: throw java.io.IOException("empty")
            if (body.contentLength() > 12_000_000L) throw java.io.IOException("too large")
            body.bytes()
        }
    }

    /** One clear frame of a stream that exists only as a playlist: a single short piece is fetched. */
    fun fromPlaylist(context: Context, playlist: String, userAgent: String): Bitmap? {
        var url = playlist
        var text = String(bytes(url, userAgent))
        smallestVariant(text, url)?.let { url = it; text = String(bytes(it, userAgent)) }
        val pieces = pieces(text, url) ?: return null
        val init = pieces.init?.let { bytes(it, userAgent) } ?: ByteArray(0)
        for (part in pieces.parts) {
            val file = File.createTempFile("frame", ".mp4", context.cacheDir)
            val retriever = MediaMetadataRetriever()
            try {
                file.outputStream().use { it.write(init); it.write(bytes(part, userAgent)) }
                retriever.setDataSource(file.path)
                val frame = small(retriever, -1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: retriever.frameAtTime
                if (frame != null && !isBlack(frame)) return frame
            } catch (_: Exception) {
                // Try the next piece.
            } finally {
                runCatching { retriever.release() }
                file.delete()
            }
        }
        return null
    }
}
