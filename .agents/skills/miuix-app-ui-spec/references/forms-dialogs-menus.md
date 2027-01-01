# Forms, Dropdowns, Menus & Dialogs (Miuix `0.9.5-rc08`)

All parameters below are verified against local Miuix `0.9.5-rc08` Kotlin source and production code. For pure button families (`Button`, `TextButton`, `IconButton`, `GlassIconButton`, equal-width button rows) read [buttons-and-cards.md](buttons-and-cards.md); here we cover text inputs, selectors, dropdown menus, and dialogs.

## 1. Text Fields (`TextField` / `GlassTextField`, `TextFieldState` — no Material)

Use `TextFieldState` with two-way sync when draft values are hoisted in a ViewModel/parent. Prefer single-line `AppSingleLineTextField` (`GlassTextField` state overload) for ordinary text, numbers, URLs, model names, and passwords; keep multi-line text fields separate.

```kotlin
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun rememberSyncedTextFieldState(value: String, onValueChange: (String) -> Unit): TextFieldState {
    val state = rememberTextFieldState(value)
    val lastSyncedValue = remember(state) { mutableStateOf(value) }
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    LaunchedEffect(state, value) {
        if (value != lastSyncedValue.value) {
            lastSyncedValue.value = value
            if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { currentOnValueChange(it) }
    }
    return state
}

@Composable
fun AppSingleLineTextField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    label: String = "",
    inputTransformation: InputTransformation? = null,
    outputTransformation: OutputTransformation? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    GlassTextField(
        state = state,
        modifier = modifier,
        insideMargin = DpSize(12.dp, 12.dp),
        label = label,
        useLabelAsPlaceholder = label.isNotEmpty(), // label doubles as example placeholder when empty
        inputTransformation = inputTransformation,
        outputTransformation = outputTransformation,
        keyboardOptions = keyboardOptions,
        lineLimits = TextFieldLineLimits.SingleLine,
    )
}

@Composable
fun NumberField(label: String, value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val state = rememberSyncedTextFieldState(value, onValueChange)
    Column(modifier = modifier) {
        Text(label, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Spacer(Modifier.size(7.dp))
        AppSingleLineTextField(
            state = state,
            modifier = Modifier.fillMaxWidth(),
            label = label,
            inputTransformation = InputTransformation {
                val filtered = toString().filter { it.isDigit() || it == '.' }
                if (filtered.length != length) replace(0, length, filtered)
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
    }
}
```

Input rules:
- Labels carry units/currency (`"成交数量"`, `"成交价格（USD）"`) so you don't squeeze unit dropdowns into half-columns; related numeric pairs (quantity + price) sit side-by-side `Modifier.weight(1f)` with 12dp spacer, currency selector on its own full-width row below.
- Negative-capable numeric filters allow `'-'` only at index 0; ordinary money/quantity fields filter digits and `.` only. Always validate finite numbers on submit (`isFinite()`, bounds, domain limits) — `NaN`/`Infinity` can never pass form validation.
- **Password / API Key field that keeps saved value visible as dots (never cleared or shown as empty after save)**:
  - Render `GlassTextField` / `AppSingleLineTextField` with an `OutputTransformation` that replaces characters with `'•'` (preserving length so cursor behavior stays sane), toggled by a trailing eye `Icon` (`MiuixIcons.Symbol.Show` / `Hide`).
  - Back the field with the actual value (`rememberSyncedTextFieldState` or explicit value sync), **not** a blank placeholder pretending a key is stored. In state outside the field keep only `hasKey: Boolean`; draft plaintext stays in page-local state during editing.

## 2. Equal-Width Form Actions & Validation Placement

Put validation and error messages **above** the action buttons (not hidden only in snackbars, not below buttons). Use equal-width `FormActions` (full code in [buttons-and-cards.md](buttons-and-cards.md) §2):
- Left `Button("取消")` (`weight(1f)`), 12dp spacer, right `Button` primary (`ButtonDefaults.buttonColorsPrimary()`, `weight(1f)`) with short label `"保存"` (busy `"保存中…"` with `enabled = !saving`).
- Prevent double submit in ViewModel with `if (state.saving) return` guard.
- Clear previous page's stale `notice`/`error` on entry (`LaunchedEffect(Unit) { viewModel.clearError(); viewModel.dismissNotice() }`) so revisiting a page never immediately auto-pops on an old success notice. On save success use a one-shot notice event to close page (`LaunchedEffect(state.notice) { if (...) onBack() }`).

## 3. Dropdown Selectors (`GlassDropdownPreference` + `Selector`)

Use Miuix `GlassDropdownPreference` for settings rows and form choices — never Material `DropdownMenu` or raw clickable option lists. Keep Miuix's internal expansion state, selected checkmarks, haptics, anchoring, and exit animation.

`Selector` wrapper (zero-padding `AppCard` around `GlassDropdownPreference`):

```kotlin
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference

@Composable
fun <T> Selector(
    label: String,
    value: T,
    options: List<Pair<T, String>>, // typed key/value or enum to label — never persist display labels
    backdrop: Backdrop?, // page backdrop passed from MainPage/SecondaryPage content lambda
    onSelected: (T) -> Unit,
) {
    AppCard(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
        GlassDropdownPreference(
            title = label,
            items = options.map { it.second },
            selectedIndex = options.indexOfFirst { it.first == value }.coerceAtLeast(0),
            onSelectedIndexChange = { index -> onSelected(options[index].first) },
            backdrop = backdrop,
        )
    }
}
```

`0.9.5-rc07` 引入、`0.9.5-rc08` 沿用的能力（向后兼容）:
- `GlassDropdownPreference` additionally offers `entry: DropdownEntry` and `entries: List<DropdownEntry>` overloads (with `collapseOnSelection` defaulting `true`, `onExpandedChange` / `onDismissFinished` callbacks) when you want item-level rich customization instead of plain `List<String>`. Both overload sets coexist — existing `items: List<String>` calls compile unchanged.
- Always pass the owning page's `backdrop` and keep inline preference popups handled by Miuix's `renderInRootScaffold` default (it hosts the popup in root Scaffold above blur bars). Only when building custom menus manually place them explicitly in page `overlay` outside `layerBackdrop`.

## 4. Icon & Text Menus (`GlassIconDropdownMenu`) — Anchors & Collapse Rules

### Host placement (mandatory)

Place `GlassIconDropdownMenu` inside `MainPage`'s `overlay` slot or `SecondaryPage`'s `overlay = { backdrop -> ... }` slot — **outside** the `layerBackdrop` recording layer and above top bars so menus never get covered by `GlassTopAppBar` title or blurred twice.

```kotlin
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.glass.GlassIconDropdownMenu
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor

val sortAnchor = rememberGlassPopupAnchor()
var showSortMenu by remember { mutableStateOf(false) }

SecondaryPage(
    title = "列表",
    onBack = onBack,
    overlay = { backdrop ->
        GlassIconDropdownMenu(
            show = showSortMenu,
            onDismissRequest = { showSortMenu = false },
            anchor = sortAnchor,
            anchorContent = { // icon-only copy for the open/close morph
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Sort, weight = SymbolWeights.Regular),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
            },
            entries = listOf(
                DropdownEntry(
                    items = sortOptions.map { option ->
                        DropdownItem(
                            text = option.label,
                            selected = selectedSort == option,
                            onClick = { onSelectSort(option) }, // collapseOnSelection closes menu automatically
                        )
                    },
                ),
            ),
            backdrop = backdrop,
            // collapseOnSelection omitted -> defaults true for single entry; single-select closes on tap
        )
    },
) { backdrop ->
    // Inside a section title Row: MenuIconButton(sortSymbol, "排序", sortAnchor, onClick = { showSortMenu = !showSortMenu })
}
```

Verified `0.9.5-rc08` rules:
- `collapseOnSelection` default: in `GlassIconDropdownMenu` the single-`entry` overload defaults `collapseOnSelection = true` and the `entries: List<DropdownEntry>` overload defaults `entries.size <= 1`. Therefore:
  - **Single-select** (sort option, market filter): leave `true` (auto-closes on tap) and do not manually fight state with redundant close timers.
  - **Multi-toggle switch group** (e.g. chart overlay switches "成本线" / "买卖点" + one action item): set **`collapseOnSelection = false`** explicitly so multiple switches can be toggled in one open session. Then for any **action item** inside that menu that should close the menu (e.g. `"定位到成本线"`), call your `onCloseMenu()` inside its `DropdownItem.onClick` alongside the action (see pattern below).
- Anchor `anchorContent`:
  - For icon `IconButton` triggers with `.glassPopupAnchorContent` on the inner `Icon`: pass a **24dp `Icon` composable copy** as `anchorContent` (popup supplies surface background, avoids double background).
  - For custom text capsule triggers **without** `.glassPopupAnchorContent` on inner children: Miuix uses `containerBounds` (whole capsule rect) for morphing, so pass a **matching non-interactive capsule visual** sized by incoming constraints (`Modifier.fillMaxSize()` / matching capsule shape), never a bare icon or a mismatched size.
- Multiple menus on one page (e.g. sort menu + layer menu): give each its own `rememberGlassPopupAnchor()` and `show` state; opening one closes the other; `LaunchedEffect(isActive)` or page route changes close both (`!isActive` or navigation to child route sets `show = false`).
- Action item row styling: `DropdownItem(text = dynamicActionLabel, enabled = canRun, selected = false, onClick = { ... })` — `selected = false` renders normal text color and a transparent tick slot so text alignment stays identical to toggle rows above.
- Current sort/filter value should also be visible outside the menu when space allows (small summary text next to section title or capsule label itself showing current choice, e.g. `"美股"` instead of generic `"市场"` when filtered).

## 5. Confirmation & Dialogs (`GlassDialog` and `OverlayDialog` + `glassDialogSurface`)

Never use Material `AlertDialog`. Always keep dialogs composed with `show: Boolean` (never `if (show) { ... }`), with `onDismissRequest` clearing pending state and `onDismissFinished` for post-exit cleanup when needed.

### Standard title + summary confirmation (`GlassDialog` — rc08 `DialogMotion.Glass` internally)

Verified rc08 signature: `GlassDialog(onDismissRequest, show, backdrop, ..., title = ..., summary = ..., onDismissFinished = ..., content = @Composable () -> Unit)` (internally `OverlayDialog` with `glassDialogSurface` and `DialogMotion.Glass`). `content` is a plain `@Composable () -> Unit` — put buttons inside an explicit `Row`/`Column` layout.

`GlassDialogButton(onClick, modifier, ..., role)` with `role` in `GlassDialogButtonRole.Normal`, `GlassDialogButtonRole.Primary`, `GlassDialogButtonRole.Destructive`; its content lambda is `RowScope.() -> Unit`:

```kotlin
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole

// Host inside SecondaryPage overlay = { backdrop -> ConfirmDialog(..., backdrop = backdrop) }
@Composable
fun ConfirmDialog(
    pending: Boolean,
    title: String,
    summary: String,
    confirmText: String = "确认",
    destructive: Boolean = false,
    backdrop: Backdrop?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    GlassDialog(
        show = pending,
        onDismissRequest = onDismiss,
        backdrop = backdrop,
        title = title,
        summary = summary,
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            GlassDialogButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Normal,
            ) { Text("取消") }
            Spacer(Modifier.size(12.dp))
            GlassDialogButton(
                onClick = {
                    onConfirm()
                    onDismiss() // close after action (idempotent state reset)
                },
                modifier = Modifier.weight(1f),
                role = if (destructive) GlassDialogButtonRole.Destructive else GlassDialogButtonRole.Primary,
            ) { Text(confirmText) }
        }
    }
}
```

### Custom content / bottom-anchored dialog (`OverlayDialog` + `glassDialogSurface` + `DialogMotion.Default`)

For dialogs with custom body cards, previews, lists, or inputs (used widely in production settings & AI preview dialogs):

```kotlin
import top.yukonga.miuix.kmp.glass.GlassDialogDefaults
import top.yukonga.miuix.kmp.glass.glassDialogSurface
import top.yukonga.miuix.kmp.layout.DialogMotion
import top.yukonga.miuix.kmp.overlay.OverlayDialog

OverlayDialog(
    show = showDialog,
    onDismissRequest = onDismiss,
    surface = glassDialogSurface(backdrop), // Backdrop? -> DialogSurfaceScope modifier; falls back to solid fill when null
    dimColor = GlassDialogDefaults.ScrimColor,
    title = "确认操作",
    summary = "简短说明（可空）",
    motion = DialogMotion.Default,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // custom preview card / rows / inputs here
        Spacer(Modifier.size(12.dp))
        // equal-width confirm/cancel Button row (FormActions or DialogButton Row)
    }
}
```

Dialog rules:
- Equal-width buttons (`weight(1f)` + 12dp spacer): `Normal` cancel always first; destructive actions `Destructive` role with explicit verb (`"确认删除"`, `"确认清空"`), non-destructive important confirm `Primary` or `Primary` `Button`.
- Keep dialogs in `SecondaryPage.overlay` / `MainPage.overlay` (note `SecondaryPage.overlay` sits above even the page top bar). For dialog text inputs with soft keyboard, Miuix `OverlayDialog`/`GlassDialog` handles IME by default (`defaultWindowInsetsPadding = true`); if custom bottom-attached IME behavior is needed follow Miuix dialog defaults rather than adding another manual `imePadding` that double-pushes.
- Long text lists inside dialogs (like release notes): cap list height (e.g. `heightIn(max = 320.dp)`) so dialog fits above buttons on compact phones, and use the `DstIn` text-fade recipe in [animations-and-transitions.md](animations-and-transitions.md) §10 if top/bottom fade is desired. Never dump raw JSON or stack traces in user dialogs.
