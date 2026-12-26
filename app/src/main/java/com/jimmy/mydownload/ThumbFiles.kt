package com.jimmy.mydownload

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** Preview pictures kept in the cache folder, for 下載管理 and 我的收藏. */
internal object ThumbFiles {
    private fun downloads(context: Context) = File(context.cacheDir, "download_thumbs")
    private fun favorites(context: Context) = File(context.cacheDir, "fav_thumbs2")

    /** A repaired video has a new address, so it gets a new picture. */
    fun downloadName(item: DownloadRecord): String =
        item.id.toString() + "_" + Integer.toHexString(item.uri.hashCode()) + ".jpg"

    fun favoriteName(f: Favorite): String =
        FavoriteThumbs.key(f).replace(Regex("[^A-Za-z0-9_-]"), "_") + ".jpg"

    fun download(context: Context, item: DownloadRecord) = File(downloads(context), downloadName(item))
    fun favorite(context: Context, f: Favorite) = File(favorites(context), favoriteName(f))

    fun load(file: File): Bitmap? = if (file.isFile) BitmapFactory.decodeFile(file.path) else null

    /** Never leaves half a picture behind. */
    fun save(file: File, picture: Bitmap) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            tmp.renameTo(file)
        }
    }

    /** Files that belong to none of the pictures in [keep] (a mark such as ".jpg.dark" goes along). */
    internal fun unused(names: List<String>, keep: Set<String>): List<String> =
        names.filter { (it.substringBefore(".jpg") + ".jpg") !in keep }

    /** Once per app start: pictures of removed entries. An empty list may be an unreadable one. */
    fun trim(context: Context, downloads: List<DownloadRecord>, favorites: List<Favorite>) {
        if (downloads.isNotEmpty()) trim(downloads(context), downloads.mapTo(HashSet()) { downloadName(it) })
        if (favorites.isNotEmpty()) trim(favorites(context), favorites.mapTo(HashSet()) { favoriteName(it) })
    }

    private fun trim(dir: File, keep: Set<String>) {
        unused(dir.list().orEmpty().toList(), keep).forEach { File(dir, it).delete() }
    }
}
