package com.jimmy.mydownload

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Saves X post pictures (pbs.twimg.com/media) at full size to the gallery: Pictures/myX. */
internal object XImageSaver {
    private val mediaId = Regex("pbs\\.twimg\\.com/media/([A-Za-z0-9_-]+)")

    fun isPostImage(url: String): Boolean = mediaId.containsMatchIn(url)

    /** The original-size version of an X picture URL (name=orig). */
    fun original(url: String): String {
        val id = mediaId.find(url)?.groupValues?.get(1) ?: return url
        val uri = android.net.Uri.parse(url)
        val pathExt = uri.lastPathSegment.orEmpty().substringAfter('.', "").ifBlank { null }
        val format = uri.getQueryParameter("format") ?: pathExt ?: "jpg"
        return "https://pbs.twimg.com/media/$id?format=$format&name=orig"
    }

    /** Returns how many were saved; failures are logged. */
    suspend fun save(context: Context, urls: List<String>, userAgent: String): Int = withContext(Dispatchers.IO) {
        var saved = 0
        for (raw in urls.map { original(it) }.distinct()) {
            runCatching {
                val id = mediaId.find(raw)?.groupValues?.get(1) ?: "image"
                val builder = okhttp3.Request.Builder().url(raw).header("Referer", "https://x.com/")
                if (userAgent.isNotBlank()) builder.header("User-Agent", userAgent)
                StreamResolver.client.newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) throw java.io.IOException("HTTP " + response.code)
                    val type = response.header("Content-Type").orEmpty().substringBefore(';').ifBlank { "image/jpeg" }
                    val ext = when {
                        type.contains("png") -> "png"
                        type.contains("webp") -> "webp"
                        type.contains("gif") -> "gif"
                        else -> "jpg"
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, "myX_" + id + "." + ext)
                        put(MediaStore.MediaColumns.MIME_TYPE, type)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/myX")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }) ?: throw java.io.IOException("無法建立圖片檔")
                    try {
                        resolver.openOutputStream(uri)?.use { out -> response.body!!.byteStream().copyTo(out) }
                            ?: throw java.io.IOException("無法寫入圖片")
                        resolver.update(uri, ContentValues().apply {
                            put(MediaStore.MediaColumns.IS_PENDING, 0)
                        }, null, null)
                    } catch (e: Exception) {
                        resolver.delete(uri, null, null)
                        throw e
                    }
                    saved++
                    AppLog.log("圖片", "已儲存 " + id + "." + ext)
                }
            }.onFailure { AppLog.log("圖片", "儲存失敗 " + raw + " " + (it.message ?: "")) }
        }
        saved
    }

    /** The picture in the middle of the screen (X's photo viewer), as a JS expression result. */
    const val VISIBLE_IMAGE_SCRIPT = "(function(){var best='',bd=1e12;" +
        "document.querySelectorAll('img[src*=\"pbs.twimg.com/media/\"]').forEach(function(i){" +
        "var r=i.getBoundingClientRect();if(r.width<80||r.height<80||r.bottom<0||r.top>innerHeight)return;" +
        "var cx=r.left+r.width/2-innerWidth/2,cy=r.top+r.height/2-innerHeight/2,d=cx*cx+cy*cy;" +
        "if(d<bd){bd=d;best=i.src;}});return best;})()"
}
