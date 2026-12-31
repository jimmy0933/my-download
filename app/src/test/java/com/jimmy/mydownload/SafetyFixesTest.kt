package com.jimmy.mydownload

import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedLinkTest {
    @Test fun findsTheAddressInsideSharedText() {
        assertEquals("https://x.com/a/status/12?s=46",
            BrowserAddress.sharedUrl("看這個 https://x.com/a/status/12?s=46 好看"))
        assertEquals("https://www.av01.media/tw/video/5",
            BrowserAddress.sharedUrl("（http://www.av01.media/tw/video/5）。"))
        assertNull(BrowserAddress.sharedUrl("沒有網址"))
        assertNull(BrowserAddress.sharedUrl(""))
    }

    @Test fun onlyXPostsOpenInTheBrowser() {
        assertEquals("/a_b/status/12", BrowserAddress.xPostPath("https://x.com/a_b/status/12?s=46"))
        assertEquals("/a/status/12", BrowserAddress.xPostPath("https://mobile.twitter.com/a/status/12/video/1"))
        assertEquals("/i/status/12", BrowserAddress.xPostPath("https://x.com/i/web/status/12"))
        assertNull(BrowserAddress.xPostPath("https://x.com.evil.example/a/status/12"))
        assertNull(BrowserAddress.xPostPath("https://x.com/a';alert(1)//status/12"))
        assertNull(BrowserAddress.xPostPath("https://www.av01.media/tw/video/5"))
        assertNull(BrowserAddress.xPostPath(""))
    }
}

class LogMaskTest {
    @Test fun hidesFileNamesAndTitles() {
        for (line in listOf(
            "open failed: /storage/emulated/0/Movies/MyDownload/秘密 影片 名稱_1700.mp4: ENOENT",
            "content://com.android.externalstorage.documents/tree/x/document/primary%3AMovies%2F秘密%20名稱_1.mp4",
            "已儲存 秘密名稱.jpg",
            "strict=true 使用=3 標題=秘密 影片 名稱",
            "網址=https://video.twimg.com/amplify_video/12/pl/秘密名稱.m3u8 音訊清單=無"
        )) {
            val masked = AppLog.maskNames(line)
            assertFalse(masked, masked.contains("秘密") || masked.contains("名稱"))
            assertTrue(masked, masked.contains("***"))
            assertEquals(masked, AppLog.maskNames(masked))
        }
    }

    @Test fun keepsWhatIsNeededForDebugging() {
        val line = "12-26 10:00:00 [下載] 失敗 id=5：IOException HTTP 403\nat a.b.DownloadService.run(DownloadService.kt:10)\n"
        assertEquals(line, AppLog.maskNames(line))
        assertEquals("/amplify_video/***/pl/***.m3u8 音訊", AppLog.maskNames("/amplify_video/12/pl/abc.m3u8 音訊"))
    }
}

class ImportRetryTest {
    @Test fun waitsUntilXAllowsRequestsAgain() {
        assertEquals(62_000L, XImportCollector.retryDelay(429, 1, 1_060L, 1_000_000L))
        assertEquals(60_000L, XImportCollector.retryDelay(429, 1, null, 0L))
        assertEquals(5_000L, XImportCollector.retryDelay(429, 1, 1L, 1_000_000L))
        assertNull(XImportCollector.retryDelay(429, 4, null, 0L))
    }

    @Test fun retriesConnectionProblemsButNotRefusals() {
        assertEquals(2_000L, XImportCollector.retryDelay(0, 1, null, 0L))
        assertEquals(50_000L, XImportCollector.retryDelay(503, 5, null, 0L))
        assertNull(XImportCollector.retryDelay(0, 6, null, 0L))
        assertNull(XImportCollector.retryDelay(401, 1, null, 0L))
    }
}

class RemoveFavoriteMessageTest {
    @Test fun neverClaimsAnUnconfirmedUndo() {
        assertTrue(XActions.undoneMessage(true, true).contains("並取消"))
        assertTrue(XActions.undoneMessage(false, true).contains("喜歡未確認"))
        assertTrue(XActions.undoneMessage(false, false).contains("喜歡、書籤未確認"))
    }
}

class LogIdMaskTest {
    @Test fun hidesPostAndVideoIds() {
        val id = "1871234567890123456"
        for (line in listOf(
            "/user/status/$id/mediaviewer", "/user/status/20", "來源 影片ID=$id 候選=3",
            "影片 ID …0123456 · HLS：HTTP 403", "預先查好 $id 影片=$id",
            "一則 目前=$id 結果={\"id\":\"$id\",\"h\":\"a\",\"v\":\"$id\"}",
            "https://video.twimg.com/amplify_video/$id/pl/a.m3u8",
            "https://customers.iw01.xyz/api/v1/videos/223716/manifest"
        )) {
            val masked = AppLog.maskNames(line)
            assertFalse(masked, Regex("\\d{6,}|status/\\d").containsMatchIn(masked))
            assertEquals(masked, AppLog.maskNames(masked))
        }
        assertEquals("\",\"v\":\"", AppLog.excerpt("123456\",\"v\":\"18712"))
    }

    @Test fun hidesAuthors() {
        for (line in listOf(
            "點擊攔截已安裝 path=/Some_One1", "{\"path\":\"/Some_One1/media\"}", "開作者主頁 Some_One1",
            "現在=https://x.com/Some_One1 Y=0", "e.com/Some_One1/status/123", "略過 /Some_One1/status/12 | /Some_One1/status/13",
            "擋下連結點擊 /Some_One1", "開始從 X 匯入（背景） /Some_One1/likes", "貼文 @Some_One1 回覆",
            "結果={\"id\":\"1\",\"h\":\"Some_One1\"}"
        )) {
            val masked = AppLog.maskNames(line)
            assertFalse(masked, masked.contains("Some_One1"))
            assertEquals(masked, AppLog.maskNames(masked))
        }
        for (line in listOf("path=/home", "/i/bookmarks", "https://x.com/i/status/***", "12 / 30 個",
            "錯誤 @123 java.lang.Object@1a2b", "/data/user/0/app"))
            assertEquals(line, AppLog.maskNames(line))
    }

    @Test fun keepsMeasurements() {
        val line = "時間基準 10000000000us 軌道=2 480x852 長度=123456ms 任務=12345"
        assertEquals(line, AppLog.maskNames(line))
    }
}

class LivePlaylistTest {
    @Test fun onlyFinishedPlaylistsCount() {
        assertTrue(StreamResolver.isLive("#EXTM3U\n#EXTINF:5,\na.ts"))
        assertTrue(StreamResolver.isLive("#EXTM3U\n#EXT-X-PLAYLIST-TYPE:EVENT\n#EXTINF:5,\na.ts"))
        assertFalse(StreamResolver.isLive("#EXTM3U\n#EXT-X-PLAYLIST-TYPE:EVENT\n#EXTINF:5,\na.ts\n#EXT-X-ENDLIST"))
        assertFalse(StreamResolver.isLive("#EXTM3U\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:5,\na.ts"))
    }
}

class SegmentRetryTest {
    @Test fun ridesOutAShortOutageButNotARefusal() {
        val waits = (1..9).map { SegmentRetry.delayMs(it, null, "timeout")!! }
        assertEquals(1_000L, waits.first())
        assertTrue(waits.sum() >= 90_000L)
        assertNull(SegmentRetry.delayMs(10, null, "timeout"))
        assertNull(SegmentRetry.delayMs(1, 403, null))
        assertNull(SegmentRetry.delayMs(1, null, "write failed: ENOSPC (No space left on device)"))
        assertEquals(1_000L, SegmentRetry.delayMs(1, 503, null))
    }
}

class RunCancellableTest {
    @Test fun stopIsCalledWhileTheWorkIsStillBlocking() = kotlinx.coroutines.runBlocking {
        val started = java.util.concurrent.CountDownLatch(1)
        val stopped = java.util.concurrent.CountDownLatch(1)
        var stoppedInTime = false
        val job = launch(kotlinx.coroutines.Dispatchers.Default) {
            runCancellable({ stopped.countDown() }) {
                started.countDown()
                stoppedInTime = stopped.await(5, java.util.concurrent.TimeUnit.SECONDS)
            }
        }
        started.await(5, java.util.concurrent.TimeUnit.SECONDS)
        job.cancel()
        job.join()
        assertTrue(stoppedInTime)
    }
}

class DownloadHistoryTest {
    private fun record(id: Long, status: String = "完成", repair: String = "", percent: Int = 0) = DownloadRecord(
        id = id, title = "t", url = "u", referer = "r", kind = "hls", label = "l", uri = "content://x",
        status = status, repairStatus = repair, repairProgress = percent)

    @Test fun unfinishedDownloadsAreNeverDropped() {
        val items = (1L..5L).map { record(it) } + record(6, "已暫停") + record(7)
        assertEquals(listOf(1L, 2L, 3L, 6L), DownloadStore.trimmed(items, 3).map { it.id })
        assertEquals(7, DownloadStore.trimmed(items, 7).size)
    }

    @Test fun aRepairCutOffCanBeStartedAgain() {
        val cut = DownloadStore.afterInterruption(record(1, repair = "重新封裝 MP4", percent = 40))
        assertEquals(0, cut.repairProgress)
        assertTrue(cut.isMp4RepairCandidate())
        val swapped = DownloadStore.afterInterruption(record(1, repair = "MP4 修復完成，正在清理舊影片", percent = 99))
        assertEquals(100, swapped.repairProgress)
        assertFalse(swapped.isMp4RepairCandidate())
        assertEquals("已暫停", DownloadStore.afterInterruption(record(1, "下載中")).status)
        val done = record(1)
        assertTrue(DownloadStore.afterInterruption(done) === done)
    }

    @Test fun onlyOrphansAndRepairCopiesAreLeftovers() {
        val ids = setOf(12L)
        assertFalse(DownloadStore.isLeftover("12.part", ids))
        assertFalse(DownloadStore.isLeftover("12.audio.part", ids))
        assertFalse(DownloadStore.isLeftover("12.mp4", ids))
        assertTrue(DownloadStore.isLeftover("12.repair.mp4", ids))
        assertTrue(DownloadStore.isLeftover("12.repair-source.ts", ids))
        assertTrue(DownloadStore.isLeftover("13.part", ids))
        assertFalse(DownloadStore.isLeftover("notes.txt", ids))
    }
}

class CutOffSaveTest {
    private fun record(uri: String, old: String = "") = DownloadRecord(
        id = 1, title = "t", url = "u", referer = "r", kind = "hls", label = "l", uri = uri, originalUri = old)

    @Test fun videosInTheHistoryAreNeverCutOff() {
        val noted = setOf("content://a", "content://b", "content://c")
        assertEquals(setOf("content://c"),
            PendingSaves.cutOff(noted, listOf(record("content://a", "content://b"), record(""))))
    }
}

class HlsResumeTest {
    @Test fun neverGoesOnInAShorterFile() {
        assertEquals(7 to 700L, HlsResume.from(7, 700L, 20, 700L))
        // Bytes of a part that was cut off are dropped.
        assertEquals(7 to 700L, HlsResume.from(7, 700L, 20, 755L))
        assertEquals(0 to 0L, HlsResume.from(7, 700L, 20, 699L))
        assertEquals(0 to 0L, HlsResume.from(7, 700L, 20, 0L))
        assertEquals(0 to 0L, HlsResume.from(21, 700L, 20, 700L))
        assertEquals(0 to 0L, HlsResume.from(0, 0L, 20, 40L))
    }
}

class ListBackupTest {
    private fun clip(id: String, handle: String, video: String = "https://v/$id.mp4") =
        Favorite(id, "https://x.com/$handle/status/$id", handle, "https://a/b.jpg", video, null,
            "https://v/$id.m3u8", null, 5L, "https://a/t.jpg", 9_000L)

    @Test fun everythingComesBackInOrder() {
        val lists = ListBackup.Lists(listOf(clip("2", "me"), clip("1", "you")), listOf(clip("3", "me")))
        assertEquals(lists, ListBackup.fromText(ListBackup.toText(lists)))
    }

    @Test fun otherFilesAreRefused() {
        assertNull(ListBackup.fromText(""))
        assertNull(ListBackup.fromText("[]"))
        assertNull(ListBackup.fromText("{\"favorites\":[],\"bookmarks\":[]}"))
    }

    @Test fun onlySecureAddressesAndRealNames() {
        val read = ListBackup.fromText(ListBackup.toText(ListBackup.Lists(
            listOf(clip("1", "me", "file:///data/x"), clip("2", "../i/flow")), emptyList())))!!
        assertEquals(listOf("2"), read.favorites.map { it.mediaId })
        assertEquals("", read.favorites[0].handle)
    }

    @Test fun aBookmarkOnThePhoneStays() {
        val added = WatchBookmarks.missing(listOf(clip("1", "Me")), listOf(clip("2", "me"), clip("3", "you"), clip("4", "")))
        assertEquals(listOf("3"), added.map { it.mediaId })
    }
}

class LastWatchedTest {
    private val clip = Favorite("1", "https://x.com/me/status/2", "me", "", "https://v/a.mp4",
        null, "https://v/a.m3u8", null, 5L)

    @Test fun keepsTheClipAndItsList() {
        val place = LastWatched.Place(clip, "https://x.com/i/bookmarks")
        assertEquals(place, LastWatched.fromText(LastWatched.toText(place)))
    }

    @Test fun keepsTheTime() {
        val place = LastWatched.Place(clip.copy(position = 83_000L), "https://x.com/me")
        assertEquals(place, LastWatched.fromText(LastWatched.toText(place)))
        assertEquals(83_000L, NativeResume.worth(83_000L, 200_000L))
        assertEquals(0L, NativeResume.worth(2_000L, 200_000L))
        assertEquals(0L, NativeResume.worth(198_000L, 200_000L))
        assertEquals(83_000L, NativeResume.worth(83_000L, -1L))
    }

    @Test fun anythingUnusableIsNoPlace() {
        assertNull(LastWatched.fromText("{"))
        assertNull(LastWatched.fromText(LastWatched.toText(LastWatched.Place(clip, ""))))
        assertNull(LastWatched.fromText(LastWatched.toText(
            LastWatched.Place(clip.copy(video = ""), "https://x.com/me"))))
    }
}

class AudioResumeTest {
    private val parts = listOf("https://v/1.m4s?t=1", "https://v/2.m4s?t=1", "https://v/3.m4s?t=1")

    @Test fun continuesOnlyTheSameSound() {
        val key = AudioResume.key(parts)
        val note = AudioResume.note(key, 2, 500L)
        assertEquals(key, AudioResume.key(parts.map { it.replace("t=1", "t=2") }))
        assertEquals(2 to 500L, AudioResume.from(note, key, 3, 620L))
        assertEquals(0 to 0L, AudioResume.from(note, key, 3, 499L))
        assertEquals(0 to 0L, AudioResume.from(note, AudioResume.key(parts.take(2)), 2, 620L))
        assertEquals(0 to 0L, AudioResume.from("", key, 3, 620L))
        assertEquals(0 to 0L, AudioResume.from("$key 2", key, 3, 620L))
    }
}

class FavoriteSourcesTest {
    @Test fun keepsTheNameAndEveryAddress() {
        val base = "https://video.twimg.com/amplify_video/123456789"
        val f = Favorite("123456789", "", "me", "", "$base/vid/avc1/720x1280/a.m3u8", "$base/aud/mp4a/128000/b.m3u8",
            "$base/pl/m.m3u8", null, 0L)
        val sources = favoriteSources(f, "me_123456789", "ua")
        assertEquals(listOf(f.video, f.audio, f.fallbackVideo), sources.map { it.url })
        assertTrue(sources.all { it.title == "me_123456789" && it.userAgent == "ua" })
    }
}

class ProgressFileTest {
    private fun record(id: Long) = DownloadRecord(id, "t", "u", "", "hls", "")

    @Test fun progressComesBackAfterTheAppWasEnded() {
        val saved = listOf(record(1), record(2))
        val now = record(2).copy(status = "下載中", progress = 40, bytes = 5_000_000_000L, checkpoint = 7, error = "")
        val back = DownloadStore.withProgress(saved, DownloadStore.progressText(listOf(now)))
        assertEquals(listOf(record(1), now), back)
    }

    @Test fun damagedProgressIsIgnored() {
        val saved = listOf(record(1))
        assertEquals(saved, DownloadStore.withProgress(saved, ""))
        assertEquals(saved, DownloadStore.withProgress(saved, "[{\"id\":1}]"))
    }

    @Test fun onlyPicturesOfRemovedEntriesAreDeleted() {
        val names = listOf("1_a.jpg", "1_a.jpg.dark", "2_b.jpg", "2_b.jpg.dark", "3_c.jpg.tmp")
        assertEquals(listOf("2_b.jpg", "2_b.jpg.dark", "3_c.jpg.tmp"), ThumbFiles.unused(names, setOf("1_a.jpg")))
    }

    @Test fun networkRetriesGetRarer() {
        assertEquals(listOf(4_000L, 8_000L, 16_000L, 30_000L, 30_000L),
            listOf(0, 1, 2, 3, 500).map(NativePlayerMath::networkRetryMs))
    }

    @Test fun slowFailuresDoNotCountAsRecovered() {
        // Failing again after 65 s, never ready in between.
        assertFalse(NativePlayerMath.recovered(readyAt = 1_000L, lastErrorAt = 50_000L, now = 115_000L))
        // Ready only for a moment, from what was already loaded.
        assertFalse(NativePlayerMath.recovered(readyAt = 51_000L, lastErrorAt = 50_000L, now = 90_000L))
        assertTrue(NativePlayerMath.recovered(readyAt = 51_000L, lastErrorAt = 50_000L, now = 200_000L))
    }
}
