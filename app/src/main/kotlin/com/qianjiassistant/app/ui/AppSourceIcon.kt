package com.qianjiassistant.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.sourceAppPackageName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

private class CachedLauncherIcon(val bitmap: ImageBitmap?)

private object SourceLauncherIconCache {
    private val map = ConcurrentHashMap<String, CachedLauncherIcon>()

    fun get(packageName: String): CachedLauncherIcon? = map[packageName]

    suspend fun load(context: Context, packageName: String, sizePx: Int): CachedLauncherIcon {
        map[packageName]?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            decodeLauncherIcon(context, packageName, sizePx)
        }
        val entry = CachedLauncherIcon(bitmap)
        val existing = map.putIfAbsent(packageName, entry)
        return existing ?: entry
    }

    private fun decodeLauncherIcon(context: Context, packageName: String, sizePx: Int): ImageBitmap? {
        return try {
            val drawable = context.packageManager.getApplicationIcon(packageName) ?: return null
            val w = sizePx.coerceIn(48, 192)
            val h = sizePx.coerceIn(48, 192)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, w, h)
            drawable.draw(canvas)
            bmp.asImageBitmap()
        } catch (_: Throwable) {
            null
        }
    }
}

@Composable
fun SourceAppIcon(
    source: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    val packageName = remember(source) { sourceAppPackageName(source) }
    val context = LocalContext.current.applicationContext
    val targetPx = with(LocalDensity.current) { size.toPx().roundToInt().coerceIn(48, 192) }
    val placeholderShape = RoundedCornerShape(10.dp)
    val placeholderBg = MiuixTheme.colorScheme.secondary

    val entry by produceState<CachedLauncherIcon?>(
        initialValue = packageName?.let { SourceLauncherIconCache.get(it) },
        key1 = packageName,
        key2 = targetPx,
    ) {
        val pkg = packageName
        if (pkg != null) {
            value = SourceLauncherIconCache.load(context, pkg, targetPx)
        }
    }

    val bitmap = entry?.bitmap
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "$source 应用图标",
            modifier = modifier.size(size).clip(placeholderShape),
        )
    } else {
        Box(
            modifier = modifier.size(size).clip(placeholderShape).background(placeholderBg),
            contentAlignment = Alignment.Center,
        ) {
            if (entry != null || packageName == null) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Folder.toImageVector(),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(size * 0.58f),
                )
            }
        }
    }
}
