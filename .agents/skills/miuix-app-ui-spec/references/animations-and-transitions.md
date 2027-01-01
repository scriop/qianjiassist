# Motion, Expansion (一镜到底), Swipe & Press Recipes (Miuix `0.9.5-rc08`)

All recipes below run on real devices on Miuix `0.9.5-rc08`. Do not replace native Miuix motion with Material `animate*AsState` curves or fixed-delay timers.

## 1. Motion Tokens Cheat Sheet

| Motion / Spring | Exact value (Miuix `0.9.5-rc08`) | Use for |
|---|---|---|
| List item placement | `Modifier.animateItem(placementSpec = folmeSpring(damping = 1f, response = 0.3f))` (`top.yukonga.miuix.kmp.anim.folmeSpring`) | Reorder, filter change, add/remove smooth placement; critically damped, no bounce |
| Drag offset settle / reorder return | `animateFloatAsState(dragOffset, animationSpec = folmeSpring(damping = 1f, response = 0.3f))` | Long-press drag card settle back to slot |
| Bottom bar slide in / out, bar restore | `folmeSpring(damping = 1f, response = 0.22f)` with `slideInVertically`/`slideOutVertically` `offsetY = { it }` | Floating bottom bar hide/show around pushed pages & Expansion |
| Pager fling / swipe settle | `PagerDefaults.flingBehavior(state = pagerState, snapAnimationSpec = PagerNavigationSpringSpec)` (`top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec`) | Horizontal tab swipe gestures |
| Pager programmatic tap | Instant `pagerState.scrollToPage(target)` via `snapTransitions = true` (or `pagerState.springAnimateToPage(target)`) | Bottom tab click switches directly without playing a long multi-page horizontal slide |
| Top-bar height restore on back-to-top | `AnimationState(heightOffset).animateTo(0f, folmeSpring(damping = 1f, response = 0.3f))` | Expanding collapsed `GlassTopAppBar` together with list return-to-top |
| Micro-interaction crossfade | `Crossfade(targetState = x, animationSpec = tween(200, easing = DecelerateEasing(1.5f)))` (or plain `tween(200)`) | One-line status swap (`后台更新中` ↔ `更新时间`), mean ↔ trade summary |
| Popup/dialog enter/exit | Keep composed with `show: Boolean`, use Miuix `DialogMotion.Default` / native `GlassIconDropdownMenu` motion | Never write custom popup corner tweens or wrap popups in `if (show)` |
| Ordinary page push/pop | `NavTransitions.MiuixDefault` (`NavDisplay` default) | Miuix native slide/depth transition (`commit` spring stiffness `300f` in rc08 `NavDriverSpec` — faster, ~500ms settle); don't override per-page with Material tween |
| Card-to-detail Expansion (一镜到底) | `NavTransitions.expansion(MiuixTheme.colorScheme.background)` (`motion = NavMotion.Default`) | `NavMotion.Default` settled programmatic curve is fixed 500ms for full clicks; interruptions & swipe gestures use position+velocity-continuous springs — never add extra custom timing curves |

## 2. Expansion (一镜到底) Container Transition — Full Recipe

Expands a source card/row directly into a full detail page within the same Activity and `NavDisplay` back stack. Open, system Back, and `LeftToRight` swipe-back share the same geometry.

### Dependencies & route definition

Needs module `top.yukonga.miuix.kmp:miuix-nav` (unsuffixed in KMP `commonMain`). Define typed routes with `NavKey` (serialized for state restoration):

```kotlin
import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavKey

@Serializable
sealed interface AppRoute : NavKey {
    @Serializable data object Main : AppRoute
    @Serializable data class ItemDetail(val itemId: Long) : AppRoute
    @Serializable data object Settings : AppRoute
}

// One single helper computes the destination route used by BOTH source binding and navigation
fun itemDetailRoute(itemId: Long): AppRoute = AppRoute.ItemDetail(itemId = itemId)
```

### `NavDisplay` host setup

Imports: `top.yukonga.miuix.kmp.nav.core.NavDisplay`, `top.yukonga.miuix.kmp.nav.core.rememberNavBackStack`, `top.yukonga.miuix.kmp.nav.transition.NavTransitions`, `top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection`.

```kotlin
val backStack = rememberNavBackStack<AppRoute>(AppRoute.Main)
fun navigateBack() { backStack.removeLastOrNull() }

val detailExpansion = NavTransitions.expansion(MiuixTheme.colorScheme.background)

NavDisplay(backStack = backStack, modifier = Modifier.fillMaxSize()) {
    entry<AppRoute.Main> {
        MainListScreen(onOpenItem = { id -> backStack.add(itemDetailRoute(id)) })
    }
    // Expansion destination:
    entry<AppRoute.ItemDetail>(
        transition = detailExpansion,
        swipeDismiss = NavSwipeDirection.LeftToRight,
    ) { route ->
        ItemDetailScreen(id = route.itemId, onBack = { navigateBack() })
    }
    // Ordinary settings/form subpages simply omit `transition` -> MiuixDefault natively:
    entry<AppRoute.Settings> { SettingsScreen(onBack = { navigateBack() }) }
}
```

`NavTransitions.expansion(containerColor = ...)` params on rc08:
- `containerColor`: pass opaque `MiuixTheme.colorScheme.background` matching the destination page background (never semi-transparent blur/scrim colors). If source/route is unavailable at navigation time, Miuix natively falls back to `MiuixDefault` — do not write your own fallback timers.
- `cornerRadius` (default `28.dp` here) is the transition preset's motion parameter; final moving-frame radius at settle is supplied by the host's corner-clip radius and settled page has no transition clip.
- `motion` defaults to `NavMotion.Default` — leave it alone (no extra `tween` or custom `Easing`).

### Source card binding (`Modifier.navTransitionSource`)

Import `top.yukonga.miuix.kmp.nav.transition.navTransitionSource` and place on the source `AppCard` modifier (outer modifier chain of the card, with its real corner radius):

```kotlin
val detailRoute = remember(item.id) { itemDetailRoute(item.id) } // identical instance/value used for click too

AppCard(
    modifier = Modifier
        .fillMaxWidth()
        .navTransitionSource(
            route = detailRoute,
            cornerRadius = 20.dp, // matches AppCard's 20.dp visual radius exactly
            containerColor = MiuixTheme.colorScheme.surfaceContainer, // opaque surface fill, read live from theme
            sourceKey = "home-list-item-${item.id}", // unique per ORIGIN list + item
        ),
    cornerRadius = 20.dp,
    onClick = { onOpenRoute(detailRoute) }, // pushes the exact same detailRoute into backStack
) { /* card content */ }
```

Production rules that make 一镜到底 feel seamless:
1. **Route equality (`equals`)**: `navTransitionSource.route` must equal the object pushed onto `backStack`. If route carries multiple fields (`ItemDetail(id, period, tab)`), construct it once via a single function and pass that same value to both `route =` and `backStack.add(...)`. Never use one Route with defaults in `navTransitionSource` and a different field set in `add`.
2. **Unique `sourceKey` per origin → destination**: when Home, Watchlist, Search results, and Favorites all open `ItemDetail(id)`, prefix keys per origin (`"home-item-${id}"`, `"watchlist-item-${id}"`, `"search-item-${id}"`). Never share `sourceKey` across simultaneously composed sibling cards.
3. **Match contour radius & fill to the exact visual source**:
   - Whole `20.dp` `AppCard` → `cornerRadius = 20.dp`, `containerColor = surfaceContainer`.
   - Inner event row inside a grouped day card (excluding dividers and group title) → bind `navTransitionSource` on the **inner clickable `BasicComponent`/row only**, with its real `12.dp` radius and `surfaceContainer` background — never on the parent Column that also holds dividers or other rows.
   - Small pill/circle entry (`现金` summary card, `今日盈亏` pill, `资产分析` button) → match its own visual radius (e.g. `18.dp`/`20.dp` card or pill radius), don't pretend a tiny pill is a 20dp full card.
   - Non-clickable rows: `onClick = null`, no `navTransitionSource`.
4. **Target host**: destination is a standard opaque `SecondaryPage` (or detail page with `background` containerColor and `GlassTopAppBar(progressiveBlur = true)`). Keep quote/price data above the fold stable; crossfade one-line loading hints (`tween(200)`) instead of inserting/removing rows mid-expansion. Keep chart height fixed in `Box(Modifier.height(200.dp))` even while loading/empty so the expanding card never resizes its body mid-flight.
5. **Gesture & state guards on source**:
   - In multi-select edit mode, tapping a card toggles selection and does **not** navigate (so Expansion only triggers on real opens).
   - Hide soft keyboard before pushing detail from search (`keyboardController?.hide()`).
   - Search overlay: collapse `searchExpanded = false` when entering detail so overlay isn't left mounted behind detail when popping back.
   - Navigation deep-link dedup: before pushing, if `backStack.lastOrNull()` already equals target route, don't push a duplicate (avoids duplicate `contentKey` conflicts in `miuix-nav`).
6. **Back from detail**: let `SecondaryPage` Back button / predictive back use native pop (`backStack.removeLastOrNull()`). Miuix Expansion handles reverse geometry natively; when source scrolled off-screen, Miuix falls back to centered shrink+fade — leave it alone.

### Bottom floating bar choreography during Expansion (production pattern)

The main tabs have a floating `GlassNavigationBar`; ordinary `MiuixDefault` pages keep it visible, while Expansion card destinations hide it so returning card geometry isn't covered:

```kotlin
// Pure state helper (testable in commonTest):
fun shouldShowFloatingTabBar(
    isMainRoute: Boolean,
    transitionRunning: Boolean,
    expansionNavigation: Boolean,
): Boolean = !expansionNavigation || (isMainRoute && !transitionRunning)

// Inside NavDisplay entry<AppRoute.Main>:
val topRoute = backStack.lastOrNull()
val transitionRunning = LocalNavTransitionScope.current.isRunning // import top.yukonga.miuix.kmp.nav.core.LocalNavTransitionScope
var expansionNavigation by remember { mutableStateOf(false) }
LaunchedEffect(topRoute, transitionRunning) {
    if (topRoute.isExpansionRoute()) expansionNavigation = true // true for Expansion routes; define helper on your routes
    if (!transitionRunning && topRoute == AppRoute.Main) expansionNavigation = false
}
val showNavigationBar = shouldShowFloatingTabBar(
    isMainRoute = topRoute == AppRoute.Main,
    transitionRunning = transitionRunning,
    expansionNavigation = expansionNavigation,
)

// In outer Scaffold bottomBar:
AnimatedVisibility(
    visible = showNavigationBar,
    enter = slideInVertically(animationSpec = folmeSpring(damping = 1f, response = 0.22f), initialOffsetY = { it }),
    exit = slideOutVertically(animationSpec = folmeSpring(damping = 1f, response = 0.22f), targetOffsetY = { it }),
) {
    FloatingTabBar(...)
}
```

Why this choreography works:
- Only Expansion routes set `expansionNavigation = true`; ordinary `MiuixDefault` subpages keep the bottom bar from bouncing unnecessarily.
- On return, `expansionNavigation` flips back to `false` only after `!transitionRunning` (Expansion fully finished) — so the returning card never flies over a reappearing bottom bar.
- Up/down motion uses `folmeSpring(damping = 1f, response = 0.22f)` rather than fixed delays. `slideOutVertically` `targetOffsetY = { it }` slides out by its full height cleanly.

## 3. Click & Press Feedback Specification (滑动 / 点击效果)

| Element | Feedback recipe | What to avoid |
|---|---|---|
| Clickable `AppCard` | `pressFeedbackType = PressFeedbackType.None` + `showIndication = true` (via `onClick != null`) — press tint/indication only, zero scale/sink | Material `scale(0.97f)` shrink on cards — distorts Expansion source bounds and feels wobbly |
| Non-clickable display `AppCard` | `onClick = null` → `showIndication = false` automatically | Giving static cards touch ripple that promises an action |
| `Button` / `TextButton` / `IconButton` | Miuix native `clickable` / Miuix indication; disabled handled by `enabled` (`disabledOnSecondaryVariant` tint) | Custom `Modifier.clickable` color blocks that don't handle press/release cancel |
| `GlassIconButton` / `GlassNavigationBar` / `GlassFloatingActionButton` | Native Miuix glass press, lift, and drag-pill physics — pass page `backdrop` and let component draw selection/press | Painting your own selection pill on top of native `GlassNavigationBar` item capsules |
| `GlassNavigationBar` with custom overlaid icons | Let `GlassNavigationBar` draw bar glass + native selected capsule; pass blank `ImageVector` placeholders as item `icon` (or draw only labels natively if not overlaying), and overlay only your custom icon graphics aligned to `Height`/`ContentPadding` — `GlassNavigationBar` still animates the pill natively on click and swipe | Replacing the glass bar with a static white Row + manual indicator tween |
| List reorder / filter change | `Modifier.animateItem(placementSpec = folmeSpring(damping = 1f, response = 0.3f))` on every keyed item in `LazyColumn` | Manual index-offset animation loops or keying items by position (`key = index`) which breaks placement animation & source identity |
| Inline value / badge swap | `Crossfade(tween(200))` inside a fixed-height row | Instant text replacement that changes line height and shifts cards below |

`GlassNavigationBar` with custom overlaid icons — exact alignment recipe (from production `FloatingTabBar`):

```kotlin
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.material.GlassCapsule

val tabLabels = listOf("首页", "指标", "自选") // substitute your tab labels
// Keep one empty ImageVector of IconSize (25dp viewport) so items have labels & capsules only:
val emptyIcon = remember {
    ImageVector.Builder("EmptyNavIcon", GlassNavigationBarDefaults.IconSize, GlassNavigationBarDefaults.IconSize, 25f, 25f).build()
}
Box(modifier = Modifier.fillMaxWidth()) {
    GlassNavigationBar(
        items = tabLabels.map { GlassNavigationItem(icon = emptyIcon, label = it) },
        selectedIndex = selected,
        onSelect = onSelected,
        backdrop = barBackdrop,
        shape = GlassCapsule(1f), // rc08: extension=1 -> pure circular ends; without this default shape() follows squircle extension
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .height(GlassNavigationBarDefaults.Height) // 54.dp
            .padding(horizontal = GlassNavigationBarDefaults.ContentPaddingHorizontal), // 8.dp
    ) {
        tabLabels.forEachIndexed { index, _ ->
            Column(
                modifier = Modifier.weight(1f).padding(top = GlassNavigationBarDefaults.ContentPaddingVertical), // 6.dp
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Your custom 25dp icon graphics + 11sp label (or draw label natively and only overlay custom icons)
            }
        }
    }
}
```

If you do **not** need custom-drawn icons, omit the overlay `Row` entirely and pass real `ImageVector` icons (`rememberSymbolPainter(...).toImageVector()` or cached ImageVectors) to `GlassNavigationItem(icon = ..., label = ...)` — `GlassNavigationBar` then handles icon + label rendering, font scale, and `toImageVector` sizes natively (rc08 `icon` parameter type is `ImageVector`).

## 4. Long-Press Drag Reorder (Spring, Whole-Card, No Drag Handle)

### Copy-ready `reorderGesture` modifier

```kotlin
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.anim.folmeSpring
import kotlin.math.abs

fun Modifier.reorderGesture(
    enabled: Boolean = true,
    thresholdDp: Float = 64f,
    onMove: (Int) -> Unit, // ±1 neighbor step callback
): Modifier {
    val currentOnMove by rememberUpdatedState(onMove)
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val animatedOffset by animateFloatAsState(dragOffset, animationSpec = folmeSpring(damping = 1f, response = 0.3f))
    val thresholdPx = with(LocalDensity.current) { thresholdDp.dp.toPx() }
    return this
        .graphicsLayer { translationY = if (dragging) dragOffset else animatedOffset }
        .pointerInput(enabled, thresholdPx) {
            if (!enabled) return@pointerInput
            detectDragGesturesAfterLongPress(
                onDragStart = { dragging = true; dragOffset = 0f },
                onDragEnd = { dragging = false; dragOffset = 0f },
                onDragCancel = { dragging = false; dragOffset = 0f },
                onDrag = { change, amount ->
                    change.consume()
                    dragOffset += amount.y
                    if (abs(dragOffset) >= thresholdPx) {
                        currentOnMove(if (dragOffset > 0f) 1 else -1)
                        dragOffset = 0f
                    }
                },
            )
        }
}
```

### How to attach to list items

```kotlin
items(items = visibleItems, key = { it.id }) { item ->
    val itemModifier = Modifier
        .animateItem(placementSpec = folmeSpring(damping = 1f, response = 0.3f)) // outermost on item
        .then(itemReorderModifier(enabled = canDrag) { delta -> onMove(item.id, delta) })
    AppCard(
        modifier = itemModifier.height(72.dp),
        // ... onClick = { if (editing) toggleSelect(item) else openDetail(item) }
    ) { /* row content */ }
}
```

Critical interaction rules:
- `pointerInput(enabled, thresholdPx)` cancels active gesture cleanly when `canDrag` flips false (leaving edit mode / filter change). `dragOffset` resets to `0f` on end/cancel so the spring (`animateFloatAsState`) animates the card back to its swapped slot.
- **Enable `canDrag` only when sorting a complete, unfiltered, manual-order list**: e.g. `canDrag = editing && filter == Filter.ALL && marketFilter == MarketFilter.ALL && sort == Sort.MANUAL`. Dragging a filtered subset and calling global `move(item, ±1)` swaps invisible neighbors in global order — never allow it.
- Keep `Modifier.animateItem` outside the drag graphics layer modifier chain so neighbor swaps animate at the same time as the dragged card moves.
- Dragging mode disables `PullToRefresh` (`onRefresh = null` while `editing`) and shows an explicit bottom hint (`"点击圆圈选择，长按卡片拖动排序。"` when `canDrag`, otherwise `"全部自选与默认顺序下支持长按拖动；筛选后可勾选批量移出。"`).

### Variant: dedicated draft order settings page (non-drag alternative & accessibility)

For a small fixed set of dashboard modules (3–6 cards), an independent draft-order secondary page is calmer than dragging on the live page:
- Keep draft list in `remember { mutableStateOf(initialOrder) }`; commit to storage **only** on `"保存"` click; `"取消"` discards draft.
- Items use `Modifier.animateItem(folmeSpring(damping = 1f, response = 0.3f))` (parameter overload accepting placement spec directly) + `reorderGesture(enabled = true)` (with a threshold matching compact row height ~64dp), plus explicit up/down `IconButton`s (or MoveUp/MoveDown actions) for accessibility.
- Fixed compact draft card height (`72.dp` each) so neighboring cards never jump in height during placement spring.

## 5. Bottom Tab `HorizontalPager` Motion & Progressive Warmup

### Pager parameters

Imports: `androidx.compose.foundation.pager.HorizontalPager`, `androidx.compose.foundation.pager.PagerDefaults`, `androidx.compose.foundation.pager.rememberPagerState`, `top.yukonga.miuix.kmp.utils.PagerDefaults` (use `androidx.compose.foundation.pager.PagerDefaults` for `flingBehavior`/`pageNestedScrollConnection`), `top.yukonga.miuix.kmp.utils.PagerInterceptionMode`, `top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec`, `top.yukonga.miuix.kmp.utils.pagerGestureOverride`, `top.yukonga.miuix.kmp.utils.springAnimateToPage`.

```kotlin
val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabCount })
val flingBehavior = PagerDefaults.flingBehavior(
    state = pagerState,
    snapAnimationSpec = PagerNavigationSpringSpec,
)
val nativeConnection = PagerDefaults.pageNestedScrollConnection(pagerState, Orientation.Horizontal)

HorizontalPager(
    state = pagerState,
    modifier = Modifier.fillMaxSize().pagerGestureOverride(
        pagerState = pagerState,
        flingBehavior = flingBehavior,
        mode = PagerInterceptionMode.Native,
    ),
    userScrollEnabled = true,
    pageNestedScrollConnection = nativeConnection,
    verticalAlignment = Alignment.Top,
    flingBehavior = flingBehavior,
    beyondViewportPageCount = beyondViewportPageCount,
) { page -> /* tab content */ }
```

### Progressive per-frame page warmup (fast cold start + smooth first tab switch)

Compose only current + 1 neighbor on the cold-start first frame, then precompose remaining pages **one page per frame** after first paint:

```kotlin
var beyondViewportPageCount by remember { mutableStateOf(1) }
LaunchedEffect(pagerState) {
    withFrameNanos { } // let first real frame draw first
    for (count in 2 until tabCount) {
        beyondViewportPageCount = count
        withFrameNanos { } // one page added per frame
    }
}
```

### Keep constraints of off-screen pages frozen (no height/layout jumps)

Hidden pages inside `HorizontalPager` can receive transient narrow/zero measurement constraints during transitions; freezing their last constraints keeps off-screen page layouts stable:

```kotlin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints

fun Modifier.keepConstraintsWhile(frozen: () -> Boolean): Modifier {
    var last: Constraints? = null
    return layout { measurable, constraints ->
        val held = last
        val used = if (held != null && frozen()) held else constraints.also { last = it }
        val placeable = measurable.measure(used)
        layout(constraints.constrainWidth(placeable.width), constraints.constrainHeight(placeable.height)) {
            placeable.placeRelative(0, 0)
        }
    }
}

// Inside HorizontalPager page lambda:
val hidden = remember(pagerState, page) {
    derivedStateOf { abs(page - pagerState.currentPage - pagerState.currentPageOffsetFraction) >= 1f }
}
Box(modifier = Modifier.keepConstraintsWhile { hidden.value }) { /* page host */ }
```

### Selection coordinator (`MainPagerState`) — instant click vs native gesture sync

```kotlin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.job

@Stable
class MainPagerState(
    private val pagerState: PagerState,
    private val coroutineScope: CoroutineScope,
    private val currentPage: () -> Int = { pagerState.currentPage },
) {
    var selectedPage by mutableIntStateOf(pagerState.currentPage)
        private set
    var isNavigating by mutableStateOf(false)
        private set
    var snapTransitions by mutableStateOf(true) // tab clicks snap directly; finger swipes still animate natively

    private var navJob: Job? = null

    fun animateToPage(targetIndex: Int) {
        if (targetIndex == selectedPage) return
        navJob?.cancel()
        selectedPage = targetIndex
        isNavigating = true
        navJob = coroutineScope.launch {
            val myJob = coroutineContext.job
            try {
                if (snapTransitions) pagerState.scrollToPage(targetIndex) else pagerState.springAnimateToPage(targetIndex)
            } finally {
                if (navJob == myJob) {
                    isNavigating = false
                    if (currentPage() != targetIndex) selectedPage = currentPage()
                }
            }
        }
    }

    fun syncPage() { // call from snapshotFlow { pagerState.currentPage } collect
        if (!isNavigating && selectedPage != currentPage()) selectedPage = currentPage()
    }
}
```
- Hoist each tab's `LazyListState` and `MiuixScrollBehavior` at the `HorizontalPager` owner (`rememberLazyListState()`), NOT inside each page's composable — then progressive page precomposition and tab switches never lose scroll position.
- Pass `isActive: Boolean = (selectedPage == pageIndex)` to pages so edit modes and overlays clean up when switching tabs.

## 6. Collapsing Top-Bar Action Animation & Return-to-Top Spring

### Right-side actions translate/fade by `collapsedFraction` (draw-phase only, zero per-frame recomposition)

```kotlin
val actionsHeight = remember { mutableIntStateOf(0) }
val actionsVisible = remember(scrollBehavior) { derivedStateOf { scrollBehavior.state.collapsedFraction < 0.99f } }

// Inside Box wrapping GlassTopAppBar:
if (actionsVisible.value) Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier
        .align(Alignment.TopEnd)
        .statusBarsPadding()
        .padding(end = 12.dp)
        .height(44.dp)
        .onSizeChanged { actionsHeight.intValue = it.height }
        .graphicsLayer {
            val collapsed = scrollBehavior.state.collapsedFraction.coerceIn(0f, 1f)
            translationY = -(TopAppBarDefaults.CollapsedHeight.toPx() + actionsHeight.intValue) / 2f * collapsed
            alpha = 1f - collapsed
        },
) { actions() }
```
- Math explanation: moving up by `(CollapsedHeight + actionHeight) / 2 * fraction` slides the right buttons up into the collapsing bar center position while fading them to 0; at `collapsedFraction >= 0.99f` the whole Row leaves composition so invisible buttons cannot intercept touches or still show when bar is collapsed.
- Subtitle inside `bottomContent` fades with `.graphicsLayer { alpha = 1f - scrollBehavior.state.collapsedFraction.coerceIn(0f, 1f) }` — no per-frame recomposition.
- Never force `verticalScroll` content to use `MiuixScrollBehavior` nestedScroll on two parents; only one scroll container owns `scrollBehavior.nestedScrollConnection` per page.

### Back-to-top / back-to-today: parallel list scroll + top-bar spring

When user taps the already-selected bottom tab (with `canReturnCurrent` true):

```kotlin
scope.launch {
    returningToTop = true
    try {
        coroutineScope {
            launch { activeListState.animateScrollToItem(0) }
            if (activeScrollBehavior.state.heightOffset < 0f) {
                launch {
                    AnimationState(activeScrollBehavior.state.heightOffset).animateTo(
                        0f,
                        animationSpec = folmeSpring(damping = 1f, response = 0.3f),
                    ) { activeScrollBehavior.state.heightOffset = value }
                }
            }
        }
    } finally {
        returningToTop = false
    }
}
```
- Show back-to-top affordance only when `activeListState?.canScrollBackward == true && (firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 0)` (and use `returningToTop` to suppress re-entry during the animation). On calendar/date-list pages, trigger `"回今日"` business callback (`backToToday()`) before scrolling so list content scrolls to today item.
- Guard against stale press jobs via `finally` so interrupted returns never leave `returningToTop` stuck `true`.

## 7. Pull-to-Refresh Motion & Single-Consumer Nested Scroll

Correct composition avoids double scroll-consumption and ugly reserved text space:

```kotlin
val pullToRefreshState = rememberPullToRefreshState()
val listContent: @Composable (Boolean) -> Unit = { removeRefreshTextSpace ->
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .then(if (removeRefreshTextSpace) Modifier.withoutRefreshTextSpace(pullToRefreshState) else Modifier)
            .nestedScroll(scrollBehavior.nestedScrollConnection), // ONLY the list owns the top bar nestedScroll
        contentPadding = listContentPadding, // includes top bar height + 12.dp top gap
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

if (onRefresh == null) {
    listContent(false)
} else {
    PullToRefresh(
        isRefreshing = isRefreshing, // true ONLY for user-initiated pull (not silent background sync)
        onRefresh = onRefresh,
        pullToRefreshState = pullToRefreshState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = refreshContentPadding, // top = padding.calculateTopPadding() so spinner aligns below top bar
        topAppBarScrollBehavior = null, // CRITICAL: list already drives scrollBehavior; avoid consuming twice
        refreshTexts = emptyList(), // no text strings under spinner
    ) {
        listContent(true)
    }
}
```

`withoutRefreshTextSpace` cancels the fixed **36.dp** empty text row Miuix `PullToRefresh` reserves even when `refreshTexts` is empty — **verified still present on Miuix `0.9.5-rc08`** (`circleSize + 36.dp` header height / 36dp text slot). Only offset during non-`Idle` states so idle list never shifts:

```kotlin
import androidx.compose.ui.layout.layout
import top.yukonga.miuix.kmp.basic.RefreshState
import top.yukonga.miuix.kmp.basic.PullToRefreshState

private fun Modifier.withoutRefreshTextSpace(state: PullToRefreshState) = layout { measurable, constraints ->
    val extra = if (state.refreshState == RefreshState.Idle) 0 else 36.dp.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(
            minHeight = constraints.minHeight + extra,
            maxHeight = if (constraints.maxHeight == Constraints.Infinity) Constraints.Infinity else constraints.maxHeight + extra,
        ),
    )
    layout(placeable.width, placeable.height - extra) {
        placeable.placeRelative(0, 0)
    }
}
```

Refresh state rules:
- Separate user pull indicator state from business loading state (`loading` used only for initial empty cache; `canScroll` for collapsing top bar uses `totalItemsCount == 0 || canScrollForward || canScrollBackward || manualRefreshing`).
- Skip automatic cold-start network refresh when cached data is fresh (e.g. all quotes within 60s freshness window) but still restore cached display immediately. Never show full-page skeletons over cached data.

## 8. Top-Bar Collapse Guards (Short Lists & Cold-Start First-Frame Race)

- `MiuixScrollBehavior(canScroll = { ... })`: gate `canScroll` so headers don't collapse when there is nothing to scroll (or list is empty and loading). Note Miuix `MiuixScrollBehavior` remembers internal behavior by `(state, canScroll, ...)` — wrap your `canScroll` lambda in `remember(listState, ...) { ... }` if it closes over non-constant objects to avoid recreating `ExitUntilCollapsedScrollBehavior` on unrelated recompositions.
- Short-content recovery (restores top bar to expanded `0f` only when list is genuinely short and at very top — list position does not jump):

```kotlin
LaunchedEffect(listState, scrollBehavior) {
    snapshotFlow {
        Triple(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, scrollBehavior.state.heightOffset)
    }.collect { (index, offset, heightOffset) ->
        val layoutInfo = listState.layoutInfo
        val visibleItems = layoutInfo.visibleItemsInfo
        val allItemsFullyVisible = layoutInfo.totalItemsCount == 0 ||
            (visibleItems.size == layoutInfo.totalItemsCount &&
                visibleItems.last().let { it.offset + it.size <= layoutInfo.viewportEndOffset })
        val atVeryTop = index == 0 && offset == 0 && allItemsFullyVisible
        if (heightOffset < 0f && atVeryTop) {
            scrollBehavior.state.heightOffset = 0f
        }
    }
}
```
Notice `heightOffset` itself is inside the `Triple` snapshot so collecting `heightOffset < 0` itself re-triggers the check (missing it in `snapshotFlow` causes stale checks that never fire).

- **Cold-start first-frame inset race guard**: on cold start where Compose is attached after a splash `setContentView`, first pass can measure `WindowInsets.statusBars.top` as `0`, producing a top bar measured 169px (status bar height) shorter than final; outer cached containers can reuse the list's first-pass `MeasureResult` for one frame and render the first card overlapping the subtitle for ~0.3–0.6s. Verified guard in production: wrap the backdrop/list content block with `if (WindowInsets.statusBars.getTop(LocalDensity.current) > 0) { ... }` so list is first composed when real status-bar inset is present (keep top bar `Scaffold` always composed), and read scaffold top padding lazily via a `PaddingValues` delegate (`deferredPageContentPadding`) so value changes propagate cleanly. On a `SecondaryPage` with `verticalScroll`, also reset `scrollBehavior.state.heightOffset = 0f` once via `SideEffect` `initializeExpanded` flag on entry.

## 9. Search Overlay Native Transition (`GlassSearchOverlay`)

Use on **one** main search page (typically Home) only:

```kotlin
// Top-bar host wrapper for MainPage / Scaffold alpha during search:
val searchBarAlpha = rememberGlassSearchBarAlpha(searchExpanded)
Scaffold(
    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = searchBarAlpha.value },
    ...
) { ... }

// Inside GlassTopAppBar:
contentModifier = Modifier.offset(x = (-10).dp)
    .glassSearchBarTransition(searchExpanded) { 1f }
```
Imports: `top.yukonga.miuix.kmp.glass.rememberGlassSearchBarAlpha`, `top.yukonga.miuix.kmp.glass.glassSearchBarTransition`, `top.yukonga.miuix.kmp.glass.GlassSearchOverlay`. Miuix `GlassSearchOverlay` runs a native ~400ms expansion morph and paints an opaque `surface` — never put it inside your page's `layerBackdrop` recording layer (host it in `MainPage` overlay/outer Box above page backdrop) and don't create per-page search alpha offscreen layers on all 5 tabs (keep `searchExpanded: Boolean? = null` default so non-search pages skip alpha graphicsLayer entirely). Back with IME open: observe `WindowInsets.ime` — first Android Back consumes IME hide, so sync `searchExpanded = false` when keyboard was visible and closes.

## 10. Reusable Micro-Effect: Text-Only Top/Bottom Fade in Scrollable Logs (更新日志上下渐变)

When a card (e.g. version update changelog dialog) has a long text list with fixed buttons at the bottom and wants text to fade smoothly into the card at top/bottom — **without covering buttons or graying background**:

Use an offscreen layer and `BlendMode.DstIn` on the **text layer only** (NOT a background-colored gradient overlay box):

```kotlin
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer

// Modifier order is FIXED: graphicsLayer(alpha/Offscreen) FIRST, drawWithContent SECOND.
Modifier
    .graphicsLayer {
        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
    }
    .drawWithContent {
        drawContent() // draws text pixels first
        val h = size.height
        if (h <= 0f) return@drawWithContent
        // Build brush with only transparent ends that still have more content in that direction
        val stops = mutableListOf<Pair<Float, Color>>()
        var top = 0f
        if (canScrollUp) {
            stops += 0f to Color.Transparent
            stops += (32.dp.toPx() / h).coerceIn(0.01f, 1f) to Color.Black
        } else {
            stops += 0f to Color.Black
        }
        if (canScrollDown) {
            stops += (1f - 56.dp.toPx() / h).coerceIn(stops.last().first, 0.99f) to Color.Black
            stops += 1f to Color.Transparent
        } else {
            stops += 1f to Color.Black
        }
        drawRect(
            brush = Brush.verticalGradient(colorStops = stops.toTypedArray(), startY = 0f, endY = h),
            blendMode = BlendMode.DstIn, // DstIn multiplies destination (text) alpha — button/card background outside this layer stays solid
        )
    }
```
Rules:
- `compositingStrategy = Offscreen` (or `graphicsLayer` alpha < 1f forced offscreen, prefer explicit `CompositingStrategy.Offscreen`) isolates destination alpha; `Color.Black` in `DstIn` means alpha = 1 (keep text fully opaque) — never use `MiuixTheme.colorScheme.surface` color values in `DstIn` expecting opacity.
- Compute `canScrollUp` / `canScrollDown` from `LazyListState`: `canScrollBackward` and `canScrollForward` (`firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0` for exact top); at top there is no top fade, at bottom there is no bottom fade, and short non-scrolling lists have **no** fade on either end.
- Put the buttons **outside** this `graphicsLayer`/`drawWithContent` modifier so they never fade or get blended.

## 11. Motion Anti-Patterns (All Observed & Fixed in Production)

1. Wrapping dialogs/menus in `if (show)` → kills Miuix exit morph, leaves ghost scrims or abrupt disappearance. Always `show = state` on a kept-composed node.
2. Custom `delay(400)` before resetting navigation flags → on slow cold starts the returning card overlaps bottom bar; use `LocalNavTransitionScope.isRunning` (`transitionRunning`) instead.
3. Adding custom `tween(500)` or slide animations on top of `NavTransitions.expansion` → double-motion jitter and handoff seams. Use `NavMotion.Default`.
4. Putting custom `graphicsLayer { alpha = ... }` on whole pages without need → forces extra offscreen layers, breaks Glass sampling, and hurts cold-start scroll smoothness. Restrict alpha/morph graphics layers to the elements actually animating.
5. Sharing one `LayerBackdrop` between two pages or between top bar and a menu placed inside the recording layer → `Recording currently in progress` crash or self-sampling feedback blur. One page one backdrop; menus/dialogs in `overlay` outside recording layer.
6. Animating layout-affecting padding per scroll frame (`Modifier.padding(top = ...)` reading `heightOffset` state directly) → full list remeasure/recomposition every frame. Read `heightOffset` inside `graphicsLayer`/`offset {}` lambdas or let `GlassTopAppBar` measure itself and feed `Scaffold` `padding` once.
