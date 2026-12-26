package com.jimmy.mydownload

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

data class DownloadRecord(
    val id: Long,
    val title: String,
    val url: String,
    val referer: String,
    val kind: String,
    val label: String,
    val destinationTree: String = "",
    val status: String = "排隊中",
    val progress: Int = 0,
    val uri: String = "",
    val checkpoint: Int = 0,
    val bytes: Long = 0,
    val error: String = "",
    val readyToFinalize: Boolean = false,
    val repairStatus: String = "",
    val repairProgress: Int = 0,
    val originalUri: String = "",
    val savedExtension: String = "",
    // Older records originally always auto-remuxed, so legacy default is true.
    val autoRepairMp4: Boolean = true,
    val userAgent: String = "",
    val audioUrl: String = ""
)


/** Finished raw HLS files which can be remuxed locally without downloading again. */
fun DownloadRecord.isMp4RepairCandidate(): Boolean {
    if (kind != "hls" || status != "完成" || uri.isBlank() || originalUri.isNotBlank()) {
        return false
    }
    return savedExtension == "ts" ||
        error.contains("原始串流") ||
        error.contains("MP4 整理") ||
        error.contains("未自動整理") ||
        (repairStatus.isNotBlank() && !repairStatus.contains("修復完成"))
}

object DownloadStore {
    private const val PREF = "download_history"
    private const val KEY = "items"
    private val lock = Any()

    private fun fromJson(j: JSONObject) = DownloadRecord(
        id = j.getLong("id"),
        title = j.optString("title"),
        url = j.optString("url"),
        referer = j.optString("referer"),
        kind = j.optString("kind"),
        label = j.optString("label"),
        destinationTree = j.optString("destinationTree"),
        status = j.optString("status", "排隊中"),
        progress = j.optInt("progress"),
        uri = j.optString("uri"),
        checkpoint = j.optInt("checkpoint"),
        bytes = j.optLong("bytes"),
        error = j.optString("error"),
        readyToFinalize = j.optBoolean("readyToFinalize", false),
        repairStatus = j.optString("repairStatus"),
        repairProgress = j.optInt("repairProgress"),
        originalUri = j.optString("originalUri"),
        savedExtension = j.optString("savedExtension"),
        autoRepairMp4 = j.optBoolean("autoRepairMp4", true),
        userAgent = j.optString("userAgent"),
        audioUrl = j.optString("audioUrl")
    )

    private fun toJson(item: DownloadRecord) = JSONObject().apply {
        put("id", item.id)
        put("title", item.title)
        put("url", item.url)
        put("referer", item.referer)
        put("kind", item.kind)
        put("label", item.label)
        put("destinationTree", item.destinationTree)
        put("status", item.status)
        put("progress", item.progress)
        put("uri", item.uri)
        put("checkpoint", item.checkpoint)
        put("bytes", item.bytes)
        put("error", item.error)
        put("readyToFinalize", item.readyToFinalize)
        put("repairStatus", item.repairStatus)
        put("repairProgress", item.repairProgress)
        put("originalUri", item.originalUri)
        put("savedExtension", item.savedExtension)
        put("autoRepairMp4", item.autoRepairMp4)
        put("userAgent", item.userAgent)
        put("audioUrl", item.audioUrl)
    }

    /** Finished entries kept in the list; unfinished ones are never dropped. */
    internal const val MAX_FINISHED = 1_000
    private const val PROGRESS_SAVE_MS = 2_000L

    // The list in memory is the truth once loaded: progress updates come many times a
    // second, and reading or writing the whole history each time was a major source of lag.
    private var cachedList: List<DownloadRecord>? = null
    private var lastWriteAt = 0L
    /** The saved history could not be read completely: do not judge files by it. */
    private var incomplete = false

    fun read(context: Context): List<DownloadRecord> = synchronized(lock) {
        cachedList?.let { return@synchronized it }
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        val json = runCatching { JSONArray(raw) }.getOrElse { incomplete = true; JSONArray() }
        val list = (0 until json.length()).mapNotNull { index ->
            runCatching { fromJson(json.getJSONObject(index)) }.getOrNull()
        }
        if (list.size != json.length()) incomplete = true
        cachedList = list
        list
    }

    /** Newest first: drops only the oldest finished entries beyond [max]. */
    internal fun trimmed(items: List<DownloadRecord>, max: Int = MAX_FINISHED): List<DownloadRecord> {
        if (items.size <= max) return items
        var finished = 0
        return items.filter { it.status != "完成" || ++finished <= max }
    }

    private fun write(context: Context, items: List<DownloadRecord>) {
        val kept = trimmed(items)
        cachedList = kept
        lastWriteAt = android.os.SystemClock.elapsedRealtime()
        val array = JSONArray()
        kept.forEach { array.put(toJson(it)) }
        val raw = array.toString()
        // apply(): in-memory state updates at once; disk write is asynchronous.
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putString(KEY, raw).apply()
    }

    fun save(context: Context, item: DownloadRecord) = synchronized(lock) {
        val all = read(context).toMutableList()
        val index = all.indexOfFirst { it.id == item.id }
        if (index < 0) all.add(0, item) else all[index] = item
        write(context, all)
    }

    fun add(context: Context, stream: StreamChoice): DownloadRecord {
        val item = DownloadRecord(
            id = System.currentTimeMillis() * 1000 + Random.nextInt(1000),
            title = StreamResolver.safeTitle(stream.title),
            url = stream.url,
            referer = stream.referer,
            kind = stream.kind,
            label = stream.label,
            destinationTree = DownloadSettings.folder(context),
            autoRepairMp4 = DownloadSettings.autoRepairMp4(context),
            userAgent = stream.userAgent,
            audioUrl = stream.audioUrl
        )
        save(context, item)
        return item
    }

    fun get(context: Context, id: Long): DownloadRecord? = read(context).find { it.id == id }

    fun patch(context: Context, id: Long, change: (DownloadRecord) -> DownloadRecord) = synchronized(lock) {
        val all = read(context).toMutableList()
        val index = all.indexOfFirst { it.id == id }
        if (index >= 0) {
            all[index] = change(all[index])
            write(context, all)
        }
    }

    /**
     * For progress numbers: seen at once, saved every other second. When the app is ended in
     * between, the last seconds are simply fetched again.
     */
    fun patchProgress(context: Context, id: Long, change: (DownloadRecord) -> DownloadRecord) = synchronized(lock) {
        if (android.os.SystemClock.elapsedRealtime() - lastWriteAt >= PROGRESS_SAVE_MS) patch(context, id, change)
        else cachedList = read(context).map { if (it.id == id) change(it) else it }
    }

    @Volatile private var interruptedChecked = false

    /** What an entry left by an ended app really is; the same object when nothing was running. */
    internal fun afterInterruption(it: DownloadRecord): DownloadRecord = when {
        it.status !in setOf("完成", "失敗", "已暫停", "待儲存") ->
            it.copy(status = "已暫停", error = "上次下載被系統中斷，請按「繼續」")
        it.repairProgress !in 1..99 -> it
        // The repaired file was already in place; only the old one may be left.
        it.repairStatus.contains("修復完成") ->
            it.copy(repairStatus = "MP4 修復完成，但舊影片可能還在", repairProgress = 100)
        else -> it.copy(repairStatus = "上次修復被系統中斷，請重新開始", repairProgress = 0)
    }

    /** Working files that belong to no entry, and those of a repair (which always starts over). */
    internal fun isLeftover(name: String, ids: Set<Long>): Boolean {
        val id = name.substringBefore('.').toLongOrNull() ?: return false
        return id !in ids || name.contains(".repair-source.") || name.endsWith(".repair.mp4")
    }

    /**
     * Once per app start: nothing can be running yet, so entries still marked as running
     * were cut off when Android ended the app. Show them as paused (Continue resumes them).
     */
    fun pauseInterrupted(context: Context) = synchronized(lock) {
        if (interruptedChecked) return@synchronized
        interruptedChecked = true
        val records = read(context)
        val checked = records.map(::afterInterruption)
        if (checked != records) write(context, checked)
        if (incomplete) return@synchronized
        PendingSaves.cleanUp(context, records)
        val ids = records.mapTo(HashSet()) { it.id }
        val leftovers = java.io.File(context.filesDir, "temp_downloads").listFiles().orEmpty()
            .filter { it.isFile && isLeftover(it.name, ids) }
        if (leftovers.isNotEmpty()) {
            val size = leftovers.sumOf { it.length() }
            leftovers.forEach { it.delete() }
            AppLog.log("下載", "清除無主暫存檔 " + leftovers.size + " 個 " + Mp4Ranges.label(size))
        }
    }

    /**
     * Newly granted folder permissions should also repair transfers that failed
     * because their previously saved destination URI became invalid.
     * Do not redirect completed or actively downloading jobs.
     */
    fun repairFailedDestinations(context: Context, newTree: String): Int = synchronized(lock) {
        val records = read(context)
        var repaired = 0
        val updated = records.map { item ->
            val folderError = item.error.contains("資料夾") ||
                item.error.contains("授權") ||
                item.error.contains("寫入權限") ||
                item.error.contains("permission", ignoreCase = true) ||
                item.error.contains("denied", ignoreCase = true)
            if (item.status == "失敗" && item.uri.isBlank() &&
                item.destinationTree.isNotBlank() && folderError) {
                repaired++
                item.copy(
                    destinationTree = newTree,
                    status = if (item.readyToFinalize) "待儲存" else "已暫停",
                    error = ""
                )
            } else item
        }
        if (repaired > 0) write(context, updated)
        repaired
    }

    fun remove(context: Context, id: Long) = synchronized(lock) {
        write(context, read(context).filterNot { it.id == id })
    }

    fun contentUri(record: DownloadRecord): Uri? =
        record.uri.takeIf(String::isNotBlank)?.let(Uri::parse)
}
