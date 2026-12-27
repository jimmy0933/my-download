package com.jimmy.mydownload

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XMediaNavigationTest {
    private val base = "https://x.com/example/status/123456"

    @Test fun verticalVideoSwipesKeepExistingWebView() {
        val otherPost = "https://x.com/another/status/789012"
        assertTrue(XMediaNavigation.isMediaSwipe("$base/video/1", "$otherPost/video/1"))
        assertTrue(XMediaNavigation.isMediaSwipe("$base/photo/1", "$otherPost/video/1"))
        assertTrue(XMediaNavigation.isMediaSwipe("https://x.com/i/status/123456",
            "https://x.com/i/status/789012"))
        assertFalse(XMediaNavigation.isMediaSwipe("$base", "$otherPost/video/1"))
        assertFalse(XMediaNavigation.isMediaSwipe("$base/video/1", "https://example.com/video/2"))
    }

    @Test fun newMediaviewerRouteCountsAsViewer() {
        assertTrue(XMediaNavigation.isMediaViewer("$base/mediaviewer"))
        assertFalse(XMediaNavigation.isMediaViewer("$base/mediaviewerx"))
    }

    @Test fun authorComesFromThePostAddress() {
        org.junit.Assert.assertEquals("example", XMediaNavigation.authorOf("$base/mediaviewer"))
        org.junit.Assert.assertEquals("", XMediaNavigation.authorOf("https://x.com/i/status/123456"))
        org.junit.Assert.assertEquals("", XMediaNavigation.authorOf("https://x.com/example"))
        org.junit.Assert.assertEquals("", XMediaNavigation.authorOf("https://other.example/a/status/1"))
    }

    @Test fun ownerOfAnAuthorsPage() {
        org.junit.Assert.assertEquals("Some_One", XMediaNavigation.profileOf("https://x.com/Some_One/with_replies?x=1"))
        org.junit.Assert.assertEquals("", XMediaNavigation.profileOf("https://x.com/i/history"))
        org.junit.Assert.assertEquals("", XMediaNavigation.profileOf("$base/mediaviewer"))
    }

    @Test fun oneBookmarkPerAuthor() {
        fun clip(id: String, handle: String) =
            Favorite(id, "", handle, "", "v", null, null, null, 0L)
        val left = WatchBookmarks.withoutAuthor(listOf(clip("1", "Some_One"), clip("2", "other")), "some_one")
        org.junit.Assert.assertEquals(listOf("2"), left.map { it.mediaId })
    }

    @Test
    fun profilePagesAreRecognised() {
        org.junit.Assert.assertTrue(XMediaNavigation.isProfile("https://x.com/some_one"))
        org.junit.Assert.assertTrue(XMediaNavigation.isProfile("https://x.com/some_one/media?x=1"))
        org.junit.Assert.assertFalse(XMediaNavigation.isProfile("https://x.com/home"))
        org.junit.Assert.assertFalse(XMediaNavigation.isProfile("https://x.com/i/history"))
        org.junit.Assert.assertFalse(XMediaNavigation.isProfile("https://x.com/a/status/1/photo/1"))
    }

    @Test fun onlyXsOwnServersAreLearnedFrom() {
        assertTrue(XMediaNavigation.isXServer("https", "x.com"))
        assertTrue(XMediaNavigation.isXServer("https", "api.X.com"))
        assertFalse(XMediaNavigation.isXServer("http", "x.com"))
        assertFalse(XMediaNavigation.isXServer("https", "notx.com"))
        assertFalse(XMediaNavigation.isXServer("https", "x.com.example.org"))
        assertFalse(XMediaNavigation.isXServer("https", null))
    }
}
