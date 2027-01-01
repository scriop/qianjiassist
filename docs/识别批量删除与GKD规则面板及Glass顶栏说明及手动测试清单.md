# 识别记录批量勾选删除 + GKD 式规则组详情面板 + 原生 Glass 顶栏说明及手动测试清单

> 本轮按已确认的新设计方向落地（设计参考 `prototype/record-rule-manage/` 01–07 共 7 张新图）。颜色与文字一律使用 `MiuixTheme.colorScheme` / `MiuixTheme.textStyles` 与 Miuix RC08 组件默认行为，未使用 Material 3 组件、未新增依赖或权限、未改版本号/签名。

## 一、改动文件清单

### 新增
- `app/src/main/kotlin/com/qianjiassistant/app/ui/AppGlassBars.kt`
  - `MainTabGlassBar`（:73）：主页折叠淡出 Glass 顶栏包装。内部 `GlassTopAppBar`（`progressiveBlur = true`，`backdrop` 用各页自录 `tabBackdrop`，不传 `color`，内置 `actions` 槽留空保持右侧 0 宽度）。右上按钮放在外层叠放的 `CollapsingActionsRow`：随 `scrollBehavior.state.collapsedFraction` 上移并 `alpha = 1f - c` 淡出，`collapsedFraction >= 0.99f` 时不再组合。多选模式传 `centerTitleOverride` + `leadingSlot` 时 `expandable = false`、标题固定居中、右上 Row 不组合。
  - `SecondaryGlassTopBar`（:106）：二级页 Glass 顶栏（左上 `GlassIconButton` + `ChevronBackward` 圆形返回钮；可选右上折叠淡出按钮）。
  - `AppGlassSecondaryScaffold`（:144）：带页内自录 `pageBackdrop`（只挂内容 Box 包住 `LazyColumn`）的二级页骨架，供「规则试算」使用。
- `app/src/main/kotlin/com/qianjiassistant/app/ui/RuleGroupInfoSheet.kt`：GKD 式规则组详情底部面板 `RuleGroupInfoSheet` 与 `PendingGroupSheetAction`。
- `app/src/test/kotlin/com/qianjiassistant/app/RuleGroupAndRecordBatchTest.kt`：5 项纯 JVM 单测。

### 局部修改
- `core/rules/RuleGroupOps.kt`：新增纯函数 `renameGroupInList`（校验空名 / 40 字上限 / 其它组重名，保留 id/enabled/rules/列表位置）与 `clearGroupRulesInList`（只清目标组 `rules`）。
- `core/RecordPresentation.kt`：新增纯函数 `filterRecognitionRecords`（merchant/remark/categoryPath/accountName/bookName/source/金额显示与纯数字金额忽略大小写匹配）、`toggleSelectedId`、`toggleSelectAllIds`、`removeRecordsByIdsInList`。
- `data/LocalStore.kt`（仅局部新增方法与 import，公开旧签名全部保留）：
  - `renameRuleGroup`（:432）、`clearRuleGroupRules`（:439）：内存立即生效，复用上一轮的后台 JSON 序列化合并持久化队列，不在主线程拼全量 JSON。
  - `removeRecordsByIds`（:555）：锁内一次筛出目标、`filterNot` 更新 `_records`、一次 `persistRecords`；批量清理 `dedupTracker`（含 `target.dedupKey` 与 `Dedup.key(...)` 备用键）与 `orderNoTracker` 后统一各写一次 prefs；最后只调一次 `onLocalRecordsRemoved`，不循环调用 `removeRecord`。
- `ui/AppRoute.kt`：`RuleGroupDetail(val groupId: String, val initialFilter: Int = 0)`（默认 0 兼容原构造）。
- `ui/MainScreen.kt`（仅局部 2 处调用）：`RecognitionPage` 补传 `store = store`；`RuleGroupDetailPage` 传 `initialFilter = route.initialFilter`。外层 `shellBackdrop` 与底部 `GlassNavigationBar` 保持原样。
- `ui/HomePage.kt`、`ui/SettingsPage.kt`：顶栏换成 `MainTabGlassBar`，页内新建 `tabBackdrop` 并只挂在各自 `LazyColumn` 的 `Modifier.layerBackdrop(tabBackdrop)` 上；首页右上 `+` 改为 `GlassIconButton` 放入 `expandedActions`，设置无右上按钮。
- `ui/RulesPage.kt`：
  - 删除主页 `SearchBar`、全部/支出/收入胶囊与搜索结果分支、主页单条编辑 `itemEditor`。
  - 保留「导入 / 导出 JSON」「规则试算」按钮 Row 与原导入导出底部面板。
  - 顶栏换成 `MainTabGlassBar`（右上 `GlassIconButton` 为新建规则组 `+`），主列表挂 `.layerBackdrop(tabBackdrop)`。
  - 规则组按 `chunked(24)` 分块 `items` 懒加载（块 key `gchunk_<块首组id>`），每块一张 `Card`，行 `BasicComponent` 右侧只有 `Switch`（点击行只弹详情面板，点 Switch 只切开关）。
  - `RuleGroupInfoSheet` 通过 `onDismissFinished` 串联 `pendingAfterSheet`（防叠窗）：全部/支出/收入 → `AppRoute.RuleGroupDetail(groupId, 0/1/2)`；编辑 JSON → `AppRoute.RuleJsonEditor(groupId, "edit")`；改名 → 关闭动画结束后弹出改名 `GlassDialog`（`key(renameSession)` + `rememberRuleTextStateSync` 保证预填最新组名无残留，错误红字提示不关闭）；删除组 → 关闭动画结束后弹出删除确认 `GlassDialog`。面板底部 4 个同色 `onSurface` 线框图标按钮：Edit（铅笔）/ Document（文档）/ Export（导出，用顶层 launcher 写单组 `.json`）/ Delete（最右垃圾桶，统一颜色不标红）。「复制本组 JSON」后台格式化写剪贴板且面板保持打开。
- `ui/RuleGroupDetailPage.kt`（局部 Edit，保留分块懒加载与 `catLookup`）：
  - 删除旧 `RuleSecondaryScaffold` 与 `BackSmallIcon`（全项目已无引用）、旧「规则组设置」卡、复制/导出按钮与 launcher、底部「删除该规则组」行与旧组删除弹窗。
  - 改用 `SecondaryGlassTopBar` + 页内 `pageBackdrop`（挂在 `LazyColumn` 上）。上方固定本组搜索框与「全部/支出/收入」胶囊（`typeFilter` 初值取 `initialFilter.coerceIn(0, 2)`）；中间 `LazyColumn` 继续 `filtered` + `ruleChunks = filtered.chunked(24)` + `items` 懒加载，行右侧只有 `Switch`，点击行进 `RuleItemEditorHost`（单条编辑/删除在弹窗内完成）。
  - 底部固定「一键清空本组规则」`Button`（自带一次 `navigationBarsPadding()`，`enabled = g.rules.isNotEmpty()`），点击弹 `GlassDialog`（`title = "清空本组全部规则？"`、Normal「取消」/ Destructive「确认清空」→ `store.clearRuleGroupRules`）。组被清空后显示「本组暂无规则，可通过规则组详情面板「编辑本组 JSON」批量添加」，搜索/筛选无结果仍显示原文案。`group == null` 时显示提示卡且不显示底部清空按钮。
- `ui/RuleTesterPage.kt`：`RuleSecondaryScaffold` 换成 `AppGlassSecondaryScaffold`，业务 item 不变。
- `ui/RuleJsonEditorPage.kt`：两处 `SmallTopAppBar` 换成 `SecondaryGlassTopBar`（`expandable = false` 适配固定编辑器布局；「导入文件」按钮放入右上折叠淡出容器，外层 `pageBackdrop` 只挂内容层）。底部校验/保存按钮栏与 `imePadding` 未改。
- `ui/RecognitionPage.kt`：
  - 签名新增 `store: LocalStore`。普通态卡片右侧只有 `RecordStatusBadge`，无垃圾桶。
  - 右上 `GlassIconButton`：垃圾桶进入批量勾选（`selectionMode = true; selectedIds = emptySet()`，**初始 0 勾选**），放大镜打开 `GlassSearchOverlay`。
  - 多选模式：`centerTitleOverride = "已选择 X 项"` + 左上 `Close` 圆钮退出；筛选胶囊固定在列表上方，多选切筛选清空 `selectedIds`；多选时卡片点击或左侧 `Checkbox` 只切勾选（不打开详情/确认面板）；底部固定多选操作栏（「全选 / 取消全选」作用于当前 `filtered`、`已选择 X 项`、空选禁用的主色「删除」按钮），下方 `Spacer(bottomContentPadding)` 给悬浮底栏让位。
  - 批量删除 `GlassDialog`（常驻 `show: Boolean`）确认后调 `store.removeRecordsByIds`，退出多选并提示「已删除 N 条识别记录」。
  - 搜索：`GlassSearchOverlay`（IconPage 同款 `scrollMaterialThreshold` 重载）+ `glassSearchBarTransition` / `rememberGlassSearchBarAlpha` 过渡，搜索全部记录复用 `RecordCard`（无删除按钮），点结果先收起搜索并延迟 400ms 再回调 `onOpenRecord`（PENDING 走原确认面板，其余走 `RecordDetailDialog`）。

### 未触碰内容确认
同步悬浮窗与避让（`AutoSyncStopOverlay`、`SyncOverlayAvoidance`）、同步状态机与遍历（`AutoSyncController`/`AutoSyncMachine`/`QianjiSyncNav`）、确认面板 `ConfirmPanel.kt` UI、`RecordDetailDialog` 删除按钮结构、「关于」页法律/日志内容均未改动；上一轮 `chunked(24)` 懒加载与 `ItemIcon` 有限重试、后台规则持久化队列全部保留。

## 二、单元测试覆盖与自动验证结果

### 新增 `RuleGroupAndRecordBatchTest`（5 项）+ 上轮 `RuleCategoryLookupTest` 等全部保留
1. `renameGroupInList` 成功保留 `id`/`enabled`/规则数/位置；空名、纯空格、41 字超长、与其它组重名（含首尾空格差异）报错且原列表不变；与自身 trim 后同名允许成功。
2. `clearGroupRulesInList` 只清空目标组 `rules`，保留组名/id/开关与其它组；`activeRulesOf` 立即剔除该组规则。
3. `toggleSelectedId` / `toggleSelectAllIds`：初始空集全选得当前筛选集、已全选取消返回空集、部分勾选全选并入全部当前 id；`removeRecordsByIdsInList` 只删指定 id、空集合不删。
4. `filterRecognitionRecords`：忽略大小写命中商户英文/备注中文/分类/纯数字金额与 `-¥` 金额/账户名，空 query 返回全量且不改变顺序。
5. 路由兼容：`RuleGroupDetail("g1") == RuleGroupDetail("g1", 0)`，`("g1", 1) != ("g1", 0)`，`pushAppRouteOnce` 对相同 `initialFilter` 去重、不同 `initialFilter` 可分别推入。

### 执行结果（AI 已运行，未跑 `assembleDebug` 推升 Beta 号，未与 `assembleRelease` 混跑）
- `.\gradlew.bat testDebugUnitTest lintDebug --no-daemon` → **BUILD SUCCESSFUL**
  - 单元测试：**180 项，0 失败、0 错误、0 跳过**（原 175 项全过 + 新增 5 项）。
  - `lintDebug`：**0 Error、36 Warning**（全部为原有未改动文件的存量警告，新增 `barModifier` 命名提示已精准 `@SuppressLint` 清除）。
- `.\gradlew.bat compileDebugKotlin --no-daemon` → **BUILD SUCCESSFUL**（debug 源集编译通过）。
- `.\gradlew.bat assembleRelease --no-daemon --max-workers=1 -Dkotlin.compiler.execution.strategy=in-process` → **BUILD SUCCESSFUL**（`assembleRelease` 单独运行，持久化 `versionCode` 保持 46 未变，Beta 显示序号按项目规则重置为 0）。

### 模拟器冒烟验证（Release 包，已实测通过；真机清单仍为待验证）
已将本轮 `app-release.apk` 安装到本机模拟器 `emulator-5554`（未触碰用户手机），实测：
- 首页展开态左上大标题 + 右上玻璃 `+` 圆钮；上滑后右上 `+` 完全消失、小标题居中、顶栏下沿毛玻璃带真实虚化下方滚动的卡片文字，无自采样花屏。
- 识别记录多选进入为「已选择 0 项」且全部未勾选、删除禁用；点卡片勾选后顶部与底部计数同步为「已选择 1 项」、复选框变蓝勾且不弹详情；全选/取消全选切换正常；批量删除确认弹窗标题正确、取消不删、可正常退出多选。
- `GlassSearchOverlay` 正常展开弹键盘、显示全部记录提示与结果卡（无垃圾桶）。
- 规则主页无搜索/胶囊筛选、组卡右侧只有开关；点组卡弹出 GKD 面板（大标题、4 行入口、底部 4 个同色线框图标）；点「支出规则」进入二级页后胶囊初始选中「支出」，底部固定「一键清空本组规则」未被手势条遮挡，点击弹出「清空本组全部规则？」确认框且取消正常；「规则试算」Glass 顶栏正常。

## 三、手动真机测试清单（全部「待真机验证」）

> 反馈异常时请提供对应页面的浅色/深色截图（顶栏折叠态请录屏或连续截图），涉及删除/重命名持久化问题请同时附上杀进程重开后的截图。

1. **四个主页上滑模糊与折叠居中标题（重点）**
   - 前置条件：浅色和深色主题各测一轮。
   - 步骤：在「首页」「识别记录」「规则」「设置」四页分别看未滚动态；慢慢上滑列表；完全上滑后再往回滑到顶；快速连续上滑/下拉并切换底部页签。
   - 预期：未滚动时左上大标题、右上玻璃圆钮（首页 `+`、识别记录垃圾桶与放大镜、规则 `+`）正常；上滑时右上按钮上移渐隐、小标题滑到正中，顶栏下沿出现原生毛玻璃渐变模糊带（滚上来的文字在带里虚化）；完全上滑后小标题严格在屏幕正中、右上按钮完全消失、模糊带无硬切边、文字清晰不花屏；回滑到顶按钮淡入、大标题恢复；切页签无卡顿残影。
   - 需反馈：四页折叠完成态截图 + 上滑过程录屏。
2. **识别记录普通态与单条删除归属**
   - 步骤：查看识别记录列表卡右侧；点一笔「已提交/已忽略」记录，在详情弹窗点「删除记录」二次确认删除；再点一笔「待确认」记录。
   - 预期：列表卡右侧只有状态徽章无垃圾桶；非待确认详情弹窗内「删除记录」能正常二次确认删除；待确认记录点开仍走原确认面板（UI 未变）。
   - 需反馈：详情弹窗与待确认面板截图。
3. **识别记录批量勾选模式（默认不全选）**
   - 步骤：点右上垃圾桶 → 检查初始状态 → 手动点第 1、3 张卡 → 点「删除」先「取消」→ 再点「删除」「确认删除」→ 杀进程重启 App 核对。
   - 预期：进入后左上圆 `×`、居中「已选择 0 项」，所有复选框均未勾选，「删除」为灰色禁用 → 勾选后框与计数（「已选择 2 项」）同步 → 取消不删任何记录 → 确认后 2 条消失、自动退出多选回普通列表、Toast 提示条数 → 重启后已删记录不再出现。
   - 需反馈：刚进入 0 勾选态与底部确认弹窗截图、重启后列表截图。
4. **全选与取消全选按钮**
   - 步骤：「全部」下进多选点「全选」再点「取消全选」；切到「待确认」点「全选」并删除确认；多选下勾 1 条后切筛选到「已提交」；最后点左上 `×`。
   - 预期：全选后全勾且文案变「取消全选」，再点全取消且删除禁用 → 在「待确认」全选只删待确认项、已提交记录完好 → 手动勾选后切筛选勾选被清空（计数归 0）→ 左上 `×` 退出多选、复选框消失。
   - 需反馈：「待确认」筛选全选后的列表与底部栏截图。
5. **识别记录搜索（Icon 页动画）**
   - 步骤：点右上放大镜 → 输入关键词 → 点某条结果（分别测命中待确认与非待确认记录）→ 再次展开搜索后按系统返回手势。
   - 预期：顶栏弹簧过渡展开搜索胶囊与「取消」并自动弹键盘，原页淡出 → 结果卡右侧只有状态徽章 → 点结果后搜索层先收起、随后打开确认面板或详情弹窗（无叠层）→ 返回手势优先收起搜索回到原列表位置。
   - 需反馈：搜索结果页截图 + 点击结果后首帧录屏。
6. **规则主页与 GKD 式详情面板**
   - 步骤：进入「规则」主页查看布局 → 点任意组卡片非开关区域 → 点面板「复制本组 JSON」后到备忘录粘贴。
   - 预期：主页无搜索框、无「全部/支出/收入」胶囊、组卡右侧只有开关 → 底部滑出面板：左大标题组名+元信息、四行入口卡（全部/支出/收入规则/复制本组 JSON）、底部一排 4 个同色深灰线框图标（铅笔/文档/导出/最右垃圾桶，无提前标红）→ 粘贴的 JSON 完整格式正确。
   - 需反馈：规则主页浅色/深色截图 + 面板弹出态截图。
7. **面板四个底部图标与防叠窗**
   - 步骤：分别测铅笔、文档、导出、最右垃圾桶。
   - 预期：铅笔先收面板再滑出改名弹窗（预填当前组名），空名/超 40 字/与其它组重名红字报错不关窗，新名保存后主页更新且重启保持，关掉重开预填最新名；文档收面板后进编辑 JSON 页且为最新内容；导出弹系统保存器、保存的 `.json` 可重新导入；垃圾桶先收面板再弹删除确认（不叠在面板上），取消不删、确认后组消失且不再参与规则匹配。
   - 需反馈：改名报错截图 + 改名前后主页对比 + 导出文件导入回读截图。
8. **详情面板三个规则入口**
   - 步骤：分别从面板点「全部规则 ›」「支出规则 ›」「收入规则 ›」。
   - 预期：面板收起后进入同一个具体规则列表二级页，胶囊初始分别选中「全部」「支出」「收入」，列表计数与面板对应条数一致（默认「全部」含单条停用项）。
   - 需反馈：三个入口进入后顶部胶囊与标题数量截图。
9. **具体规则列表二级页（骨架/单条编辑/固定一键清空）**
   - 步骤：检查顶栏与上滑折叠 → 用搜索框与胶囊筛选 → 点规则行进单条编辑并试「删除此规则」→ 在很长（上千条）与很短（几条）的组里看底部按钮 → 点「一键清空本组规则」先取消再确认 → 杀进程重开 → 再经「编辑本组 JSON」加一条规则。
   - 预期：圆形玻璃返回钮 + 组名大标题、上滑模糊与居中正常、返回正确 → 搜索/筛选只过滤本组 → 行右侧只有开关（有分类图标无垃圾桶），单条编辑弹窗内「删除此规则」可用 → 底部「一键清空本组规则」常驻不滚走且不被手势条挡住，组为空时禁用灰色 → 取消不变；确认后组规则清空、显示「本组暂无规则，可通过规则组详情面板「编辑本组 JSON」批量添加」、组名与组开关保留，重启后仍为空 → 通过 JSON 加回规则后正常显示。
   - 需反馈：底部按钮在短/长列表截图 + 清空确认弹窗截图 + 清空后空态截图。
10. **规则 JSON 编辑与规则试算二级页顶栏**
    - 步骤：进入「编辑本组 JSON」（含新建/编辑两种模式）和「规则试算」页，上滑或查看顶栏，测试编辑器「格式化」「校验」「保存并应用」和试算输入/结果，再返回。
    - 预期：两页均为统一圆形玻璃返回钮 + Glass 顶栏；JSON 编辑器右上「导入文件」正常打开文件选择器；底部按钮栏与键盘避让不受顶栏影响；返回路由正确。
    - 需反馈：两页顶栏与底部按钮栏截图。
11. **大组性能不回退**
    - 步骤：在上千条规则组里从详情面板进入列表，测进入速度、快速上下滑动、连续拨动 10 个开关后等 2 秒杀进程重开。
    - 预期：依然秒开顺滑、图标稳定不闪回、开关重启后状态与最后操作一致；新增底部固定栏与毛玻璃顶栏后无明显掉帧。
    - 需反馈：如卡顿请录屏并说明是否开启省电模式或系统字体超大。
