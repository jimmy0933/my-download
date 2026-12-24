package com.jimmy.mydownload

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XClipLookupTest {
    private fun video(id: String) = """{"type":"video","video_info":{"variants":[
        {"content_type":"application/x-mpegURL","url":"https://video.twimg.com/amplify_video/$id/pl/a.m3u8"},
        {"bitrate":900,"content_type":"video/mp4","url":"https://video.twimg.com/amplify_video/$id/vid/avc1/720x1280/b.mp4"}]}}"""
    private fun post(id: String, media: String, more: String = "") = """{"rest_id":"$id",
        "core":{"user_results":{"result":{"rest_id":"9","core":{"screen_name":"Bob"},"avatar":{"image_url":"https://pbs.twimg.com/x.jpg"}}}},
        "legacy":{"extended_entities":{"media":[$media]}}$more}"""
    private fun answer(vararg posts: String) = """{"data":{"list":[${posts.joinToString(",")}]}}"""

    @Test fun findsTheAskedPostAmongReplies() {
        val r = XClipLookup.parse(answer(post("111111", video("1000001")), post("222222", video("1000002"))), "222222")
        assertEquals("1000002", r.clip?.mediaId)
        assertEquals(2, r.clip?.urls?.size)
        assertEquals("Bob", r.clip?.handle)
        assertEquals("https://pbs.twimg.com/x.jpg", r.clip?.avatar)
    }

    @Test fun picksTheWantedVideoOfAPostWithTwo() {
        val body = answer(post("111111", video("1000001") + "," + video("1000002")))
        assertEquals("1000001", XClipLookup.parse(body, "111111").clip?.mediaId)
        assertEquals("1000002", XClipLookup.parse(body, "111111", "1000002").clip?.mediaId)
    }

    @Test fun quotedVideoIsNotThePostsOwn() {
        val quoted = ""","quoted_status_result":{"result":${post("333333", video("1000003"))}}"""
        val r = XClipLookup.parse(answer(post("111111", """{"type":"photo"}""", quoted)), "111111")
        assertTrue(r.found)
        assertFalse(r.hasVideo)
        assertNull(r.clip)
    }

    @Test fun anotherPostsAnswerIsNotUsed() {
        val r = XClipLookup.parse(answer(post("111111", video("1000001"))), "222222")
        assertFalse(r.found)
        assertNull(r.clip)
    }

    @Test fun findsTheVariableNamingThePost() {
        assertEquals("focalTweetId", XClipLookup.idKey(
            JSONObject("""{"count":20,"focalTweetId":"111111","x":true}"""), "111111"))
        assertNull(XClipLookup.idKey(JSONObject("""{"userId":"5"}"""), "111111"))
    }
}
