package com.jimmy.mydownload

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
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
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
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
/** Page heading: the name and a small count badge. */
@Composable
internal fun PageTitle(title: String, count: Int, modifier: Modifier = Modifier) {
    Row(modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Box(
            Modifier.padding(start = 10.dp)
                .background(BarGreen.copy(alpha = 0.16f), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 2.dp)
        ) {
            Text(count.toString(), color = BarGreen, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun BarButton(
    icon: ImageVector,
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    tint: Color = Color(0xFFDCE7F0),
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        if (selected) Color.White.copy(alpha = 0.12f) else Color.Transparent, label = "barBg")
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(bg)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, label, tint = if (enabled) tint else tint.copy(alpha = 0.3f),
            modifier = Modifier.size(24.dp))
    }
}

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
    Row(
        modifier.fillMaxWidth().height(52.dp)
            .background(Color(0xFF0D1B2A))
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        BarButton(Icons.AutoMirrored.Filled.ArrowBack, "上一頁", enabled = canBack, onClick = onBack)
        BarButton(Icons.Default.Home, "X 首頁", tint = BarGreen, onClick = onHome)
        BarButton(Icons.Default.Bookmark, "X 收藏", tint = BarGreen, onClick = onBookmarks)
        BarButton(Icons.Default.Refresh, "重新整理", onClick = onRefresh)
        BarButton(Icons.Default.Collections, "我的收藏", selected = page == 3,
            tint = Color(0xFFFFC83D), onClick = onFavorites)
        BarButton(Icons.Default.VideoLibrary, "下載管理", selected = page == 1,
            tint = BarGreen, onClick = onDownloads)
        BarButton(Icons.Default.Settings, "設定", selected = page == 2, onClick = onSettings)
    }
}
