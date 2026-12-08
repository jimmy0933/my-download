package com.jimmy.mydownload

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

data class VideoPlayerOption(val id: String, val title: String)

/**
 * Only external Android players for downloaded, locally stored videos.
 * X's live web player cannot be swapped for an Android app without losing its
 * authenticated streams and its feed navigation controls.
 */
object VideoPlayerApps {
    const val SYSTEM = ""
    const val ASK_EVERY_TIME = "__ask_each_time__"
    /** The app's own player for downloads: up/down swipes go through the download list. */
    const val BUILT_IN_LOCAL = "__built_in__"

    fun installed(context: Context): List<VideoPlayerOption> {
        val manager = context.packageManager
        val formats = listOf("video/mp4", "video/*", "video/mp2t")
        return formats.flatMap { format ->
            val probe = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse("content://com.jimmy.mydownload.playerprobe/test.mp4"), format)
                addCategory(Intent.CATEGORY_DEFAULT)
            }
            manager.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)
        }.filter { info ->
            info.activityInfo?.exported == true &&
                info.activityInfo.packageName != context.packageName
        }.distinctBy { it.activityInfo.packageName }
            .map { info ->
                VideoPlayerOption(
                    info.activityInfo.packageName,
                    info.loadLabel(manager)?.toString()?.takeIf(String::isNotBlank)
                        ?: info.activityInfo.packageName
                )
            }.sortedBy { it.title.lowercase() }
    }

    fun options(context: Context): List<VideoPlayerOption> =
        listOf(
            VideoPlayerOption(BUILT_IN_LOCAL, "內建 My Player（可上下滑換片）"),
            VideoPlayerOption(SYSTEM, "系統預設播放器"),
            VideoPlayerOption(ASK_EVERY_TIME, "每次詢問使用哪個播放器")
        ) + installed(context)

    fun label(context: Context, id: String): String =
        options(context).firstOrNull { it.id == id }?.title
            ?: "原播放器未安裝，請重新選擇"

    /** Built-in (Media3) player for X clips in native mode. */
    const val BUILT_IN = ""

    /** Apps that accept an https video / HLS stream (VLC, MX Player, MPV, ...). */
    fun streamPlayers(context: Context): List<VideoPlayerOption> {
        val manager = context.packageManager
        val probes = listOf(
            "https://video.twimg.com/probe/a.m3u8" to "application/x-mpegURL",
            "https://video.twimg.com/probe/a.m3u8" to "application/vnd.apple.mpegurl",
            "https://video.twimg.com/probe/a.mp4" to "video/mp4",
            "https://video.twimg.com/probe/a.mp4" to "video/*"
        )
        return probes.flatMap { (url, mime) ->
            manager.queryIntentActivities(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(url), mime)
                    addCategory(Intent.CATEGORY_DEFAULT)
                },
                PackageManager.MATCH_DEFAULT_ONLY
            )
        }.filter { info ->
            info.activityInfo?.exported == true &&
                info.activityInfo.packageName != context.packageName
        }.distinctBy { it.activityInfo.packageName }
            .map { info ->
                VideoPlayerOption(
                    info.activityInfo.packageName,
                    info.loadLabel(manager)?.toString()?.takeIf(String::isNotBlank)
                        ?: info.activityInfo.packageName
                )
            }.sortedBy { it.title.lowercase() }
    }

    fun streamOptions(context: Context): List<VideoPlayerOption> =
        listOf(
            VideoPlayerOption(BUILT_IN, "內建 My Player（可上下滑換片）"),
            VideoPlayerOption(ASK_EVERY_TIME, "每次詢問使用哪個播放器")
        ) + streamPlayers(context)

    fun streamLabel(context: Context, id: String): String =
        streamOptions(context).firstOrNull { it.id == id }?.title
            ?: "原播放器未安裝，請重新選擇"

    /** Opens a live X stream URL in another app. Throws if the chosen app cannot. */
    fun openStream(context: Context, url: String, id: String) {
        val mime = if (url.substringBefore('?').endsWith(".m3u8", true))
            "application/x-mpegURL" else "video/mp4"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(url), mime)
            putExtra("title", "X 影片")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (id == ASK_EVERY_TIME) {
            context.startActivity(Intent.createChooser(intent, "選擇影片播放器")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        intent.setPackage(id)
        if (context.packageManager.queryIntentActivities(
                intent, PackageManager.MATCH_DEFAULT_ONLY).isEmpty()) {
            throw IllegalStateException("選擇的播放器無法開啟串流影片，請到設定更換。")
        }
        context.startActivity(intent)
    }

    fun open(context: Context, videoUri: Uri, mime: String) {
        val selected = DownloadSettings.videoPlayer(context)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(videoUri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(context.contentResolver, "影片", videoUri)
        }
        when (selected) {
            SYSTEM -> context.startActivity(viewIntent)
            ASK_EVERY_TIME -> context.startActivity(
                Intent.createChooser(viewIntent, "選擇影片播放器")
            )
            else -> {
                // Never silently choose a different app. On uninstall or MIME
                // incompatibility the user can update the preference in Settings.
                val target = viewIntent.apply { setPackage(selected) }
                if (context.packageManager.queryIntentActivities(
                        target, PackageManager.MATCH_DEFAULT_ONLY
                    ).isEmpty()
                ) {
                    throw IllegalStateException(
                        "選擇的播放器無法開啟此影片格式，請到設定更換播放器。"
                    )
                }
                context.startActivity(target)
            }
        }
    }
}
