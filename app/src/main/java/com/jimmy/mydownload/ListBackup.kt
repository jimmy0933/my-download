package com.jimmy.mydownload

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** 我的收藏 and 觀看書籤 as one file the user keeps (addresses only, no videos, no login). */
internal object ListBackup {
    data class Lists(val favorites: List<Favorite>, val bookmarks: List<Favorite>)

    private const val APP = "myX"
    private const val MAX_BYTES = 50 * 1024 * 1024
    private val handleOk = Regex("[A-Za-z0-9_]{1,30}")

    fun toText(lists: Lists): String = JSONObject()
        .put("app", APP).put("version", 1)
        .put("favorites", array(lists.favorites)).put("bookmarks", array(lists.bookmarks))
        .toString()

    private fun array(list: List<Favorite>) = JSONArray().apply { list.forEach { put(it.toJson()) } }

    /** null: not a file made by [toText]. */
    fun fromText(text: String): Lists? = runCatching {
        val j = JSONObject(text.removePrefix("\uFEFF"))
        if (j.optString("app") != APP || !j.has("favorites") || !j.has("bookmarks")) return null
        Lists(clips(j.getJSONArray("favorites")), clips(j.getJSONArray("bookmarks")))
    }.getOrNull()

    /** The file may have been changed outside the app: only secure addresses, only real names. */
    private fun clips(a: JSONArray): List<Favorite> = (0 until a.length()).mapNotNull { i ->
        a.optJSONObject(i)?.let(Favorite::fromJson)
            ?.takeIf { f ->
                listOfNotNull(f.video, f.audio, f.fallbackVideo, f.fallbackAudio)
                    .all { it.startsWith("https://", true) }
            }
            ?.let { f ->
                f.copy(
                    handle = f.handle.takeIf(handleOk::matches).orEmpty(),
                    avatar = f.avatar.takeIf { it.startsWith("https://", true) }.orEmpty(),
                    thumb = f.thumb.takeIf { it.startsWith("https://", true) }.orEmpty()
                )
            }
    }

    /** Writes both lists to [uri]; returns what to tell the user. */
    fun export(context: Context, uri: Uri): String {
        val lists = Lists(FavoriteStore.all(context), WatchBookmarks.all(context))
        (context.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("無法寫入檔案"))
            .use { it.write(toText(lists).toByteArray()) }
        AppLog.log("收藏", "匯出備份 收藏=" + lists.favorites.size + " 書籤=" + lists.bookmarks.size)
        return "已匯出 " + lists.favorites.size + " 部收藏、" + lists.bookmarks.size + " 個觀看書籤。"
    }

    /** Adds what is missing; nothing on the phone is removed or replaced. */
    fun import(context: Context, uri: Uri): String {
        val bytes = java.io.ByteArrayOutputStream()
        (context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("無法讀取檔案")).use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                bytes.write(buffer, 0, n)
                if (bytes.size() > MAX_BYTES) throw java.io.IOException("這不是 myX 的備份檔")
            }
        }
        val lists = fromText(bytes.toString("UTF-8")) ?: throw java.io.IOException("這不是 myX 的備份檔")
        val favorites = FavoriteStore.addAllAtEnd(context, lists.favorites)
        val bookmarks = WatchBookmarks.addMissing(context, lists.bookmarks)
        AppLog.log("收藏", "匯入備份 收藏+" + favorites + " 書籤+" + bookmarks)
        return "已加入 " + favorites + " 部收藏、" + bookmarks + " 個觀看書籤（已經有的略過）。"
    }
}
