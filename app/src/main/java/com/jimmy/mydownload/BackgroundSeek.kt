package com.jimmy.mydownload

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Presentation
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.IBinder
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.content.ContextCompat

/**
 * A screen nobody sees. X only loads more posts while its page is being drawn, so a list that
 * is searched while the app (or its browser) is not on screen is put here meanwhile.
 */
internal class HiddenScreen private constructor(
    private val frames: ImageReader, private val display: VirtualDisplay, private val window: Presentation,
    private val holder: FrameLayout
) {
    fun holds(view: View) = view.parent === holder

    fun show(view: View) {
        if (holds(view)) return
        (view.parent as? ViewGroup)?.removeView(view)
        holder.addView(view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    /** The page on it is taken off, not destroyed. */
    fun close() {
        holder.removeAllViews()
        runCatching { window.dismiss() }
        display.release()
        frames.close()
    }

    companion object {
        /** Null when the phone does not allow it. */
        fun open(context: Context, width: Int, height: Int): HiddenScreen? {
            if (width <= 0 || height <= 0) return null
            val app = context.applicationContext
            var frames: ImageReader? = null
            var display: VirtualDisplay? = null
            return try {
                frames = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
                // Drawn frames are thrown away; without this the drawing would stop.
                frames.setOnImageAvailableListener({ reader ->
                    runCatching { reader.acquireLatestImage()?.close() }
                }, android.os.Handler(android.os.Looper.getMainLooper()))
                display = app.getSystemService(DisplayManager::class.java).createVirtualDisplay(
                    "myX:list", width, height, context.resources.displayMetrics.densityDpi, frames.surface,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION)
                val holder = FrameLayout(app)
                val window = Presentation(app, display.display)
                window.window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
                window.setContentView(holder)
                window.show()
                HiddenScreen(frames, display, window, holder)
            } catch (e: Exception) {
                AppLog.error("書籤", "無法在背景顯示清單", e)
                display?.release()
                frames?.close()
                null
            }
        }
    }
}

/** Keeps the app running, with a notification, while a list is searched in the background. */
class SeekService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "找書籤位置", NotificationManager.IMPORTANCE_LOW))
            startForeground(NOTIFICATION_ID, Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_search)
                .setContentTitle("myX")
                .setContentText(intent?.getStringExtra(EXTRA_TEXT) ?: "正在找位置…")
                .setProgress(0, 0, true)
                .setOngoing(true)
                .setContentIntent(MainActivity.returnIntent(this))
                .build())
        } catch (e: IllegalStateException) {
            // The daily limit is used up: the search goes on when the user is back.
            AppLog.error("書籤", "系統不允許在背景找位置", e)
            wanted = false
        }
        current = this
        if (!wanted) stopSelf()
        else if (wakeLock == null) runCatching {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "myX:seek")
                .apply { setReferenceCounted(false); acquire(MAX_MS) }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) = stop()

    override fun onTimeout(startId: Int) = stop()

    override fun onDestroy() {
        if (current === this) current = null
        wanted = false
        runCatching { wakeLock?.release() }
        super.onDestroy()
    }

    /** Main thread only. */
    companion object {
        private const val CHANNEL = "seek"
        private const val NOTIFICATION_ID = 9002
        private const val EXTRA_TEXT = "text"
        private const val MAX_MS = 10 * 60 * 1000L
        private var current: SeekService? = null

        /** The search may go on while the app is in the background. */
        var wanted = false
            private set

        fun start(context: Context, text: String) {
            if (wanted) return
            wanted = true
            runCatching {
                ContextCompat.startForegroundService(context,
                    Intent(context, SeekService::class.java).putExtra(EXTRA_TEXT, text))
            }.onFailure {
                wanted = false
                AppLog.log("書籤", "無法在背景找位置 " + it.javaClass.simpleName)
            }
        }

        fun stop() {
            wanted = false
            // Not started up yet: it stops itself then. (Stopped before it could show its
            // notification, Android would end the app.)
            current?.stopSelf()
        }
    }
}
