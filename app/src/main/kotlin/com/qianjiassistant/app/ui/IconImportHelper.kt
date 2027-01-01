package com.qianjiassistant.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.IconLibraryMatcher
import com.qianjiassistant.app.core.encodeAssetOverride
import com.qianjiassistant.app.core.encodeFileOverride
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

suspend fun importAlbumIconForOverride(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
    try {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return@withContext null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

        var sample = 1
        val minSide = minOf(bounds.outWidth, bounds.outHeight)
        while (minSide / sample > 1024) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return@withContext null
        try {
            val w = decoded.width
            val h = decoded.height
            val side = minOf(w, h)
            if (side <= 0) return@withContext null
            val cropped = Bitmap.createBitmap(decoded, (w - side) / 2, (h - side) / 2, side, side)
            val scaled = if (side != 256) Bitmap.createScaledBitmap(cropped, 256, 256, true) else cropped
            try {
                val dir = File(context.filesDir, "icons").apply { mkdirs() }
                val finalName = "override_${UUID.randomUUID()}.png"
                val finalFile = File(dir, finalName)
                val tmpFile = File(dir, "override_tmp_${UUID.randomUUID()}.tmp")
                val written = tmpFile.outputStream().use { out ->
                    scaled.compress(Bitmap.CompressFormat.PNG, 100, out).also { out.flush() }
                }
                if (!written) {
                    tmpFile.delete()
                    return@withContext null
                }
                if (!tmpFile.renameTo(finalFile)) {
                    tmpFile.copyTo(finalFile, overwrite = true)
                    tmpFile.delete()
                }
                val ok = finalFile.isFile && finalFile.length() > 0L
                if (!ok) {
                    finalFile.delete()
                    return@withContext null
                }
                encodeFileOverride(finalName)?.let { finalName }
            } finally {
                if (scaled !== cropped) scaled.recycle()
                if (cropped !== decoded) cropped.recycle()
            }
        } finally {
            decoded.recycle()
        }
    } catch (_: Exception) {
        null
    }
}

suspend fun matchCategoryAssetOverride(context: Context, item: CategoryItem): String? = withContext(Dispatchers.IO) {
    val entries = AssetIconIndex.categories(context)
    val file = IconLibraryMatcher.categoryIcon(item, entries) ?: return@withContext null
    val exists = try {
        context.assets.open("icons/$file").use { true }
    } catch (_: Exception) { false }
    if (exists) encodeAssetOverride(file) else null
}

suspend fun matchAccountAssetOverride(context: Context, item: AccountItem): String? = withContext(Dispatchers.IO) {
    val accounts = AssetIconIndex.accounts(context)
    val banks = AssetIconIndex.banks(context)
    val file = IconLibraryMatcher.accountIcon(item, accounts, banks) ?: return@withContext null
    val exists = try {
        context.assets.open("icons/$file").use { true }
    } catch (_: Exception) { false }
    if (exists) encodeAssetOverride(file) else null
}

suspend fun assetAvailableImageFiles(context: Context): Set<String>? = withContext(Dispatchers.IO) {
    try {
        context.assets.list("icons")?.toSet()
    } catch (_: Exception) { null }
}

fun currentOverrideAssetFile(iconOverride: String?): String? =
    (com.qianjiassistant.app.core.parseIconOverride(iconOverride) as? com.qianjiassistant.app.core.IconOverrideRef.Asset)?.imageFile
