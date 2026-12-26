package com.jimmy.mydownload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserAddressTest {
    @Test fun acceptsWebAddressesOnly() {
        assertTrue(BrowserAddress.isWebUrl("https://x.com/user/status/12345"))
        assertTrue(BrowserAddress.isWebUrl("http://example.com/"))
        for (url in listOf("javascript:alert(1)", "file:///sdcard/video.mp4", "intent://evil",
            "data:text/html,abc", "", "https://evil.example@x.com/", "ftp://example.com/video.mp4"
        )) assertFalse(url, BrowserAddress.isWebUrl(url))
        assertEquals("新分頁", BrowserAddress.displayName("about:blank"))
    }
}
