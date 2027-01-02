package com.qianjiassistant.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.IconLibraryMatcher
import com.qianjiassistant.app.core.IconOverrideRef
import com.qianjiassistant.app.core.IconRenderPolicy
import com.qianjiassistant.app.core.parseIconOverride
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AddCircle
import top.yukonga.miuix.kmp.icon.symbol.BankCard
import top.yukonga.miuix.kmp.icon.symbol.Book
import top.yukonga.miuix.kmp.icon.symbol.Car
import top.yukonga.miuix.kmp.icon.symbol.Child
import top.yukonga.miuix.kmp.icon.symbol.Compass
import top.yukonga.miuix.kmp.icon.symbol.Currency
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.GameConsole
import top.yukonga.miuix.kmp.icon.symbol.Gift
import top.yukonga.miuix.kmp.icon.symbol.HomeFill
import top.yukonga.miuix.kmp.icon.symbol.LunchBreak
import top.yukonga.miuix.kmp.icon.symbol.MedicalIdCard
import top.yukonga.miuix.kmp.icon.symbol.Store
import top.yukonga.miuix.kmp.icon.symbol.Wallet
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

fun iconVectorForKey(key: String): androidx.compose.ui.graphics.vector.ImageVector = when (key) {
    "food" -> MiuixIcons.Symbol.LunchBreak.toImageVector()
    "car" -> MiuixIcons.Symbol.Car.toImageVector()
    "travel" -> MiuixIcons.Symbol.Compass.toImageVector()
    "shop" -> MiuixIcons.Symbol.Store.toImageVector()
    "home" -> MiuixIcons.Symbol.HomeFill.toImageVector()
    "medical" -> MiuixIcons.Symbol.AddCircle.toImageVector()
    "fun" -> MiuixIcons.Symbol.GameConsole.toImageVector()
    "income" -> MiuixIcons.Symbol.Currency.toImageVector()
    "book" -> MiuixIcons.Symbol.Book.toImageVector()
    "gift" -> MiuixIcons.Symbol.Gift.toImageVector()
    "baby" -> MiuixIcons.Symbol.Child.toImageVector()
    "card" -> MiuixIcons.Symbol.BankCard.toImageVector()
    "wallet", "wechat", "alipay" -> MiuixIcons.Symbol.Wallet.toImageVector()
    else -> MiuixIcons.Symbol.Folder.toImageVector()
}

private sealed interface IconSource {
    data class SyncedFile(val file: File) : IconSource
    data class BundledAsset(val imageFile: String) : IconSource
}

private data class LoadedIcon(
    val bitmap: ImageBitmap,
    val isMonochromeSilhouette: Boolean,
)

private val resolvedIconRequestCache = LruCache<List<Any?>, LoadedIcon>(256)

private fun buildIconSources(
    context: android.content.Context,
    iconFileName: String?,
    effectiveOverride: String?,
    categoryItem: CategoryItem?,
    accountItem: AccountItem?,
): List<IconSource> = buildList {
    val overrideSource: IconSource? = when (val ref = parseIconOverride(effectiveOverride)) {
        is IconOverrideRef.Asset -> IconSource.BundledAsset(ref.imageFile)
        is IconOverrideRef.LocalFile -> IconSource.SyncedFile(File(context.filesDir, "icons/${ref.fileName}"))
        null -> null
    }
    val syncedFile: IconSource? = if (!iconFileName.isNullOrBlank()) {
        val safeName = File(iconFileName).name
        if (safeName.isNotBlank() && safeName != "." && safeName != "..") {
            IconSource.SyncedFile(File(context.filesDir, "icons/$safeName"))
        } else null
    } else null
    val builtIn = when {
        categoryItem != null -> IconLibraryMatcher.categoryIconCandidates(categoryItem, AssetIconIndex.categories(context))
        accountItem != null -> listOfNotNull(
            IconLibraryMatcher.accountIcon(
                accountItem,
                AssetIconIndex.accounts(context),
                AssetIconIndex.banks(context),
            )
        )
        else -> emptyList()
    }
    if (overrideSource != null) {
        add(overrideSource)
        if (syncedFile != null && syncedFile != overrideSource) add(syncedFile)
        for (file in builtIn) if (file.isNotBlank()) add(IconSource.BundledAsset(file))
    } else if (categoryItem != null) {
        for (file in builtIn) if (file.isNotBlank()) add(IconSource.BundledAsset(file))
        if (syncedFile != null) add(syncedFile)
    } else {
        if (syncedFile != null) add(syncedFile)
        for (file in builtIn) if (file.isNotBlank()) add(IconSource.BundledAsset(file))
    }
}

internal fun prewarmCategoryIconsCache(context: android.content.Context, categories: List<CategoryItem>) {
    val appCtx = context.applicationContext
    AssetIconIndex.categories(appCtx)
    AssetIconIndex.accounts(appCtx)
    val candidatesToWarm = categories.asSequence()
        .filter { it.iconOverride.isNullOrBlank() }
        .distinctBy { it.key }
        .take(32)
        .toList()
    for (cat in candidatesToWarm) {
        val reqKey = listOf<Any?>(
            cat.iconFileName, cat.iconKey, "", cat.iconOverride,
            cat.key, cat.name, cat.parentName, cat.type,
            null, null, null, cat.iconOverride, null,
        )
        if (resolvedIconRequestCache.get(reqKey) != null) continue
        val sources = buildIconSources(appCtx, cat.iconFileName, cat.iconOverride, cat, null)
        var found: LoadedIcon? = null
        for (s in sources) {
            if (s !is IconSource.BundledAsset) continue
            val r = decodeCandidateOnIo(appCtx, s)
            if (r != null) {
                found = r.second
                break
            }
        }
        if (found != null) resolvedIconRequestCache.put(reqKey, found)
    }
}

private object IconBitmapMemoryCache {
    private val cache = LruCache<String, LoadedIcon>(320)

    fun get(key: String): LoadedIcon? = cache.get(key)

    fun put(key: String, value: LoadedIcon) {
        if (key.contains('|')) {
            val prefix = key.substringBeforeLast('|') + "|"
            val stale = cache.snapshot().keys.filter { it.startsWith(prefix) && it != key }
            for (k in stale) cache.remove(k)
        }
        cache.put(key, value)
    }
}

private fun analyzeBitmap(bmp: Bitmap): IconRenderPolicy.Profile {
    val w = bmp.width.coerceAtLeast(1)
    val h = bmp.height.coerceAtLeast(1)
    val grid = 24
    val samples = IntArray(grid * grid)
    var idx = 0
    for (gy in 0 until grid) {
        val y = ((gy + 0.5) * h / grid).toInt().coerceIn(0, h - 1)
        for (gx in 0 until grid) {
            val x = ((gx + 0.5) * w / grid).toInt().coerceIn(0, w - 1)
            samples[idx++] = bmp.getPixel(x, y)
        }
    }
    val corners = intArrayOf(bmp.getPixel(0, 0), bmp.getPixel(w - 1, 0), bmp.getPixel(0, h - 1), bmp.getPixel(w - 1, h - 1))
    return IconRenderPolicy.analyze(samples, corners)
}

private fun decodeCandidateOnIo(context: android.content.Context, source: IconSource): Pair<String, LoadedIcon>? {
    return when (source) {
        is IconSource.SyncedFile -> {
            val f = source.file
            if (!f.isFile) return null
            val stamp = "${f.absolutePath}|${f.lastModified()}|${f.length()}"
            IconBitmapMemoryCache.get(stamp)?.let { return stamp to it }
            val decoded = try { BitmapFactory.decodeFile(f.absolutePath) } catch (_: Exception) { null } ?: return null
            var bmp = decoded
            try {
                if (!IconRenderPolicy.isAcceptableIconAspect(bmp.width, bmp.height)) {
                    bmp.recycle()
                    return null
                }
                val w = bmp.width
                val h = bmp.height
                val pixels = IntArray(w * h)
                bmp.getPixels(pixels, 0, w, 0, 0, w, h)
                val stripped = IconRenderPolicy.stripOuterLightBackground(pixels, w, h)
                if (stripped != null) {
                    val fullBmp = Bitmap.createBitmap(stripped.argb, w, h, Bitmap.Config.ARGB_8888)
                    val cw = stripped.outWidth.takeIf { it > 0 } ?: w
                    val ch = stripped.outHeight.takeIf { it > 0 } ?: h
                    val newBmp = if (stripped.cropLeft != 0 || stripped.cropTop != 0 || cw != w || ch != h) {
                        Bitmap.createBitmap(fullBmp, stripped.cropLeft, stripped.cropTop, cw, ch).also { fullBmp.recycle() }
                    } else {
                        fullBmp
                    }
                    bmp.recycle()
                    bmp = newBmp
                }
                val profile = analyzeBitmap(bmp)
                if (!profile.usable) {
                    bmp.recycle()
                    return null
                }
                val loaded = LoadedIcon(bmp.asImageBitmap(), profile.isMonochromeSilhouette)
                IconBitmapMemoryCache.put(stamp, loaded)
                stamp to loaded
            } catch (_: Exception) {
                bmp.recycle()
                null
            }
        }
        is IconSource.BundledAsset -> {
            val key = "asset:icons/${source.imageFile}"
            IconBitmapMemoryCache.get(key)?.let { return key to it }
            val bmp = try {
                context.assets.open("icons/${source.imageFile}").use { input -> BitmapFactory.decodeStream(input) }
            } catch (_: Exception) { null } ?: return null
            try {
                val profile = analyzeBitmap(bmp)
                if (!profile.usable) {
                    bmp.recycle()
                    return null
                }
                val loaded = LoadedIcon(bmp.asImageBitmap(), profile.isMonochromeSilhouette)
                IconBitmapMemoryCache.put(key, loaded)
                key to loaded
            } catch (_: Exception) {
                bmp.recycle()
                null
            }
        }
    }
}

@Composable
fun ItemIcon(
    iconKey: String,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    iconFileName: String? = null,
    brandHint: String = "",
    tint: Color = MiuixTheme.colorScheme.primary,
    applyTintToBitmap: Boolean = false,
    categoryItem: CategoryItem? = null,
    accountItem: AccountItem? = null,
    iconOverride: String? = null,
) {
    val context = LocalContext.current.applicationContext
    val effectiveOverride = iconOverride ?: categoryItem?.iconOverride ?: accountItem?.iconOverride
    val requestKey = listOf(
        iconFileName, iconKey, brandHint, effectiveOverride,
        categoryItem?.key, categoryItem?.name, categoryItem?.parentName, categoryItem?.type,
        accountItem?.name, accountItem?.typeLabel, accountItem?.iconKey, categoryItem?.iconOverride, accountItem?.iconOverride,
    )

    val initialCached = resolvedIconRequestCache.get(requestKey)
    val loaded by produceState<LoadedIcon?>(initialValue = initialCached, key1 = requestKey) {
        if (resolvedIconRequestCache.get(requestKey) == null) value = null
        val sources = withContext(Dispatchers.IO) {
            buildIconSources(context, iconFileName, effectiveOverride, categoryItem, accountItem)
        }

        val hasSyncedFile = sources.any { it is IconSource.SyncedFile }
        var found: LoadedIcon? = null
        var attempt = 0
        while (isActive && found == null) {
            attempt++
            found = withContext(Dispatchers.IO) {
                for (s in sources) {
                    val r = decodeCandidateOnIo(context, s)
                    if (r != null) {
                        return@withContext r.second
                    }
                }
                null
            }
            if (found != null || !hasSyncedFile || attempt >= 10) break
            delay(1500)
        }
        if (found != null) resolvedIconRequestCache.put(requestKey.toList(), found)
        value = found
    }

    val current = loaded
    if (current != null) {
        Image(
            bitmap = current.bitmap,
            contentDescription = null,
            colorFilter = if (applyTintToBitmap && current.isMonochromeSilhouette) ColorFilter.tint(tint, BlendMode.SrcIn) else null,
            modifier = modifier.size(size),
        )
        return
    }

    val brandColor = when {
        categoryItem == null && (brandHint == "微信" || iconKey == "wechat") -> Color(0xFF07C160)
        categoryItem == null && (brandHint == "支付宝" || iconKey == "alipay") -> Color(0xFF1677FF)
        else -> null
    }
    if (brandColor != null && brandHint.isNotBlank()) {
        Box(
            modifier = modifier.size(size).clip(CircleShape).background(brandColor),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (brandColor == Color(0xFF07C160)) "微" else "支",
                color = Color.White,
                fontWeight = FontWeight.Bold,
            )
        }
        return
    }

    Icon(
        imageVector = iconVectorForKey(categoryItem?.iconKey ?: iconKey),
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(size),
    )
}
