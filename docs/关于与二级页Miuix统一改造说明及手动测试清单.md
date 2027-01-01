# 关于主页及全部二级页面 Miuix 规范统一改造说明与手动测试清单

## 1. 改动文件列表

本轮仅改「关于」入口下的页面与其路由挂载，不改检查更新、版本读取、隐私承诺文本和 Debug 样本业务逻辑：
- **修改 `app/src/main/kotlin/com/qianjiassistant/app/ui/SettingsAboutPages.kt`**（局部替换 imports 与页面实现，保留 `internal fun appVersionName` 签名不变供 `MainScreen` 使用）：
  - 新增 `private fun AboutGlassScaffold(...)` 统一骨架，关于下全部页面不再调用 `SettingsDetailScaffold`。
  - `AboutPage`：紧凑非展开 Glass 顶栏（`expandable = false`），Preference 行全部去掉 `CompactRowMargin` 恢复 Miuix 默认 `16.dp` 内边距与最小 56dp 行高，卡内无手画分割线；版本与更新下方 Gitee 说明文字移至卡外并与 `SmallTitle` 水平 28dp 对齐；Debug-only「本地诊断」中的清除样本按钮改为 `ArrowPreference`（红字标题、默认行高，点击仍调用原 `OcrCoordinator.clearSavedDebugSamples` 与 `emitMessage`）。
  - `CurrentVersionLogPage`：展开式 Glass 顶栏，删掉顶部版本 `BasicComponent` 卡和下方 4 张碎卡；改为外置 `SmallTitle("v$versionName · $date")` + **一张**主卡（`horizontal = 18.dp, vertical = 14.dp` 内边距，加粗 `title3` 分组标题 + 单 `Text` 的 `"· $itemText"`、`lineHeight = 21.sp`），保留 IO 读取 `current.md` 与 `ReleaseNotesParser`，含加载中/空内容兜底卡。
  - `AboutDocPage`：法律三页共用 `LegalDocPageContent`（外置 `SmallTitle` 条款标题 + 单卡正文 + `SelectionContainer` 长按复制，`lineHeight = 21.sp`），删除重复的同名 `SmallTitle(text = title)`；「识别与接口说明」改为统一 4 组外置 `SmallTitle` + 等内边距卡；「开放源代码许可」改为单卡 5 行可点 `ArrowPreference`（默认内边距与原生 `›`），点击跳转独立的许可证原文页，彻底移除原地 `if` 插入长文本和两组重复列表，删除死代码 `plainDocText`、`THIRD_PARTY_LIBS`、`LICENSE_FILES` 等并清理无用 imports。
  - 新增 `LicenseDetailPage(licenseKey: String, onBack: () -> Unit)`：独立许可证原文详情页（等宽 `Monospace` 12sp / 行高 18sp、`SelectionContainer` 支持复制、整页由外层唯一 `LazyColumn` 滚动，`produceState` 在 `Dispatchers.IO` 一次性读取 assets；未知 key 显示「未找到对应许可证」与返回按钮不闪退）。
- **新增 `app/src/main/kotlin/com/qianjiassistant/app/core/AboutDocFormat.kt`**：纯 Kotlin `parseLegalBlocks(raw)`，按空行切段，编号条款拆为「`1. 标题` + 正文」，首段引言归「概述」，后续未匹配段落归「补充说明」，不丢正文文字（`AboutLegalContent.kt` 原文字符串一字未改）。
- **新增 `app/src/main/assets/licenses/Apache-2.0.txt`**：复制自本地 `C:\3.Personal\develop\miuix\LICENSE`（标准 Apache License 2.0 全文 202 行，Miuix 与 Jetpack Compose / AndroidX 两行共用）。其余 ONNX / PaddleOCR / RapidOCR 沿用 `assets/ocr/licenses/` 下已有真实许可证文件，一一对应不张冠李戴。
- **新增路由与挂载（局部 `Edit`）**：
  - `AppRoute.kt`：新增 `@Serializable data class LicenseDetail(val licenseKey: String) : AppRoute`。
  - `MainScreen.kt`：仅新增 `entry<AppRoute.LicenseDetail>`（包在现有 `DetailRouteBackdrop` 中）并给 `AboutDocPage` 调用补传 `onOpenSection = onOpenSection`。`DetailRouteBackdrop`、其它 entry 与弹窗状态未动。
- **新增测试 `app/src/test/kotlin/com/qianjiassistant/app/AboutDocFormatTest.kt`**：纯 JVM JUnit4。
- 未改：`SettingsDetailPages.kt` 的 `SettingsDetailScaffold` 与 `BackNavigationIcon`（其它设置二级页继续原样使用）、同步悬浮窗/状态机、`ConfirmPanel.kt`、`RulesPage.kt`（规则并发成果）、`current.md`。

## 2. 统一骨架与 Miuix 核对依据

- **顶栏**：本地 `GlassTopAppBar.kt` 的 `isContentScrolled: Boolean` 重载（参数名经源码核对：`title`、`isContentScrolled`、`largeTitle`、`expandable`、`backdrop`、`scrollBehavior`、`progressiveBlur`、`navigationIcon`、`actions`）。关于主页 `expandable = false`（紧凑居中标题），其余关于下页面均 `expandable = true`（大标题随滚动原生折叠）。
- **返回按钮**：`GlassIconButton(onClick = onBack) { Icon(imageVector = MiuixIcons.Symbol.ChevronBackward.toImageVector(), contentDescription = "返回", tint = MiuixTheme.colorScheme.onSurface) }`，不传 `size`/`fill`/`stroke`/`material`（继承 `LocalGlassHeaderContext` 的 44dp 尺寸与形状）。
  - **关于玻璃圆钮出现的时机（RC08 原生行为实测说明）**：在本地 `GlassIconButton.kt:161,195` 中，按钮材质层 `alpha` 取自 `headerContext.materialProgress`，而 `GlassTopAppBar` 的 `materialProgress` 在列表未滚动（`isContentScrolled == false`）时为 `0`，一旦列表向下滚动（`canScrollBackward = true`）玻璃材质与圆形描边/底衬即平滑淡入。已在模拟器实测：页面静止在最顶部时显示干净折线箭头，向下滚动后立即浮现圆形玻璃按钮，顶栏同时出现渐进毛玻璃模糊，无自采样闪烁。此行为由规范指定的原生组件与参数组合决定，未加自定义动画或底色覆盖。
- **防自采样 Backdrop**：骨架内部自建 `pageBackdrop = rememberLayerBackdrop(backgroundColor = surface)` 并**只挂在 `Scaffold` 内容槽的内容 `Box` 上**（`.layerBackdrop(pageBackdrop)`），顶栏在 `topBar` 槽只采样 `pageBackdrop`，绝不传 `MainScreen` 的 `shellBackdrop`，不修改 `DetailRouteBackdrop`。
- **Insets 与滚动**：`Scaffold(contentWindowInsets = WindowInsets(0,0,0,0))`；`LazyColumn` 无 `spacedBy`、无 `Modifier.navigationBarsPadding()`（不硬裁滚动区），`nestedScroll(scrollBehavior.nestedScrollConnection)` 只挂一次；`contentPadding = PaddingValues(top = paddingValues.calculateTopPadding() + 4.dp, bottom = navBottom + 16.dp)`（`navBottom` 取 `WindowInsets.navigationBars`）。
- **卡片与标题**：`SmallTitle` 全部默认参数放在 `Card` 前（默认水平 28dp 内边距正好对齐「卡片 12dp + 内部 16dp」的左边缘）；Preference 行不传 `insideMargin`；文本卡统一由 `Card(insideMargin = ...)` 提供内边距，内部不再叠 `padding` 造成双倍留白。

## 3. 单元测试、lint 与构建结果

- `./gradlew.bat testDebugUnitTest lintDebug --no-daemon`：**BUILD SUCCESSFUL**；JUnit 共 **172 项测试通过（0 失败、0 错误）**（含新增 `AboutDocFormatTest` 2 项：用户协议 7 条、免责声明 6 条、隐私政策 4 条逐字覆盖校验与序号连续递增、异常空/无编号/无冒号输入不丢字；既有规则/合并/更新测试全部保留并通过）；`lintDebug` **0 Error、36 Warning**（与基线持平，均为项目既有常规提示）。
- `./gradlew.bat assembleRelease --no-daemon --max-workers=1 -Dkotlin.compiler.execution.strategy=in-process`（单独执行，未与 Debug 混跑）：**BUILD SUCCESSFUL**，产物 `app/build/outputs/apk/release/app-release.apk`。

## 4. 模拟器已实测记录（`emulator-5554`，Release 包）

已在模拟器浅/深色下截图核对：关于主页行高恢复饱满、`SmallTitle` 与卡内文字左对齐、Gitee 说明与 `SmallTitle` 对齐；当前版本日志为外置版本日期小标题 + 单张主卡（无 `**`/`<!--` 残留、无蓝色圆点错位、长句换行自然）；隐私政策为「概述 + 1..4 编号小标题与独立卡片」，无重复顶栏同名标题，滚动时大标题收起、顶栏渐进模糊干净无叠影；开放源代码许可只有一张 5 行可点卡（标题完整无省略号），逐个点开进入独立许可证原文页（ONNX 显示 MIT 全文、Miuix 显示 Apache 2.0 标准全文，等宽字体完整显示、整页滚动），返回后正确回到许可证列表且列表位置不乱。模拟器深色模式已恢复。

## 5. 手动真机测试清单（全部「待真机验证」）

1. **返回按钮与顶栏一致性**
   - 前置：手机安装含本改动的包（注意尚未自动覆盖安装到手机，如需由 AI 装包请告知）。步骤：依次进入「设置 → 关于本软件」，再逐个打开「当前版本日志」「用户协议」「免责声明」「隐私政策」「识别与接口说明」「开放源代码许可」。浅色、深色各走一遍。预期：顶栏为 Miuix `GlassTopAppBar` 非扁 `SmallTopAppBar`；左上为原生 `GlassIconButton` + `ChevronBackward`（按规范未传自定义尺寸/底色；在 RC08 原生机制下，页面位于最顶未滚动时显示折线箭头，向下滚动列表后圆形玻璃底衬与模糊材质淡入——请重点反馈你是否接受这种原生行为，还是希望首屏未滚动时就常驻玻璃圆底，若需常驻可用非顶栏 context 的圆底实现）；点返回或侧滑返回正确回上一级无残影；关于主页顶栏紧凑居中，其余页大标题向下滚动平滑收起。反馈：静止态与滚动态顶栏截图各一组（浅/深色）。
2. **关于主页行高与布局**
   - 前置：关于主页。步骤：查看三组卡与 Gitee 说明，并下拉到底。预期：行恢复 Miuix 默认最小 56dp 行高不再扁窄；`SmallTitle` 与卡片内文字左边缘对齐；Gitee 说明文字与 `SmallTitle` 对齐且间距不重叠；最后一行「隐私政策」在手势条上方完整可见；「检查更新」状态切换、「当前版本日志」右侧 `v版本号 + ›`、`自动检查更新` 开关、Debug「本地诊断」的「清除已保存的 OCR 调试样本」整行点击均按原逻辑工作。反馈：浅色与深色关于页截图。
3. **当前版本日志版式**
   - 前置：关于页点「当前版本日志」。步骤：从头滑到底。预期：只有一个主卡片，卡片上方外置 `v版本号 · 日期` 小标题；「新增 / 优化 / 修复 / 其他」加粗醒目，条目以 `· ` 开头且长句换行基线对齐，无蓝色圆点错位、无 `**` 或 `<!-- -->` 残留；底部最后一条不被手势条挡住。反馈：首屏与底部截图。
4. **法律三页分组排版**
   - 前置：关于页分别进入「用户协议」「免责声明」「隐私政策」。步骤：查看首屏与滑到底，长按正文复制一段。预期：顶栏下无同名重复 `SmallTitle`；首段「概述」卡，随后编号小标题 + 独立卡片；`lineHeight = 21.sp` 行距舒适、无多余空行、无卡片外截断；支持长按选中复制；底部不被手势条遮挡，条款文字与改前逐字一致。反馈：首屏截图与滑到底截图。
5. **识别与接口说明**
   - 前置：关于页点「识别与接口说明」。步骤：查看四项。预期：「识别范围」「本地离线 OCR」「同步与自动化边界」「钱迹接口与图标权利」四个外置 `SmallTitle` 各配一张等内边距正文卡，字体行距与法律页一致，无双重内边距或大块空白。反馈：首屏截图。
6. **开放源代码许可与许可证详情**
   - 前置：关于页点「开放源代码许可」。步骤：查看列表 → 逐个点开 5 行 → 返回列表 → 在列表滚一点后点另一项再返回。预期：只有一张 5 行卡，每行为组件名 + 许可证类型 + 原生箭头、标题无省略号；独立「许可证原文」页显示对应许可证真实全文（Miuix 与 Compose 为 Apache 2.0 标准全文、ONNX 为 MIT、PaddleOCR 与 RapidOCR 各自 Apache 2.0），等宽字体清晰、整页平滑滚动、底部有权利归属说明、支持长按复制；返回不原地插长卡、列表位置不乱跳。反馈：列表截图与 ONNX / Miuix 两个详情页截图。
