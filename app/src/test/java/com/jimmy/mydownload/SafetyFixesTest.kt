package com.jimmy.mydownload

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
        assertEquals("/amplify_video/12/pl/***.m3u8 音訊", AppLog.maskNames("/amplify_video/12/pl/abc.m3u8 音訊"))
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
