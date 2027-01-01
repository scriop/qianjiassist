# Button & Card Recipes (Copy-Ready, Miuix `0.9.5-rc08`)

All snippets assume standard Compose foundation/layout/animation/runtime imports (`androidx.compose.foundation.*`, `androidx.compose.foundation.layout.*`, `androidx.compose.runtime.*`, `androidx.compose.ui.*`, `androidx.compose.ui.text.font.FontWeight`, `androidx.compose.ui.text.style.TextOverflow`, `androidx.compose.ui.unit.sp`) and Miuix component imports from `top.yukonga.miuix.kmp.*`.

Use Miuix components directly. Do not recreate button look-alikes with raw `Row(Modifier.clickable { ... })` — you lose native press indication, disabled colors, roles, semantics, and haptics.

## 1. Which Button Where (Decision Table)

| Scenario | Miuix component & wrapper | Visual / size spec |
|---|---|---|
| Form primary submit (`保存`, `确认买入`) | `Button` + `ButtonDefaults.buttonColorsPrimary()` | Equal width `Modifier.weight(1f)`, label `"保存"` (busy: `"保存中…"`, `enabled = !saving`) |
| Form cancel / secondary action | `Button` (default) or `buttonColors(color = secondaryContainer)` | Left of primary, equal `weight(1f)`; 12dp gap between them |
| Inline text action (`全部`, `编辑持仓`, `重试`) | `AppTextAction` (`TextButton` compact overload) | Transparent background, `primary` text, `minHeight = 36.dp` |
| Ordinary icon on page or inside a card (`搜索`, `设置`, `编辑`, `全屏`, `图层`) | `IconButton` (`top.yukonga.miuix.kmp.basic.IconButton`) | `Modifier.size(44.dp)` touch target + `24.dp` `Icon` (`MiuixIcons.Symbol.*`, `rememberSymbolPainter`, Regular/default weight) |
| Top-bar floating back / share / favorite | `GlassIconButton` (`top.yukonga.miuix.kmp.glass.GlassIconButton`) | Glass circle provided by Miuix; back uses 28dp `ChevronBackward` in `onSurface` |
| Page-level floating add (`+`) | `GlassFloatingActionButton` | `size = 48.dp`, page `backdrop`, `24.dp` `Add` icon |
| Icon-menu trigger (sort / layer / overflow) | `IconButton` + `.glassPopupAnchor(...)` (or `GlassIconDropdownMenu` anchorContent copy) | 44dp `IconButton`, `24.dp` `Sort`/`Layers`/`More` icon |
| Small filter dropdown capsule (`市场` / `美股`) | `Button` (content-lambda overload, `cornerRadius = 22.5.dp`) + `.glassPopupAnchor` + `GlassIconDropdownMenu` | 45dp height matches `FilterChips`; `tertiaryContainer` active fill |
| Destructive row icon in edit mode | `IconButton` with `backgroundColor = AppColors.Red` | 44dp circle with white 20dp `Delete` symbol (or flat 24dp red `Delete` for top-bar batch delete) |

## 2. Standard Buttons & Form Actions

```kotlin
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

// Equal-width Cancel / Confirm row (Cancel first, 12.dp gap, 20.dp top margin inside card flow)
@Composable
fun FormActions(confirmText: String, enabled: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(top = 20.dp)) {
        Button(onClick = onCancel, enabled = enabled, modifier = Modifier.weight(1f)) {
            Text("取消")
        }
        Spacer(Modifier.size(12.dp))
        Button(
            onClick = onConfirm,
            enabled = enabled,
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) { Text(confirmText) }
    }
}

// Two-button pair placed directly inside a card without extra top spacer
@Composable
fun CardDualButtons(primaryText: String, secondaryText: String, onPrimary: () -> Unit, onSecondary: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Button(
            onClick = onSecondary,
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
        ) { Text(secondaryText, color = MiuixTheme.colorScheme.onSurface) }
        Spacer(Modifier.size(12.dp))
        Button(
            onClick = onPrimary,
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) { Text(primaryText) }
    }
}

// Compact inline text action
@Composable
fun AppTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textColor: androidx.compose.ui.graphics.Color = MiuixTheme.colorScheme.primary,
) {
    top.yukonga.miuix.kmp.basic.TextButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        minHeight = 36.dp,
        colors = ButtonDefaults.textButtonColors(color = androidx.compose.ui.graphics.Color.Transparent, textColor = textColor),
        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        textStyle = MiuixTheme.textStyles.body2,
    )
}
```

Button rules:
- **Overload fact on rc08**: `TextButton` takes only `text: String` (use for pure text links like `AppTextAction`); when a button needs custom child content (icon + text, trailing arrow), use `Button(...) { Row { ... } }` (`content: @Composable RowScope.() -> Unit`, with `cornerRadius`/`minHeight`/`insideMargin`/`colors`).
- `ButtonDefaults` owns colors for both `Button` and `TextButton` (`buttonColorsPrimary()`, `buttonColors(color = ...)`, `textButtonColors(color, textColor)`, `textButtonColorsPrimary()`). There is no `TextButtonDefaults` or `containerColor` parameter.
- Left-align text links that sit under a left-aligned card label with `Modifier.offset(x = (-8).dp)` to cancel `insideMargin` start inset (never fake it with negative padding hacks). Keep single-line button rows a fixed height when swapping labels (e.g. `maxLines = 1`).
- Subtle inline button row right-aligned pairs (`全部`, `编辑持仓`): `SmallTitle` (`Modifier.weight(1f)`, zero insideMargin) + `AppTextAction("编辑持仓", onClick)`.

## 3. Icon Buttons & Glass Buttons

### Flat `IconButton` for cards and ordinary pages

```kotlin
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import top.yukonga.miuix.kmp.icon.symbol.Sort
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

// Reusable action icon with explicit state color
@Composable
fun ActionIconButton(
    symbol: VariableSymbol,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    tint: Color = MiuixTheme.colorScheme.onSurface,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(44.dp).semantics { contentDescription = description }) {
        Icon(
            painter = rememberSymbolPainter(symbol, weight = SymbolWeights.Regular),
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = when {
                !enabled -> MiuixTheme.colorScheme.disabledOnSecondaryVariant
                destructive -> Color(0xFFF04452)
                else -> tint
            },
        )
    }
}
```

- Top-bar icon tint: ordinary actions (`搜索`, `设置`, `编辑`, `刷新`, `添加`) default to `onSurface` (or `primary` for prominent chart utility icons such as fullscreen/layers — keep adjacent icon buttons consistent within the same row). Symbol weight: **Regular/default**, never force `Light` on top-bar 24dp icons.
- Dynamic state icon swap (e.g. `Edit` ↔ `Ok`): wrap in `key(editing)` or use separate states so stale pressed indication doesn't stick on the swapped icon.
- Batch edit action group inside top-bar `actions` slot (`Row(horizontalArrangement = Arrangement.spacedBy(6.dp))`): `SelectAll` (`contentDescription` toggles `"全选"`/`"取消全选"`), `Delete` (`destructive = true`, `enabled = selected.isNotEmpty()`), `Close` (cancel edit, clears selection), `Ok` (confirm edit, exits and clears). Same 44dp/24dp/6dp spec across pages.

### Glass buttons (floating top bar & FAB only)

```kotlin
import top.yukonga.miuix.kmp.glass.GlassFloatingActionButton
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward

// Inside GlassTopAppBar navigationIcon:
GlassIconButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = "返回" }) {
    Icon(
        painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronBackward),
        contentDescription = null,
        modifier = Modifier.size(28.dp),
        tint = MiuixTheme.colorScheme.onSurface,
    )
}

// Page-level Add FAB (inside Scaffold floatingActionButton or aligned Box):
GlassFloatingActionButton(
    onClick = onAdd,
    modifier = Modifier.semantics { contentDescription = "添加" },
    backdrop = pageBackdrop, // LayerBackdrop? — pass null on non-shader devices
    size = 48.dp,
) {
    Icon(
        painter = rememberSymbolPainter(MiuixIcons.Symbol.Add),
        contentDescription = null,
        modifier = Modifier.size(24.dp),
    )
}
```

Never put `GlassIconButton` inside a white card row next to flat `IconButton`s: glass buttons carry their own material/shadow/backdrop sampling meant for floating bars. Never rotate `MiuixIcons.Symbol.Next` to fake a back arrow — use `ChevronBackward`.

### Chart / row secondary custom vector icons

When Miuix does not provide the exact glyph (e.g., fullscreen enter/exit diagonal arrows or expand-diagonal icon), build a small `remember { ImageVector.Builder(...) ... }.build()` (24dp viewport 24f) and render via `Icon(painter = rememberVectorPainter(vector), modifier = Modifier.size(24.dp), tint = MiuixTheme.colorScheme.primary)` inside a standard 44dp `IconButton`.

## 4. Menu-Trigger Buttons (Anchors That Animate Correctly)

`GlassIconDropdownMenu` morphs out from its anchor's reported bounds. Two trigger patterns verified on Miuix `0.9.5-rc08`:

### A. Icon anchor button (sort, layers, More)

```kotlin
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent

@Composable
fun MenuIconButton(
    symbol: VariableSymbol,
    description: String,
    anchor: GlassPopupAnchor,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.size(44.dp)
            .glassPopupAnchor(anchor = anchor, cornerRadius = 22.dp)
            .semantics { contentDescription = description },
    ) {
        Icon(
            painter = rememberSymbolPainter(symbol, weight = SymbolWeights.Regular),
            contentDescription = null,
            modifier = Modifier.size(24.dp).glassPopupAnchorContent(anchor),
        )
    }
}
```

- Put `.glassPopupAnchorContent(anchor)` **only on the inner 24dp `Icon`** (and pass `anchorContent = { Icon(24.dp, same symbol, contentDescription = null) }` to `GlassIconDropdownMenu`) so only the icon is copied for the morph and the popup supplies its own surface (avoids duplicate background box).
- Give each button its own `rememberGlassPopupAnchor()` and hoist it where both the button and the `overlay` menu host can read it.

### B. Text dropdown capsule trigger (fixed width, matches 45dp `FilterChips`)

For a compact filter selector next to `FilterChips` (e.g. `市场` → `A股`/`港股`/`美股`):



```kotlin
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownArrowEndAction
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun FilterDropdownCapsule(
    label: String,
    active: Boolean,
    anchor: GlassPopupAnchor,
    onClick: () -> Unit,
) {
    val bg = if (active) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.surfaceContainer
    val fg = if (active) MiuixTheme.colorScheme.onTertiaryContainer else MiuixTheme.colorScheme.onSurface
    Button(
        onClick = onClick,
        modifier = Modifier
            .width(72.dp)
            .height(45.dp)
            .squircleBorder(
                width = 0.75.dp,
                color = if (active) MiuixTheme.colorScheme.primary.copy(alpha = 0.55f) else MiuixTheme.colorScheme.outline,
                cornerRadius = 22.5.dp,
            )
            .glassPopupAnchor(anchor = anchor, cornerRadius = 22.5.dp),
        cornerRadius = 22.5.dp,
        minHeight = 45.dp,
        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        colors = ButtonDefaults.buttonColors(color = bg),
    ) {
        CapsuleLabelRow(label = label, color = fg)
    }
}

@Composable
private fun CapsuleLabelRow(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 13.sp, color = color, maxLines = 1)
        DropdownArrowEndAction(actionColor = color)
    }
}

For its menu `anchorContent`: because children of `FilterDropdownCapsule` do **not** carry `.glassPopupAnchorContent`, Miuix uses `anchor.containerBounds` (the whole 72×45dp capsule) for `iconRect()`. Pass a **non-interactive visual copy of the capsule** as `anchorContent` so the floating morph copy matches the capsule size and never duplicates borders — e.g. extract the non-clickable visual (`Box(Modifier.fillMaxSize().background(bg, RoundedCornerShape(22.5.dp)), contentAlignment = Alignment.Center) { CapsuleLabelRow(label, fg) }` or the same `Button(onClick = {}, enabled = false, same size/radius/colors)` without `glassPopupAnchor`) and wrap with `Modifier.fillMaxSize()`:

```kotlin
anchorContent = {
    Box(
        modifier = Modifier.fillMaxSize()
            .background(
                color = if (marketFilterActive) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(22.5.dp),
            )
            .squircleBorder(0.75.dp, MiuixTheme.colorScheme.outline, 22.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        CapsuleLabelRow(label = marketCapsuleLabel, color = MiuixTheme.colorScheme.onSurface)
    }
}
```
(Adjust text color in the copy to match `active` state just like the real capsule; keep `CapsuleLabelRow` `internal` or same-file private accessible to the menu host composable in the same file.)

## 5. Card Recipes

### A. Free-form KPI / content card

- Use `AppCard(insideMargin = PaddingValues(18.dp))` (default 20dp radius).
- Hero amount uses `textStyles.title1` Bold, neutral color; signed change below or beside in `marketColor(value)`; metadata lines `footnote1/2` `onSurfaceVariantSummary`.
- Put `FilterChips`, stats rows, and charts inside with explicit `Spacer(Modifier.height(8.dp))` / `12.dp` rhythm.

### B. Fixed-height info row inside chart/data cards (non-jumping swap)

When a single row alternates between a default metric (`移动均值 ...`) and contextual detail (`买 1,500股 ...`) based on selection:

```kotlin
// Fixed-height container row — never wrap bare Text in average?.let which removes the row and shifts the card
Row(
    modifier = Modifier.fillMaxWidth().height(22.dp).padding(top = 0.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Crossfade(targetState = tradeSummaryText, animationSpec = tween(200), modifier = Modifier.weight(1f)) { text ->
        Text(text, style = MiuixTheme.textStyles.footnote2, color = ..., maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    // Always-visible trailing status (e.g. cost legend), pure non-clickable text so row height stays fixed
    if (costLabel != null) Text(costLabel, style = MiuixTheme.textStyles.footnote2, color = ..., maxLines = 1)
}
```
- Rules: **fixed `height(...)` on the row**; `maxLines = 1` + `Ellipsis` on both ends; trailing status remains pure text (use menu items for actions instead of bare `clickable` text); use `Crossfade` (`tween(200)`) so string swaps never jump height. Same pattern for `"正在后台更新…"` ↔ `"更新于 HH:mm"` one-line status rows.

### C. 72dp list item card (browse mode & edit mode)

Structure verified on list rows with leading avatar + 2-line text + trailing sparkline/value:

**Sample row model & shared helpers used by both browse and edit snippets**:

```kotlin
data class RowItemUi(
    val id: Long,
    val title: String,
    val subtitle: String,
    val valueText: String,
    val percentText: String,
    val change: Double,
    val sparkPoints: List<Float> = emptyList(),
)

@Composable
fun AppAvatar(initial: String) {
    Box(
        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF3478F6).copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(initial.take(1), color = Color(0xFF3478F6), fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun MiniSparkline(points: List<Float>, color: androidx.compose.ui.graphics.Color) {
    if (points.size < 2) {
        Text("—", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
        return
    }
    Canvas(modifier = Modifier.size(50.dp, 28.dp)) {
        val lo = points.minOrNull() ?: 0f
        val hi = points.maxOrNull() ?: 1f
        val range = (hi - lo).takeIf { it > 0f } ?: 1f
        val path = androidx.compose.ui.graphics.Path()
        points.forEachIndexed { index, p ->
            val x = index.toFloat() / (points.size - 1) * size.width
            val y = size.height - (size.height - 4.dp.toPx()) * ((p - lo) / range) - 2.dp.toPx()
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color = color, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
```
(Additional imports for helpers: `androidx.compose.foundation.Canvas`, `androidx.compose.foundation.background`, `androidx.compose.foundation.shape.RoundedCornerShape`, `androidx.compose.ui.draw.clip`, `androidx.compose.ui.graphics.Path`, `androidx.compose.ui.graphics.drawscope.Stroke`, `androidx.compose.ui.graphics.StrokeCap`, `androidx.compose.ui.graphics.StrokeJoin`.)

**Browse mode** (`AppCard` with 72dp fixed height, `insideMargin = 0.dp`, `onClick = onOpen`):

```kotlin
// item: RowItemUi
AppCard(
    modifier = Modifier.fillMaxWidth().height(72.dp),
    insideMargin = PaddingValues(0.dp),
    onClick = onOpen,
) {
    BasicComponent(
        modifier = Modifier.fillMaxHeight(),
        startAction = { AppAvatar(initial = item.title.take(1)) },
        endActions = {
            MiniSparkline(points = item.sparkPoints, color = marketColor(item.change))
            Spacer(Modifier.size(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(item.valueText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(item.percentText, fontSize = 10.sp, color = marketColor(item.change), maxLines = 1)
            }
        },
    ) {
        Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(item.subtitle, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1)
    }
}
```
**Edit mode** (same outer 72dp `AppCard` with `onClick = onSelect` or null, inner `Row` keeps card height constant):

Imports for browse/edit rows: `top.yukonga.miuix.kmp.basic.BasicComponent`, `top.yukonga.miuix.kmp.basic.Checkbox`, `androidx.compose.ui.state.ToggleableState`.

```kotlin
// Inside AppCard(modifier = Modifier.fillMaxWidth().height(72.dp), insideMargin = PaddingValues(0.dp)):
Row(
    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Checkbox(
        state = ToggleableState(selected), // rc08 also offers Boolean Checkbox(checked, onCheckedChange)
        onClick = onSelect,
        modifier = Modifier.semantics { contentDescription = "选择 ${item.title}" },
    )
    Spacer(Modifier.size(8.dp))
    AppAvatar(initial = item.title.firstOrNull()?.toString() ?: "?") // 40dp
    Spacer(Modifier.size(12.dp))
    Column(modifier = Modifier.weight(1f)) {
        Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(item.subtitle, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1)
    }
    IconButton(
        onClick = onRemove,
        modifier = Modifier.size(44.dp).semantics { contentDescription = "移出 ${item.title}" },
        backgroundColor = Color(0xFFF04452),
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Delete, weight = SymbolWeights.Light),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = Color.White,
        )
    }
}
```
Attach `.animateItem(placementSpec = folmeSpring(damping = 1f, response = 0.3f))` on the `items(..., key = { it.id })` item modifier so filtering, sorting, and removals animate placement smoothly (see [animations-and-transitions.md](animations-and-transitions.md)).

### D. Grouped settings / rows card

- `AppCard(insideMargin = PaddingValues(0.dp))` wrapping `BasicComponent`, `SwitchPreference`, `CheckboxPreference`, `ArrowPreference`, `GlassDropdownPreference`.
- Place `SmallTitle` **outside and before** the group card with `insideMargin = PaddingValues(start = 14.dp, top = 8.dp, end = 12.dp, bottom = 8.dp)` (never inside the card's white surface unless design explicitly asks for inline headers).
- One group card holds related rows; do not put 8 related settings into 8 separate 20dp cards. Vertical gap between separate groups = `12.dp`.
- Row titles + value + arrow: use `ArrowPreference` / `BasicComponent(endActions = { Text(value, color = summary); Icon(Next, 20.dp, tint = summary) })`; dropdown rows use `GlassDropdownPreference` directly (see [forms-dialogs-menus.md](forms-dialogs-menus.md)).
