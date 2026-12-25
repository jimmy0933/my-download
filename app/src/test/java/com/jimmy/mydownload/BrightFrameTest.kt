package com.jimmy.mydownload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrightFrameTest {
    private fun gray(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    @Test fun blackFramesWithASmallLogoCountAsBlack() {
        assertTrue(BrightFrame.isBlack(IntArray(1024) { gray(0) }))
        assertTrue(BrightFrame.isBlack(IntArray(1024) { if (it < 20) gray(255) else gray(4) }))
        assertFalse(BrightFrame.isBlack(IntArray(1024) { gray(90) }))
        // A night scene with something to see in it.
        assertFalse(BrightFrame.isBlack(IntArray(1024) { if (it < 200) gray(80) else gray(8) }))
    }

    @Test fun picksSmallestQualityAndPiecesInsideTheClip() {
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:AVERAGE-BANDWIDTH=9,BANDWIDTH=900000,RESOLUTION=720x1280\n/v/720.m3u8\n" +
            "#EXT-X-STREAM-INF:BANDWIDTH=200000,RESOLUTION=320x568\n/v/320.m3u8\n"
        val url = "https://video.twimg.com/a/pl/m.m3u8?tag=1"
        assertEquals("https://video.twimg.com/v/320.m3u8", BrightFrame.smallestVariant(master, url))
        val media = "#EXTM3U\n#EXT-X-MAP:URI=\"/i.mp4\"\n" + (0 until 20).joinToString("") { "#EXTINF:3,\n/s$it.m4s\n" }
        assertNull(BrightFrame.smallestVariant(media, url))
        val pieces = BrightFrame.pieces(media, url)!!
        assertEquals("https://video.twimg.com/i.mp4", pieces.init)
        assertEquals(listOf("/s3.m4s", "/s8.m4s", "/s14.m4s"), pieces.parts.map { it.removePrefix("https://video.twimg.com") })
        assertNull(BrightFrame.pieces(media + "#EXT-X-KEY:METHOD=AES-128", url))
    }
}
