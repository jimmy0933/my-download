package com.jimmy.mydownload

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val BarGreen = Color(0xFF27DBB3)

/**
 * The one toolbar shown on every page (browser, 我的收藏, 下載管理, 設定).
 * [page]: 0 browser, 1 downloads, 2 settings, 3 favourites (that icon is highlighted).
 */
@Composable
internal fun AppTopBar(
    page: Int,
    canBack: Boolean,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onBookmarks: () -> Unit,
    onRefresh: () -> Unit,
    onFavorites: () -> Unit,
    onDownloads: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    fun tint(selected: Boolean, normal: Color) = if (selected) Color.White else normal
    Row(
        modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        IconButton(onClick = onBack, enabled = canBack, modifier = Modifier.size(46.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "上一頁", modifier = Modifier.size(24.dp))
        }
        IconButton(onClick = onHome, modifier = Modifier.size(46.dp)) {
            Icon(Icons.Default.Home, "X 首頁", tint = BarGreen, modifier = Modifier.size(26.dp))
        }
        IconButton(onClick = onBookmarks, modifier = Modifier.size(46.dp)) {
            Icon(Icons.Default.Bookmark, "X 收藏", tint = BarGreen, modifier = Modifier.size(26.dp))
        }
        IconButton(onClick = onRefresh, modifier = Modifier.size(46.dp)) {
            Icon(Icons.Default.Refresh, "重新整理", modifier = Modifier.size(24.dp))
        }
        IconButton(onClick = onFavorites, modifier = Modifier.size(46.dp)) {
            Icon(Icons.Default.Star, "我的收藏", tint = tint(page == 3, Color(0xFFFFC83D)),
                modifier = Modifier.size(if (page == 3) 28.dp else 24.dp))
        }
        IconButton(onClick = onDownloads, modifier = Modifier.size(46.dp)) {
            Icon(Icons.Default.VideoLibrary, "下載管理", tint = tint(page == 1, BarGreen),
                modifier = Modifier.size(if (page == 1) 28.dp else 26.dp))
        }
        IconButton(onClick = onSettings, modifier = Modifier.size(46.dp)) {
            Icon(Icons.Default.Settings, "設定", tint = tint(page == 2, Color(0xFFB4C8D5)),
                modifier = Modifier.size(if (page == 2) 28.dp else 24.dp))
        }
    }
}
