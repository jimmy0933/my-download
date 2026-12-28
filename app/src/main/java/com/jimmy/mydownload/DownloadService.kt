package com.jimmy.mydownload

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.os.IBinder
import android.os.SystemClock
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

class DownloadService : Service() {
    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_ID = 2026
        private const val ACTION_START = "download"
        private const val ACTION_PAUSE = "pause"
        private const val ACTION_REPAIR = "repair"
        private const val EXTRA_ID = "id"

        fun start(context: Context, id: Long) {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_ID, id)
            })
        }

        fun repair(context: Context, id: Long) {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java).apply {
                action = ACTION_REPAIR
                putExtra(EXTRA_ID, id)
            })
        }

        fun pause(context: Context, id: Long) {
            context.startService(Intent(context, DownloadService::class.java).apply {
                action = ACTION_PAUSE
                putExtra(EXTRA_ID, id)
            })
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<Long, Job>()
    /** Three at a time; the others wait their turn. */
    private val slots = Semaphore(3)
    private val restartAfterStop = ConcurrentHashMap<Long, String>()
    // stopSelf(id) is ignored when a newer start is already on its way; plain stopSelf()
    // killed a download that was added just as the previous one finished.
    @Volatile private var lastStartId = 0
    private var wakeLock: android.os.PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "下載中", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val id = intent?.getLongExtra(EXTRA_ID, -1L) ?: -1L
        if (intent?.action == ACTION_PAUSE) {
            restartAfterStop.remove(id)
            jobs[id]?.cancel()
            DownloadStore.patch(this, id) { record ->
                if (record.status == "完成") pausedRepair(record)
                else record.copy(status = "已暫停")
            }
            if (jobs.isEmpty()) stopSelf(lastStartId)
            return START_NOT_STICKY
        }
        val repairRequest = intent?.action == ACTION_REPAIR
        if (intent?.action != ACTION_START && !repairRequest) {
            if (jobs.isEmpty()) stopSelf(lastStartId)
            return START_NOT_STICKY
        }
        // Always satisfy startForegroundService() before any early return.
        try {
            startForeground(NOTIFICATION_ID, notification(
                if (repairRequest) "準備修復 MP4" else "準備下載", 0
            ))
        } catch (e: IllegalStateException) {
            // Android may refuse (daily background limit used up): say so, do not crash.
            AppLog.error("下載", "系統不允許背景下載", e)
            DownloadStore.patch(this, id) {
                if (repairRequest) it
                else it.copy(status = "已暫停", error = "系統暫時不允許背景下載，請稍後按「繼續」")
            }
            if (jobs.isEmpty()) stopSelf(lastStartId)
            return START_NOT_STICKY
        }
        keepAwake()
        if (id < 0) {
            if (jobs.isEmpty()) stopSelf(lastStartId)
            return START_NOT_STICKY
        }
        jobs[id]?.let { existing ->
            // A rapid Pause -> Continue can arrive before cancelled work finishes.
            // Queue the restart rather than silently dropping the user's request.
            if (existing.isCancelled || !existing.isActive) {
                restartAfterStop[id] = if (repairRequest) ACTION_REPAIR else ACTION_START
            }
            return START_NOT_STICKY
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var hasSlot = false
            try {
                val record = DownloadStore.get(this@DownloadService, id) ?: return@launch
                if (!slots.tryAcquire()) {
                    DownloadStore.patch(this@DownloadService, id) {
                        if (repairRequest) it.copy(repairStatus = "等待其他下載完成", repairProgress = 1)
                        else it.copy(status = "排隊中", error = "")
                    }
                    // Paused while the line above was written: keep that state.
                    coroutineContext.ensureActive()
                    slots.acquire()
                }
                hasSlot = true
                AppLog.log(
                    if (repairRequest) "修復" else "下載",
                    "開始 任務=" + id % 100000 + " kind=" + record.kind + " 畫質=" + record.label +
                        " 網址=" + AppLog.maskNames(record.url.substringBefore('?')).takeLast(90) +
                        " 音訊清單=" + (if (record.audioUrl.isBlank()) "無"
                        else AppLog.maskNames(record.audioUrl.substringBefore('?')).takeLast(70))
                )
                if (repairRequest) {
                    if (record.kind != "hls" || record.status != "完成")
                        throw IOException("只有已完成的 HLS 影片可離線修復 MP4")
                    repairMp4(record)
                } else {
                    when (record.kind) {
                        "mp4" -> downloadMp4(record)
                        "hls" -> downloadHls(record)
                        else -> throw IOException("尚未支援的影片格式")
                    }
                }
            } catch (_: CancellationException) {
                DownloadStore.patch(this@DownloadService, id) {
                    if (repairRequest) it.copy(repairStatus = "已暫停修復", repairProgress = 0)
                    else it.copy(status = "已暫停")
                }
            } catch (e: Exception) {
                AppLog.error(if (repairRequest) "修復" else "下載", "失敗 任務=" + id % 100000, e)
                val reason = friendlyMessage(e)
                DownloadStore.patch(this@DownloadService, id) {
                    if (repairRequest) it.copy(
                        repairStatus = "修復失敗：" + (reason ?: "未知原因"),
                        repairProgress = 0
                    ) else it.copy(status = "失敗", error = reason ?: "下載中斷")
                }
            } finally {
                if (hasSlot) slots.release()
                jobs.remove(id)
                if (DownloadStore.get(this@DownloadService, id) == null) {
                    // Deleted from the list while this was still writing.
                    restartAfterStop.remove(id)
                    listOf(".part", ".mp4", ".audio.part", ".audio.part.pos").forEach {
                        File(tempFile(id).parentFile, id.toString() + it).delete()
                    }
                }
                when (restartAfterStop.remove(id)) {
                    ACTION_REPAIR -> runCatching { repair(this@DownloadService, id) }
                    ACTION_START -> runCatching { start(this@DownloadService, id) }
                    else -> if (jobs.isEmpty()) stopSelf(lastStartId)
                }
            }
        }
        if (jobs.putIfAbsent(id, job) == null) job.start()
        return START_NOT_STICKY
    }

    /** A finished entry: only a repair that is really under way can be paused. */
    private fun pausedRepair(record: DownloadRecord): DownloadRecord =
        if (record.repairProgress in 1..99 && !record.repairStatus.contains("修復完成"))
            record.copy(repairStatus = "已暫停修復", repairProgress = 0)
        else record

    /** Keeps the CPU on while downloading with the screen off (released with the service). */
    private fun keepAwake() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            wakeLock = getSystemService(android.os.PowerManager::class.java)
                .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "myX:download")
                .apply { setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L) }
        }
    }

    /** Android 15 caps dataSync foreground services at ~6h; stop cleanly instead of crashing. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        pauseAllForTimeout()
    }

    override fun onTimeout(startId: Int) {
        pauseAllForTimeout()
    }

    private fun pauseAllForTimeout() {
        jobs.keys.toList().forEach { id ->
            restartAfterStop.remove(id)
            jobs[id]?.cancel()
            DownloadStore.patch(this, id) { record ->
                if (record.status == "完成") pausedRepair(record)
                else record.copy(status = "已暫停",
                    error = "系統限制背景下載時間，已暫停；請按「繼續」")
            }
        }
        stopSelf()
    }

    /** Android reports a full disk as ENOSPC; say what it means and what to do. */
    private fun friendlyMessage(e: Exception): String? {
        val text = e.message.orEmpty()
        return if (text.contains("ENOSPC") || text.contains("No space left", true))
            "手機儲存空間不足，請清出空間後按「繼續」重試。" else e.message
    }

    private fun requireSpace(need: Long, what: String) {
        val free = StatFs(filesDir.absolutePath).availableBytes
        if (free < need) {
            throw IOException(
                "手機儲存空間不足：" + what + "約需 " + Mp4Ranges.label(need) +
                    "，目前只剩 " + Mp4Ranges.label(free) + "。請先清出空間，再按「繼續」。"
            )
        }
    }

    private fun notifyDone(item: DownloadRecord) {
        val notice = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("下載完成")
            .setContentText(item.title)
            .setAutoCancel(true)
            .setContentIntent(MainActivity.downloadsIntent(this, item.id))
            .build()
        // Own id: stopping the foreground service must not remove it, and
        // concurrent downloads must not overwrite each other.
        getSystemService(NotificationManager::class.java)
            .notify(10000 + (item.id % 100000L).toInt(), notice)
    }

    private fun notification(title: String, percentage: Int): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("myX")
            .setContentText(title)
            .setOnlyAlertOnce(true)
            .setProgress(100, percentage.coerceIn(0, 100), percentage <= 0)
            .setOngoing(percentage < 100)
            .setContentIntent(MainActivity.downloadsIntent(this))
            .build()

    private fun progress(
        item: DownloadRecord, status: String, pct: Int,
        bytes: Long? = null, checkpoint: Int? = null
    ) {
        // A paused/cancelled job must not overwrite the "paused" state.
        if (jobs[item.id]?.isActive != true) return
        DownloadStore.patchProgress(this, item.id) {
            it.copy(status = status, progress = pct,
                bytes = bytes ?: it.bytes, checkpoint = checkpoint ?: it.checkpoint, error = "")
        }
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, notification(item.title, pct))
    }

    private fun tempFile(id: Long): File {
        val dir = File(filesDir, "temp_downloads")
        dir.mkdirs()
        return File(dir, id.toString() + ".part")
    }

    private suspend fun downloadMp4(item: DownloadRecord) {
        val partial = tempFile(item.id)
        if ((item.readyToFinalize || item.status == "待儲存") &&
            partial.isFile && partial.length() > 0L) {
            verifyMp4Downloaded(partial)
            finish(item, partial, "mp4", "video/mp4")
            return
        }

        var current = if (partial.isFile) partial.length() else 0L
        val isXMedia = runCatching {
            val host = URL(item.url).host.lowercase()
            host == "video.twimg.com"
        }.getOrDefault(false)
        progress(item, "正在連線影片來源", 0, current)

        // X's CDN may serve 206 chunks even if a request asked for the remaining
        // file. Keep requesting the next range until Content-Range says all
        // bytes have arrived. Other servers may return a complete HTTP 200.
        var lastTotal: Long? = null
        var drops = 0
        var droppedAt = -1L
        for (requestNumber in 0 until 1024) {
            coroutineContext.ensureActive()
            val request = BrowserMediaRequest.builder(item.url, item.referer, item.userAgent)
                .apply {
                    if (current > 0L || isXMedia) {
                        header("Range", "bytes=" + current + "-")
                    }
                }.build()

            var restart = false
            var finished = false
            try { StreamResolver.client.newCall(request).execute().use { response ->
                if (response.code == 416) {
                    val total = Mp4Ranges.totalFor416(response.header("Content-Range"))
                    if (total != null && total == current && partial.isFile) {
                        finished = true
                    } else {
                        restart = true
                    }
                } else {
                    if (response.code != 200 && response.code != 206) {
                        val detail = if (response.code == 401 || response.code == 403)
                            "（X 影片可能已過期或站方不允許直接下載，請回到貼文播放後重新偵測）"
                        else ""
                        throw HttpStatusException(response.code, "MP4 來源 HTTP " + response.code + detail)
                    }
                    val mime = response.header("Content-Type").orEmpty().lowercase()
                    if (mime.contains("text/html") || mime.contains("application/json")) {
                        throw WrongSourceException("下載網址回傳網頁而不是 MP4 影片")
                    }
                    val range = if (response.code == 206)
                        Mp4Ranges.parse(response.header("Content-Range")) else null
                    if (response.code == 206 && range == null) {
                        throw WrongSourceException("影片伺服器沒有提供完整的 Content-Range，無法確保下載完整")
                    }
                    if (range != null && range.start != current) {
                        throw WrongSourceException("影片伺服器的續傳位置不一致：" +
                            range.start + " / " + current)
                    }
                    val append = current > 0L && response.code == 206
                    if (!append) current = 0L
                    val body = response.body ?: throw IOException("影片伺服器回傳空白內容")
                    val total = Mp4Ranges.totalForResponse(
                        response.code,
                        response.header("Content-Range"),
                        body.contentLength().takeIf { it > 0L }
                    )
                    lastTotal = total
                    var updated = 0L
                    var fetched = 0L
                    FileOutputStream(partial, append).use { output ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(65536)
                            while (true) {
                                coroutineContext.ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                current += count
                                fetched += count
                                val now = SystemClock.elapsedRealtime()
                                if (now - updated > 400L) {
                                    updated = now
                                    val percent = if (total != null && total > 0L)
                                        (current * 93L / total).toInt().coerceIn(0, 93) else 0
                                    progress(
                                        item,
                                        "下載中 " + (current / 1024L) + " KB" +
                                            if (total != null) " / " + (total / 1024L) + " KB"
                                            else "",
                                        percent, current
                                    )
                                }
                            }
                        }
                    }
                    if (fetched <= 0L) throw IOException("來源未回傳任何 MP4 影片資料")
                    if (range != null) {
                        if (fetched != range.length) {
                            throw IOException("MP4 分段資料不完整：" +
                                fetched + " / " + range.length)
                        }
                        if (total != null && current > total) {
                            throw WrongSourceException("MP4 接收資料超過影片總大小")
                        }
                        if (total != null && current == total) {
                            finished = true
                        } else if (fetched < 1024L) {
                            throw WrongSourceException("伺服器只回傳 " + fetched +
                                " bytes，無法取得完整影片")
                        }
                    } else {
                        if (total != null && current != total) {
                            throw IOException("MP4 下載不完整：" + current + " / " + total)
                        }
                        finished = true
                    }
                }
            } } catch (e: IOException) {
                coroutineContext.ensureActive()
                // An answer that will be the same next time; everything else may be a drop
                // (OkHttp reports some of them as a plain IOException).
                if (e is WrongSourceException) throw e
                current = if (partial.isFile) partial.length() else 0L
                if (current > droppedAt) drops = 0
                droppedAt = current
                val wait = SegmentRetry.delayMs(++drops, (e as? HttpStatusException)?.code, e.message) ?: throw e
                AppLog.log("下載", "連線中斷，續傳第 " + drops + " 次 " + e.javaClass.simpleName)
                reportStatus(item, "連線中斷，自動重試中")
                kotlinx.coroutines.delay(wait)
                continue
            }

            if (restart) {
                partial.delete()
                current = 0L
                if (requestNumber > 0) throw IOException("來源不接受續傳，請重新偵測影片")
                continue
            }
            if (finished) {
                verifyMp4Downloaded(partial)
                toDisk(partial)
                DownloadStore.patch(this, item.id) {
                    it.copy(readyToFinalize = true, status = "待儲存",
                        bytes = partial.length(), progress = 94)
                }
                finish(item, partial, "mp4", "video/mp4")
                return
            }
        }
        throw IOException("影片分段下載次數過多，已保存 " +
            (partial.length() / 1024L) + " KB" +
            (lastTotal?.let { " / " + (it / 1024L) + " KB" } ?: "") +
            "，可以按「繼續」再下載")
    }

    /** Really written, not just handed to Android: also there after a sudden power loss. */
    private fun toDisk(file: File) {
        java.io.RandomAccessFile(file, "rw").use { it.fd.sync() }
    }

    private fun verifyMp4Downloaded(partial: File) {
        val size = partial.takeIf { it.isFile }?.length() ?: 0L
        if (!Mp4Ranges.isPlausibleVideoSize(size)) {
            throw IOException("MP4 只有 " + Mp4Ranges.label(size) +
                "，很可能只是 X 播放器的初始化片段，非完整影片。請返回 X 選擇 HLS 來源。")
        }
        val header = ByteArray(12)
        partial.inputStream().use { input ->
            var offset = 0
            while (offset < 12) {
                val n = input.read(header, offset, 12 - offset)
                if (n < 0) break
                offset += n
            }
            if (offset != 12) throw IOException("MP4 標頭不完整")
        }
        val atom = String(header, 4, 4, Charsets.US_ASCII)
        if (atom !in setOf("ftyp", "styp")) {
            throw IOException("MP4 回應沒有有效容器標頭")
        }
        verifyMp4(partial)
    }

    private class HttpStatusException(
        val code: Int, message: String = "片段 HTTP $code"
    ) : IOException(message)

    /** The source answered, but not with something that can be downloaded. */
    private class WrongSourceException(message: String) : IOException(message)

    /** Appends one HLS part to [target]; rides out a dropped connection for about two minutes. */
    private suspend fun appendSegment(
        item: DownloadRecord, address: String, target: File, name: String, status: String
    ) {
        val before = target.length()
        var failures = 0
        while (true) {
            coroutineContext.ensureActive()
            try {
                java.io.RandomAccessFile(target, "rw").use { it.setLength(before) }
                val request = BrowserMediaRequest.builder(address, item.referer, item.userAgent).build()
                StreamResolver.client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw HttpStatusException(response.code)
                    val body = response.body ?: throw IOException("內容是空的")
                    FileOutputStream(target, true).use { output ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(65536)
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n)
                            }
                        }
                    }
                }
                if (failures > 0) reportStatus(item, status)
                return
            } catch (e: Exception) {
                coroutineContext.ensureActive()
                val wait = SegmentRetry.delayMs(++failures, (e as? HttpStatusException)?.code, e.message)
                    ?: throw IOException(name + " 失敗：" + e.message, e)
                AppLog.log("下載", name + " 第 " + failures + " 次重試 " + e.javaClass.simpleName)
                reportStatus(item, "連線中斷，自動重試中")
                kotlinx.coroutines.delay(wait)
            }
        }
    }

    /** Changes the status text only; the progress stays where it is. */
    private fun reportStatus(item: DownloadRecord, status: String) =
        progress(item, status, DownloadStore.get(this, item.id)?.progress ?: 0)

    private data class Segments(
        val list: List<String>, val fragmented: Boolean, val audioUrl: String = ""
    )

    private fun parseSegments(
        text: String, base: String, referer: String, userAgent: String = ""
    ): Segments {
        if (!text.trimStart().startsWith("#EXTM3U")) throw IOException("M3U8 內容格式錯誤")
        if (text.contains("#EXT-X-KEY:", true) || text.contains("#EXT-X-SESSION-KEY:", true)) {
            throw IOException("加密 HLS 不支援")
        }
        if (text.contains("#EXT-X-BYTERANGE:", true) || text.contains("#EXT-X-DISCONTINUITY", true)) {
            throw IOException("此 HLS 使用尚未支援的串流格式")
        }
        if (text.contains("#EXT-X-STREAM-INF:", true)) {
            val best = StreamResolver.parseManifest(text, base, "影片", referer).first()
            val token = runCatching { base.toHttpUrl().queryParameter("access_token") }.getOrNull()
            val next = if (token.isNullOrBlank() || !Av01Resolver.isCdnUrl(best.url)) best.url else
                best.url.toHttpUrl().newBuilder().addQueryParameter("access_token", token)
                    .build().toString()
            val inner = parseSegments(StreamResolver.fetchText(next, referer, userAgent),
                next, referer, userAgent)
            val audio = best.audioUrl.takeIf { it.isNotBlank() }?.let { raw ->
                if (token.isNullOrBlank() || !Av01Resolver.isCdnUrl(raw) ||
                    raw.toHttpUrl().queryParameter("access_token") != null) raw
                else raw.toHttpUrl().newBuilder()
                    .addQueryParameter("access_token", token).build().toString()
            }.orEmpty()
            return inner.copy(audioUrl = inner.audioUrl.ifBlank { audio })
        }
        val token = runCatching { base.toHttpUrl().queryParameter("access_token") }.getOrNull()
        fun absolute(raw: String): String {
            val address = URL(URL(base), raw).toString()
            if (!address.startsWith("https://")) throw IOException("不支援非 HTTPS 片段")
            if (token.isNullOrBlank() || !Av01Resolver.isCdnUrl(address)) return address
            val url = address.toHttpUrl()
            return if (url.queryParameter("access_token") != null) address else
                url.newBuilder().addQueryParameter("access_token", token).build().toString()
        }
        if (StreamResolver.isLive(text)) throw IOException("直播還沒結束，無法下載完整影片，請等直播結束後再試")
        val segments = mutableListOf<String>()
        var fragmented = false
        var mediaSegments = 0
        for (line in text.lines().map(String::trim)) {
            if (line.startsWith("#EXT-X-MAP:", true)) {
                val init = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.get(1)
                    ?: throw IOException("缺少 HLS 初始化片段")
                segments += absolute(init)
                fragmented = true
            } else if (line.isNotBlank() && !line.startsWith("#")) {
                mediaSegments++
                segments += absolute(line)
                if (line.substringBefore('?').endsWith(".m4s", true)) fragmented = true
            }
        }
        if (mediaSegments == 0) {
            throw IOException("HLS 只有初始化資料，沒有實際的影片片段")
        }
        if (segments.size > 20000) throw IOException("影片片段數量過多")
        return Segments(segments, fragmented)
    }

    private suspend fun downloadHls(original: DownloadRecord) {
        var item = original
        val partial = tempFile(item.id)

        // Older releases reached 96% after all segments were downloaded, but
        // accidentally reset checkpoint and byte count. Preserve and finalize
        // that local file instead of truncating it and re-downloading everything.
        // A resume after "MP4 done, saving failed" (e.g. folder full): just save that MP4.
        val builtMp4 = File(partial.parentFile, item.id.toString() + ".mp4")
        if (item.readyToFinalize && !partial.isFile && builtMp4.isFile && builtMp4.length() > 0L) {
            verifyMp4(builtMp4)
            requireSpace(builtMp4.length() + 32L * 1024L * 1024L, "儲存影片")
            AppLog.log("合併", "使用已建立的 MP4 繼續儲存 " + Mp4Ranges.label(builtMp4.length()))
            finish(item, builtMp4, "mp4", "video/mp4")
            return
        }
        val legacyCompleted = item.progress >= 96 && item.checkpoint == 0 &&
            partial.isFile && partial.length() > 0L
        if ((item.readyToFinalize || legacyCompleted) && partial.isFile && partial.length() > 0L) {
            DownloadStore.patch(this, item.id) {
                it.copy(readyToFinalize = true, status = "準備整理已下載影片",
                    bytes = partial.length(), error = "")
            }
            finalizeHls(item, partial, isFragmentedMp4(partial))
            return
        }

        progress(item, "解析串流中", item.progress)
        if (Av01Resolver.supports(item.referer)) {
            val refreshed = runCatching { Av01Resolver.inspect(item.referer) }
                .getOrNull()?.firstOrNull { it.label == item.label }
            if (refreshed != null) {
                item = item.copy(url = refreshed.url)
                // patch, not save: save would bring back an entry deleted meanwhile.
                DownloadStore.patch(this, item.id) { it.copy(url = refreshed.url) }
            }
        }
        val manifest = StreamResolver.fetchText(item.url, item.referer, item.userAgent)
        val sources = parseSegments(manifest, item.url, item.referer, item.userAgent)
        AppLog.log("下載", "HLS 片段=" + sources.list.size + " fMP4=" + sources.fragmented +
            " 獨立音訊=" + (item.audioUrl.isNotBlank() || sources.audioUrl.isNotBlank()))
        val saved = DownloadStore.get(this, item.id) ?: item
        val (count, bytesSaved) =
            HlsResume.from(saved.checkpoint, saved.bytes, sources.list.size, partial.length())
        if (count == 0 && saved.checkpoint > 0)
            AppLog.log("下載", "暫存檔比紀錄短，從頭下載")
        java.io.RandomAccessFile(partial, "rw").use { it.setLength(bytesSaved) }
        var lastHlsReport = 0L
        for (index in count until sources.list.size) {
            coroutineContext.ensureActive()
            appendSegment(item, sources.list[index], partial, "片段 " + (index + 1), "下載中")
            // Persisting history rewrites the whole JSON list; do it at most a few
            // times per second. A stale checkpoint only re-fetches a few segments.
            val now = SystemClock.elapsedRealtime()
            if (now - lastHlsReport >= 600L || index + 1 == sources.list.size) {
                lastHlsReport = now
                val pct = ((index + 1) * 93 / sources.list.size).coerceAtMost(93)
                progress(item, "下載中", pct, partial.length(), index + 1)
            }
        }

        coroutineContext.ensureActive()
        // X serves audio as a separate playlist; without it the saved video is silent.
        val audioPlaylist = item.audioUrl.ifBlank { sources.audioUrl }
        if (audioPlaylist.isNotBlank()) {
            downloadAudio(item, audioPlaylist, audioFile(item.id))
            AppLog.log("下載", "音訊下載完成 " + Mp4Ranges.label(audioFile(item.id).length()) +
                " " + probe(audioFile(item.id)))
        }
        coroutineContext.ensureActive()
        toDisk(partial)
        if (audioPlaylist.isNotBlank()) toDisk(audioFile(item.id))
        // The complete source is on disk. This state survives process death
        // and ensures Pause -> Continue can resume without network access.
        DownloadStore.patch(this, item.id) {
            it.copy(readyToFinalize = true, status = "準備整理已下載影片",
                progress = 94, checkpoint = sources.list.size, bytes = partial.length(), error = "")
        }
        finalizeHls(item, partial, sources.fragmented)
    }

    /** One-line description of a media file: tracks, size, and each track's first sample. */
    private fun probe(file: File): String {
        if (!file.isFile) return "檔案不存在"
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            buildString {
                append("軌道=").append(extractor.trackCount)
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    append(" [").append(i).append(' ')
                        .append(format.getString(MediaFormat.KEY_MIME).orEmpty())
                    if (format.containsKey(MediaFormat.KEY_WIDTH)) {
                        append(' ').append(format.getInteger(MediaFormat.KEY_WIDTH)).append('x')
                            .append(format.getInteger(MediaFormat.KEY_HEIGHT))
                    }
                    if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        append(" 長度=").append(format.getLong(MediaFormat.KEY_DURATION) / 1000)
                            .append("ms")
                    }
                    extractor.selectTrack(i)
                    append(" 首個樣本=").append(extractor.sampleTime).append("us/")
                        .append(extractor.sampleSize).append("B")
                    extractor.unselectTrack(i)
                    append(']')
                }
            }
        } catch (e: Exception) {
            "probe失敗：" + e.message
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun describeTracks(file: File): String {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            if (extractor.trackCount == 0) "無" else
                (0 until extractor.trackCount).joinToString(",") {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty()
                }
        } catch (e: Exception) {
            "無法讀取"
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun hasAudioTrack(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            (0 until extractor.trackCount).any {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty()
                    .startsWith("audio/")
            }
        } catch (_: Exception) {
            true // cannot tell; do not raise a false alarm
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun audioFile(id: Long): File {
        val dir = File(filesDir, "temp_downloads")
        dir.mkdirs()
        return File(dir, id.toString() + ".audio.part")
    }

    /** Downloads the separate HLS audio playlist (small) into [target], continuing a paused one. */
    private suspend fun downloadAudio(item: DownloadRecord, playlist: String, target: File) {
        progress(item, "下載音訊", 93)
        val text = StreamResolver.fetchText(playlist, item.referer, item.userAgent)
        val audio = parseSegments(text, playlist, item.referer, item.userAgent)
        val position = File(target.path + ".pos")
        val key = AudioResume.key(audio.list)
        val (have, bytes) = AudioResume.from(
            runCatching { position.readText() }.getOrDefault(""), key, audio.list.size, target.length())
        if (have > 0) {
            java.io.RandomAccessFile(target, "rw").use { it.setLength(bytes) }
            AppLog.log("下載", "音訊從第 " + (have + 1) + " / " + audio.list.size + " 段繼續")
        } else target.delete()
        for (index in have until audio.list.size) {
            coroutineContext.ensureActive()
            appendSegment(item, audio.list[index], target, "音訊片段 " + (index + 1), "下載音訊")
            position.writeText(AudioResume.note(key, index + 1, target.length()))
        }
        position.delete()
        if (target.length() <= 0L) throw IOException("音訊下載內容是空的")
    }

    private fun isFragmentedMp4(file: File): Boolean {
        if (file.length() < 12L) return false
        return runCatching {
            file.inputStream().use { input ->
                val header = ByteArray(12)
                if (input.read(header) < 8) return@use false
                val atom = String(header, 4, 4, Charsets.US_ASCII)
                atom in setOf("ftyp", "styp", "moov", "moof")
            }
        }.getOrDefault(false)
    }

    /**
     * Remux with observable progress and user-controlled cancellation.
     * No time-based abort: long videos may take as long as needed.
     * Unsupported or malformed streams still surface real errors.
     */
    private suspend fun finalizeHls(item: DownloadRecord, partial: File, fragmented: Boolean) {
        coroutineContext.ensureActive()
        val audio = audioFile(item.id).takeIf { it.isFile && it.length() > 0L }
        // Separate audio can only be delivered by remuxing, regardless of the
        // "keep original stream" setting.
        // Muxing writes a second file and the final copy a third, so check up front
        // instead of failing minutes later with a cryptic ENOSPC.
        if (!item.autoRepairMp4 && audio == null) {
            requireSpace(partial.length() + 64L * 1024L * 1024L, "儲存影片")
        } else {
            // The MP4 is written next to the source (~source + audio); the source and audio
            // are then deleted BEFORE the copy to the download folder, so about one extra
            // copy is needed, not two (a 900MB clip used to ask for ~1.9GB free).
            requireSpace(
                partial.length() + (audio?.length() ?: 0L) + 64L * 1024L * 1024L,
                "整理並儲存影片"
            )
        }
        if (!item.autoRepairMp4 && audio == null) {
            // Do not call an initialization-only fMP4 or TS a completed movie.
            verifyMp4(partial)
            val ext = if (fragmented) "mp4" else "ts"
            val mime = if (fragmented) "video/mp4" else "video/mp2t"
            finish(
                item, partial, ext, mime,
                "已依設定保留原始串流（未自動整理 MP4）。如需快轉索引，請到設定 → 影片修復手動選擇。"
            )
            return
        }
        progress(item, "重新封裝 MP4（可暫停）", 94)
        val mp4 = File(partial.parentFile, item.id.toString() + ".mp4")
        val job = coroutineContext[Job]
        var remuxFailure: Throwable? = null
        AppLog.log("合併", "影像原始檔 " + Mp4Ranges.label(partial.length()) + " " + probe(partial))

        // One mux attempt: remux, then check the result really has playable frames.
        // A bad result must never fail the whole download, so errors are returned
        // as "false" and the next, simpler fallback is tried.
        fun tryMux(withAudio: Boolean): Boolean {
            mp4.delete() // a previous interrupted remux may leave a partial MP4
            return try {
                remuxToMp4(partial, mp4, job, audio = if (withAudio) audio else null) { percentage ->
                    progress(item, "正在建立可快轉 MP4", percentage)
                }
                if (mp4.isFile && mp4.length() > 0L) {
                    verifyMp4(mp4)
                    AppLog.log("合併", (if (withAudio) "影像+音訊" else "僅影像") + " 成功 " +
                        Mp4Ranges.label(mp4.length()) + " " + probe(mp4))
                    true
                } else {
                    AppLog.log("合併", (if (withAudio) "影像+音訊" else "僅影像") + " 沒有產生檔案")
                    false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                remuxFailure = e
                AppLog.error("合併", (if (withAudio) "影像+音訊" else "僅影像") +
                    " 失敗，輸出檔 " + Mp4Ranges.label(mp4.length()) + " " + probe(mp4), e)
                false
            }
        }

        // 1) video + separate audio, 2) video only, 3) the raw stream.
        var indexed = tryMux(audio != null)
        var audioDropped = false
        if (!indexed && audio != null) {
            coroutineContext.ensureActive()
            audioDropped = true
            indexed = tryMux(false)
        }
        coroutineContext.ensureActive()
        if (indexed) {
            // Say so on the download card when the saved file has no sound.
            val audioNote = when {
                audioDropped ->
                    "音訊合併失敗，已儲存沒有聲音的影片。" +
                        (remuxFailure?.message?.let { "原因：" + it.take(100) } ?: "")
                hasAudioTrack(mp4) -> ""
                audio != null -> "警告：音訊已下載，但合併後的影片沒有音訊軌。"
                item.audioUrl.isBlank() ->
                    "注意：這個來源沒有找到獨立的音訊來源，影片可能沒有聲音。請改選有「畫質＋HLS」的完整來源重新偵測。"
                else -> "警告：音訊檔遺失，影片沒有聲音，請重新下載。"
            }
            // The MP4 is verified: free the source + audio first so the copy to the
            // download folder fits. If saving fails, a resume finds this MP4 and only saves.
            toDisk(mp4)
            partial.delete()
            audioFile(item.id).delete()
            finish(item, mp4, "mp4", "video/mp4", audioNote)
        } else {
            mp4.delete()
            try {
                verifyMp4(partial)
            } catch (e: IOException) {
                // Say what was actually on disk so the cause can be told apart.
                throw IOException(
                    e.message + "（原始串流 " + Mp4Ranges.label(partial.length()) +
                        "，軌道：" + describeTracks(partial) +
                        (remuxFailure?.message?.let { "；合併錯誤：" + it.take(80) }.orEmpty()) +
                        "）", e
                )
            }
            val extension = if (fragmented) "mp4" else "ts"
            val kind = if (fragmented) "video/mp4" else "video/mp2t"
            val note = (if (audio != null) "音訊合併失敗，影片可能沒有聲音。" else "") +
                "MP4 整理無法完成，已保留原始串流。" +
                (remuxFailure?.message?.let { "原因：" + it.take(140) } ?: "")
            if (finish(item, partial, extension, kind, note)) audioFile(item.id).delete()
        }
    }

    /** False: saved, but the history is not on disk yet, so the working files are kept. */
    private suspend fun finish(
        item: DownloadRecord, file: File, ext: String, mime: String, note: String = ""
    ): Boolean {
        coroutineContext.ensureActive()
        progress(item, "正在儲存影片", 98)
        val uri = saveVideo(item, file, ext, mime)
        if (DownloadStore.get(this, item.id) == null) {
            if (runCatching { deleteSavedVideo(Uri.parse(uri)) }.getOrDefault(false)) PendingSaves.done(this, uri)
            throw CancellationException("已刪除")
        }
        DownloadStore.patch(this, item.id) {
            it.copy(status = "完成", progress = 100, uri = uri,
                error = note, bytes = file.length(), checkpoint = 0,
                readyToFinalize = false, savedExtension = ext)
        }
        val recorded = DownloadStore.flush(this)
        if (recorded) {
            PendingSaves.done(this, uri) // before the source is deleted
            file.delete()
        }
        notifyDone(item)
        return recorded
    }

    private suspend fun saveVideo(
        item: DownloadRecord, file: File, ext: String, mime: String,
        repairing: Boolean = false
    ): String {
        val name = StreamResolver.safeTitle(item.title) + "_" +
            System.currentTimeMillis().toString() + "." + ext
        val tree = item.destinationTree
        if (tree.isNotBlank()) {
            // Let DocumentsProvider enforce the actual SAF grant. Comparing a saved
            // tree Uri to persistedUriPermissions by object equality incorrectly
            // rejects valid grants returned in different URI forms by some providers.
            val uri = try {
                val root = Uri.parse(tree)
                val parent = DocumentsContract.buildDocumentUriUsingTree(
                    root, DocumentsContract.getTreeDocumentId(root)
                )
                DocumentsContract.createDocument(contentResolver, parent, mime, name)
                    ?: throw IOException("無法在所選資料夾新增影片，請確認資料夾允許寫入")
            } catch (e: SecurityException) {
                throw IOException("自訂資料夾的 Android 授權已失效，請在設定重新選擇下載資料夾", e)
            } catch (e: IllegalArgumentException) {
                throw IOException("儲存的資料夾位置已失效，請在設定重新選擇", e)
            }
            PendingSaves.add(this, uri.toString())
            try {
                contentResolver.openOutputStream(uri, "w")?.use { target ->
                    copyVideoWithProgress(item, file, target, repairing)
                } ?: throw IOException("Android 無法開啟所選資料夾的檔案")
                return uri.toString()
            } catch (e: Exception) {
                if (runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }.getOrDefault(false))
                    PendingSaves.done(this, uri.toString())
                if (e is CancellationException) throw e
                if (e is SecurityException) {
                    throw IOException("自訂資料夾寫入權限已失效，請到設定重新授權", e)
                }
                throw IOException("儲存影片至自訂資料夾失敗：" + (e.message ?: "儲存裝置拒絕寫入"), e)
            }
        }
        val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/MyDownload")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: throw IOException("無法建立影片檔")
        PendingSaves.add(this, uri.toString())
        try {
            contentResolver.openOutputStream(uri)?.use { target ->
                copyVideoWithProgress(item, file, target, repairing)
            } ?: throw IOException("無法寫入影片")
            contentResolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
            return uri.toString()
        } catch (e: Exception) {
            if (runCatching { contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false))
                PendingSaves.done(this, uri.toString())
            throw e
        }
    }

    private suspend fun copyVideoWithProgress(
        item: DownloadRecord, source: File, target: java.io.OutputStream,
        repairing: Boolean = false
    ) {
        val total = source.length().coerceAtLeast(1L)
        var copied = 0L
        var lastReport = 0L
        source.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                coroutineContext.ensureActive()
                val size = input.read(buffer)
                if (size < 0) break
                target.write(buffer, 0, size)
                copied += size
                val now = SystemClock.elapsedRealtime()
                if (now - lastReport > 450L) {
                    lastReport = now
                    val sizeMB = total / (1024 * 1024)
                    val copiedMB = copied / (1024 * 1024)
                    val percent = 98 + (copied * 1L / total).toInt().coerceIn(0, 1)
                    if (repairing) repairProgress(item,
                        "正在儲存修復後的 MP4 $copiedMB / $sizeMB MB",
                        (90 + (copied * 9L / total).toInt()).coerceIn(90, 99))
                    else progress(item, "正在寫入手機 $copiedMB / $sizeMB MB", percent)
                }
            }
        }
        target.flush()
        // Really written before what it was made from is deleted. Not every folder can say so.
        (target as? FileOutputStream)?.let { out ->
            runCatching { out.fd.sync() }.onFailure { AppLog.log("下載", "無法確認寫入 " + it.javaClass.simpleName) }
        }
        coroutineContext.ensureActive()
    }

    private fun repairProgress(item: DownloadRecord, stage: String, percent: Int) {
        if (jobs[item.id]?.isActive != true) return
        DownloadStore.patchProgress(this, item.id) {
            it.copy(repairStatus = stage, repairProgress = percent.coerceIn(0, 100))
        }
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, notification(stage, percent))
    }

    /**
     * Repair a previously completed raw TS or fragmented stream in place.
     * Only local content:// URI is read. We never re-fetch the remote video.
     * The original video is left untouched if conversion or saving fails.
     */
    private suspend fun repairMp4(item: DownloadRecord) {
        val original = item.uri.takeIf { it.isNotBlank() }
            ?: throw IOException("沒有可修復的原始影片")
        val originalUri = Uri.parse(original)
        val originalSize = runCatching {
            contentResolver.query(
                originalUri, arrayOf(OpenableColumns.SIZE), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else -1L
            } ?: -1L
        }.getOrDefault(-1L)

        // Copying the source and writing the MP4 consumes temporary storage.
        // Give the user a clear error instead of silently filling app storage.
        if (originalSize > 0L) {
            val space = StatFs(filesDir.absolutePath).availableBytes
            val required = originalSize * 2L + 64L * 1024L * 1024L
            if (space < required) {
                throw IOException("手機暫存空間不足。修復約需 " +
                    (required / (1024L * 1024L)) + " MB，可先釋放空間")
            }
        }

        val folder = tempFile(item.id).parentFile
            ?: throw IOException("無法建立影片暫存目錄")
        val sourceExtension = when {
            item.savedExtension in setOf("ts", "mp4") -> item.savedExtension
            contentResolver.getType(originalUri) == "video/mp2t" -> "ts"
            else -> "mp4"
        }
        val source = File(folder, item.id.toString() + ".repair-source." + sourceExtension)
        val mp4 = File(folder, item.id.toString() + ".repair.mp4")
        source.delete()
        mp4.delete()
        try {
            repairProgress(item, "讀取已下載影片", 2)
            contentResolver.openInputStream(originalUri)?.use { input ->
                FileOutputStream(source).use { output ->
                    val buffer = ByteArray(131072)
                    var readBytes = 0L
                    var lastReport = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        output.write(buffer, 0, size)
                        readBytes += size
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastReport > 500L) {
                            lastReport = now
                            val pct = if (originalSize > 0) {
                                (3L + readBytes * 20L / originalSize).toInt().coerceIn(3, 23)
                            } else 12
                            repairProgress(item, "複製原始影片 " +
                                (readBytes / (1024L * 1024L)) + " MB", pct)
                        }
                    }
                }
            } ?: throw IOException("無法讀取已保存的原始影片")
            if (source.length() == 0L) throw IOException("原始影片內容是空的")
            coroutineContext.ensureActive()

            repairProgress(item, "正在重建可快轉 MP4", 24)
            remuxToMp4(
                source, mp4, coroutineContext[Job],
                progressMin = 25, progressMax = 88
            ) { percentage ->
                repairProgress(item, "重新封裝 MP4", percentage)
            }

            if (!mp4.isFile || mp4.length() < 1024L)
                throw IOException("無法產生完整 MP4 檔案")
            verifyMp4(mp4)
            coroutineContext.ensureActive()

            repairProgress(item, "儲存修復後的 MP4", 90)
            val newUri = saveVideo(
                item.copy(title = item.title + "_fixed"),
                mp4, "mp4", "video/mp4", repairing = true
            )
            val savedUri = Uri.parse(newUri)
            // Safeguard against deleting the only usable copy: validate the
            // saved output first, then persist the new download history target.
            // If these fail, the original content URI remains untouched.
            try {
                verifySavedMp4(savedUri, mp4.length())
            } catch (e: Exception) {
                if (runCatching { deleteSavedVideo(savedUri) }.getOrDefault(false)) PendingSaves.done(this, newUri)
                throw IOException("修復檔儲存驗證失敗，舊影片已保留：" + (e.message ?: "無法讀取"), e)
            }
            // No pause from here on: the new file is complete and must get its entry.
            DownloadStore.patch(this, item.id) { record ->
                record.copy(
                    uri = newUri,
                    originalUri = original,
                    status = "完成", progress = 100,
                    error = "", savedExtension = "mp4",
                    repairStatus = "MP4 修復完成，正在清理舊影片",
                    repairProgress = 99
                )
            }
            if (DownloadStore.get(this, item.id)?.uri != newUri) {
                // The entry was deleted meanwhile: nothing would ever point to the new file.
                if (runCatching { deleteSavedVideo(savedUri) }.getOrDefault(false)) PendingSaves.done(this, newUri)
                throw IOException("無法更新修復紀錄，舊影片保留")
            }
            val recorded = DownloadStore.flush(this)
            if (recorded) PendingSaves.done(this, newUri) // before the old video is deleted

            // The new MP4 is verified and is now the active record. Only now
            // delete the old SAF/MediaStore file; failure is visible and retryable.
            val originalDeleted = recorded && newUri != original &&
                runCatching { deleteSavedVideo(originalUri) }.getOrDefault(false)
            DownloadStore.patch(this, item.id) { record ->
                record.copy(
                    originalUri = if (originalDeleted) "" else original,
                    repairStatus = if (originalDeleted)
                        "MP4 修復完成，舊影片已刪除"
                    else "MP4 修復完成，但舊影片無法刪除，請檢查儲存權限",
                    repairProgress = 100
                )
            }
        } finally {
            // Temporary working copies are safe to remove. The old saved video
            // is deleted only after new-MP4 verification and history commit.
            source.delete()
            mp4.delete()
        }
    }

    private fun verifySavedMp4(uri: Uri, expectedSize: Long) {
        val header = ByteArray(12)
        val count = contentResolver.openInputStream(uri)?.use { stream ->
            var total = 0
            while (total < header.size) {
                val n = stream.read(header, total, header.size - total)
                if (n < 0) break
                total += n
            }
            total
        } ?: throw IOException("新影片無法重新開啟")
        if (count < 12 || String(header, 4, 4, Charsets.US_ASCII) != "ftyp") {
            throw IOException("新影片沒有有效的 MP4 標頭")
        }
        if (expectedSize <= 0) throw IOException("修復後影片大小異常")
        val size = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0))
                        cursor.getLong(0) else null
                }
        }.getOrNull()
        if (size != null && size >= 0 && size != expectedSize) {
            throw IOException("儲存檔大小不符 ($size / $expectedSize)")
        }
    }

    private fun deleteSavedVideo(uri: Uri): Boolean {
        return if (DocumentsContract.isDocumentUri(this, uri)) {
            DocumentsContract.deleteDocument(contentResolver, uri)
        } else {
            contentResolver.delete(uri, null, null) > 0
        }
    }

    private fun verifyMp4(file: File) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val video = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it)
                    .getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")
            } ?: throw IOException("修復檔沒有影像軌")
            extractor.selectTrack(video)
            // "No sample" is reported as track index < 0 / size <= 0. A tiny negative
            // first timestamp (e.g. -11us from MP4 timescale rounding) is a valid
            // frame and must not fail verification; only reject nonsense values.
            if (extractor.sampleTrackIndex < 0 || extractor.sampleTime < -500_000L ||
                extractor.sampleSize <= 0L) {
                throw IOException("MP4 沒有可播放的影格，可能只有影片初始化資料" +
                    "（軌道=" + extractor.sampleTrackIndex + " 時間=" + extractor.sampleTime +
                    " 大小=" + extractor.sampleSize + "）")
            }
            // HLS TS/fMP4 may not carry a container-level duration even when
            // valid frames exist. Media samples, not duration metadata, decide.
        } finally {
            extractor.release()
        }
    }

    /**
     * Remux [input] (and optionally a separate [audio] file, as X serves audio
     * apart from video) into one MP4. Samples are interleaved by timestamp.
     */
    private fun remuxToMp4(
        input: File, output: File, job: Job?,
        progressMin: Int = 94, progressMax: Int = 97,
        audio: File? = null,
        onProgress: (Int) -> Unit
    ) {
        val extractors = mutableListOf<MediaExtractor>()
        var muxer: MediaMuxer? = null
        var lastUpdate = 0L
        var processedBytes = 0L
        val expectedBytes = (input.length() + (audio?.length() ?: 0L)).coerceAtLeast(1L)
        // Do not impose a deadline on remuxing, either automatically or when
        // the user explicitly repairs a completed video in Settings.
        try {
            job?.ensureActive()
            val writer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = writer
            // Each entry: extractor + (source track -> muxer track)
            val sources = mutableListOf<Pair<MediaExtractor, Map<Int, Int>>>()
            var audioTrackAdded = false
            for (file in listOfNotNull(input, audio)) {
                val extractor = MediaExtractor()
                extractors += extractor
                extractor.setDataSource(file.absolutePath)
                val isAudioFile = file === audio
                val tracks = mutableMapOf<Int, Int>()
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    val wanted = if (isAudioFile) {
                        mime.startsWith("audio/") && !audioTrackAdded
                    } else {
                        mime.startsWith("video/") ||
                            (mime.startsWith("audio/") && audio == null)
                    }
                    if (wanted) {
                        tracks[i] = writer.addTrack(format)
                        extractor.selectTrack(i)
                        if (mime.startsWith("audio/")) audioTrackAdded = true
                    }
                }
                sources += extractor to tracks
            }
            if (sources.all { it.second.isEmpty() }) {
                throw IOException("沒有可封裝的音訊或影像")
            }
            if (audio != null && !audioTrackAdded) {
                throw IOException("音訊檔案沒有可用的音訊軌")
            }
            // HLS segments often start at a non-zero timestamp. Start the output at 0
            // (for every track alike) so MediaMuxer does not need an offset/edit list,
            // which produced files whose first sample had a negative time.
            val baseUs = sources.filter { it.second.isNotEmpty() }
                .mapNotNull { it.first.sampleTime.takeIf { time -> time >= 0L } }
                .minOrNull() ?: 0L
            AppLog.log("合併", "時間基準 " + baseUs + "us")
            writer.start()
            val buffer = ByteBuffer.allocateDirect(8 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var total = 0
            while (true) {
                job?.ensureActive()
                // Take the next sample from whichever source is earliest.
                var pick = -1
                var earliest = Long.MAX_VALUE
                for ((index, source) in sources.withIndex()) {
                    val extractor = source.first
                    if (source.second.isEmpty() || extractor.sampleTrackIndex < 0) continue
                    val time = extractor.sampleTime.let { if (it < 0) Long.MAX_VALUE - 1 else it }
                    if (pick < 0 || time < earliest) {
                        pick = index
                        earliest = time
                    }
                }
                if (pick < 0) break
                val (extractor, tracks) = sources[pick]
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) {
                    if (!extractor.advance()) {
                        // Nothing more from this source; selecting no track
                        // makes sampleTrackIndex negative on the next pass.
                        tracks.keys.forEach { extractor.unselectTrack(it) }
                    }
                    continue
                }
                val sourceTrack = extractor.sampleTrackIndex
                val ts = extractor.sampleTime
                if (sourceTrack in tracks && ts >= 0) {
                    val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                        MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    info.set(0, size, (ts - baseUs).coerceAtLeast(0L), flags)
                    writer.writeSampleData(tracks.getValue(sourceTrack), buffer, info)
                    total++
                }
                processedBytes += size.toLong()
                val now = SystemClock.elapsedRealtime()
                if (now - lastUpdate > 500L) {
                    lastUpdate = now
                    val fraction = processedBytes.coerceAtMost(expectedBytes)
                    onProgress((progressMin + fraction * (progressMax - progressMin) /
                        expectedBytes).toInt().coerceIn(progressMin, progressMax))
                }
                if (!extractor.advance()) {
                    tracks.keys.forEach { extractor.unselectTrack(it) }
                }
            }
            if (total == 0) throw IOException("沒有可輸出的影片影格")
            job?.ensureActive()
            writer.stop()
        } finally {
            // Only the successful path may call stop(); aborting can hang.
            runCatching { muxer?.release() }
            extractors.forEach { runCatching { it.release() } }
        }
    }

    override fun onDestroy() {
        jobs.values.forEach { it.cancel() }
        scope.cancel()
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        super.onDestroy()
    }
}
