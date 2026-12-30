package com.jimmy.mydownload

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.filled.Download
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
private fun XVisibilitySetting(
    title: String,
    description: String,
    hidden: Boolean,
    onHiddenChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(description, color = Color(0xFF71767B),
                style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = hidden, onCheckedChange = onHiddenChange)
    }
}

@Composable
fun DownloadSettingsScreen(
    adsBlocked: Boolean,
    onBlockChange: (Boolean) -> Unit,
    xDisplayOptions: XDisplayOptions,
    onXDisplayChange: (XDisplayOptions) -> Unit,
    downloadButtonOpacityPercent: Int,
    onDownloadButtonOpacityChange: (Int) -> Unit,
    /** Import an X list ("/i/history" bookmarks, "/i/history/likes" likes) into 我的收藏. */
    onImportX: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var folder by remember { mutableStateOf(DownloadSettings.folderLabel(context)) }
    var customFolder by remember { mutableStateOf(DownloadSettings.folder(context).isNotEmpty()) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var autoRepair by remember { mutableStateOf(DownloadSettings.autoRepairMp4(context)) }
    var repairOptions by remember { mutableStateOf<List<DownloadRecord>>(emptyList()) }
    var selectedRepairId by remember { mutableLongStateOf(-1L) }
    var repairMenuExpanded by remember { mutableStateOf(false) }
    var repairResult by remember { mutableStateOf("") }
    var preferredPlayer by remember { mutableStateOf(DownloadSettings.videoPlayer(context)) }
    var playerMenuExpanded by remember { mutableStateOf(false) }
    var streamPlayer by remember { mutableStateOf(DownloadSettings.streamPlayer(context)) }
    var streamMenuExpanded by remember { mutableStateOf(false) }
    val streamPlayers = remember(context) { VideoPlayerApps.streamOptions(context) }
    val installedPlayers = remember(context) { VideoPlayerApps.options(context) }
    val clipboard = LocalClipboardManager.current
    var showLog by remember { mutableStateOf(false) }
    var showKnowledge by remember { mutableStateOf(false) }
    var knowledgeText by remember { mutableStateOf("") }
    var logText by remember { mutableStateOf("") }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            DownloadStore.changes.collect {
            val (all, eligible) = withContext(Dispatchers.IO) {
                val list = DownloadStore.read(context)
                list to list.filter { it.isMp4RepairCandidate() }.take(60)
            }
            val previous = all.firstOrNull { it.id == selectedRepairId }
            if (previous != null &&
                previous.repairProgress == 100 &&
                previous.repairStatus.contains("修復完成") &&
                !previous.isMp4RepairCandidate()) {
                repairResult = previous.title + "：" + previous.repairStatus
            }
            repairOptions = eligible
            val cleaningUp = previous?.repairStatus?.contains("正在清理舊影片") == true &&
                previous.repairProgress < 100
            if (eligible.none { it.id == selectedRepairId } && !cleaningUp) {
                selectedRepairId = eligible.firstOrNull()?.id ?: -1L
            }
            delay(900L)
            }
        }
    }
    val selectedRepair = repairOptions.firstOrNull { it.id == selectedRepairId }
    val repairingNow = selectedRepair != null &&
        selectedRepair.repairProgress in 1..99 &&
        selectedRepair.repairStatus != "已暫停修復" &&
        !selectedRepair.repairStatus.startsWith("修復失敗")

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                // Test real creation and writing instead of comparing URI strings.
                // Do not record a location that the provider refuses to write to.
                DownloadSettings.testFolderWrite(context, uri)
                DownloadSettings.setFolder(context, uri)
                folder = DownloadSettings.folderLabel(context)
                customFolder = true
                val repaired = DownloadStore.repairFailedDestinations(context, uri.toString())
                error = ""
                notice = if (repaired > 0) {
                    "資料夾寫入測試成功，已修復 $repaired 筆失敗任務，可在下載管理按「繼續」。"
                } else "資料夾寫入測試成功，之後的新下載會儲存到這裡。"
            } catch (e: Exception) {
                notice = ""
                error = "資料夾無法寫入：" + (e.message ?: "Android 沒有授予寫入權限") +
                    "。請選擇已建立的子資料夾，並在系統確認允許存取。"
            }
        }
    }

    // 我的收藏 and 觀看書籤 to / from a file, off the main thread.
    val scope = rememberCoroutineScope()
    val app = context.applicationContext
    var backupResult by remember { mutableStateOf("") }
    fun backupWork(name: String, work: () -> String) {
        scope.launch {
            backupResult = "處理中…"
            backupResult = withContext(Dispatchers.IO) {
                runCatching(work).getOrElse {
                    AppLog.log("收藏", name + "備份失敗 " + it.javaClass.simpleName)
                    name + "失敗：" + if (it is java.io.IOException) it.message ?: "檔案無法讀寫" else "檔案無法讀寫"
                }
            }
        }
    }
    val exporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) backupWork("匯出") { ListBackup.export(app, uri) }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) backupWork("匯入") { ListBackup.import(app, uri) }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF000000))
            .verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(17.dp)
    ) {
        Text("設定", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF16181C)),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Folder, null, tint = Color(0xFF1D9BF0))
                    Spacer(Modifier.width(9.dp))
                    Text("下載位置", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Text(folder, color = Color(0xFF8B98A5))
                Text("MP4 與 HLS 都儲存到指定資料夾；更改後僅影響新加入的下載。",
                    style = MaterialTheme.typography.bodySmall, color = Color(0xFF71767B))
                Button(
                    onClick = { picker.launch(null) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("選擇資料夾") }
                if (customFolder) {
                    OutlinedButton(
                        onClick = {
                            DownloadSettings.setFolder(context, null)
                            folder = DownloadSettings.folderLabel(context)
                            customFolder = false
                            error = ""
                            notice = "已還原預設下載位置。"
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("還原預設位置") }
                }
                Text("Android 11 以上不能直接選根目錄或整個 Downloads，請使用其子資料夾。",
                    style = MaterialTheme.typography.bodySmall, color = Color(0xFF71767B))
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF16181C)),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Security, null, tint = Color(0xFF1D9BF0))
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text("阻擋廣告頁", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold)
                        Text(if (adsBlocked) "已啟用" else "已停用",
                            style = MaterialTheme.typography.bodySmall, color = Color(0xFF71767B))
                    }
                    Switch(checked = adsBlocked, onCheckedChange = onBlockChange)
                }
                Text("啟用後會阻止常見廣告網域。另外，首頁、書籤、「讚」清單頁上任何跳到其他網站的連結或跳轉，一律會被擋下（不受此開關影響）。",
                    color = Color(0xFF8B98A5), style = MaterialTheme.typography.bodySmall)
                Text("廣告阻擋是輕量功能，無法保證清除全部廣告。若播放器或網站按鈕異常可關閉。",
                    color = Color(0xFF71767B), style = MaterialTheme.typography.bodySmall)
            }
        }


        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF16181C)),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("浮動膠囊", style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFF1D9BF0), fontWeight = FontWeight.Bold)
                Text("由左到右：藍色箭頭＝下載正在播的影片、愛心＝加入或移出我的收藏、書籤＝加觀看書籤、相簿＝打開我的收藏、影片庫＝下載管理、最右＝全螢幕。愛心和書籤只在播放影片時出現。拖曳可移動，直向、橫向各自記住位置。",
                    color = Color(0xFF8B98A5), style = MaterialTheme.typography.bodySmall)
                // Live preview of the pill at the chosen opacity.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    val pillShape = RoundedCornerShape(28.dp)
                    Row(
                        modifier = Modifier
                            .alpha(downloadButtonOpacityPercent.coerceIn(10, 100) / 100f)
                            .clip(pillShape)
                            .background(Color(0xE616181C))
                            .border(1.dp, Color(0xFF1D9BF0).copy(alpha = 0.38f), pillShape)
                            .padding(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            Modifier.size(46.dp).clip(CircleShape).background(Color(0xFF1D9BF0)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Download, null, tint = Color.White,
                                modifier = Modifier.size(25.dp))
                        }
                        listOf(
                            Icons.Default.FavoriteBorder, Icons.Outlined.BookmarkAdd,
                            Icons.Outlined.Collections, Icons.Outlined.VideoLibrary,
                            Icons.Default.Fullscreen
                        ).forEach { icon ->
                            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                Icon(icon, null, tint = Color(0xFFE7E9EA), modifier = Modifier.size(25.dp))
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("膠囊透明度", modifier = Modifier.weight(1f),
                        fontWeight = FontWeight.Medium)
                    Text("${downloadButtonOpacityPercent}%",
                        color = Color(0xFF1D9BF0),
                        style = MaterialTheme.typography.titleMedium)
                }
                Slider(
                    value = downloadButtonOpacityPercent.toFloat(),
                    onValueChange = { amount ->
                        onDownloadButtonOpacityChange(
                            ((amount / 5f).roundToInt() * 5).coerceIn(10, 100)
                        )
                    },
                    valueRange = 10f..100f, steps = 17
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("較透明 10%", color = Color(0xFF71767B),
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { onDownloadButtonOpacityChange(85) }) {
                        Text("預設 85%")
                    }
                    Text("不透明 100%", color = Color(0xFF71767B),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF16181C)),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.PlayArrow, null, tint = Color(0xFF1D9BF0))
                    Spacer(Modifier.width(9.dp))
                    Text("影片播放器", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                }
                Text("下載管理按「播放」用的播放器。內建 My Player 可上下滑換下一部。",
                    color = Color(0xFF8B98A5), style = MaterialTheme.typography.bodySmall)
                Box {
                    OutlinedButton(
                        onClick = { playerMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(VideoPlayerApps.label(context, preferredPlayer),
                            modifier = Modifier.weight(1f), maxLines = 1)
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(
                        expanded = playerMenuExpanded,
                        onDismissRequest = { playerMenuExpanded = false }
                    ) {
                        installedPlayers.forEach { player ->
                            DropdownMenuItem(
                                text = { Text(player.title) },
                                onClick = {
                                    preferredPlayer = player.id
                                    DownloadSettings.setVideoPlayer(context, player.id)
                                    playerMenuExpanded = false
                                    notice = "已儲存播放設定：" + player.title
                                },
                                leadingIcon = {
                                    RadioButton(
                                        selected = preferredPlayer == player.id,
                                        onClick = null
                                    )
                                }
                            )
                        }
                    }
                }
                Text("可選內建 My Player、系統預設、每次詢問，或已安裝的播放器。",
                    color = Color(0xFF71767B), style = MaterialTheme.typography.bodySmall)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF16181C)),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                Text("X 網頁顯示設定", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, color = Color(0xFF1D9BF0))
                Text(
                    "只影響 App 內開啟的 X 網頁（首頁、清單等）。開關開啟代表隱藏。設定會自動儲存。",
                    color = Color(0xFF8B98A5), style = MaterialTheme.typography.bodySmall
                )
                HorizontalDivider(color = Color(0xFF2F3336))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("X 文字大小", style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Text("${xDisplayOptions.fontSizePercent}%", color = Color(0xFF1D9BF0),
                        style = MaterialTheme.typography.titleMedium)
                }
                Slider(
                    value = xDisplayOptions.fontSizePercent.toFloat(),
                    onValueChange = { amount ->
                        onXDisplayChange(
                            xDisplayOptions.copy(
                                fontSizePercent = ((amount / 10f).roundToInt() * 10)
                                    .coerceIn(80, 160)
                            )
                        )
                    },
                    valueRange = 80f..160f, steps = 7
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("較小 80%", color = Color(0xFF71767B),
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        onXDisplayChange(xDisplayOptions.copy(fontSizePercent = 100))
                    }) { Text("恢復 100%") }
                    Text("較大 160%", color = Color(0xFF71767B),
                        style = MaterialTheme.typography.bodySmall)
                }
                Text("僅調整 X 網頁文字，不改變 App 選單大小。變更後返回網頁即可套用。",
                    color = Color(0xFF71767B), style = MaterialTheme.typography.bodySmall)
                HorizontalDivider(color = Color(0xFF2F3336))
                XVisibilitySetting(
                    title = "隱藏回覆按鈕",
                    description = "隱藏貼文底下的回覆圖示及數字，不會刪除回覆內容。",
                    hidden = xDisplayOptions.hideReply,
                    onHiddenChange = { onXDisplayChange(xDisplayOptions.copy(hideReply = it)) }
                )
                XVisibilitySetting(
                    title = "隱藏轉發按鈕",
                    description = "包含轉發和取消轉發圖示。",
                    hidden = xDisplayOptions.hideRepost,
                    onHiddenChange = { onXDisplayChange(xDisplayOptions.copy(hideRepost = it)) }
                )
                XVisibilitySetting(
                    title = "隱藏觀看次數",
                    description = "隱藏貼文的觀看數及分析圖示。",
                    hidden = xDisplayOptions.hideViews,
                    onHiddenChange = { onXDisplayChange(xDisplayOptions.copy(hideViews = it)) }
                )
                XVisibilitySetting(
                    title = "隱藏分享按鈕",
                    description = "隱藏貼文的分享圖示。",
                    hidden = xDisplayOptions.hideShare,
                    onHiddenChange = { onXDisplayChange(xDisplayOptions.copy(hideShare = it)) }
                )
                HorizontalDivider(color = Color(0xFF2F3336))
                Text("我的收藏", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                Text("把 X 上已按書籤或喜歡的影片，一次加到「我的收藏」。會切到瀏覽頁並在背景讀取整份清單，找到的影片依原順序加入（已存在的略過）。影片多時需要幾分鐘，可隨時按「停止並儲存」。",
                    color = Color(0xFF71767B), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { onImportX("/i/history") }, modifier = Modifier.weight(1f)) {
                        Text("匯入 X 書籤")
                    }
                    OutlinedButton(onClick = { onImportX("/i/history/likes") }, modifier = Modifier.weight(1f)) {
                        Text("匯入 X 喜歡")
                    }
                }
                Text("備份收藏和觀看書籤", fontWeight = FontWeight.Medium)
                Text("存成一個檔案，換手機或重裝 App 後可以匯入回來。只存清單，不含影片檔。匯入只會補上缺少的，不會刪掉現有的。",
                    color = Color(0xFF71767B), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = {
                        runCatching {
                            exporter.launch("myX-backup-" + java.text.SimpleDateFormat("yyyyMMdd-HHmm",
                                java.util.Locale.US).format(java.util.Date()) + ".json")
                        }.onFailure { backupResult = "這支手機沒有可以存檔的 App" }
                    }, modifier = Modifier.weight(1f)) { Text("匯出備份") }
                    // Many file apps do not know the type of a .json file.
                    OutlinedButton(onClick = {
                        runCatching { importer.launch(arrayOf("*/*")) }
                            .onFailure { backupResult = "這支手機沒有可以選檔的 App" }
                    }, modifier = Modifier.weight(1f)) { Text("匯入備份") }
                }
                if (backupResult.isNotBlank()) Text(backupResult, color = Color(0xFF1D9BF0),
                    style = MaterialTheme.typography.bodySmall)
                HorizontalDivider(color = Color(0xFF2F3336))
                Text("內建播放器", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                Text("從清單點開的影片一律用內建播放器：點畫面中間播放／暫停、左右兩側雙擊 ±10 秒、左右拖曳快轉、上下滑換片、雙指放大；左下頭像可進作者主頁；進度條右邊的喇叭可靜音，會記住。",
                    color = Color(0xFF71767B), style = MaterialTheme.typography.bodySmall)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("進度條位置", fontWeight = FontWeight.Medium)
                    Text(
                        if (xDisplayOptions.nativeTimelineLift == 0) "最底部"
                        else "往上 ${xDisplayOptions.nativeTimelineLift} dp",
                        color = Color(0xFF1D9BF0), fontWeight = FontWeight.SemiBold
                    )
                }
                Slider(
                    value = xDisplayOptions.nativeTimelineLift.toFloat(),
                    onValueChange = { lift ->
                        onXDisplayChange(xDisplayOptions.copy(
                            nativeTimelineLift = (lift / 8f).roundToInt() * 8
                        ))
                    },
                    valueRange = 0f..240f,
                                        modifier = Modifier.fillMaxWidth()
                )
                Text("內建播放器的進度條與播放鈕離畫面底部的高度；往右拖越高（例如避開手機底部手勢列）。",
                    color = Color(0xFF71767B), style = MaterialTheme.typography.bodySmall)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("進度條粗細", fontWeight = FontWeight.Medium)
                    Text("${xDisplayOptions.nativeTimelineThickness} dp",
                        color = Color(0xFF1D9BF0), fontWeight = FontWeight.SemiBold)
                }
                // Preview of the line at the chosen thickness.
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp)
                        .height(xDisplayOptions.nativeTimelineThickness.dp)
                        .background(Color.White.copy(alpha = .28f), RoundedCornerShape(50))
                ) {
                    Box(Modifier.fillMaxWidth(0.4f).fillMaxHeight()
                        .background(Color(0xFF1D9BF0), RoundedCornerShape(50)))
                }
                Slider(
                    value = xDisplayOptions.nativeTimelineThickness.toFloat(),
                    onValueChange = { t ->
                        onXDisplayChange(xDisplayOptions.copy(nativeTimelineThickness = t.roundToInt().coerceIn(2, 12)))
                    },
                    valueRange = 2f..12f,
                    steps = 9,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("內建播放器進度條的線條粗細（預設 4 dp）；拖曳時的圓點會跟著變大。",
                    color = Color(0xFF71767B), style = MaterialTheme.typography.bodySmall)
                Text("用哪個播放器", fontWeight = FontWeight.Medium)
                Box {
                    OutlinedButton(
                        onClick = { streamMenuExpanded = true },
                                                modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(VideoPlayerApps.streamLabel(context, streamPlayer),
                            modifier = Modifier.weight(1f), maxLines = 1)
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(
                        expanded = streamMenuExpanded,
                        onDismissRequest = { streamMenuExpanded = false }
                    ) {
                        streamPlayers.forEach { player ->
                            DropdownMenuItem(
                                text = { Text(player.title) },
                                onClick = {
                                    streamPlayer = player.id
                                    DownloadSettings.setStreamPlayer(context, player.id)
                                    streamMenuExpanded = false
                                    notice = "已儲存：" + player.title
                                },
                                leadingIcon = {
                                    RadioButton(selected = streamPlayer == player.id, onClick = null)
                                }
                            )
                        }
                    }
                }
                Text("外部播放器（例如 VLC、MX Player）只播單一支影片，不能上下滑換片；看完按返回回到 App。",
                    color = Color(0xFF71767B), style = MaterialTheme.typography.bodySmall)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF16181C)),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Build, null, tint = Color(0xFF1D9BF0))
                    Spacer(Modifier.width(9.dp))
                    Text(
                        "影片修復",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("下載完成後自動修復 MP4", fontWeight = FontWeight.Medium)
                        Text(
                            if (autoRepair) "啟用：下載完成後建立 MP4 快轉索引"
                            else "停用：先保留原始影片，之後可手動修復",
                            color = Color(0xFF71767B), style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = autoRepair,
                        onCheckedChange = { enabled ->
                            autoRepair = enabled
                            DownloadSettings.setAutoRepairMp4(context, enabled)
                        }
                    )
                }
                Text(
                    "只影響新加入的 HLS 下載。修復不設時間上限；若影片格式不支援，會顯示處理錯誤。",
                    color = Color(0xFF8B98A5), style = MaterialTheme.typography.bodySmall
                )
                HorizontalDivider(color = Color(0xFF2F3336))
                Text("手動修復已下載影片", fontWeight = FontWeight.Bold)
                if (repairOptions.isEmpty()) {
                    Text(
                        "目前沒有需要修復的已完成影片。",
                        color = Color(0xFF71767B), style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    Box {
                        OutlinedButton(
                            onClick = { repairMenuExpanded = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                selectedRepair?.title ?: "選擇需要修復的影片",
                                maxLines = 1
                            )
                        }
                        DropdownMenu(
                            expanded = repairMenuExpanded,
                            onDismissRequest = { repairMenuExpanded = false }
                        ) {
                            repairOptions.forEach { video ->
                                DropdownMenuItem(
                                    text = { Text(video.title, maxLines = 2) },
                                    onClick = {
                                        selectedRepairId = video.id
                                        repairMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    if (selectedRepair != null) {
                        if (selectedRepair.repairStatus.isNotBlank()) {
                            Text(
                                selectedRepair.repairStatus,
                                color = if (selectedRepair.repairStatus.startsWith("修復失敗"))
                                    Color(0xFFF4212E) else Color(0xFF1D9BF0),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (selectedRepair.repairProgress in 1..99) {
                            LinearProgressIndicator(
                                progress = { selectedRepair.repairProgress / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    Button(
                        onClick = {
                            selectedRepair?.let { video ->
                                if (repairingNow) DownloadService.pause(context, video.id)
                                else DownloadService.repair(context, video.id)
                            }
                        },
                        enabled = selectedRepair != null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (repairingNow) "暫停修復" else "開始修復 MP4")
                    }
                }
                Text(
                    "修復使用已下載的影片，不會重新下載。新 MP4 成功驗證後會自動刪除舊影片；修復失敗或暫停時不刪除。",
                    color = Color(0xFF71767B),
                    style = MaterialTheme.typography.bodySmall
                )
                if (repairResult.isNotBlank()) {
                    Text(repairResult, color = Color(0xFF1D9BF0),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // Recovery for a stuck X page layout: wipe X's local web data (not the login).
        OutlinedButton(
            onClick = {
                runCatching {
                    val storage = android.webkit.WebStorage.getInstance()
                    listOf("https://x.com", "https://www.x.com",
                        "https://twitter.com", "https://www.twitter.com")
                        .forEach(storage::deleteOrigin)
                }
                AppLog.log("設定", "已清除 X 網站本機資料")
                notice = "已清除 X 的網站本機資料（不會登出）。請回到瀏覽頁重新整理 X。"
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("重設 X 網站資料（版面異常時使用，不會登出）") }

        // Diagnostic log: download/mux details the user can copy into a bug report.
        OutlinedButton(
            onClick = {
                logText = AppLog.read(context).takeLast(40_000)
                showLog = true
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("診斷記錄（查看並複製）") }
        if (showLog) {
            AlertDialog(
                onDismissRequest = { showLog = false },
                title = { Text("診斷記錄") },
                text = {
                    SelectionContainer {
                        Text(
                            logText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            modifier = Modifier.heightIn(max = 420.dp)
                                .verticalScroll(rememberScrollState())
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(logText))
                        notice = "記錄已複製到剪貼簿"
                    }) { Text("複製全部") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            AppLog.clear(context)
                            logText = AppLog.read(context)
                        }) { Text("清除") }
                        TextButton(onClick = { showLog = false }) { Text("關閉") }
                    }
                }
            )
        }

        // The X-redesign knowledge base (docs/X_REDESIGN_KNOWLEDGE.md, bundled as an asset):
        // copy it and paste it to the developer before the next X change.
        OutlinedButton(
            onClick = {
                knowledgeText = runCatching {
                    context.assets.open("X_REDESIGN_KNOWLEDGE.md")
                        .bufferedReader(Charsets.UTF_8).use { it.readText() }
                }.getOrElse { "讀取失敗：" + (it.message ?: "") }
                showKnowledge = true
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("X 改版知識（查看並複製）") }
        if (showKnowledge) {
            AlertDialog(
                onDismissRequest = { showKnowledge = false },
                title = { Text("X 改版知識") },
                text = {
                    SelectionContainer {
                        Text(
                            knowledgeText,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.heightIn(max = 420.dp)
                                .verticalScroll(rememberScrollState())
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(knowledgeText))
                        notice = "X 改版知識已複製到剪貼簿，可直接貼給開發者"
                    }) { Text("複製全部") }
                },
                dismissButton = {
                    TextButton(onClick = { showKnowledge = false }) { Text("關閉") }
                }
            )
        }

        if (notice.isNotBlank()) Text(notice, color = Color(0xFF1D9BF0))
        if (error.isNotBlank()) Text(error, color = Color(0xFFF4212E))
    }
}
