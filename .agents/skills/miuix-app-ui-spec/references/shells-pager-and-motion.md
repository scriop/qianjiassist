# Page Shells, Glass Backdrop Ownership & Floating Bar (Miuix `0.9.5-rc08`)

For full motion code (Expansion choreography, `HorizontalPager` progressive warmup, `MainPagerState`, back-to-top spring, drag reorder), read [animations-and-transitions.md](animations-and-transitions.md) together with this file. This file defines **page hosts, backdrop recording ownership, and Glass bar layering**.

## 1. Backdrop Ownership & Shader Fallback (Read First)

Glass bars and Glass popups sample a `LayerBackdrop`. A single `GraphicsLayer` cannot be recorded twice simultaneously — sharing one backdrop instance across two `Modifier.layerBackdrop(...)` modifiers causes `IllegalStateException: Recording currently in progress` crashes on real devices.

Self-contained helper (module `miuix-blur` + `miuix-material`):

```kotlin
import androidx.compose.runtime.Composable
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun rememberPageBackdrop(): LayerBackdrop? {
    if (!isRuntimeShaderSupported()) return null
    val background = MiuixTheme.colorScheme.background
    return rememberLayerBackdrop(backgroundColor = background)
}
```

Rules:
- **One backdrop per page host**: every page (especially pages kept alive side-by-side in `HorizontalPager`) creates its own `rememberPageBackdrop()` — either inside `MainPage`/`SecondaryPage` host default or at parent page call (`backdrop = rememberPageBackdrop()` per branch). Never hoist one shared `LayerBackdrop` and apply `layerBackdrop` to multiple pages or to both a content layer and a sibling overlay.
- **Menus, dropdowns, dialogs, search overlays stay OUTSIDE `layerBackdrop`**: compose them in `MainPage`'s `overlay` slot or `SecondaryPage`'s `overlay` slot (or a sibling in the root `Box` after the recording `Box`), and pass `backdrop` to them as a **sampling parameter** so they sample the page without being recorded inside it (prevents self-sampling feedback and z-order clipping under top bars).
- **`null` backdrop fallback**: when runtime shaders are unsupported, `backdrop == null` — page backgrounds remain solid `background` and cards `surfaceContainer`. Never paint an unfilled transparent top bar when backdrop is null; Miuix `GlassTopAppBar`/`GlassNavigationBar` handle solid material fallback.
- **Bottom bar shell backdrop**: floating bottom `GlassNavigationBar` can use a shell-level `rememberPageBackdrop()` (`barBackdrop`) sampled by the whole pager container in `MainShell` — just ensure `Modifier.layerBackdrop(barBackdrop)` is attached once on the pager host container and nowhere else.

## 2. Lazy Top Padding Helper (`deferredPageContentPadding`)

Miuix `Scaffold` updates its `PaddingValues` during measure. Reading `scaffoldPadding.calculateTopPadding()` lazily inside `PaddingValues.calculateTopPadding()` lets list measurement read the latest top bar height without recomposing the page body on every height change:

```kotlin
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

fun deferredPageContentPadding(
    scaffoldPadding: PaddingValues,
    horizontal: Dp = 0.dp,
    topSpacing: Dp = 0.dp,
    bottomSpacing: Dp = 0.dp,
): PaddingValues = object : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp =
        scaffoldPadding.calculateLeftPadding(layoutDirection) + horizontal

    override fun calculateTopPadding(): Dp =
        scaffoldPadding.calculateTopPadding() + topSpacing

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp =
        scaffoldPadding.calculateRightPadding(layoutDirection) + horizontal

    override fun calculateBottomPadding(): Dp =
        scaffoldPadding.calculateBottomPadding() + bottomSpacing
}
```
(Miuix `0.9.5-rc08` default `contentWindowInsets` on inner `Scaffold` is `WindowInsets.systemBars.union(WindowInsets.displayCutout)`. When topBar is present, top padding equals `topBarPlaceable.height`, which already includes the top status-bar inset — never add `statusBars` top inset again manually.)

## 3. Main Page Shell (`MainPage`) Blueprint

`MainPage` owns: `Scaffold(containerColor = background)` + expandable `GlassTopAppBar(progressiveBlur = true)` + `LazyColumn` (12dp gutters, 12dp `contentSpacing`) + optional `PullToRefresh` + `overlay` slot outside `layerBackdrop`.

Key parts verified in production on `0.9.5-rc08` (imports: `androidx.compose.*`, `top.yukonga.miuix.kmp.basic.*`, `top.yukonga.miuix.kmp.glass.*`, `top.yukonga.miuix.kmp.blur.*`):

```kotlin
@Composable
fun MainPage(
    title: String,
    listState: LazyListState,
    scrollBehavior: ScrollBehavior,
    subtitle: String? = null,
    backdrop: LayerBackdrop? = rememberPageBackdrop(),
    recordBackdrop: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
    contentSpacing: Dp = 12.dp,
    bottomPadding: Dp = 0.dp,
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    // actionsHeight, searchBarAlpha, actionsVisible & short-page heightOffset guard: see animations-and-transitions.md §6 & §8
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.background,
        topBar = {
            Box(modifier = Modifier.fillMaxWidth()) {
                GlassTopAppBar(
                    title = title,
                    largeTitle = title,
                    expandable = true,
                    backdrop = backdrop,
                    scrollBehavior = scrollBehavior,
                    progressiveBlur = true,
                    contentModifier = Modifier.offset(x = (-10).dp), // optical alignment with 12dp card gutter
                    bottomContent = {
                        if (subtitle != null) {
                            Text(
                                subtitle,
                                modifier = Modifier
                                    .padding(start = 26.dp, bottom = 8.dp)
                                    .graphicsLayer { alpha = 1f - scrollBehavior.state.collapsedFraction.coerceIn(0f, 1f) },
                                fontSize = 11.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                            )
                        }
                    },
                )
                // Place actionsVisible Row here (full code in animations-and-transitions.md §6)
            }
        },
    ) { padding ->
        val listContentPadding = remember(padding, contentSpacing, bottomPadding) {
            deferredPageContentPadding(
                scaffoldPadding = padding,
                horizontal = 12.dp,
                topSpacing = contentSpacing,
                bottomSpacing = bottomPadding + 16.dp,
            )
        }
        val refreshContentPadding = remember(padding) { deferredPageContentPadding(padding) }
        Box(modifier = Modifier.fillMaxSize()) {
            // Cold-start inset guard: first list composition only after real status bar inset (> 0) arrives
            if (WindowInsets.statusBars.getTop(LocalDensity.current) > 0) Box(
                modifier = if (backdrop == null || !recordBackdrop) Modifier else Modifier.layerBackdrop(backdrop),
            ) {
                // LazyColumn + optional PullToRefresh block (exact code in animations-and-transitions.md §7)
            }
            overlay() // outside layerBackdrop recording layer -> Glass menus/popups render above blur and never self-sample
        }
    }
}
```

`MainPage` state rules:
- `listState` and `scrollBehavior` are **hoisted by the caller** (`rememberLazyListState()`, `remember { MiuixScrollBehavior(...) }` / hoisted per tab) so page recomposition/precomposition never resets scroll or top-bar state.
- `canScroll` lambda passed to `MiuixScrollBehavior(canScroll = { ... })` is wrapped in `remember(listState, ...) { { condition } }` so unrelated recompositions do not rebuild `ExitUntilCollapsedScrollBehavior`.
- Short-list `heightOffset` recovery (`snapshotFlow` including `heightOffset` in its key triple) + first-frame `WindowInsets.statusBars.getTop(...) > 0` guard together prevent the "first card overlaps subtitle then drops" cold-start artifact.

## 4. Secondary Page Shell (`SecondaryPage`) Blueprint

Use for pushed routes (`NavDisplay` destinations), settings subpages, forms, and detail pages. Current verified structure on `0.9.5-rc08`:

```kotlin
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter

@Composable
fun SecondaryPage(
    title: String,
    onBack: () -> Unit,
    expandable: Boolean = true,
    contentTopSpacing: Dp = 12.dp,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    overlay: @Composable BoxScope.(Backdrop?) -> Unit = {},
    content: @Composable ColumnScope.(Backdrop?) -> Unit,
) {
    val scrollBehavior = remember { MiuixScrollBehavior() }
    val initializeExpanded = remember { mutableStateOf(true) }
    SideEffect {
        if (initializeExpanded.value) {
            scrollBehavior.state.heightOffset = 0f
            initializeExpanded.value = false
        }
    }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val backdrop = rememberPageBackdrop()
    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MiuixTheme.colorScheme.background,
            topBar = {
                GlassTopAppBar(
                    title = title,
                    largeTitle = title,
                    expandable = expandable,
                    backdrop = backdrop,
                    scrollBehavior = scrollBehavior,
                    progressiveBlur = true,
                    navigationIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GlassIconButton(
                                onClick = {
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) { scrollState.scrollTo(0) }
                                    onBack()
                                },
                                modifier = Modifier.semantics { contentDescription = "返回" },
                            ) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronBackward),
                                    contentDescription = null,
                                    modifier = Modifier.size(28.dp),
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                            if (leading != null) Spacer(Modifier.size(16.dp))
                            leading?.invoke()
                        }
                    },
                    actions = actions,
                )
            },
        ) { padding ->
            val contentPadding = remember(padding, contentTopSpacing) {
                deferredPageContentPadding(
                    scaffoldPadding = padding,
                    horizontal = 12.dp,
                    topSpacing = contentTopSpacing,
                )
            }
            Box(
                modifier = Modifier.fillMaxSize().then(
                    if (backdrop == null) Modifier else Modifier.layerBackdrop(backdrop),
                ),
            ) {
                Column(
                    modifier = Modifier
                        .nestedScroll(scrollBehavior.nestedScrollConnection)
                        .verticalScroll(scrollState),
                ) {
                    Column(modifier = Modifier.padding(contentPadding)) {
                        content(backdrop)
                    }
                }
            }
        }
        overlay(backdrop) // outside layerBackdrop — Glass menus and dialogs use this callback's `backdrop` to sample
    }
}
```

`SecondaryPage` notes:
- `content(backdrop)` passes `backdrop` to inline `GlassDropdownPreference` or custom dropdown rows — and `overlay(backdrop)` passes the **same sampling reference** to menus/dialogs hosted outside the recording `Box`.
- Non-expandable detail pages pass `expandable = false` (compact centered title path of `GlassTopAppBar`); expandable secondary pages use short-content `heightOffset` recovery from `animations-and-transitions.md` §8.
- Special pages needing a fixed bottom input bar + soft keyboard (e.g. chat or long editor): use a dedicated `Scaffold` on that page only with `bottomBar` carrying a single `navigationBarsPadding().imePadding()` and local `adjustResize` effect, still reusing the `GlassIconButton` + 28dp `ChevronBackward` back pattern and keeping `overlay` outside `layerBackdrop`.

## 5. Floating `GlassNavigationBar` Specs & Custom Icon Overlay

- Place inside `Scaffold.bottomBar` (or an `AnimatedVisibility` block inside `bottomBar` for slide hide/show — see `animations-and-transitions.md` §1 & §2).
- Explicit horizontal outer margin: `modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)` on `GlassNavigationBar`.
- On rc08 pass **`shape = GlassCapsule(1f)`** (`top.yukonga.miuix.kmp.material.GlassCapsule`) explicitly if you want classic circular-end capsule — otherwise default `shape = GlassNavigationBarDefaults.shape()` follows Miuix's squircle `extension = 1.1f` contour. (`GlassCapsule` without call is a property with `GlassDefaults.Extension`; `GlassCapsule(1f)` is the factory with pure 1.0 circular ends.)
- `GlassNavigationBarDefaults` values on rc08: `Height = 54.dp`, `IconSize = 25.dp`, `LabelSize = 11.dp`, `ContentPaddingHorizontal = 8.dp`, `ContentPaddingVertical = 6.dp`, `LabelSpacing = 0.dp`. `GlassNavigationItem.icon` type is `ImageVector` (pass cached `.toImageVector()` for Symbols — never pass painter/composable directly).
- Use **2-character labels** for 5 tabs so text never wraps or crowds. Native component owns selected capsule movement, press glass, and drag feedback — do not draw a second indicator pill underneath or on top of native items.
- If custom-drawn icons (`Canvas` / morphing vector icons, e.g. icon morphs into "回顶部/回今日" arrow when scrolled) are overlaid on top of `GlassNavigationBar`, pass an empty placeholder `ImageVector` of `IconSize` for item `icon` and mirror `Height` + `ContentPaddingHorizontal` + `ContentPaddingVertical` exactly in an overlay `Row` (full code in `animations-and-transitions.md` §3), verifying pixel alignment on a real device.
- Tab labels can dynamically swap the selected tab's label (`"回顶部"` / `"回今日"`) when `canReturnToTop` is true, restoring the tab name when at top.


## 6. Glass Top-Bar Progressive Blur (顶栏渐变模糊) 专项：生效条件、参数与进度来源

很多项目写了 `GlassTopAppBar(...)` 却发现只有一块普通半透明玻璃、没有从上往下渐变的模糊带——因为 `GlassTopAppBar` 的 **`progressiveBlur` 参数默认是 `false`**，必须显式传 `true`，同时配套页面录制层 `backdrop`。

### 最小生效组合（缺一不可）

```kotlin
val backdrop = rememberPageBackdrop() // LayerBackdrop?：isRuntimeShaderSupported() 为 false 时返回 null

Box(modifier = Modifier.fillMaxSize()) {
    // 1. 被模糊的背景内容必须挂 Modifier.layerBackdrop(backdrop) 录制（被模糊带采样的内容层）
    Box(modifier = if (backdrop == null) Modifier else Modifier.layerBackdrop(backdrop)) {
        // LazyColumn / 滚动内容（列表顶部 contentPadding 留出完整顶栏高度，让文字从模糊带下面滚过）
    }

    // 2. GlassTopAppBar 显式传 progressiveBlur = true 和同一个 backdrop
    GlassTopAppBar(
        title = "页面标题",
        largeTitle = "页面标题",
        expandable = true,
        progressiveBlur = true, // 默认是 false，必须显式写 true
        backdrop = backdrop,
        scrollBehavior = scrollBehavior,
    )
}
```

### `GlassTopAppBar` 上可直接传的参数（已在 rc08 本地源码核实签名）

| 参数 | 默认值 | 作用与注意事项 |
|---|---|---|
| `progressiveBlur: Boolean` | **`false`** | 必须显式设为 `true` 才启用渐变模糊背景带；为 `false` 时退化为普通玻璃色带 |
| `backdrop: Backdrop?` | `null` | 采样来源。为 `null`（设备不支持实时 shader）时退回普通实色/材质，不会崩溃 |
| `bandOverhang: Dp` | `10.dp` | 模糊带向下延伸的最小高度参数。启用渐进模糊时实际取 `max(bandOverhang, ProgressiveBlurOverhang)`（rc08 常量 18dp），传小于 18dp 也不会低于 18dp |
| `titleBlurRadius: Dp` | `8.dp` | **大标题文字**在折叠/展开过渡时的文字模糊半径（不是背景带的模糊半径，别混淆） |
| `expandable` + `scrollBehavior` | `true` / 传入实例 | 决定模糊带强度 `bandProgress` 的来源（见下表） |
| `bandBrush` | `GlassTopAppBarDefaults.bandBrush(surface)` | 非渐进模糊时的普通色带；`progressiveBlur = true` 且有 backdrop 时由 `ProgressiveTopAppBarBand` 负责渐变模糊绘制 |
| `showAlternateButtons` / `alternateNavigationIcon` / `alternateActions` | `null` | 顶栏备用按钮切换槽（RC07 引入、RC08 沿用，可选） |

### `ProgressiveBlurRadius` 不是 `GlassTopAppBar` 参数！（重要防坑）

- 在 `0.9.5-rc08` 里，背景带的模糊半径取自 `GlassTopAppBarDefaults.ProgressiveBlurRadius`（**rc08 为 `20.dp`，旧版 rc06 为 `32.dp`**），内部 `ProgressiveTopAppBarBand` 通过 `blurRadius = GlassTopAppBarDefaults.ProgressiveBlurRadius.value` 直接使用，**没有暴露 `blurRadius` 参数给 `GlassTopAppBar` 调用方**。
- 因此写 `GlassTopAppBar(blurRadius = ...)` 会编译报错。能调的只有模糊带下缘延伸高度 `bandOverhang`（启用渐进模糊时会被抬到 ≥ 18dp）；其他相关常量为 `ProgressiveBlurOverhang = 18.dp`、`ProgressiveBlurRampDistance = 48.dp`，渐变曲线在 rc08 改为 `1 - smoothstep(raw^curve)`。

### 模糊带强度 `bandProgress` 随什么变化（解释真机两种模糊表现）

| 场景 | `bandProgress` 来源 | 真机视觉表现 |
|---|---|---|
| `expandable = true` 且传了 `scrollBehavior`（如 `MainPage` 大标题主页） | `scrollBehavior.state.collapsedFraction`（0f→1f） | 大标题完全展开停在顶部时模糊带强度接近 0；列表上滑推动大标题折叠时，渐变模糊带**随折叠比例平滑渐入**，折叠到位时最强 |
| `expandable = false` 或未传 `scrollBehavior`（紧凑二级页/固定顶栏） | 内容滚动状态经 `GlassMotion.headerBandFade()` 过渡（同时考虑 `overscrollOffset` 弹性下拉偏移） | 顶部贴顶时强度弱，内容向下滚离顶部后模糊带**按时间曲线动画淡入**，回顶部再淡出 |

### 与顶栏/卡片配合的三个细节

1. **顶部 inset**：`GlassTopAppBar` 在 `defaultWindowInsetsPadding = true`（默认）时内部会处理状态栏顶部 `windowInsetsPadding`，滚动列表的 `contentPadding.top` 取 `Scaffold` 给出的顶栏总高即可，不要再手动叠加一次 `statusBars` 高度。若在外面额外叠一层与 `GlassTopAppBar` 平级的自定义 `actions` Row（如 `MainPage` 右上角按钮组），它吃不到顶栏内部的 inset padding，必须自己加 `.statusBarsPadding()`。
2. **顶栏按钮与搜索框**：模糊带只作用在顶栏背景层，内部 `GlassIconButton` 按钮材质继承 `LocalGlassHeaderContext` 自带玻璃。搜索 Overlay 弹出时把顶栏宿主 `graphicsLayer { alpha = searchBarAlpha.value }` 淡出（配合 `glassSearchBarTransition`），模糊背景带跟随顶栏自然淡出，不会挡住搜索层。
3. **Expansion（一镜到底）目标页兼容**：Expansion 目标页同样用 `progressiveBlur = true` 顶栏，但飞行中的卡片容器保持实色 `background`（`Scaffold(containerColor = background)`），避免展开飞行帧里模糊带提前采样出重影；卡片展开到位后自然呈现顶栏渐变模糊。
