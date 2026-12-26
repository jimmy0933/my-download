package com.jimmy.mydownload

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Small on-device diagnostic log (Settings -> 診斷記錄). Kept private to the app,
 * trimmed to a few hundred KB, and meant to be copied into a bug report.
 */
object AppLog {
    private const val FILE = "app.log"
    private const val MAX_BYTES = 200_000L
    private val lock = Any()
    private val format = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        val first = appContext == null
        appContext = context.applicationContext
        if (first) {
            logCrashes(context.applicationContext)
            logLastExit(context.applicationContext)
        }
    }

    /** Keep the reason of a crash in the log (written at once), then crash as usual. */
    private fun logCrashes(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                write(context, SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date()) +
                    " [當機] " + thread.name + "\n" + error.stackTraceToString().take(6_000) + "\n")
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Why Android ended the previous run (low memory, not responding, crash...). */
    private fun logLastExit(context: Context) {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        writer.execute {
            runCatching {
                val manager = context.getSystemService(android.app.ActivityManager::class.java)
                val last = manager.getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()
                if (last != null) log("啟動", "上次結束 原因=" + last.reason + " " +
                    (last.description ?: "") + " 時間=" + Date(last.timestamp))
            }
        }
    }

    // Page scripts log taps/layout from WebView callbacks on the UI thread; file I/O there
    // (and the occasional trim, which rewrites the whole file) caused touch jank. All writes
    // go to one background thread, which keeps their order.
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "AppLog").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }

    fun log(tag: String, message: String) {
        val context = appContext ?: return
        val at = System.currentTimeMillis()
        // SimpleDateFormat is not thread-safe: format on the single writer thread only.
        writer.execute { write(context, format.format(Date(at)) + " [" + tag + "] " + message + "\n") }
    }

    private const val NAME_END = "\\.(mp4|m4v|m4s|mov|mkv|webm|ts|m3u8|jpe?g|png|webp|gif)(?![A-Za-z0-9])"
    // After a slash the name runs up to its extension, blanks included; elsewhere it is one word.
    private val pathName = Regex("([/\\\\]|%2F)(?:(?!%2F)[^/\\\\\\n\"]){1,255}?" + NAME_END, RegexOption.IGNORE_CASE)
    private val bareName = Regex("[^\\s/\\\\\"'=：*]{1,255}" + NAME_END, RegexOption.IGNORE_CASE)
    // Posts and videos: X's long numbers, and the shorter ones named as such.
    private val longNumber = Regex("(?<![\\d.])\\d{10,}(?!\\d|us|ms)")
    private val pathId = Regex("(/(?:status(?:es)?|videos?|(?:ext_tw|amplify|tweet|tv)_video(?:_thumb)?)/)[A-Za-z0-9_-]+", RegexOption.IGNORE_CASE)
    private val namedId = Regex("(影片 ?ID(?: …|=)|畫面判斷=|目前=)\\d+")
    // Authors: the account part of X addresses, @names, and the field used in list results.
    private val pathHandle = Regex("(^|[\\s=\"'（>|]|(?:x|twitter)\\.com)/" +
        "(?!(?:home|explore|search|notifications|messages|i|settings|compose|login|logout|tos|privacy|hashtag|intent|graphql|" +
        "data|storage|sdcard|proc|system|apex|vendor|product|mnt|[a-z_]+_video(?:_thumb)?)(?![A-Za-z0-9_]))" +
        "[A-Za-z0-9_]{1,15}(?![A-Za-z0-9_])", RegexOption.IGNORE_CASE)
    private val postHandle = Regex("(?<![A-Za-z0-9_])(?!i/)[A-Za-z0-9_]{1,15}(?=/status(?:es)?(?:/|$))", RegexOption.IGNORE_CASE)
    private val atHandle = Regex("(?<![A-Za-z0-9_.@/])@(?!\\d+(?![A-Za-z0-9_]))[A-Za-z0-9_]{1,15}(?![A-Za-z0-9_])")
    private val handleField = Regex("(\"h\":\")[^\"]*")
    private val openedProfile = Regex("(開作者主頁 )[A-Za-z0-9_]+")
    private val titleField = Regex("標題=[^\\n]*")

    /** File names, titles, authors, post IDs and video IDs never appear in the log. */
    internal fun maskNames(text: String): String = text
        .replace(titleField, "標題=***")
        .replace(pathName) { it.groupValues[1] + "***." + it.groupValues[2] }
        .replace(bareName) { "***." + it.groupValues[1] }
        .replace(pathId) { it.groupValues[1] + "***" }
        .replace(namedId) { it.groupValues[1] + "***" }
        .replace(longNumber, "***")
        .replace(pathHandle) { it.groupValues[1] + "/***" }
        .replace(postHandle, "***")
        .replace(atHandle, "@***")
        .replace(handleField) { it.groupValues[1] + "***" }
        .replace(openedProfile) { it.groupValues[1] + "***" }

    /** Part of a longer text: an ID cut in half at either end is dropped too. */
    internal fun excerpt(text: String): String = maskNames(text.trim { it.isDigit() })

    private fun write(context: Context, line: String) {
        synchronized(lock) {
            runCatching {
                val file = File(context.filesDir, FILE)
                if (file.length() > MAX_BYTES) {
                    // Keep only the newest half.
                    file.writeText(file.readText().takeLast((MAX_BYTES / 2).toInt()))
                }
                file.appendText(maskNames(line))
            }
        }
    }

    fun error(tag: String, message: String, error: Throwable) {
        log(
            tag,
            message + "：" + error.javaClass.simpleName + " " + (error.message ?: "") +
                "\n" + error.stackTraceToString().lineSequence().take(14).joinToString("\n")
        )
    }

    fun read(context: Context): String = synchronized(lock) {
        // Masked again: lines written by earlier versions still hold names.
        runCatching { maskNames(File(context.filesDir, FILE).readText()) }.getOrDefault("")
    }.ifBlank { "（目前沒有記錄）" }

    fun clear(context: Context) {
        synchronized(lock) { runCatching { File(context.filesDir, FILE).delete() } }
    }
}
