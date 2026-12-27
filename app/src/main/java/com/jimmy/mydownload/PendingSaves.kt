package com.jimmy.mydownload

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Videos being written to the download folder. One that is still noted when the app starts was
 * cut off half way (the app was ended) and is deleted; "Continue" saves the whole video again.
 */
internal object PendingSaves {
    private const val PREF = "pending_saves"
    private const val KEY = "uris"

    private fun prefs(context: Context) = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    private fun read(context: Context): Set<String> =
        prefs(context).getStringSet(KEY, emptySet()).orEmpty().toSet()

    // commit(): the note must be on disk before the app can be ended.
    @Synchronized fun add(context: Context, uri: String) {
        prefs(context).edit().putStringSet(KEY, read(context) + uri).commit()
    }

    /**
     * The video is complete and in the history, or deleted. Call it after
     * [DownloadStore.flush] and BEFORE deleting what the video was made from: a noted video can always be made again.
     */
    @Synchronized fun done(context: Context, uri: String) {
        val all = read(context)
        if (uri in all) prefs(context).edit().putStringSet(KEY, all - uri).commit()
    }

    /** Noted videos that no entry uses. */
    internal fun cutOff(noted: Set<String>, records: List<DownloadRecord>): Set<String> =
        noted - records.flatMap { listOf(it.uri, it.originalUri) }.toSet()

    /** Once per app start, before anything is saved. */
    fun cleanUp(context: Context, records: List<DownloadRecord>) {
        val app = context.applicationContext
        val noted = read(app)
        if (noted.isEmpty()) return
        val broken = cutOff(noted, records)
        Thread {
            (noted - broken).forEach { done(app, it) }
            var deleted = 0
            broken.forEach { text ->
                // Not possible now (e.g. SD card taken out): tried again next time.
                val ok = runCatching {
                    val uri = Uri.parse(text)
                    if (DocumentsContract.isDocumentUri(app, uri))
                        DocumentsContract.deleteDocument(app.contentResolver, uri)
                    else app.contentResolver.delete(uri, null, null) > 0
                }.getOrDefault(false)
                if (ok) { deleted++; done(app, text) }
            }
            AppLog.log("下載", "清除沒存完的影片 " + deleted + " / " + broken.size + " 個")
        }.start()
    }
}

/** Where an HLS download goes on. */
internal object HlsResume {
    /**
     * Parts and bytes to keep. The file is shorter than noted when the phone lost power before
     * everything was written: going on there would leave a hole in the video, so start over.
     */
    fun from(parts: Int, bytes: Long, total: Int, fileBytes: Long): Pair<Int, Long> =
        if (parts in 1..total && bytes in 1..fileBytes) parts to bytes else 0 to 0L
}

/** How far a separate sound download got, kept next to its file: "key parts bytes". */
internal object AudioResume {
    fun key(parts: List<String>): Int =
        (parts.size.toString() + parts.firstOrNull()?.substringBefore('?') +
            parts.lastOrNull()?.substringBefore('?')).hashCode()

    fun note(key: Int, parts: Int, bytes: Long) = "$key $parts $bytes"

    /** Parts and bytes to keep; 0 to 0 when it must start over. */
    fun from(note: String, key: Int, total: Int, fileBytes: Long): Pair<Int, Long> {
        val fields = note.trim().split(' ')
        val parts = fields.getOrNull(1)?.toIntOrNull() ?: 0
        val bytes = fields.getOrNull(2)?.toLongOrNull() ?: 0L
        return if (fields.size == 3 && fields[0] == key.toString() && parts in 1..total &&
            bytes in 1..fileBytes) parts to bytes else 0 to 0L
    }
}
