# 页面滑动与 Miuix 规范修复说明

日期：2026-12-29  
本次只修改 UI页面结构滚动Insets 和弹窗容器相关代码；支付识别离线 OCR分类与账户同步状态机与业务行为规则匹配本地数据存储钱迹 URL 提交逻辑全部保留未改动。

---

## 一修改前问题复现（先复现后改）

在独立 AVD 上把初始 320×640 小屏复现后，又在与小米 15 Ultra 相同的物理参数（`1440×3200``density=600`）下通过 `adb` 真实无障碍节点树测量复现：

- **首页/规则页/设置页上滑不动**：规则页预置 45 条规则后，连续 6 次向上滑动，第一条规则 `测试商户规则00` 的屏幕坐标始终为 `[95, 490, 985, 630]`，前后位移为 **0**（`moved: false`）。设置页连续上滑 8 次仍停留在「分类方式/同步按钮」附近，达不到底部「隐私承诺/清除数据」。
- **首页底部按钮被悬浮导航遮挡**：在 320×640 小屏下截图中，「手动记一笔」按钮上半部直接藏在底部悬浮胶囊导航栏后面。
- **确认面板小屏内容不可达**：在 320×640 小屏下打开手动记账确认面板，中间可滚动区域被挤到几乎不可见，备注/金额输入框完全不在屏幕可见节点树内（`uiautomator` 中 `EditText` 节点数为 0），用户看不到金额输入框；底部说明文字与系统手势导航线重叠。

---

## 二具体原因与对应修复

### 1. 三主页面完全滑不动（根因）

- **代码现状**：首页规则页设置页都创建了 `val scrollBehavior = MiuixScrollBehavior()` 并挂到各自 `LazyColumn` 的 `.nestedScroll(scrollBehavior.nestedScrollConnection)` 上，但页头用的是自定义 `CompactPageHeader`（普通 `Column`），从未把 `scrollBehavior` 传给任何 Miuix 顶栏。
- **Miuix RC07 源码证据**（本地 `C:\3.Personal\develop\miuix` `miuix-ui/.../basic/TopAppBar.kt`）：
  - `rememberTopAppBarState` 初始 `heightOffsetLimit = -Float.MAX_VALUE`。
  - `SmallTopAppBar` 在 `SideEffect` 里会把 `heightOffsetLimit` 钳制为 `0f`（`TopAppBar.kt:209`），但自定义 `Column` 页头不会执行这段逻辑。
  - `ExitUntilCollapsedScrollBehavior.nestedScrollConnection.onPreScroll`（`TopAppBar.kt:543-556`）对 `available.y < 0`（手指上滑）执行 `state.heightOffset += available.y`，由于下限是无穷小，坐标每次都改变并返回 `available.copy(x = 0f)`，**把 100% 纵向 pre-scroll 位移全部消费掉**，`LazyColumn` 收到 `Offset.Zero` 因此纹丝不动。
- **修复**：删除自定义 `CompactPageHeader`，三个主页面统一改用 Miuix 原生 `TopAppBar(title, largeTitle, subtitle, scrollBehavior, actions)`，把同一个 `scrollBehavior` 同时传给 `TopAppBar` 和本页唯一的 `LazyColumn`（`nestedScroll` 只挂一次，每页仅一个 `MiuixScrollBehavior`）。顶栏背景由 `TopAppBar` 自带延伸至状态栏，折叠/展开位移由它自己管理，消费完折叠位移后剩余滚动正常交给列表。

### 2. 底栏/Insets/多嵌套 Scaffold 问题

- **原因**：
  - `MainScreen` 原先外层套一个多余 `Scaffold`内层再套 `Scaffold`，内层 `Scaffold` 的 `innerPadding`（含悬浮导航高度）直接 `.padding(innerPadding)` 到 `HorizontalPager` 上，各页又盲写 `bottom = 96.dp` 固定底部留白，Insets 没有统一在列表 `contentPadding` 结算，导致小屏按钮被压或多余空隙。
  - `GlassNavigationBar` 传 `backdrop = null`，失去毛玻璃背景连续感；底部 `GlassBottomSheet` 内容没有处理 `navigationBars` 底部 inset，底部按钮/说明文字贴近或压到系统手势线。
  - 底部导航 `onSelect` 每次起新协程 `animateScrollToPage`（后续修改中也曾加过自写协调器，把程序动画第一帧误判成用户滑动打断而取消，已在模拟器测试中抓出并回退干净）。
- **修复**：
  - `MainScreen` 精简为**单一 `Scaffold`**，底部 `GlassNavigationBar` 放回标准 `bottomBar` 槽位；`HorizontalPager` 不套底栏 padding`overscrollEffect = null`，让背景与列表延伸到悬浮导航后方；把外壳 `innerPadding.calculateBottomPadding() + 12.dp` 作为 `bottomContentPadding` 传给各页的 `LazyColumn` 底部 `contentPadding`，保证最后一条与底部说明能完整滚到导航上方。
  - 页面背景 `Box` 统一用 `MiuixTheme.colorScheme.surface` 并作为 `layerBackdrop(shellBackdrop)` 录制层；**`GlassNavigationBar``GlassBottomSheet``OverlayDialog` 全部放在录制层之外的兄弟节点**，不把弹窗宿主放进自身 Backdrop。`backdrop` 在 `isRuntimeShaderSupported()`（`top.yukonga.miuix.kmp.material`）为真时传给悬浮导航，否则传 `null` 走组件自带不透明回退。
  - Tab 切换直接采用上游 Example `AppContent.kt` 标准写法：`GlassNavigationBar(selectedIndex = pagerState.currentPage, onSelect = { index -> scope.launch { pagerState.animateScrollToPage(index) } })`，由 Compose `PagerState` 自身 `MutateMutex` 取消旧滚动，无自写拦截逻辑；底部 `HorizontalPager` 共享同一选择状态，不压入任何路由。

### 3. 列表虚拟化与单滚动所有者

- **规则页**：原先 45 条规则通过 `filtered.forEach` 全部塞进一个 `Card`（对应 LazyColumn 的单个巨型 `item`），一次性组合全部行无 item key 隔离，长列表卡顿且无法有效回收。改为 `items(filtered, key = { it.id })` 每条规则独立 `Card` 虚拟化渲染；`SearchBar` 与 `SmallTitle` 各作为独立 `item`，底部按钮单独 `item`。
- **本地分类与账户维护页（`LocalDataManager`）**：原先外层 `Column.verticalScroll` 包着 `categories.forEach`/`accounts.forEach`（几百项时全量组合且列表项裸露在卡片外），还有盲写 `heightIn(max = 620.dp)`。改为上方固定 `TabRowWithContour` + 下方一个虚拟化 `LazyColumn`（表单 `item` 与各组 `GlassCard` 列表项共用一个滚动容器），最大高度改为屏幕高度比例 `screenHeightDp * 0.78f`，卡片全部换成 `GlassCard`（20.dp），底部 `navigationBarsPadding()` 避让手势条。
- **同步向导/同步预览弹窗**：外壳 `Column.verticalScroll` 保持单一滚动所有者并加 `.navigationBarsPadding().padding(bottom = 12.dp)`；`SyncWizardContent` 内的普通 `Card` 全部换成 `GlassCard`（`GlassBottomSheet` 内规范用 20.dp `GlassCard`），去掉与 `GlassBottomSheet` 自带 `12.dp` 横向 `InsideMargin` 叠加的内层重复水平 padding。
- **设置页普通卡片内下拉组件**：普通 `Card` 内的 `GlassDropdownPreference(backdrop = null)` 换成普通组件 `OverlayDropdownPreference`（同属 `BasicComponent` 偏好行视觉），间距一次设置。

### 4. 确认面板小屏/长分类/数字键盘/输入法问题

- **原因**：
  - `ConfirmPanelContent` 把分类网格账户列表多个输入框排在滚动区，而备注/金额排在分类网格**下面**——小屏时一打开面板只看到分类网格，必须往下面很小一截滚动区里盲滑才看得到金额备注；底部固定 4 行数字键盘在弹出系统输入法后与系统键盘叠两层，遮挡保存/备注/金额。
  - 悬浮确认面板宿主（`service/FloatingWindows.kt` 的 `ConfirmOverlayManager`）用固定 `heightIn(max = 760.dp)``Card` 自定义 `cornerRadius = 28.dp`硬编码遮罩色 `Color(0x66101018)`，外层只有 `navigationBarsPadding`，没有 `statusBarsPadding` 和 `imePadding`。
- **修复**：
  - 信息顺序调整（仅排版，不改任何状态与提交逻辑）：把**备注 + 金额卡片移到分类网格之前**，打开确认面板不用滚就立即可见金额与备注。
  - 结构改为单一外层 `Column`：
    1. 顶部固定的标题行（「忽略」`50.dp` 按钮 + 「关闭」`44.dp` `IconButton`），滚动中间内容时关闭/忽略始终常驻可达（最终实测中间滚动前后 `close0 == close1``save0 == save1` 坐标完全相等）。
    2. 中间一个 `Modifier.weight(1f, fill = false).verticalScroll(...)` 单一垂直滚动区，放类型页签OCR/冲突提示卡备注/金额卡分类网格与二级分类账户与账本/标签/时间卡占位按钮与底部说明；短内容自然收缩超高内容在中间区内滚动。
    3. 底部固定区域先放紧凑错误/提示文本（`maxLines = 2`），再放键盘区：正常时显示 4 行数字键盘（`保存` 用 `buttonColorsPrimary()`，数字/普通键显式 `buttonColors(color = MiuixTheme.colorScheme.secondaryVariant)`，全部 `minHeight = 50.dp`默认 `16.dp` 圆角）；当 `WindowInsets.ime.getBottom(density) > 0`（系统输入法弹出）时自动切换为一行等宽 `再记`（secondaryVariant）+ `保存`（primary）按钮，避免自定义键盘与系统键盘叠两层。
  - 外层容器加 `.imePadding().navigationBarsPadding().padding(bottom = 8.dp)`（先 `imePadding` 消费输入法覆盖的底部区域，再应用剩余导航栏 inset，Insets 不重复叠加）。
  - 悬浮窗宿主 `ConfirmOverlayManager` 去掉固定 `760.dp` 高度上限和 `28.dp` 圆角，改为外层 `Box` 提供有界 `statusBarsPadding()` 与 `12.dp` 水平边距，内层普通 `Card` 默认 `16.dp` 圆角；遮罩色改用 `MiuixTheme.colorScheme.windowDimming`；IME 由面板内部 `imePadding` 统一处理。`inGlassSheet` 为真时内部分组用 `GlassCard`（20.dp），为假时用普通 `Card`（16.dp）。
- **规则编辑弹窗（`RuleEditorFields`）**：7 个输入框放在上方 `weight(1f, fill = false).verticalScroll` 滚动列中，错误提示与「取消」「保存」（等宽 `weight(1f)`）固定在滚动区下方，配合 `OverlayDialog` 默认 `defaultWindowInsetsPadding = true` 自带的 `imePadding()`，输入法弹出时取消/保存按钮仍固定在键盘上方可达。

### 5. 按钮卡片图标按钮弹窗生命周期与动画规范修正

- **按钮**：全部使用 Miuix `Button` / `TextButton` / `IconButton`；普通按钮统一 `minHeight = 50.dp` 与默认 `cornerRadius = 16.dp`（RC07 `ButtonDefaults.MinHeight` 默认是 `40.dp`，故保留显式 `50.dp`）；主操作 `ButtonDefaults.buttonColorsPrimary()`，普通/数字操作 `buttonColors(color = secondaryVariant)`。图标按钮全部显式 `minWidth = 44.dp, minHeight = 44.dp`（RC07 `IconButtonDefaults` 默认只有 `40.dp`）。弹窗内确认/取消 `Row` 用 `Modifier.weight(1f)` 等宽排列`spacedBy(12.dp)`。
- **状态表达**：同步预览「应用同步」按钮在部分结果未获用户勾选确认时改为使用组件原生 `enabled = false` 禁用态（此前只是换灰色但还能点），符合「禁用状态使用组件已有状态」规范。
- **卡片与分组**：普通卡片统一 `Card`（默认 `16.dp` 圆角），外边距 `Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)` 只写一次；`SmallTitle` 放在卡片外紧邻卡片；`GlassBottomSheet` 内统一用 `GlassCard`（默认 `20.dp`，其内部还会根据 `LocalGlassSheetOpaqueCards` 自动在不支持 blur 时回退为不透明填充色）。
- **弹窗生命周期**：所有 `OverlayDialog` / `GlassBottomSheet` 均保持组合通过 `show: Boolean` 控制（全工程无 `if (show) Overlay*` 写法），确认面板 `presentedDraft`/`presentedRecord` 等展示状态延后到 `GlassBottomSheet(onDismissFinished = ...)` 且确认未重新打开时才清理，退出动画期间内容不闪空；详情弹窗 `detailRecord` 在 `onDismissFinished` 清理。
- **动画与减少动画**：不新增自写补间/缩放/时长动画；顶栏折叠用 Miuix `MiuixScrollBehavior` 自带弹簧底部弹窗与弹窗用 Miuix 自带 `SheetMotion.Glass`/`DialogMotion`Tab 切换用 `PagerState.animateScrollToPage`（自动遵循系统动画时长缩放）横向 Pager 设 `overscrollEffect = null`。
- **组件回退与主题**：全工程静态检查 **0 处 `androidx.compose.material` 导入**，颜色均来自 `MiuixTheme.colorScheme`文字均来自 `MiuixTheme.textStyles`；自定义 `CompactTabColors` 已移除，`TabRowWithContour` 直接用默认高度与默认 `TabRowColors`。

---

## 三修改的文件清单

| 文件 | 修改点（全部限 UI/滚动/Insets/弹窗容器） |
|---|---|
| `app/src/main/kotlin/com/qianjiassistant/app/ui/AppTheme.kt` | 删除自定义 `CompactPageHeader` 与自定义 `CompactTabColors`，保留集中管理的 `QianjiTheme` 色彩/字体 token 与紧凑行内边距 |
| `app/src/main/kotlin/com/qianjiassistant/app/ui/MainScreen.kt` | 单 `Scaffold` 外壳`GlassNavigationBar` 放标准 `bottomBar` 槽位并接真实 `shellBackdrop`（不支持 shader 回退 null）；`HorizontalPager` 去底 padding 设 `overscrollEffect = null`；弹窗放在 backdrop 录制层之外；底栏 Insets 作为 `bottomContentPadding` 下发给各列表；标准 `pagerState.currentPage` + `animateScrollToPage`；确认面板状态延至 `onDismissFinished` 清理 |
| `app/src/main/kotlin/com/qianjiassistant/app/ui/HomePage.kt` | 换 Miuix `TopAppBar` 并共享 `scrollBehavior`；单一 `LazyColumn` 一次 `nestedScroll`；`contentPadding` 结算顶/底 Insets；记录卡片长商户/长账户省略号与金额防重叠 |
| `app/src/main/kotlin/com/qianjiassistant/app/ui/RulesPage.kt` | 换 `TopAppBar` + 单 `LazyColumn` 共享 `scrollBehavior`；规则改为 `items(key = id)` 独立虚拟化卡片；`IconButton` ≥44dp 触控区并补 `tint`；规则编辑弹窗输入区单独滚动取消/保存固定等宽 |
| `app/src/main/kotlin/com/qianjiassistant/app/ui/SettingsPage.kt` | 换 `TopAppBar` + 单 `LazyColumn` 共享 `scrollBehavior`；普通 Card 内换 `OverlayDropdownPreference`；维护弹窗改单一 `LazyColumn` + 分组 `GlassCard` + 比例最大高度 + `navigationBarsPadding`；按钮间距与原生尺寸规范 |
| `app/src/main/kotlin/com/qianjiassistant/app/ui/SyncWizard.kt` | 弹窗内全部改 `GlassCard`（20.dp）；去掉重复水平外边距；「应用同步」使用原生 `enabled` 禁用状态表达 |
| `app/src/main/kotlin/com/qianjiassistant/app/ui/ConfirmPanel.kt` | 备注/金额提前；标题与关闭/忽略固定在外；中间单滚动区 `weight(1f, fill=false)`；外层 `imePadding`+`navigationBarsPadding`；IME 弹出时自动切紧凑「再记/保存」行；按钮 50dp/16dpprimary 与 `secondaryVariant`关闭 44dp；分组卡 `GlassCard`/`Card` 默认圆角与单次底部 12.dp |
| `app/src/main/kotlin/com/qianjiassistant/app/service/FloatingWindows.kt` | 仅改 `ConfirmOverlayManager` 的容器尺寸/Insets/圆角/遮罩色：去固定 `760.dp` 高默认 `Card` 圆角外层 `statusBarsPadding` + `12.dp` 边距主题 `windowDimming` 遮罩（`onSubmit`/`QianjiLauncher` 等业务回调原样未动） |

未改动的业务文件：`core/**`（含 `core/ocr``core/sync`解析规则提交队列模型）`ocr/PaddleOcrEngine.kt``data/LocalStore.kt``data/QianjiLauncher.kt``OcrCoordinator.kt``OcrCapture.kt``AutoSyncController.kt` 等全部保持原样。

---

## 四构建单元测试与静态检查结果

使用命令（由 AI 执行）：

```bash
JAVA_HOME="C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot" ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

- **结果**：`BUILD SUCCESSFUL`。
- **单元测试**：**34 项全部通过**（`testDebugUnitTest`：0 failures / 0 errors），OCR同步状态机规则去重URL 契约与提交队列测试均未受本次 UI 改动影响。
- **Lint**：`lintDebug` **0 errors**（23 条提示性 warning1 条 hint，均为既有的 KTX 写法建议依赖更新提示浮窗单例静态引用提示等，本次未引入新 lint error）。
- **权限**：`aapt dump permissions` 核实仍**无 `INTERNET`**（仅 `SYSTEM_ALERT_WINDOW` 与 `POST_NOTIFICATIONS`）。

### 最终交付 APK

- 路径：`C:\3.Personal\Bookkeeping\QianjiAssistant-1.0.0-debug.apk`（与 `app/build/outputs/apk/debug/app-debug.apk` 同哈希）
- 包内 ABI：仅 `arm64-v8a`（测试模拟器用的 x86_64 临时构建未混入交付包）
- 大小：`73,150,868` 字节（约 `69.74 MiB`）
- SHA-256：`1fca3a5a06bff7fa81ed0541077e791414cf01e5afdfa8ce0f73797f5cd5863e`

---

## 五独立模拟器实测验证结果（非用户真机）

测试环境：AI 自建专用临时 AVD，硬件参数在 `config.ini` 直接设为 `1440×3200``density=600`（与小米 15 Ultra 完全一致），安装**最终交付 APK**。测试期间绝未触碰机器上其他项目的 AVD 与 `emulator-5554`；测试结束后模拟器已关闭临时 AVD 已删除，`adb devices` 已清空。所有临时预置数据均在测试末尾 `pm clear` 清除。

| 场景（对应用户要求与手动清单编号） | 模拟器实测结果 | 证据截图（`docs/screenshots/ui-fix/`） |
|---|---|---|
| 1. 首页长记录列表滚到最后一项（U01） | **通过**：预置 50 条记录，滚动到底后最后一条（50 号商户）与底部说明完整可见，footer 底边 `2772` 高于悬浮导航文字顶 `3026`（胶囊顶更靠下），不被导航遮挡 | `ui_home_bottom_scrolled.png` |
| 2. 识别规则长列表滚动与搜索（U02） | **通过**：预置 30~45 条规则，规则第 29~45 条均可滚动显示，独立卡片虚拟化，底部「添加识别规则」按钮可滚到导航上方 | `ui_rules_bottom_scrolled.png` |
| 3. 设置页所有选项可到达（U03） | **通过**：连续滚动到底后「隐私承诺」「清除识别记录」「清除同步数据」完整可见（清除同步按钮底边 `2674` < 屏高 `3200`） | `ui_settings_bottom_scrolled.png` |
| 4. 同步页与同步预览滚到确认按钮（U04） | **通过**：同步向导「开始自动同步」按钮可见；并在模拟器开启无障碍后跑了完整自动同步端到端遍历，脚本自动走完支出→收入→账户进入 `PREVIEW(partial=false)`（暂存 65 分类、15 账户），同步预览弹窗滚动后「应用同步」「放弃结果」均可见可达 | `ui_sync_wizard_sheet.png`（另有预览页端到端通过记录） |
| 5. 确认面板小屏、长分类、数字键盘完整操作（U06） | **通过**：默认打开即见备注与金额输入框及完整数字键盘；中间区滚动后能看到账户图标、账户输入框、账本、标签、时间、报销/图片/优惠占位按钮与底部说明；底部键盘、「保存」「再记」及顶部标题和关闭 X 坐标在滚动前后完全一致（`save0==save1`、`close0==close1`）。在 1080×1920@480（360×640dp 小屏）下步进滑动亦滚到「账本（可空）」与「标签（可选）」且保存键常驻 | `ui_confirm_default.png`、`ui_confirm_scrolled_header_pinned.png` |
| 6. 顶栏/悬浮导航/弹窗不遮挡内容（U07） | **通过**：顶栏展开态标题底边 `437` < 首个分组标题顶 `567`；底栏列表底部 `contentPadding` 保证末项在悬浮导航上方；弹窗宿主在 backdrop 录制层之外 | `ui_home_top_light.png``ui_home_bottom_scrolled.png` |
| 7. 系统字体放大（1.3）后仍可滚动点击（U08） | **通过**：`font_scale=1.3` 下设置页仍能滚到「清除同步数据」按钮（坐标 `[823, 2572, 1261, 2678]`），确认面板备注与保存键均在屏幕内可见可点（保存底 `3024` < 屏高 `3200`） | 见实测坐标记录 |
| 8. 打开输入法后金额备注和保存可达（U09） | **通过**：点输入框弹出 Gboard 后，自定义数字键盘自动切换为一行「再记」「保存」并紧贴键盘上方（保存按钮底边 `2048` ≤ 键盘内容顶边 `mGivenContentInsets=2064`），输入框获得焦点可输入，备注与金额编辑不受遮挡 | `ui_confirm_with_ime.png` |
| 9. 返回切 Tab 与弹窗退出不卡死不丢数据（U10） | **通过**：连续点击底部 `首页→规则→设置→首页` 四次全部准确到达目标页（`[true, true, true, true]`）；规则编辑弹窗点返回退出后 `rules` 持久化仍为 15 条列表正常显示（数据未丢失）；确认弹窗返回关闭后回到首页不退出应用 | `ui_rule_editor_dialog.png` |
| 10. 浅色深色及非 Glass 回退布局正常（U11） | **浅色/深色通过**；弹窗与无 shader 分支传 `backdrop=null` 使用组件内置不透明填充，在弹窗实测中显示为不透明干净底色无重叠（所有截图中的底部弹窗均走的是 `backdrop=null` 不透明回退分支）。不支持运行时着色器的真机硬件分支仍建议真机确认一次 | `ui_home_top_light.png``ui_home_dark.png` |

---

## 六仍需真机确认的问题

以下项目按用户要求全部在 `docs/UI滚动与Miuix规范手动测试清单.md` 中标记为**「待真机验证」**（模拟器测试不能替代真机确认）：

1. 真微信/支付宝悬浮窗确认面板（`TYPE_ACCESSIBILITY_OVERLAY` 窗口）在小米 HyperOS 弹出系统输入法时的窗口 resize/insets 表现，以及支付保护/安全窗口下的可达性（容器已加 `imePadding` 与状态栏避让，但 HyperOS 支付保护限制外部悬浮窗时需按预期走通知/App 内面板）。
2. 不支持运行时着色器/硬件模糊（如较老 GPU 或非官方 ROM）的设备上 `GlassNavigationBar` 走 `backdrop=null` 分支时的视觉外观（代码已按上游 Example 分支处理，模拟器 API 36 支持 shader，未在物理无 shader 硬件上跑）。
3. 小米澎湃 OS 系统「减少动态效果/动画缩放」设置下的实际动画时长手感。
4. 本次模拟器为软件 GPU（`swiftshader_indirect`）渲染，真机 Miuix 滚动帧率与毛玻璃采样帧率需在小米 15 Ultra 上实际滑动感受确认。


---

## 七、用户小米 15 Ultra 真机补充实测记录（2026-12-30，AI 自动化驱动）

环境：用户本人手机（`25019PNF3C`，序列号 `a7692e6a`，屏幕 `1440×3200`，已解锁插 USB），安装最终交付 Debug APK。测试前完整备份 `qianji_assistant_store.xml`，测试后写回备份并**实测 SHA-256 与测试前完全一致**（`056bea46…4e71`，本地数据零污染）；所有临时修改的系统设置（息屏时间、插线常亮、字体缩放、无障碍启用列表、夜间模式）均已恢复原值，GKD、`❤️钱迹-自动记账` 与本助手三个无障碍服务已核实全部处于 Bound 状态。

AI 在真机上已实测通过的自动化项（注意：仍按规范在手动清单中标「待用户手动验证」，不替代用户亲手滑动确认）：

- 首页 50 条长记录滚到底：footer 底 `2787` < 底栏文字顶 `3043`，不被悬浮导航遮挡（截图 `docs/screenshots/phone-ui-verify/01-phone-home-bottom-scrolled.png`）。
- 规则页长列表滚到底部「添加识别规则」按钮可见；编辑弹窗取消/保存等宽可见。
- 设置页滚到底部「隐私承诺」「清除同步数据」可见（底 `2686` < 屏高 `3200`）。
- 同步向导弹窗按钮可见（底 `2934` < `3200`）。
- 确认面板默认即见备注与金额；中间滚动后关闭 X 与保存键坐标完全不变（`save` 前后均为 `[1148, 2949, 1260, 3024]`），账本字段可达。
- 输入法弹出（搜狗输入法小米版）：自动切紧凑「再记 / 保存」行，保存按钮底 `1824` < 键盘可触摸区域顶 `1933`（上方还有 109px 空隙，视觉上完整露在候选栏上方；`mGivenContentInsets` 在搜狗输入法下为 `1764`，含候选栏上内边距比实际触摸区顶偏高，因此另用 `touchable region` 顶边校验并截图人工核对无遮挡）。截图 `08b-phone-confirm-ime-light-verified.png`。
- 字体放大 1.3：设置页滚到底清除按钮可见；确认面板备注与保存可见。
- 连续切换底部 Tab（以顶部 `TopAppBar` 标题节点定位而非底部导航同名 label）：5 次切换全部准确到达目标页（`[True, True, True, True, True]`）。
- 深色模式下列表正常滚动。
- **真机自动遍历同步端到端（顺带补上了此前拔掉手机未完成的端到端测试）**：在模拟钱迹页启动一键自动遍历，脚本自动完成支出→收入→资产账户遍历，约 **82 秒** 自动进入 `PREVIEW`（`partial=false` 完整结果，暂存 65 个分类、15 个账户）；预览弹窗内「应用同步」「放弃结果」均滚到可见（截图 `12-phone-autosync-preview-sheet.png`），随后点「放弃结果」不写库，再恢复测试前完整偏好备份。
