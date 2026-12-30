package com.jimmy.mydownload

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One clip saved to the app's own favourites ("我的收藏"). */
data class Favorite(
    val mediaId: String,
    val postUrl: String,
    val handle: String,
    val avatar: String,
    val video: String,
    val audio: String?,
    val fallbackVideo: String?,
    val fallbackAudio: String?,
    val addedAt: Long,
    /** Preview picture of the clip (X's poster image); blank -> a frame is taken from the video. */
    val thumb: String = "",
    /** 觀看書籤 / 繼續上次觀看: where in the clip to go on, in ms; 0 = from the start. */
    val position: Long = 0L
) {
    val stream get() = NativeXStream(video, audio, fallbackVideo, fallbackAudio)

    internal fun toJson(): JSONObject = JSONObject().apply {
        put("mediaId", mediaId); put("postUrl", postUrl)
        put("handle", handle); put("avatar", avatar)
        put("video", video); put("audio", audio ?: "")
        put("fallbackVideo", fallbackVideo ?: ""); put("fallbackAudio", fallbackAudio ?: "")
        put("addedAt", addedAt); put("thumb", thumb)
        if (position > 0L) put("position", position)
    }

    internal companion object {
        /** null: not a clip that can be played. */
        fun fromJson(j: JSONObject): Favorite? = Favorite(
            mediaId = j.optString("mediaId"),
            postUrl = j.optString("postUrl"),
            handle = j.optString("handle"),
            avatar = j.optString("avatar"),
            video = j.optString("video"),
            audio = j.optString("audio").ifBlank { null },
            fallbackVideo = j.optString("fallbackVideo").ifBlank { null },
            fallbackAudio = j.optString("fallbackAudio").ifBlank { null },
            addedAt = j.optLong("addedAt"),
            thumb = j.optString("thumb"),
            position = j.optLong("position")
        ).takeIf { it.mediaId.isNotBlank() && it.video.isNotBlank() }
    }
}

/**
 * The clip on screen and the list it is watched in. Forgotten when the player is closed, so
 * one that is still there when the app starts means the app was ended while watching.
 */
internal object LastWatched {
    data class Place(val clip: Favorite, val list: String)

    private const val KEY = "place"
    private fun prefs(context: Context) = context.getSharedPreferences("last_watched", Context.MODE_PRIVATE)

    fun toText(place: Place): String = place.clip.toJson().put("list", place.list).toString()

    fun fromText(text: String): Place? = runCatching {
        val j = JSONObject(text)
        val list = j.optString("list")
        Favorite.fromJson(j)?.takeIf { list.startsWith("https://") }?.let { Place(it, list) }
    }.getOrNull()

    fun set(context: Context, clip: Favorite, list: String) =
        prefs(context).edit().putString(KEY, toText(Place(clip, list))).apply()

    /** How far the clip [video] was watched; nothing when another clip is noted. */
    fun setPosition(context: Context, video: String, position: Long) {
        val place = get(context)?.takeIf { it.clip.video == video && it.clip.position != position } ?: return
        set(context, place.clip.copy(position = position), place.list)
    }

    fun get(context: Context): Place? = prefs(context).getString(KEY, null)?.let(::fromText)

    fun clear(context: Context) {
        if (prefs(context).contains(KEY)) prefs(context).edit().remove(KEY).apply()
    }
}

/** 我的收藏. */
object FavoriteStore : ClipStore("favorites.json")

/** 觀看書籤: where to go on in an author's videos. One place per author, like in a book. */
object WatchBookmarks : ClipStore("watch_bookmarks.json") {
    /** Returns whether this author already had a bookmark (it is moved here). */
    @Synchronized
    fun put(context: Context, clip: Favorite): Boolean {
        val before = all(context)
        val others = withoutAuthor(before, clip.handle)
        save(context, listOf(clip) + others)
        return others.size < before.size
    }

    /** How far the marked clip [video] was watched. */
    @Synchronized
    fun setPosition(context: Context, video: String, position: Long) {
        val list = all(context)
        if (list.none { it.video == video && it.position != position }) return
        save(context, list.map { if (it.video == video) it.copy(position = position) else it })
    }

    /** From a backup: an author marked on this phone keeps that place. Returns how many were added. */
    @Synchronized
    fun addMissing(context: Context, clips: List<Favorite>): Int {
        val before = all(context)
        val fresh = missing(before, clips)
        if (fresh.isNotEmpty()) save(context, before + fresh)
        return fresh.size
    }

    internal fun missing(have: List<Favorite>, clips: List<Favorite>): List<Favorite> {
        val authors = have.mapTo(HashSet()) { it.handle.lowercase() }
        return clips.filter { it.handle.isNotBlank() && authors.add(it.handle.lowercase()) }
    }

    internal fun withoutAuthor(list: List<Favorite>, handle: String): List<Favorite> =
        list.filter { !it.handle.equals(handle, ignoreCase = true) }
}

/**
 * A list of clips stored on the phone (filesDir/[fileName]), newest first.
 * [version] changes on every edit so Compose screens re-read the list.
 */
open class ClipStore(private val fileName: String) {
    val version = mutableIntStateOf(0)
    private var cache: List<Favorite>? = null

    private fun file(context: Context) = File(context.applicationContext.filesDir, fileName)

    /** The previous version of the file, used when the current one is missing or damaged. */
    private fun backup(context: Context) = File(file(context).path + ".bak")

    /**
     * A damaged file used to count as "no favourites", and the next save then overwrote
     * everything. Now: the previous version is read, and the damaged file is kept aside.
     */
    @Synchronized
    fun all(context: Context): List<Favorite> = cache ?: run {
        val main = file(context)
        val list = parse(main) ?: run {
            if (main.isFile) {
                damaged = true
                AppLog.log("收藏", "收藏檔損壞，改用上一份備份")
                runCatching { main.copyTo(File(main.path + ".bad"), overwrite = true) }
            }
            parse(backup(context))
        }
        (list ?: emptyList()).also { cache = it }
    }

    /** null: no such file, or not readable. */
    private fun parse(f: File): List<Favorite>? = runCatching {
        if (!f.isFile) return null
        val array = JSONArray(f.readText())
        (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let { Favorite.fromJson(it) }
        }
    }.getOrNull()

    private var ids: Set<String>? = null

    /** O(1): called on every player recomposition. */
    @Synchronized
    fun contains(context: Context, mediaId: String): Boolean {
        if (mediaId.isBlank()) return false
        val set = ids ?: all(context).mapTo(HashSet()) { it.mediaId }.also { ids = it }
        return mediaId in set
    }

    @Synchronized
    fun add(context: Context, favorite: Favorite) {
        save(context, listOf(favorite) + all(context).filter { it.mediaId != favorite.mediaId })
    }

    /** Append (keeping [list]'s order) the ones not saved yet; returns how many were added. */
    @Synchronized
    fun addAllAtEnd(context: Context, list: List<Favorite>): Int {
        val existing = all(context)
        val have = existing.map { it.mediaId }.toHashSet()
        val fresh = list.filter { have.add(it.mediaId) }
        // Re-importing fills in the preview picture of clips saved before it was kept.
        val thumbs = list.filter { it.thumb.isNotBlank() }.associate { it.mediaId to it.thumb }
        var patched = false
        val updated = existing.map { f ->
            val t = thumbs[f.mediaId]
            if (f.thumb.isBlank() && t != null) { patched = true; f.copy(thumb = t) } else f
        }
        if (fresh.isNotEmpty() || patched) save(context, updated + fresh)
        return fresh.size
    }

    @Synchronized
    fun setThumb(context: Context, mediaId: String, thumb: String) {
        val list = all(context)
        if (list.none { it.mediaId == mediaId && it.thumb != thumb }) return
        save(context, list.map { if (it.mediaId == mediaId) it.copy(thumb = thumb) else it })
    }

    @Synchronized
    fun remove(context: Context, mediaId: String) {
        save(context, all(context).filter { it.mediaId != mediaId })
    }

    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()

    protected fun save(context: Context, list: List<Favorite>) {
        cache = list
        ids = list.mapTo(HashSet()) { it.mediaId }
        version.intValue++
        // The file is written in the background, in order (the list in memory is the truth).
        val app = context.applicationContext
        writer.execute { write(app, list) }
    }

    @Volatile private var damaged = false

    private fun write(context: Context, list: List<Favorite>) {
        val array = JSONArray()
        list.forEach { array.put(it.toJson()) }
        runCatching {
            val target = file(context)
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(array.toString())
            // Only a readable file becomes the backup.
            if (target.isFile && !damaged) target.renameTo(backup(context))
            damaged = false
            if (!tmp.renameTo(target)) throw java.io.IOException("無法更新收藏檔")
        }.onFailure { AppLog.log("收藏", "寫入失敗 " + (it.message ?: "")) }
    }
}
