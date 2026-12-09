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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val BarGreen = Color(0xFF1D9BF0)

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
    tint: Color = Color(0xFFE7E9EA),
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        if (selected) Color(0xFF1D9BF0).copy(alpha = 0.16f) else Color.Transparent, label = "barBg")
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
    val text = Color(0xFFE7E9EA)
    Column(modifier.fillMaxWidth().background(Color.Black)) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            // Line icons; the current page's icon is filled (as on X).
            BarButton(Icons.AutoMirrored.Outlined.ArrowBack, "上一頁", enabled = canBack, tint = text, onClick = onBack)
            BarButton(Icons.Outlined.Home, "X 首頁", tint = text, onClick = onHome)
            BarButton(Icons.Outlined.BookmarkBorder, "X 書籤", tint = text, onClick = onBookmarks)
            BarButton(Icons.Outlined.Refresh, "重新整理", tint = text, onClick = onRefresh)
            BarButton(if (page == 3) Icons.Filled.Collections else Icons.Outlined.Collections,
                "我的收藏", selected = page == 3, tint = text, onClick = onFavorites)
            BarButton(if (page == 1) Icons.Filled.VideoLibrary else Icons.Outlined.VideoLibrary,
                "下載管理", selected = page == 1, tint = text, onClick = onDownloads)
            BarButton(if (page == 2) Icons.Filled.Settings else Icons.Outlined.Settings,
                "設定", selected = page == 2, tint = text, onClick = onSettings)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF2F3336)))
    }
}
