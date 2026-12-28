package com.jimmy.mydownload

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private val Navy = Color(0xFF000000)
private val Panel = Color(0xFF16181C)
private val Green = Color(0xFF1D9BF0)
private val Soft = Color(0xFF8B98A5)

class MainActivity : ComponentActivity() {
    companion object {
        private const val ACTION_DOWNLOADS = "com.jimmy.mydownload.OPEN_DOWNLOADS"
        private const val EXTRA_PLAY = "play"
        private const val ACTION_LINK = "com.jimmy.mydownload.OPEN_LINK"
        private const val EXTRA_LINK = "link"

        /** Opens a shared link on the screen that is already open. */
        fun linkIntent(context: android.content.Context, link: String): Intent =
            Intent(context, MainActivity::class.java).setAction(ACTION_LINK).putExtra(EXTRA_LINK, link)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP)

        /** For notifications: back to the screen as it was left. */
        fun returnIntent(context: android.content.Context): android.app.PendingIntent =
            android.app.PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            )

        /** For notifications: opens 下載管理, and plays the finished download [playId] if given. */
        fun downloadsIntent(context: android.content.Context, playId: Long = 0L): android.app.PendingIntent =
            android.app.PendingIntent.getActivity(
                context, (playId % 100_000L).toInt(),
                Intent(context, MainActivity::class.java).setAction(ACTION_DOWNLOADS)
                    .putExtra(EXTRA_PLAY, playId)
                    // Back to the screen that is already open, with its tabs.
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            )
    }

    /** Set by a tapped notification: 0 = the list, else the download to play; null = nothing. */
    private var notificationTap by mutableStateOf<Long?>(null)

    /** A link shared into the app that is still to be opened. */
    private var sharedLink by mutableStateOf<String?>(null)

    /** Only new requests: not when Android reopens the screen from Recents. */
    private fun readRequest(intent: Intent?) {
        if (intent == null || (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        if (intent.action == ACTION_DOWNLOADS) notificationTap = intent.getLongExtra(EXTRA_PLAY, 0L)
        if (intent.action == ACTION_LINK)
            sharedLink = BrowserAddress.sharedUrl(intent.getStringExtra(EXTRA_LINK).orEmpty())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readRequest(intent)
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.init(this)
        // Read in the background: the screen must not wait for long lists.
        val app = applicationContext
        Thread {
            val downloads = DownloadStore.read(app)
            val favorites = FavoriteStore.all(app)
            // Both lists share the picture folder; an empty 我的收藏 may be an unreadable one.
            ThumbFiles.trim(app, downloads,
                if (favorites.isEmpty()) favorites else favorites + WatchBookmarks.all(app))
        }.start()
        if (savedInstanceState == null) readRequest(intent)
        setContent {
            RootScreen(sharedLink, { sharedLink = null }, notificationTap) { notificationTap = null }
        }
    }
}

private fun requestNotificationPermission(context: android.content.Context) {
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        != PackageManager.PERMISSION_GRANTED
    ) {
        (context as? ComponentActivity)?.requestPermissions(
            arrayOf(Manifest.permission.POST_NOTIFICATIONS), 8
        )
    }
}

/** The addresses saved with a favourite, as input for the quality picker. */
internal fun favoriteSources(f: Favorite, title: String, userAgent: String): List<StreamChoice> =
    listOfNotNull(f.video, f.audio, f.fallbackVideo, f.fallbackAudio)
        .filter { it.isNotBlank() }.distinct().mapNotNull { url ->
            BrowserVideoDiscovery.kind(url)?.let {
                StreamChoice(title, it.uppercase(), url, it, "https://x.com/", userAgent = userAgent)
            }
        }

private fun startDownload(context: android.content.Context, stream: StreamChoice) {
    val item = DownloadStore.add(context, stream)
    try {
        requestNotificationPermission(context)
        DownloadService.start(context, item.id)
    } catch (e: Exception) {
        DownloadStore.patch(context, item.id) {
            it.copy(status = "失敗", error = e.message ?: "無法啟動下載")
        }
        throw e
    }
}

private fun openVideo(context: android.content.Context, item: DownloadRecord) {
    val uri = DownloadStore.contentUri(item)
        ?: throw IOException("影片沒有儲存位置，請重新下載")
    // Check old downloads too. Earlier versions saved 907-byte X MP4
    // initialization fragments with a misleading 100% status.
    if (item.kind == "mp4") {
        val size = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
        }.getOrNull()?.takeIf { it >= 0L }
        if (!Mp4Ranges.isPlausibleVideoSize(size)) {
            throw IOException(
                "影片只有 " + Mp4Ranges.label(size) +
                    "，不是完整 MP4。請回到 X 重新偵測並選擇 HLS 來源。"
            )
        }
    }
    val mime = context.contentResolver.getType(uri)
        ?: if (item.savedExtension == "ts") "video/mp2t" else "video/*"
    VideoPlayerApps.open(context, uri, mime)
}

/**
 * True only when the video is certain to be deleted. A file on an SD card / USB drive that is
 * not plugged in cannot be read either, but it is still there.
 */
private fun storageIsPresent(context: android.content.Context, uri: Uri): Boolean {
    val primary = android.os.Environment.getExternalStorageState() ==
        android.os.Environment.MEDIA_MOUNTED
    if (!DocumentsContract.isDocumentUri(context, uri)) return primary
    if (uri.authority != "com.android.externalstorage.documents") return false
    val volume = DocumentsContract.getDocumentId(uri).substringBefore(':')
    if (volume == "primary" || volume == "home") return primary
    return context.getSystemService(android.os.storage.StorageManager::class.java)
        .storageVolumes.any {
            it.uuid.equals(volume, ignoreCase = true) &&
                it.state == android.os.Environment.MEDIA_MOUNTED
        }
}

private fun isGone(context: android.content.Context, uri: Uri): Boolean = runCatching {
    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { false } ?: true
}.getOrElse { it is java.io.FileNotFoundException || it is IllegalArgumentException }

/** True when the file is deleted, or was not there any more. */
private fun deleteFile(context: android.content.Context, uri: Uri): Boolean {
    val deleted = try {
        if (DocumentsContract.isDocumentUri(context, uri))
            DocumentsContract.deleteDocument(context.contentResolver, uri)
        else context.contentResolver.delete(uri, null, null) > 0
    } catch (e: SecurityException) {
        AppLog.log("下載", "刪除影片被拒絕 " + e.javaClass.simpleName)
        return false
    } catch (e: Exception) {
        false
    }
    return deleted || isGone(context, uri)
}

/** False: the video could not be deleted, so its entry is kept. */
private fun deleteVideo(context: android.content.Context, item: DownloadRecord): Boolean {
    // Also a finished one: its MP4 may be under repair.
    if (item.status != "完成" || item.repairProgress in 1..99) {
        runCatching { DownloadService.pause(context, item.id) }
    }
    val left = listOf(item.uri, item.originalUri).filter { it.isNotBlank() }.distinct()
        .filterNot { deleteFile(context, Uri.parse(it)) }
    if (left.isNotEmpty()) return false
    DownloadStore.remove(context, item.id)
    File(context.filesDir, "temp_downloads/" + item.id + ".part").delete()
    File(context.filesDir, "temp_downloads/" + item.id + ".mp4").delete()
    File(context.filesDir, "temp_downloads/" + item.id + ".audio.part").delete()
    File(context.filesDir, "temp_downloads/" + item.id + ".audio.part.pos").delete()
    return true
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RootScreen(shared: String?, onSharedHandled: () -> Unit, notificationTap: Long?, onTapHandled: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(
        if (shared != null && BrowserAddress.xPostPath(shared) == null) 1 else 0) }
    var playingFavorite by remember { mutableStateOf<Favorite?>(null) }
    val favoritesPlaying = playingFavorite != null
    var playingDownload by rememberSaveable { mutableStateOf<Long?>(null) }
    // The download watched last stays marked in the list.
    var lastSeenDownload by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(playingDownload) { playingDownload?.let { lastSeenDownload = it } }
    val defaultUserAgent = remember {
        runCatching { android.webkit.WebSettings.getDefaultUserAgent(context) }.getOrDefault("")
    }
    var adsBlocked by remember { mutableStateOf(DownloadSettings.adBlockEnabled(context)) }
    var xDisplayOptions by remember { mutableStateOf(DownloadSettings.xDisplayOptions(context)) }
    var downloadButtonOpacityPercent by remember {
        mutableIntStateOf(DownloadSettings.floatingButtonOpacityPercent(context))
    }
    // A shared X post needs X's own page (its plain HTML holds no video): open it in the browser.
    var browserOpenRequest by remember { mutableStateOf(shared?.let(BrowserAddress::xPostPath)) }
    val openedWith = remember { arrayOf(shared) }
    // A 觀看書籤 to go on from.
    var browserResumeRequest by remember { mutableStateOf<Favorite?>(null) }
    var browserImportRequest by remember { mutableStateOf<String?>(null) }

    var selectedLink by remember { mutableStateOf<String?>(null) }
    var resolving by remember { mutableStateOf(false) }
    var resolveError by remember { mutableStateOf("") }
    var choices by remember { mutableStateOf<List<StreamChoice>>(emptyList()) }
    var candidateSources by remember { mutableStateOf<List<StreamChoice>>(emptyList()) }
    var sourceFailures by remember { mutableStateOf<List<String>>(emptyList()) }
    var currentRequest by remember { mutableIntStateOf(0) }
    var downloads by remember { mutableStateOf<List<DownloadRecord>>(emptyList()) }
    var confirmDelete by remember { mutableStateOf<DownloadRecord?>(null) }
    // Its file could not be deleted: offer to drop only the entry.
    var deleteFailed by remember { mutableStateOf<DownloadRecord?>(null) }
    // Finished downloads whose file cannot be read right now (e.g. SD card taken out).
    var unreadable by remember { mutableStateOf<Set<Long>>(emptySet()) }

    fun showDownload(link: String) {
        if (!link.startsWith("https://", true)) return
        val seq = ++currentRequest
        selectedLink = link
        resolving = true
        resolveError = ""
        choices = emptyList()
        candidateSources = emptyList()
        sourceFailures = emptyList()
        scope.launch {
            val result = runCatching { StreamResolver.inspect(link) }
            if (currentRequest == seq && selectedLink == link) {
                resolving = false
                result.onSuccess { found ->
                    choices = found
                    // Add estimated sizes a moment later, if this request is still current.
                    scope.launch {
                        val sized = runCatching { StreamResolver.withSizeEstimates(found) }
                            .getOrNull()
                        if (sized != null && currentRequest == seq && selectedLink == link) {
                            choices = sized
                        }
                    }
                }.onFailure { resolveError = it.message ?: "影片解析失敗" }
            }
        }
    }

    // Download pressed: the picker opens at once, its sources follow a moment later.
    var preparing by remember { mutableStateOf(false) }
    fun prepareDownload(start: Boolean) {
        if (!start) {
            if (preparing) selectedLink = null
            preparing = false
            return
        }
        val seq = ++currentRequest
        preparing = true
        selectedLink = "preparing"
        resolving = true
        resolveError = ""
        choices = emptyList()
        candidateSources = emptyList()
        sourceFailures = emptyList()
        scope.launch {
            delay(9_000L)
            if (preparing && currentRequest == seq) {
                preparing = false
                resolving = false
                resolveError = "網頁沒有回應，請關閉後再按一次下載。"
                AppLog.log("下載", "選單：網頁沒有回應")
            }
        }
    }

    fun showDetectedChoices(found: List<StreamChoice>) {
        if (found.isEmpty()) return
        val dismissed = preparing && selectedLink == null
        preparing = false
        if (dismissed) return
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val seq = ++currentRequest
        val pageUrl = found.first().referer
        selectedLink = pageUrl
        resolving = true
        resolveError = ""
        choices = emptyList()
        candidateSources = found
        sourceFailures = emptyList()
        scope.launch {
            val result = runCatching {
                MediaCandidateResolver.inspect(found, pageUrl)
            }
            if (currentRequest == seq && selectedLink == pageUrl) {
                resolving = false
                AppLog.log("下載", "選單：來源=" + found.size + " 可選=" +
                    (result.getOrNull()?.choices?.size ?: 0) + " 耗時=" +
                    (android.os.SystemClock.elapsedRealtime() - startedAt) + "ms" +
                    (result.getOrNull()?.failures?.take(3)?.joinToString("；", " 失敗：")
                        ?.takeIf { it != " 失敗：" } ?: "") +
                    (result.exceptionOrNull()?.let { " 錯誤：" + it.message } ?: ""))
                result.onSuccess { info ->
                    choices = info.choices
                    sourceFailures = info.failures
                    scope.launch {
                        val sized = runCatching {
                            StreamResolver.withSizeEstimates(info.choices)
                        }.getOrNull()
                        if (sized != null && currentRequest == seq && selectedLink == pageUrl) {
                            choices = sized
                        }
                    }
                    if (info.choices.isEmpty()) {
                        resolveError = "沒有可直接下載的影片來源。" +
                            if (info.failures.isNotEmpty())
                                "\n" + info.failures.take(4).joinToString("\n")
                            else " 請先播放影片再試。"
                    }
                }.onFailure { error ->
                    resolveError = error.message ?: "來源驗證失敗"
                }
            }
        }
    }

    // The whole completed download card uses the same playback and error
    // handling as the existing Play button.
    /** Download the clip playing in 我的收藏 (saved stream, no X page needed). */
    fun downloadFavorite(f: Favorite) {
        val title = (if (f.handle.isNotBlank()) f.handle + "_" else "") + f.mediaId
        // Every address known for the clip, sound included: the picker checks them, matches
        // the sound to the picture and shows quality and size.
        val sources = favoriteSources(f, title, defaultUserAgent)
        if (sources.isEmpty()) showDownload(f.video) else showDetectedChoices(sources)
        AppLog.log("收藏", "下載我的收藏 " + f.mediaId)
    }

    fun playDownloaded(item: DownloadRecord) {
        if (item.status != "完成") return
        if (item.id in unreadable) {
            scope.launch { snackbar.showSnackbar("找不到檔案，SD 卡可能沒有插好") }
            return
        }
        lastSeenDownload = item.id
        if (DownloadSettings.videoPlayer(context) == VideoPlayerApps.BUILT_IN_LOCAL &&
            DownloadStore.contentUri(item) != null) {
            playingDownload = item.id
            return
        }
        runCatching { openVideo(context, item) }
            .onFailure { problem ->
                if (problem is IOException) {
                    DownloadStore.patch(context, item.id) {
                        it.copy(
                            status = "失敗",
                            error = problem.message ?: "影片檔案無效",
                            progress = 0
                        )
                    }
                    downloads = DownloadStore.read(context)
                }
                scope.launch {
                    snackbar.showSnackbar(problem.message ?: "無法播放影片")
                }
            }
    }

    // Read the list off the main thread, at most about once a second, only after a change and
    // only while the app is on screen.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            DownloadStore.changes.collect {
                val fresh = withContext(Dispatchers.IO) { DownloadStore.read(context) }
                if (fresh != downloads) downloads = fresh
                delay(900)
            }
        }
    }
    // Saved videos seen since the app came on screen: files can only be deleted elsewhere
    // while it is not.
    val seenFiles = remember { HashSet<String>() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) seenFiles.clear()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // A link shared into the app is parsed straight away (the paste box is gone).
    LaunchedEffect(shared) {
        val link = shared ?: return@LaunchedEffect
        // The app was opened with this link: the browser has the request already.
        val first = openedWith[0] == link
        openedWith[0] = null
        val post = BrowserAddress.xPostPath(link)
        playingDownload = null
        if (post == null) { tab = 1; showDownload(link) }
        else {
            selectedLink = null
            tab = 0
            if (!first) browserOpenRequest = post
        }
        onSharedHandled()
    }

    // Opening the download manager drops finished entries whose video file was deleted
    // outside the app. When its storage is not there, the entry stays and is marked.
    LaunchedEffect(tab) {
        if (tab != 1) playingDownload = null
        if (tab != 3) playingFavorite = null
        if (tab != 1) return@LaunchedEffect
        val saved = withContext(Dispatchers.IO) { DownloadStore.read(context) }
            .filter { it.status == "完成" && it.uri.isNotBlank() }
        // The newest (on screen) at once and every time, the others little by little.
        val others = saved.drop(FILES_AT_ONCE).filter { it.uri !in seenFiles }
        for (part in listOf(saved.take(FILES_AT_ONCE)) + others.chunked(FILES_AT_ONCE)) {
            val (gone, there) = withContext(Dispatchers.IO) {
                part.partition { record -> DownloadStore.contentUri(record)?.let { isGone(context, it) } == true }
            }
            val (missing, absent) = withContext(Dispatchers.IO) {
                gone.partition { record ->
                    val uri = DownloadStore.contentUri(record)
                    uri != null && runCatching { storageIsPresent(context, uri) }.getOrDefault(false)
                }
            }
            there.mapTo(seenFiles) { it.uri }
            unreadable = unreadable - part.map { it.id }.toSet() + absent.map { it.id }
            // Not one whose repair put a new file in place meanwhile.
            missing.filter { DownloadStore.get(context, it.id)?.uri == it.uri }
                .forEach { DownloadStore.remove(context, it.id) }
            if (missing.isNotEmpty()) downloads = DownloadStore.read(context)
            delay(50)
        }
    }

    // A tapped notification: 下載管理, and straight into the video when it is a finished one.
    LaunchedEffect(notificationTap) {
        val id = notificationTap ?: return@LaunchedEffect
        selectedLink = null
        playingDownload = null
        tab = 1
        if (id != 0L) {
            val (fresh, readable) = withContext(Dispatchers.IO) {
                val list = DownloadStore.read(context)
                val uri = list.firstOrNull { it.id == id }?.let { DownloadStore.contentUri(it) }
                list to (uri != null && runCatching {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
                }.getOrDefault(false))
            }
            downloads = fresh
            // Deleted or not reachable: the list alone says so.
            if (readable) fresh.firstOrNull { it.id == id }?.let { playDownloaded(it) }
        }
        onTapHandled()
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Green, onPrimary = Color.White,
            secondary = Green, onSecondary = Color.White,
            background = Navy, surface = Panel, surfaceVariant = Panel,
            surfaceContainer = Panel, surfaceContainerHigh = Color(0xFF202327),
            onBackground = Color(0xFFE7E9EA), onSurface = Color(0xFFE7E9EA),
            onSurfaceVariant = Color(0xFF71767B), outline = Color(0xFF2F3336)
        )
    ) {
        confirmDelete?.let { item ->
            AlertDialog(
                onDismissRequest = { confirmDelete = null },
                title = { Text("刪除這個下載？") },
                text = {
                    Text(item.title + "\n\n" + when {
                        item.id in unreadable -> "目前讀不到檔案，只會移除這筆紀錄。"
                        item.uri.isNotBlank() -> "手機裡的影片檔會一起刪除，無法復原。"
                        else -> "已下載的部分會一起刪除，無法復原。"
                    })
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDelete = null
                        // The newest state: it may have finished while the question was open.
                        val entryOnly = item.id in unreadable
                        scope.launch {
                            val done = withContext(Dispatchers.IO) {
                                if (entryOnly) { DownloadStore.remove(context, item.id); true }
                                else deleteVideo(context, DownloadStore.get(context, item.id) ?: item)
                            }
                            if (!done) deleteFailed = item
                            downloads = DownloadStore.read(context)
                        }
                    }) { Text("刪除", color = Color(0xFFF4212E)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDelete = null }) { Text("取消") }
                }
            )
        }
        deleteFailed?.let { item ->
            AlertDialog(
                onDismissRequest = { deleteFailed = null },
                title = { Text("影片檔刪不掉") },
                text = {
                    Text(item.title + "\n\n可能是資料夾的授權失效了。要只移除這筆紀錄嗎？影片檔會留在手機裡，" +
                        "可以用檔案管理員刪除。")
                },
                confirmButton = {
                    TextButton(onClick = {
                        deleteFailed = null
                        DownloadStore.remove(context, item.id)
                        downloads = DownloadStore.read(context)
                    }) { Text("只移除紀錄", color = Color(0xFFF4212E)) }
                },
                dismissButton = {
                    TextButton(onClick = { deleteFailed = null }) { Text("保留") }
                }
            )
        }
        Scaffold(
            containerColor = Navy,
            snackbarHost = { SnackbarHost(snackbar) },
            // No bottom bar: the browser toolbar and the floating pill open 我的收藏 /
            // 下載管理 / 設定; Back returns to the browser.
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                MultiTabBrowser(
                    visible = tab == 0,
                    adBlockEnabled = adsBlocked,
                    xDisplayOptions = xDisplayOptions,
                    downloadButtonOpacityPercent = downloadButtonOpacityPercent,
                    modifier = if (tab == 0) Modifier.fillMaxSize() else Modifier.size(0.dp),
                    onDownload = { showDownload(it) },
                    onDetectedVideos = { showDetectedChoices(it) },
                    onPreparingDownload = { prepareDownload(it) },
                    onDownloads = { tab = 1 },
                    onSettings = { tab = 2 },
                    onFavorites = { tab = 3 },
                    openRequest = browserOpenRequest,
                    onOpenHandled = { browserOpenRequest = null },
                    resumeRequest = browserResumeRequest,
                    onResumeHandled = { browserResumeRequest = null },
                    importRequest = browserImportRequest,
                    onImportHandled = { browserImportRequest = null }
                )
                // 我的收藏 / 下載管理 / 設定: the same toolbar as the browser on top, the
                // floating pill always available.
                if (tab != 0) Column(Modifier.fillMaxSize().background(Navy)) {
                    if (!(((tab == 3 && favoritesPlaying) || (tab == 1 && playingDownload != null)) && isLandscapeScreen())) AppTopBar(
                        page = tab,
                        canBack = true,
                        onBack = { tab = 0 },
                        onHome = { browserOpenRequest = "/home"; tab = 0 },
                        onBookmarks = { browserOpenRequest = "/i/bookmarks"; tab = 0 },
                        onRefresh = { browserOpenRequest = RELOAD_REQUEST; tab = 0 },
                        onFavorites = { tab = 3 },
                        onDownloads = { tab = 1 },
                        onSettings = { tab = 2 }
                    )
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                BackHandler(enabled = tab == 1 || tab == 2) { tab = 0 }
                if (tab == 3) {
                    FavoritesScreen(
                        onPlaying = { playingFavorite = it },
                        onOpenProfile = { path -> browserOpenRequest = path; tab = 0 },
                        onResume = { browserResumeRequest = it; tab = 0 },
                        onBack = { tab = 0 }
                    )
                }
                if (tab == 1) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().background(Navy),
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            PageTitle("下載管理", downloads.size)
                        }
                        if (downloads.isEmpty()) {
                            item {
                                Text("目前沒有下載任務。", color = Soft,
                                    modifier = Modifier.fillMaxWidth().padding(20.dp))
                            }
                        }
                        items(downloads, key = { it.id }) { item ->
                            val running = item.status !in setOf("完成", "失敗", "已暫停", "待儲存")
                            val seen = item.id == lastSeenDownload
                            Card(
                                modifier = Modifier.animateItem().fillMaxWidth()
                                    .lastSeenFrame(seen, RoundedCornerShape(12.dp))
                                    .clickable(enabled = item.status == "完成") {
                                        playDownloaded(item)
                                    },
                                colors = CardDefaults.cardColors(
                                    containerColor = if (seen) Color(0xFF0F3350) else Panel),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    DownloadThumb(item)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            item.title, fontWeight = FontWeight.Medium,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        val sizeText = if (item.bytes > 0L)
                                            " · " + Mp4Ranges.label(item.bytes) else ""
                                        Text(
                                            (if (item.status == "完成") "完成" else
                                                item.status + " " + item.progress + "%") +
                                                sizeText + " · " + item.label,
                                            color = Soft, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        if (running || item.repairProgress in 1..99) {
                                            Spacer(Modifier.height(4.dp))
                                            LinearProgressIndicator(
                                                progress = {
                                                    (if (item.repairProgress in 1..99)
                                                        item.repairProgress else item.progress) / 100f
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        if (item.id in unreadable) {
                                            Text("找不到檔案，SD 卡可能沒有插好",
                                                color = Color(0xFFFFBC92),
                                                style = MaterialTheme.typography.labelSmall)
                                        }
                                        if (item.error.isNotBlank() && item.status != "完成") {
                                            Text(item.error, color = Color(0xFFFFBC92),
                                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    when (item.status) {
                                        "完成" -> IconButton(onClick = { playDownloaded(item) }) {
                                            Icon(Icons.Default.PlayArrow, "播放", tint = Green)
                                        }
                                        "已暫停", "失敗", "待儲存" -> IconButton(onClick = {
                                            DownloadService.start(context, item.id)
                                        }) { Icon(Icons.Default.PlayArrow, "繼續", tint = Green) }
                                        else -> IconButton(onClick = {
                                            DownloadService.pause(context, item.id)
                                        }) { Icon(Icons.Default.Pause, "暫停", tint = Green) }
                                    }
                                    IconButton(onClick = { confirmDelete = item }) {
                                        Icon(Icons.Default.Delete, "刪除",
                                            tint = Color(0xFFF4212E))
                                    }
                                }
                            }
                        }
                    }
                }
                if (tab == 1 && playingDownload != null) {
                    // Built-in player for downloads: up/down swipes go through the finished ones.
                    val playable = downloads.filter {
                        it.status == "完成" && it.uri.isNotBlank() && it.id !in unreadable }
                    val index = playable.indexOfFirst { it.id == playingDownload }
                    val current = playable.getOrNull(index)
                    if (current == null) {
                        if (downloads.isNotEmpty()) LaunchedEffect(Unit) { playingDownload = null }
                    } else {
                        BackHandler { playingDownload = null }
                        ImmersiveWhile(isLandscapeScreen())
                        NativeXPlayer(
                            stream = NativeXStream(current.uri),
                            userAgent = defaultUserAgent,
                            modifier = Modifier.fillMaxSize().background(Color.Black),
                            timelineLift = xDisplayOptions.nativeTimelineLift,
                            timelineThickness = xDisplayOptions.nativeTimelineThickness,
                            onSwipe = { dir ->
                                val next = playable.getOrNull(index + dir)
                                if (next != null) playingDownload = next.id
                                else scope.launch {
                                    snackbar.showSnackbar(if (dir > 0) "已是最後一部" else "已是第一部")
                                }
                                next != null
                            },
                            onFailed = {
                                scope.launch { snackbar.showSnackbar("無法播放這部影片") }
                            }
                        )
                    }
                }
                if (tab == 2) {
                    DownloadSettingsScreen(
                        adsBlocked = adsBlocked,
                        onBlockChange = {
                            adsBlocked = it
                            DownloadSettings.setAdBlockEnabled(context, it)
                        },
                        xDisplayOptions = xDisplayOptions,
                        onXDisplayChange = { options ->
                            xDisplayOptions = options
                            DownloadSettings.setXDisplayOptions(context, options)
                        },
                        downloadButtonOpacityPercent = downloadButtonOpacityPercent,
                        onDownloadButtonOpacityChange = { percent ->
                            downloadButtonOpacityPercent = percent
                            DownloadSettings.setFloatingButtonOpacityPercent(context, percent)
                        },
                        onImportX = { path -> browserImportRequest = path; tab = 0 }
                    )
                }

                        val pillLandscape = constraints.maxWidth > constraints.maxHeight
                        var pillPosition by remember(pillLandscape, tab) {
                            mutableStateOf(DownloadSettings.floatingFullscreenPosition(context, pillLandscape))
                        }
                        MovableVideoControls(
                            containerWidth = constraints.maxWidth,
                            containerHeight = constraints.maxHeight,
                            opacityPercent = downloadButtonOpacityPercent,
                            position = pillPosition,
                            fullscreen = false,
                            showDownload = tab == 3 && playingFavorite != null,
                            showFullscreen = false,
                            showManager = true,
                            showFavorites = true,
                            onMove = { pillPosition = it },
                            onMoveFinished = {
                                pillPosition = it
                                DownloadSettings.setFloatingFullscreenPosition(context, pillLandscape, it)
                            },
                            onDownload = { playingFavorite?.let { downloadFavorite(it) } },
                            onFullscreen = {},
                            onManager = { tab = 1 },
                            onFavorites = { tab = 3 },
                            // Playing in 我的收藏: the heart removes the clip (the next one slides in).
                            favorite = if (tab == 3 && playingFavorite != null) true else null,
                            onFavorite = {
                                playingFavorite?.let { f ->
                                    XActions.confirmRemoveFavorite(context, f.mediaId, f.postUrl, defaultUserAgent)
                                }
                            }
                        )
                    }
                }

                // Keep the picker in the SAME Compose window and OVER the
                // existing browser box. ModalBottomSheet creates a separate
                // window and can change focus/insets while X's vertically
                // snapped video carousel is playing, briefly showing another
                // clip until the sheet closes. No WebView is resized or reloaded.
                if (selectedLink != null) {
                    BackHandler { selectedLink = null }

                    // A sibling overlay preserves the browser's exact
                    // constraints and blocks touches from reaching X.
                    Box(
                        Modifier.fillMaxSize()
                            .background(Color(0xA6000000))
                            .clickable { selectedLink = null }
                    )

                    Surface(
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { /* Consume taps on empty sheet space. */ },
                        color = Panel,
                        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                        shadowElevation = 18.dp
                    ) {
                        Column(
                            Modifier.fillMaxWidth().heightIn(max = 640.dp)
                                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 30.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "選擇下載畫質",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                TextButton(onClick = { selectedLink = null }) {
                                    Text("關閉")
                                }
                            }

                            // Keep the original download-resolution logic and
                            // validation; change only how its picker is shown.
                            if (resolving) {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            } else if (choices.isEmpty()) {
                                Text(
                                    if (resolveError.isNotBlank()) resolveError
                                    else "沒有找到可下載項目",
                                    color = Soft, style = MaterialTheme.typography.bodyMedium
                                )
                                if (selectedLink != "preparing") OutlinedButton(onClick = {
                                    if (candidateSources.isNotEmpty())
                                        showDetectedChoices(candidateSources)
                                    else selectedLink?.let { showDownload(it) }
                                }) { Text("重新偵測") }
                            }

                            // Mark choices already in the download list (same stream = this quality;
                            // same X media ID = another quality of this video).
                            val mediaKey = Regex("(?:amplify_video|ext_tw_video|tweet_video)/([A-Za-z0-9_-]+)")
                            fun base(u: String) = u.substringBefore('?').substringBefore('#')
                            fun media(u: String) = mediaKey.find(u)?.groupValues?.get(1)
                            fun downloadedNote(stream: StreamChoice): String? {
                                val same = downloads.firstOrNull { base(it.url) == base(stream.url) }
                                if (same != null) return if (same.status == "完成") "✓ 已下載過" else "下載清單中（" + same.status + "）"
                                val id = media(stream.url) ?: return null
                                val other = downloads.firstOrNull { media(it.url) == id && it.status == "完成" }
                                return if (other != null) "✓ 已下載過其他畫質（" + other.label + "）" else null
                            }
                            choices.forEach { stream ->
                                val note = downloadedNote(stream)
                                Card(
                                    onClick = {
                                        runCatching {
                                            startDownload(context, stream)
                                            selectedLink = null
                                        }.onSuccess {
                                            scope.launch {
                                                snackbar.showSnackbar("已加入下載：" + stream.label)
                                            }
                                        }.onFailure {
                                            scope.launch {
                                                snackbar.showSnackbar(it.message ?: "無法開始下載")
                                            }
                                        }
                                    },
                                    colors = CardDefaults.cardColors(
                                        containerColor = Color(0xFF2F3336)
                                    )
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                stream.label, color = Green,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis
                                            )
                                            if (note != null) {
                                                Text(
                                                    note, color = Color(0xFF00BA7C),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (stream.detail.isNotBlank()) {
                                                Text(
                                                    stream.detail, color = Soft,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 2, overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Icon(Icons.Default.Download, "下載此畫質", tint = Green)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


/** Files looked at in one go when 下載管理 opens. */
private const val FILES_AT_ONCE = 20

/** Preview frames already read, so scrolling the list does not decode the videos again. */
private val downloadThumbs = android.util.LruCache<String, android.graphics.Bitmap>(60)

/** Small preview frame of a finished download: kept on disk, else read from the saved video. */
@Composable
private fun DownloadThumb(item: DownloadRecord) {
    val context = LocalContext.current
    val frame by produceState<android.graphics.Bitmap?>(
        downloadThumbs.get(item.uri), item.id, item.uri, item.status
    ) {
        value = if (item.status != "完成" || item.uri.isBlank()) null else
            downloadThumbs.get(item.uri) ?:
            // A few at a time; the ones scrolled away are dropped from the queue.
            withContext(FavoriteThumbs.dispatcher) {
                runCatching {
                    val file = ThumbFiles.download(context, item)
                    ThumbFiles.load(file) ?: run {
                        val retriever = android.media.MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, Uri.parse(item.uri))
                            BrightFrame.from(retriever)
                                ?.let { android.graphics.Bitmap.createScaledBitmap(
                                    it, 160, (160f * it.height / it.width).toInt()
                                        .coerceAtLeast(1), true) }
                        } finally {
                            runCatching { retriever.release() }
                        }?.also { ThumbFiles.save(file, it) }
                    }
                }.getOrNull()?.also { downloadThumbs.put(item.uri, it) }
            }
    }
    Box(
        Modifier.size(width = 80.dp, height = 56.dp).clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF000000)),
        contentAlignment = Alignment.Center
    ) {
        val bitmap = frame
        if (bitmap != null) {
            Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Default.Movie, null, tint = Soft)
        }
    }
}
