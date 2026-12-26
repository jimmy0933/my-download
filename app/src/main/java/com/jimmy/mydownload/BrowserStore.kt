package com.jimmy.mydownload

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class BrowserTabRecord(val id: String, val url: String, val title: String)
data class BrowserBookmark(
    val url: String, val title: String, val createdAt: Long,
    val category: String = "一般"
)
data class BrowserSession(val tabs: List<BrowserTabRecord>, val activeId: String)

/** Persists only HTTP(S) pages and user's saved data; no cookies or passwords are copied. */
object BrowserStore {
    const val MAX_TABS = 12
    private const val PREF = "browser_store_v1"
    private const val TABS = "tabs"
    private const val ACTIVE = "active_tab"
    private const val BOOKMARKS = "bookmarks"
    private const val HISTORY = "history"

    fun newTab(url: String = BrowserAddress.BLANK_TAB, title: String = "新分頁") =
        BrowserTabRecord(UUID.randomUUID().toString(), url, title)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun readArray(context: Context, key: String): JSONArray = runCatching {
        JSONArray(prefs(context).getString(key, "[]") ?: "[]")
    }.getOrDefault(JSONArray())

    @Synchronized
    fun loadSession(context: Context): BrowserSession {
        // Earlier versions kept a list of visited pages that could not be seen or cleared.
        if (prefs(context).contains(HISTORY)) prefs(context).edit().remove(HISTORY).apply()
        val entries = readArray(context, TABS)
        val tabs = buildList {
            for (i in 0 until minOf(entries.length(), MAX_TABS)) {
                val data = entries.optJSONObject(i) ?: continue
                val url = data.optString("url")
                val id = data.optString("id")
                if (id.isBlank() ||
                    !(BrowserAddress.isWebUrl(url) || url == BrowserAddress.BLANK_TAB)) continue
                add(BrowserTabRecord(id, url, data.optString("title", "分頁").take(160)))
            }
        }.distinctBy { it.id }
        if (tabs.isEmpty()) {
            val first = newTab(BrowserAddress.DEFAULT_SITE, "AV01")
            return BrowserSession(listOf(first), first.id)
        }
        val active = prefs(context).getString(ACTIVE, "").orEmpty()
        return BrowserSession(tabs, active.takeIf { it in tabs.map(BrowserTabRecord::id) }
            ?: tabs.first().id)
    }

    @Synchronized
    fun saveSession(context: Context, tabs: List<BrowserTabRecord>, activeId: String) {
        val array = JSONArray()
        tabs.take(MAX_TABS).forEach { tab ->
            if (tab.url == BrowserAddress.BLANK_TAB || BrowserAddress.isWebUrl(tab.url)) {
                array.put(JSONObject().apply {
                    put("id", tab.id)
                    put("url", tab.url)
                    put("title", tab.title.take(160))
                })
            }
        }
        prefs(context).edit()
            .putString(TABS, array.toString())
            .putString(ACTIVE, activeId)
            .apply()
    }

    @Synchronized
    fun bookmarks(context: Context): List<BrowserBookmark> {
        val array = readArray(context, BOOKMARKS)
        return buildList {
            for (i in 0 until array.length()) {
                val value = array.optJSONObject(i) ?: continue
                val url = value.optString("url")
                if (BrowserAddress.isWebUrl(url)) add(
                    BrowserBookmark(url, value.optString("title").ifBlank {
                        BrowserAddress.displayName(url)
                    }, value.optLong("date"),
                    value.optString("category", "一般"))
                )
            }
        }.distinctBy { it.url }
    }
}
