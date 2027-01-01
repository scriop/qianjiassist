# Lists, Edit Mode, Charts, Cold Start & Data States (Miuix `0.9.5-rc08`)

## 1. Dense List Rows (`BasicComponent` Slots & 72dp Row Cards)

- Use Miuix `BasicComponent` (`startAction` / `endActions` / `bottomAction` slots) inside group `AppCard(insideMargin = PaddingValues(0.dp))` or standalone 72dp `AppCard` — see full browse/edit 72dp card snippets in [buttons-and-cards.md](buttons-and-cards.md) §5 C.
- **72dp row card**: leading 40dp avatar, two-line text (14sp SemiBold title + 12sp `onSurfaceVariantSummary` metadata `code · market`), trailing two-line value (13sp SemiBold amount + 10.5sp `marketColor` change rate) plus optional 50×28dp `Sparkline` with 8dp gap before value. All text `maxLines = 1, overflow = TextOverflow.Ellipsis`.
- **Grouped rows in one card**: group related items (same day, same settings section) inside a single `AppCard` with `BasicComponent` rows rather than 10 separate 20dp outer cards. Add subtle dividers only between rows (inset start to text column, never across leading icon).
- **Trailing secondary action buttons inside clickable rows** (e.g., reminder bell `IconButton` 40–44dp on un-fired calendar events): put in `endActions` with own `onClick` and `contentDescription`; verify tap on icon doesn't also fire row's `onClick` on target device, and hide/disable trailing action cleanly when item already has result (`Icon` alpha or remove action and let row still clickable if it has detail).
- **Overlaying custom interactive buttons vs Expansion source**: for Expansion rows bind `navTransitionSource` only to the main clickable row area (not the trailing independent icon button), so clicking bell doesn't morph the row.

## 2. Edit Mode, Multi-Select & Selection Safety

### Edit mode top-bar action ownership (current production pattern)

Edit batch action icons belong in **`MainPage`/`SecondaryPage` top-bar `actions` slot** (replacing the ordinary single `Edit` icon), NOT floating over bottom tabs:

```kotlin
// Inside topBar actions:
if (editing) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { // 44.dp buttons, 24.dp icons, 6.dp gaps
        EditIconAction(MiuixIcons.Symbol.SelectAll, if (allSelected) "取消全选" else "全选", onClick = toggleSelectAllVisible)
        EditIconAction(MiuixIcons.Symbol.Delete, "删除已选 ${selected.size} 项", onClick = { confirming = true }, enabled = selected.isNotEmpty(), destructive = true)
        EditIconAction(MiuixIcons.Symbol.Close, "取消编辑", onClick = onExitEdit)
        EditIconAction(MiuixIcons.Symbol.Ok, "确认编辑", onClick = onExitEdit)
    }
} else {
    // single 44.dp Edit IconButton (MiuixIcons.Symbol.Edit, 24.dp)
}
```
(Top-bar edit `EditIconAction` here uses flat `IconButton` with `24.dp` tint icons: disabled `disabledOnSecondaryVariant`, destructive `AppColors.Red`, normal `onSurface`; individual row delete button inside card uses red background + white icon — see `buttons-and-cards.md`.)

### Edit & selection invariants
- **Exit and clear selection** on: system Back (`BackHandler(enabled = isActivePage && editing)`), switching away from tab/page (`LaunchedEffect(isActive)` resetting when `!isActive`), Cancel (`Close`) or Confirm (`Ok`) top-bar actions.
- **Clear selection on filter change**: whenever user changes a filter/segment (`LaunchedEffect(filterA, filterB)` clearing `selected = emptySet()` and `confirming = false`), clear selected IDs and close inline confirm cards — prevents accidentally deleting hidden items that are no longer visible on screen!
- **Select all scope**: top-bar `"全选"` selects **only currently visible filtered items** (`visible.map { it.id }.toSet()`), and label flips to `"取消全选"` when `selected.size == visible.size && visible.isNotEmpty()`.
- **Batch delete safety**: batch delete opens `GlassDialog` (Destructive role) or a `GlassIconDropdownMenu`/undo flow; confirm card can show count and cancel first. Non-destructive single removals can offer Snackbar `"撤销"` action restoring exact IDs.
- **Refresh gating**: disable `PullToRefresh` while `editing` (`onRefresh = if (editing) null else onRefresh`). Reorder `canDrag` only when `editing && filter == ALL` (all market + type filters `ALL`) `&& sort == MANUAL`. Also clear selection when leaving selection mode so stale `selected` never leaks back next time.

## 3. Custom `Canvas` Charts (Financial / Time-Series — Miuix Has No Built-in Chart)

`Canvas` is appropriate for real line/time-series charts. Wrap in a fixed-height container (`Box(modifier = Modifier.height(200.dp))` for detail cards; flexible `Modifier.weight(1f)` in landscape fullscreen).

Verified line chart drawing parameters from production `HistoryLineChart`:
- **Grid lines**: 3 horizontal lines at `1/4, 2/4, 3/4` of height, `chartColor.copy(alpha = 0.08f)`, `1.dp` stroke width.
- **Main curve**: smooth cubic mid-point path (`midX` control points between consecutive points), stroke **`2.4.dp`**, `StrokeCap.Round`, `StrokeJoin.Round`, color `chartColor` (default `#3478F6`; user palette blue/purple/green).
- **Area fill**: under curve to bottom, vertical gradient from `chartColor.copy(alpha = 0.18f)` to `Color.Transparent`.
- **Mean/average line**: `1.5.dp` line in `AppColors.Purple` (`#8D7CF2`) for moving mean or period mean (toggleable via `FilterChips` `期间均值`/`期间均线`).
- **Cost reference dashed line** (optional reusable pattern for any benchmark line): `onSurface` alpha 0.58, `1.4~1.5.dp` dash (`dashPathEffect([5.5dp, 4dp])`), plus an **opaque `surfaceContainer` pill label drawn LAST** (after curve and point markers) with 0.8dp border so curve never crosses its text. Keep domain scaling rule explicit: only include line in min/max when inside price range or user explicitly requests `"定位到…"` action, so intraday curves never flatten.
- **Selected point & crosshair**: when selected, 1dp vertical line at `alpha = 0.25f` from top to bottom; active point halo circle radius `7.dp` at `alpha = 0.18f` + solid dot radius `3.5.dp` + inner `1.5.dp` white dot. Selected values read from top info row rather than an easily clipped floating bubble on compact cards.
- **US intraday session dividers** (domain-specific visual example): vertical dashed separators (`alpha = 0.28f`, `4.dp` dash/gap) between pre-market / regular / post-market segments with `10.sp` session labels at top `20.dp` inset band; selected point time labels include session tag. Useful for any trading app.
- **Whole-canvas drag selection**: `pointerInput(points, secondaryPoints)` `awaitPointerEventScope` maps `change.position.x` to nearest index (`(x / width * (count - 1)).roundToInt().coerceIn(0, count-1)`) and consumes change — handles touch-down and continuous drag selection uniformly without tiny per-point hit targets. Keep selected index sticky across data refresh on detail charts; reset on `period` change.
- **Safety**: `points.isEmpty()` guard, single-point centers x at `width/2`, flat series (`high == low`) uses `range = abs(high) * 0.01` fallback so never divides by 0. Secondary comparison series uses 1.8dp stroke (e.g. `AppColors.Orange` benchmark line, no mean/gradient) when comparing against index.
- **B/S or event markers (reusable overlay pattern)**: place small colored circles (radius ~8.5dp with 2dp card-color border ring and letter inside via `rememberTextMeasurer`) at offset positions above/below the mapped curve point (`py ± 20.dp`) with short connector stems — anchor by time/index to the curve point y, not raw unadjusted historical price y (avoids dividend/split adjustment mismatches on pre-adjusted charts), and never clamp out-of-window events onto the first/last point.

## 4. Cold Start, Native Splash & Progressive Warmup

Goal: zero flash of placeholder strings, zero slow blank white screen, first card immediately at final position.

1. **Native Android splash**: `enableEdgeToEdge()` then `setContentView(R.layout.activity_splash)` (theme-colored background + centered app logo) in `MainActivity.onCreate` before Compose exists.
2. **Single local snapshot before `setContent`**: read initial local snapshot (settings + core data needed by first screen) on IO coroutine; set `state.loaded = true`; subscribe to reactive repository flows in ViewModel `init` or right after snapshot. Only once `it.loaded` is true (`lifecycleScope.launch { viewModel.state.first { it.loaded }; setContent { App(...) } }`) attach Compose content — skips the `"正在读取本地数据…"` intermediate placeholder flash completely.
3. **Avoiding cold-start first-card drop**: guard `MainPage` body list composition on `WindowInsets.statusBars.getTop(LocalDensity.current) > 0` (top bar itself stays composed from frame 1) so top bar and LazyColumn measure with consistent status-bar insets on the very first drawn frame (see `shells-pager-and-motion.md` §3).
4. **Defer heavy non-critical cold work after first frame**:
   - Progressive `HorizontalPager` page precomposition (`beyondViewportPageCount` 1 → 2 → 3 → 4 with `withFrameNanos {}` between steps — code in `animations-and-transitions.md` §5) so first frame only pays for Home + 1 neighbor, while later tab switches are still instant.
   - Postpone update checks (`withFrameNanos { }` inside `LaunchedEffect` before network check), lazy-load search history/cached charts after first paint, gate FX/index refresh by persisted freshness timestamps (e.g. 24h).
   - Heavy pure computations (performance curves, large marker aggregation, indicator math) run on `Dispatchers.Default` / `remember(points, items)` rather than inside main-thread measure or repeated composition.

## 5. Loading, Empty, Error & Offline Cache States

### Canonical `EmptyState` (exact production code)

```kotlin
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun EmptyState(message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Info),
            contentDescription = null,
            modifier = Modifier.size(42.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Text(
            message,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            AppTextAction(actionLabel, onAction)
        }
    }
}
```

Empty state wording discipline:
- Distinguish **"entire dataset is empty"** (`"暂无自选项目"` / `"暂无记录"`) from **"filter has no results"** (`"当前筛选条件下暂无自选项目"`) — users otherwise think their data was deleted! Keep a direct recovery action (`"添加自选"` or switching filter).
- Never render hardcoded demo/fake rows as a real empty-state fallback in production code (demo data only via explicit demo mode).

### Cached offline vs initial failure
- **Have cached content**: keep list/numbers intact and show a **small non-blocking inline warning** below filter bar (`10.sp` `AppColors.Orange`, e.g. `"部分数据更新失败 · 显示上次保存的数据"` or `"更新失败"` tag on the affected row). Never replace working cached content with a full-screen error.
- **No cache & loading**: show concise loading `EmptyState("正在加载…")` or skeleton card of exact row heights so layout doesn't jump when real rows arrive. On failure with no cache: `EmptyState(errorMessage, actionLabel = "重试", onAction = onRetry)`.
- **User-triggered outcomes**: route save/sync success or failure through one-shot ViewModel `notice`/`error` consumed by Toast or Snackbar, then clear via `dismissNotice()`. Use Snackbar with `actionLabel` (Undo) only for reversible actions.

## 6. Accessibility, Reduced Motion & Theme Verification

- **Icon-only buttons**: always pass dynamic `Modifier.semantics { contentDescription = ... }` (`"搜索"`, `"隐藏金额"` ↔ `"显示金额"`, `"全选"` ↔ `"取消全选"`). Decorative leading icons and Sparklines set `contentDescription = null` (Sparkline row text already conveys trend direction).
- **Touch targets**: 44dp minimum touch target for icon buttons (`Modifier.size(44.dp)` around 24dp glyphs; 40dp acceptable on dense fullscreen top bars matching Miuix defaults).
- **Reduced motion**: respect platform reduced-motion/animator-scale preference in custom drawn morphs or decorative animation — snap to end states (`if (reducedMotion) 0f else rawProgress`) instead of running complex path morphs; native `GlassNavigationBar` and `miuix-nav` respect system animator scale.
- **Theme verification (light + dark)**: switch dark mode via the **in-app appearance setting**, never system `uimode` override (masks broken theme state persistence). Verify:
  - Pure black dark canvas + `#242424` `surfaceContainer` cards with visible `#404040` `squircleBorder` outlines.
  - Top bar progressive blur and `GlassNavigationBar` glass render dark material (no milky white glass).
  - Accent badges, red/green text, and tinted capsules legible on dark cards.
  - All `GlassIconDropdownMenu` and `GlassDialog` surfaces draw dark colors and remain above blurred top bars.
- **Expansion color freshness**: pass `MiuixTheme.colorScheme.surfaceContainer` directly into `navTransitionSource(containerColor = ...)` on each composition (no unkeyed `remember` caching an old color value) so switching theme while a detail page is open never flashes a stale light card on return.
