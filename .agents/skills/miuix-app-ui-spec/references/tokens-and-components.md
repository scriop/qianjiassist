# Theme Tokens, Spacing, `AppCard` / `FilterChips` Basics & Money Rules

All snippets below are distilled from production code verified on Miuix `0.9.5-rc08` (`top.yukonga.miuix.kmp.*` + `androidx.compose.*`). Adjust the package declaration to your target app.

## 1. Theme & Color Tokens

### Self-contained theme + semantic palette

```kotlin
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

enum class AppThemeMode { LIGHT, DARK, SYSTEM }

object AppColors {
    val Blue = Color(0xFF3478F6)
    val Green = Color(0xFF159A68)
    val Red = Color(0xFFF04452)
    val Orange = Color(0xFFF0A13A)
    val Purple = Color(0xFF8D7CF2)
    val Text = Color(0xFF17171C)
    val Secondary = Color(0xFF777782)
}

enum class RiseScheme { RED_UP, GREEN_UP }

data class UiDisplaySettings(
    val redUp: Boolean = true,
    val chartColorHex: String = "#3478f6",
)

val LocalUiDisplaySettings = staticCompositionLocalOf { UiDisplaySettings() }

@Composable
fun AppTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    settings: UiDisplaySettings = UiDisplaySettings(),
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    // Update system bar icon contrast (light vs dark icons) here via platform helper.
    val colors = if (darkTheme) {
        darkColorScheme(background = Color.Black)
    } else {
        lightColorScheme(background = Color(0xFFF7F7F7))
    }
    MiuixTheme(colors = colors) {
        CompositionLocalProvider(
            LocalContentColor provides colors.onBackground,
            LocalUiDisplaySettings provides settings,
            content = content,
        )
    }
}
```

### Color roles to prefer (theme semantic over raw hex)

| Purpose | Preferred token |
|---|---|
| Page canvas / Glass backdrop base | `MiuixTheme.colorScheme.background` (light `#F7F7F7`, dark pure black) |
| Card fill, capsule filter fill, opaque Expansion source | `MiuixTheme.colorScheme.surfaceContainer` (`#FFFFFF` light / `#242424` dark) |
| Text on cards / capsules | `MiuixTheme.colorScheme.onSurfaceContainer` / `onSurface` |
| Secondary captions, timestamps, axis labels | `MiuixTheme.colorScheme.onSurfaceVariantSummary` |
| Card / FilterChips contour border | `MiuixTheme.colorScheme.outline` (`#D9D9D9` light / `#404040` dark) |
| Selected capsule segment in `FilterChips` | `MiuixTheme.colorScheme.secondaryVariant` (`#F0F0F0` light / `#434343` dark) |
| Secondary neutral `Button` fill | `MiuixTheme.colorScheme.secondaryContainer` with `onSurface` text |
| Active small dropdown-capsule fill / text | `MiuixTheme.colorScheme.tertiaryContainer` / `onTertiaryContainer` (native pale-blue pair, adapts to dark) |
| Primary brand accent, icon tint, link text | `MiuixTheme.colorScheme.primary` or `AppColors.Blue` (`#3478F6`) for business accents |
| Recoverable inline warning (e.g. refresh failed, showing cache) | `AppColors.Orange` (`#F0A13A`) small text — keep content visible |
| Destructive action / blocked error | `AppColors.Red` (`#F04452`) |

Color discipline:
- One primary blue accent + neutral surfaces; reserve purple/orange/green for explicit business meaning (chart series, category dots, status dots) — not decorative card fills.
- Soft badges use `color.copy(alpha = 0.10f)` fill + solid `color` text, or `secondaryContainer` + `onSurface`.
- Never force light gray fills in dark mode; rely on `surfaceContainer` on pure black canvas.

## 2. Typography Rhythm

Use `MiuixTheme.textStyles` (`title1..4`, `headline1..2`, `subtitle`, `main`, `paragraph`, `body1`, `body2`, `footnote1`, `footnote2`, `button`):

- **Large page title**: owned by `GlassTopAppBar(largeTitle = title, expandable = true)` — never draw a second large `Text` header on top of it.
- **Hero value (KPI / total amount)**: `textStyles.title1` + `FontWeight.Bold` (or 28–32sp Bold for custom cards), neutral `onSurfaceContainer` for unsigned totals.
- **Item primary line**: 14sp `FontWeight.SemiBold`, `maxLines = 1, overflow = TextOverflow.Ellipsis`.
- **Secondary metadata line**: `textStyles.footnote1` or `footnote2` (12sp), `onSurfaceVariantSummary`, `maxLines = 1`.
- **Right-side primary value in row**: `footnote1`–`body2` (13–14sp) `SemiBold`, `maxLines = 1`; right-side percent/caption 10–11sp colored by `marketColor`.
- **Top bar subtitle (`bottomContent`)**: 11sp `onSurfaceVariantSummary`, `maxLines = 1`, content = last-updated time or scope — never transient `"正在刷新…"`.

## 3. Spacing Rhythm (12dp Grid)

| Location | Value |
|---|---|
| Card horizontal margin on main pages / lists | `12.dp` |
| Vertical gap between sibling cards | `12.dp` (`Arrangement.spacedBy(12.dp)` **or** per-item bottom padding — never both) |
| Two side-by-side summary cards | `Row` with `Modifier.weight(1f)` each and `Spacer(Modifier.size(12.dp))` |
| Top list content gap below top bar | top-bar padding + `12.dp` (`contentSpacing = 12.dp`) |
| Bottom list clearance above floating bar | bottom bar/inset + `16.dp` |
| `SmallTitle` insideMargin | `PaddingValues(start = 14.dp, top = 8.dp, end = 12.dp, bottom = 8.dp)` |
| Free-form `AppCard` inner padding | `18.dp` (project default; `16.dp` also fine, keep consistent) |
| Grouped `BasicComponent` / Preference card inner padding | `0.dp` (rows own their insets) |
| Dense icon buttons in top bar / edit bar | `44.dp` touch target, `6.dp` gap in batch-edit bars, `8.dp` gap in normal action bar |
| Form button row gap / column gap | `12.dp` |

## 4. Canonical `AppCard` (Exact Production Snippet)

```kotlin
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    insideMargin: PaddingValues = PaddingValues(18.dp),
    cornerRadius: Dp = 20.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.squircleBorder(
            width = 0.75.dp,
            color = MiuixTheme.colorScheme.outline,
            cornerRadius = cornerRadius,
        ),
        cornerRadius = cornerRadius,
        insideMargin = insideMargin,
        colors = CardDefaults.defaultColors(
            color = MiuixTheme.colorScheme.surfaceContainer,
            contentColor = MiuixTheme.colorScheme.onSurfaceContainer,
        ),
        pressFeedbackType = PressFeedbackType.None,
        showIndication = onClick != null,
        onClick = onClick,
        content = content,
    )
}
```

Why these exact flags:
- `squircleBorder` radius equals `Card(cornerRadius)` — contour and border never separate.
- `PressFeedbackType.None` disables press shrink/sink so card geometry stays fixed (crucial for clean Expansion `一镜到底` morph and calm dashboards); `showIndication = onClick != null` keeps native press highlight on clickable cards and suppresses misleading touch highlights on display-only cards.
- See [buttons-and-cards.md](buttons-and-cards.md) for card layouts and list-row patterns.

## 5. Capsule Segmented Filter (`FilterChips`)

For 2–4 mutually exclusive categories (`指数/中国/美国`, `全部/股票/基金`, `期间均值/期间均线`) — Miuix `TabRowWithContour` inside a matching contour, never Material `FilterChip`:

```kotlin
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun FilterChips(
    options: List<Pair<String, String>>, // stable key to display label
    selected: String,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    minWidth: Dp = TabRowDefaults.TabRowWithContourMinWidth,
    itemSpacing: Dp = 5.dp,
) {
    if (options.isEmpty()) return
    val cornerRadius = TabRowDefaults.TabRowWithContourHeight / 2 // height = 45.dp
    Box(modifier = modifier) {
        TabRowWithContour(
            tabs = options.map { it.second },
            selectedTabIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0),
            onTabSelected = { index -> onSelected(options[index].first) },
            colors = TabRowDefaults.tabRowColors(
                backgroundColor = MiuixTheme.colorScheme.surfaceContainer,
                contentColor = MiuixTheme.colorScheme.onSurface,
                selectedBackgroundColor = MiuixTheme.colorScheme.secondaryVariant,
            ),
            cornerRadius = cornerRadius,
            minWidth = minWidth,
            itemSpacing = itemSpacing,
        )
        Box(
            Modifier.matchParentSize().squircleBorder(
                width = 0.75.dp,
                color = MiuixTheme.colorScheme.outline,
                cornerRadius = cornerRadius + 5.dp,
            ),
        )
    }
}
```

Usage rules:
- 2 options inside a card row: default params; full-width 8-period row (`1D 1W 1M 3M YTD 1Y 3Y 5Y`): pass `minWidth = 0.dp, itemSpacing = 0.dp` so all 8 fit without overflow.
- Put `FilterChips` inside a `LazyColumn` `item` so it scrolls naturally into the top bar blur instead of eating permanent screen height.

## 6. Avatar / Logo With Graceful Fallback

- `40.dp` square, `RoundedCornerShape(12.dp)` clip, `AppColors.Blue.copy(alpha = 0.12f)` (or `secondaryContainer`) background.
- Render image on `AsyncImagePainter.State.Success`, else a 16sp Bold brand-blue initial character (`name.firstOrNull()`). Reserve 40dp from first frame — never show blank box or broken-image icon.

## 7. Money, Percentage & Semantic Color Rules

```kotlin
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun marketColor(value: Double?, redUp: Boolean = LocalUiDisplaySettings.current.redUp): Color = when {
    value == null || !value.isFinite() -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    value > 0.0 -> if (redUp) AppColors.Red else AppColors.Green
    value < 0.0 -> if (redUp) AppColors.Green else AppColors.Red
    else -> MiuixTheme.colorScheme.onSurfaceVariantSummary // zero is always neutral
}

fun formatPrice(value: Double, currency: String, showSymbol: Boolean = true): String {
    val symbol = when (currency) {
        "CNY" -> "¥"
        "USD" -> "$"
        "HKD" -> "HK"
        "EUR" -> "€"
        "JPY" -> "JP¥"
        else -> currency
    }
    val formatted = "%,.2f".format(value) // in commonMain use a platform-agnostic 2-decimal + thousands formatter
    return if (showSymbol) "$symbol $formatted" else formatted
}
```

- Amount and percentage colors are judged **independently** by each value's own sign; neutral totals stay `onSurfaceContainer`/`onSurface`. Avoid formatted `"-0.00%"` glitches: treat `abs(pct) < 0.005` as `0` for display/color.
- Centralize `formatPrice`/`formatPercent`; currency symbol and number separated by a space (`¥ 1,234.56`, `HK 360.00` for HKD).
- **Money hide**: one global boolean masks every sensitive amount, rate, and target progress with `"******"` together. Toggle sits next to primary total label in a 44dp `IconButton` with `MiuixIcons.Symbol.Show`/`Hide` (`rememberSymbolPainter`); when hiding a price overlay on a chart, keep the line but mask its numeric text label.
