package com.qianjiassistant.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import android.view.Window
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import com.qianjiassistant.app.core.normalizeColorMode
import com.qianjiassistant.app.core.resolveDark
import com.qianjiassistant.app.data.LocalStore
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.defaultTextStyles
import top.yukonga.miuix.kmp.theme.lightColorScheme

private val LightWindowBg = 0xFFF5F6F8.toInt()
private val DarkWindowBg = 0xFF121417.toInt()

val CompactRowMargin: PaddingValues
    @Composable get() = PaddingValues(horizontal = 16.dp, vertical = 9.dp)

@Composable
fun discountSemanticColor(): Color =
    if (MiuixTheme.colorScheme.background.luminance() < 0.5f) Color(0xFF66C47A) else Color(0xFF2E9E5B)

@Composable
fun discountContainerColor(): Color =
    if (MiuixTheme.colorScheme.background.luminance() < 0.5f) Color(0xFF253B2D) else Color(0xFFE2F4E9)

fun systemDarkFromConfiguration(context: Context): Boolean =
    (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES

@Suppress("DEPRECATION")
fun applyWindowAppearance(window: Window, colorMode: Int, systemDark: Boolean) {
    val dark = resolveDark(colorMode, systemDark)
    window.setBackgroundDrawable(ColorDrawable(if (dark) DarkWindowBg else LightWindowBg))
    window.statusBarColor = android.graphics.Color.TRANSPARENT
    window.navigationBarColor = android.graphics.Color.TRANSPARENT
    WindowInsetsControllerCompat(window, window.decorView).apply {
        isAppearanceLightStatusBars = !dark
        isAppearanceLightNavigationBars = !dark
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun QianjiTheme(
    store: LocalStore = LocalStore.get(LocalContext.current),
    content: @Composable () -> Unit,
) {
    val settings by store.settings.collectAsState()
    val colorMode = normalizeColorMode(settings.colorMode)
    val systemDark = isSystemInDarkTheme()
    val dark = resolveDark(colorMode, systemDark)

    val viewContext = LocalView.current.context
    androidx.compose.runtime.SideEffect {
        viewContext.findActivity()?.window?.let { applyWindowAppearance(it, colorMode, systemDark) }
    }

    val base = remember { defaultTextStyles() }
    val styles = remember(base) {
        base.copy(
            main = base.main.copy(fontSize = 15.sp, lineHeight = 20.sp),
            paragraph = base.paragraph.copy(fontSize = 14.sp, lineHeight = 19.sp),
            body1 = base.body1.copy(fontSize = 14.sp, lineHeight = 19.sp),
            body2 = base.body2.copy(fontSize = 13.sp, lineHeight = 17.sp),
            button = base.button.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp),
            footnote1 = base.footnote1.copy(fontSize = 12.sp, lineHeight = 16.sp),
            footnote2 = base.footnote2.copy(fontSize = 11.sp, lineHeight = 14.sp),
            headline1 = base.headline1.copy(fontSize = 15.sp, lineHeight = 20.sp),
            headline2 = base.headline2.copy(fontSize = 14.sp, lineHeight = 19.sp),
            subtitle = base.subtitle.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp),
            title1 = base.title1.copy(fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp),
            title2 = base.title2.copy(fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 27.sp),
            title3 = base.title3.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium, lineHeight = 24.sp),
            title4 = base.title4.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp),
        )
    }
    val lightColors = remember {
        lightColorScheme().copy(
            background = Color(0xFFF5F6F8),
            surface = Color(0xFFF5F6F8),
            surfaceContainer = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFF0F1F4),
            secondaryVariant = Color(0xFFF0F1F4),
        )
    }
    val darkColors = remember {
        darkColorScheme().copy(
            background = Color(0xFF121417),
            surface = Color(0xFF121417),
            surfaceContainer = Color(0xFF1E2025),
            secondaryContainer = Color(0xFF2B2E35),
            secondaryVariant = Color(0xFF2B2E35),
            tertiaryContainer = Color(0xFF223451),
        )
    }
    val schemeMode = when (colorMode) {
        1 -> ColorSchemeMode.Light
        2 -> ColorSchemeMode.Dark
        else -> ColorSchemeMode.System
    }
    val controller = remember(schemeMode, lightColors, darkColors, dark) {
        ThemeController(
            colorSchemeMode = schemeMode,
            lightColors = lightColors,
            darkColors = darkColors,
            isDark = dark,
        )
    }
    MiuixTheme(controller = controller, textStyles = styles, content = content)
}
