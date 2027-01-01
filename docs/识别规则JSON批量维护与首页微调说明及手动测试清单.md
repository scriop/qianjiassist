# 识别规则 JSON 批量维护（规则组化）与首页副标题精简说明及手动测试清单

## 1. 改动文件列表

### 新建文件
- `app/src/main/kotlin/com/qianjiassistant/app/core/rules/RuleJsonLogic.kt`：JSON Schema 解析与校验（单组 / 整包识别、`schemaVersion`、`BillType` 字符串或 0/1 兼容、长度与条数上限、类型与本地分类冲突阻断、组内去重阻断、空组/分类未同步/跨组重复/不支持字段警告）、白名单键序 2 空格手工拼接导出（`JSONObject.quote` 安全转义，不依赖 `JSONObject` 内部键序）。
- `app/src/main/kotlin/com/qianjiassistant/app/core/rules/RuleGroupOps.kt`：`activeRulesOf`、`allRulesFlatOf`、`groupSummary`、`MERGE_APPEND` / `REPLACE_SAME_NAME` 纯合并（保留原组 `id` 与列表位置、保留匹配原规则 `id` 与 `tags`）、单条唯一性写入、记录存为规则去重写入（`UPDATED_EXISTING` / `ADDED`）、`parseRecordCategoryPath`、`matchRuleCandidates`（与 `RuleMatcher` 相同匹配条件、长度降序 + 原顺序升序）、预置词库模板分组生成。
- `app/src/main/kotlin/com/qianjiassistant/app/ui/RuleFileIo.kt`：SAF 读取（2MB 上限流式截断）与写出（IO 协程）。
- `app/src/main/kotlin/com/qianjiassistant/app/ui/RuleGroupDetailPage.kt`：规则组二级页（含 `RuleSecondaryScaffold` 共享紧凑 `SmallTopAppBar` 骨架、复制/导出 JSON、组内全部规则含停用单条、缺失分类提示不隐藏、删除组二次确认）。
- `app/src/main/kotlin/com/qianjiassistant/app/ui/RuleJsonEditorPage.kt`：新建 / 编辑本组 / 导入三模式 JSON 编辑器（`rememberTextFieldState` 多行等宽 `TextField`、防抖 300ms 在 `Dispatchers.Default` 校验、格式化失败保留原文、示例模板含按我的分类生成预置词库、`BackHandler` 未保存确认、导入预览与落库）。
- `app/src/main/kotlin/com/qianjiassistant/app/ui/RuleTesterPage.kt`：规则试算页（生产 `RuleMatcher` 试算、最近商户下拉 `OverlayDropdownPreference` 固定选中占位项、候选未采用列表无开关）。
- `app/src/main/kotlin/com/qianjiassistant/app/ui/RuleItemEditorSheet.kt`：共享单条编辑 `GlassBottomSheet` 与删除确认 `GlassDialog`（`onDismissFinished` 串联避免叠窗）、分类 `GlassDropdownPreference`（`GlassPopupSizing(maxHeight = 260.dp)`）。
- `app/src/main/kotlin/com/qianjiassistant/app/ui/RuleImportPreviewSheet.kt`：共享导入预览底部弹窗（三格统计、合并/替换胶囊、校验结果多行不截断、确认按钮比例 1:2 与禁用态）。
- `app/src/main/kotlin/com/qianjiassistant/app/ui/SaveRuleFromRecordSheet.kt`：记录存为规则底部弹层（预填商户与分类、所属组下拉 + `＋ 新建规则组`、重名与必填校验、绝不改原记录也不调钱迹）。
- `app/src/test/kotlin/com/qianjiassistant/app/RuleJsonLogicTest.kt`：纯 JVM 测试 12 组。

### 修改文件（均为局部 Edit，除旧规则编辑器按提示词要求重写精简的 `RulesPage.kt`）
- `core/Models.kt`：`RuleItem` 末尾加 `enabled: Boolean = true`；新增 `RuleGroup`。`RuleMatcher.kt` 账户/账本/picker 逻辑未改。
- `data/LibraryJson.kt`：规则 JSON 编解码加入 `enabled`，新增 `ruleGroupsToJson` / `ruleGroupsFromJson` 与 `rulesFromJson`。
- `data/LocalStore.kt`：改为 `"rule_groups"` 单一持久化数据源 + 首次旧 `"rules"` 自动迁移（保留 `id`/`tags` 等字段，旧 `"rules"` 留作只读备份不再写）；`_rules` 始终为 `activeRulesOf(groups)` 派生流（原读取方零改动）；旧方法 `upsertRule/replaceRules/addRulesBatch/deleteRule` 兼容；新增组开关、单条开关、组内 upsert、删组、整组保存、导入合并与记录写入方法；`commitLibraryUpdate` 支持 `ruleGroups`，旧 `rules` 参数改为按 id 集合过滤各组规则（不覆盖停用组结构）；删除分类连带规则从 `allRulesFlat()` 计算。
- `core/RuleEditorLogic.kt`：`filterRules` 搜索去掉 `accountName`/`bookName`。
- `ui/RulesPage.kt`：精简为规则主页（`TopAppBar` + `+` 新建入口、搜索与胶囊筛选、导入导出与试算两按钮、一张 Card 内规则组 Switch+箭头列表或跨组匹配规则列表、导入/导出 `GlassBottomSheet` 四项操作，删除预置卡片、旧自绘下拉与账户/账本输入）。新页面文件在其顶部注释，无旧私有代码残留。
- `ui/AppRoute.kt`：新增 `RuleGroupDetail`、`RuleJsonEditor`、`RuleTester` 三个路由。
- `ui/MainScreen.kt`：注册三个路由；`RulesPage` 传 `onOpenSection` 与 `onImportJsonText`；导入初始 JSON 走普通内存 holder（不进路由参数）；挂载记录「保存为规则」的 `pendingRuleRecord` → `onDismissFinished` 串联与 `SaveRuleFromRecordSheet`。
- `ui/RecordDetailDialog.kt`：新增默认参数 `onSaveAsRule`，在 `!deleteConfirm` 时字段卡后显示 `保存为规则` `ArrowPreference`。
- `ui/HomePage.kt`：删除 `TopAppBar` 的 `subtitle` 参数（保留 `todayOverview` 与「今日概览」卡片）。
- `ui/SettingsDetailPages.kt`：仅将 `LocalDataDetailPage` 中关联规则计算的 `rules` 来源改为 `allRulesFlatOf(store.ruleGroups)`（含停用组/停用单条）。
- `app/src/test/kotlin/com/qianjiassistant/app/RuleEditorLogicTest.kt`：调整账户/账本搜索断言。
- `app/src/main/assets/release_notes/current.md`、`README.md`：补规则组/JSON/试算条目与模块说明。

## 2. 核心设计

- **单一数据源与派生**：持久化只写 `"rule_groups"`（内部含 UUID `id`、组 `enabled` 与规则全部内部字段含 `enabled`）；对外原有 `store.rules` StateFlow 为「启用组的启用规则」按列表顺序拼接结果，匹配引擎 `RuleMatcher` 与识别/同步代码无需改动即自动只匹配启用规则。旧 `"rules"` 键迁移后仅作只读备份，不再覆盖。
- **JSON Schema 与导出**：面向用户不暴露 `id`/`key`/`tags`/账户/账本；单组 `{schemaVersion,name,enabled,rules}`、整包 `{schemaVersion,groups}`；`type` 输出 `"expense"`/`"income"`；手工拼接 2 空格缩进，`subCategory` 为空省略、`enabled` 统一带上，键序固定。
- **合并策略**：同名键统一 `name.trim()`；两种策略均保留被合并原组 `id` 与索引位置。`MERGE_APPEND` 按 `(type, keyword.lowercase())` 原位更新并保留原 `id`/`tags`、组内 JSON 未出现的旧规则不删；`REPLACE_SAME_NAME` 整体替换同名组规则并保留组 `id` 与位置。
- **首页副标题**：`HomePage` `TopAppBar` 去掉 `subtitle`，RC08 原生 `subtitle.isNotEmpty()` 判断使副标题槽完全消失无占位；「今日概览」卡片保留。

## 3. 因需求变更调整的旧单测断言

`RuleEditorLogicTest.searchMatchesCategoryAccountBookAndCaseInsensitively`（`RuleEditorLogicTest.kt`）中三处：
- 原断言搜索「招行信用卡」命中 `["1"]`、`"工资账本"` 命中 `["3"]`、`"日常账本"` 命中 `["1", "2"]`；
- 现改为断言这三个查询**结果为空**（`isEmpty()`）。
- 原因：本轮明确规则只管分类，搜索也只匹配关键词/分类/组名，不再匹配 `accountName` 与 `bookName`（关键词与分类忽略大小写命中的其它原断言保持通过）。`PresetRulesTest`（`PresetRules` 保留用于模板与 Debug 命令）、`CoreUnitTest`、`RuleMatcher` 相关测试全部原样通过。

## 4. 单元测试与构建实际结果

按要求分开执行（未运行 `assembleDebug`，避免递增 Beta `versionCode`）：
- `./gradlew.bat testDebugUnitTest lintDebug --no-daemon`：BUILD SUCCESSFUL；JUnit **170 项测试全部通过（0 失败、0 错误）**；`lintDebug` **0 Error、36 Warning**（与改造前基线警告数持平，均为项目既有常规提示）。
- `./gradlew.bat compileDebugKotlin --no-daemon`：BUILD SUCCESSFUL（覆盖 `app/src/debug/` 下 `DebugCommandReceiver` 的 `replaceRules` 与 `DebugFixtureActivity` 的 `upsertRule`/`deleteRule`，无需修改调试源集即可编译通过）。
- `./gradlew.bat assembleRelease --no-daemon --max-workers=1 -Dkotlin.compiler.execution.strategy=in-process`：BUILD SUCCESSFUL（含 `lintVitalRelease`），产物 `app/build/outputs/apk/release/app-release.apk`。

## 5. 模拟器实测记录（`emulator-5554`，Release 包实测；这些项在模拟器已验证，其它手机场景仍标待真机验证）

- **旧数据迁移**：在测试模拟器注入旧扁平 `"rules"`（3 条规则）与 1 条记录、不含 `"rule_groups"` 后启动 App → 自动迁移成 1 个「我的自定义规则」组、3 条规则，`old1/old2/old3` 原 `id` 与 `老标签` `tags` 保留，旧 `"rules"` 键仍是 3 条未覆盖。重启保持。
- **首页副标题**：截图确认「首页」标题下不再有「本地识别 · 今日 X 笔」且无空白占位行；下方「今日概览」正常显示「今日识别 1 笔」。
- **规则主页与组开关**：显示规则组标题、搜索、胶囊、导入/导出与规则试算两按钮，无「按我的分类生成常用规则」卡片；切换组右侧 Switch 后组状态立即改变且**不跳转页面**。
- **规则组二级页与单条编辑/删除防叠窗**：展示组内全部规则；点单条打开 `GlassBottomSheet` 含关键词、收支胶囊、一级/二级 `GlassDropdownPreference`（无账户/账本/标签字段）；点「删除此规则」后编辑弹窗先关闭，再弹出「删除识别规则？」确认框（UI 树确认编辑弹窗节点已消失、无两层叠影），取消正常。
- **记录详情存为规则 → 试算命中**：记录详情字段卡下方显示「保存为规则」（正文色 + 原生箭头）→ 点击后详情弹窗先关闭、随后「保存为规则」底部弹层滑入（截图确认预填商户与 `餐饮 / 饮料`、所属组默认选中）→ 保存后组内从 3 条变 4 条，原记录仍为 `SUBMITTED`、金额 1950 不变 → 进入规则试算通过「从识别记录填入」下拉选该商户，实时显示「已命中规则」「目标分类：餐饮 / 饮料」「catename = 餐饮/::/饮料」。测试下拉填入也验证了中文输入链路（`adb input text` 不支持中文输入）。
- **JSON 编辑器**：进入「编辑本组 JSON」显示格式化单组 JSON（`schemaVersion/name/enabled/rules` 与规则内 `keyword/type/category/subCategory/enabled` 固定顺序、无 `id`/`account`/`tags` 字段），实时状态显示「语法有效 · 1 个规则组 · 共 4 条规则（启用 4 条）」，点「格式化」与底部「校验 / 保存并应用」正常显示可达。
- **SAF 文件导入与导入预览**：向模拟器 Download 目录放入 `.json` 文件（含 2 个新组、其中一组关键词与现有组跨组重复）→ 主页「从 .json 文件导入」在系统文件选择器中 `.json` 文件**可选非灰显** → 选中后进入导入编辑器并自动弹出「导入预览」底部弹窗（统计 新增 2 / 更新 0 / 总数 3、合并/替换胶囊、通过提示与跨组重复警告多行完整显示不截断）→ 点「确认导入 3 条」后落库新增两组且原有组不变。
- **仍待真机验证项**：真机大文件（2MB 边界）、剪贴板读取权限弹窗（Android 13+ 系统提示）、SAF 导出另存文件回读、深色/浅色大字体真机观感，以及并发会话正在统一调整的「关于」二级页顶栏若后续改动需重新合跑构建（本轮结束时该会话未改 `MainScreen.kt` 且单测/lint 已全绿）。

## 6. 手动真机测试清单（全部标「待真机验证」）

1. **首页副标题移除**
   - 前置：手机安装最新包，浅色模式。步骤：打开首页 → 切设置改深色再看首页。预期：大标题「首页」下方无「本地识别 · 今日 X 笔」，也无空白占位行，右上角 `+` 正常；下方「今日概览」卡片数字正常。反馈：浅/深色首页截图各一张。
2. **旧规则自动迁移**
   - 前置：覆盖安装前手机已有若干条手动添加的旧规则。步骤：安装后打开「规则」主页 → 进「我的自定义规则」组 → 重启 App。预期：全部原规则迁移到该组内，条数与一二级分类一致，无重复生成两组；重启后保持。反馈：迁移后规则主页与组详情截图。
3. **规则主页布局与筛选**
   - 前置：已有多个规则组。步骤：看主页 → 点某组右侧 Switch → 进规则试算输入该组关键词 → 回主页点组名进二级 → 回主页切「收入」胶囊或搜索分类名/账户名（如「招行」）。预期：有「导入 / 导出 JSON」「规则试算」两按钮，无预置规则卡片；点 Switch 只开关组不跳转，试算不再命中停用组；点行其它位置进二级；切胶囊或搜索时变跨组匹配列表（含停用状态与单条 Switch），搜纯账户名不命中。反馈：开关切换与搜索态截图。
4. **规则组二级页展示与单条开关**
   - 前置：组内包含 1 条已停用单条或不存在于本地的分类名（可先用 JSON 导入构造）。步骤：进入组详情 → 打开停用单条 Switch → 点「删除该规则组」→ 先取消再确认。预期：停用单条可见且注明「已停用」，本地缺分类只提示「本地未找到该分类」（红字）不隐藏不禁用；删除弹底部滑入 GlassDialog（非居中），取消不删，确认后返回主页且组消失。反馈：含停用项列表截图与删除弹窗截图。
5. **单条编辑弹窗与删除（去账户账本、原生下拉）**
   - 前置：组内已有两条不同关键词规则。步骤：点一条进编辑弹窗 → 点一级分类下拉切换一级 → 不选一级保存 → 改关键词为另一条已有词保存 → 键盘弹出时找「保存」按钮 → 点「删除此规则」→ 确认删除。预期：无账户/账本/标签输入，下拉为 Miuix 原生弹窗动画；换一级后旧二级自动清空；未选一级提示「请选择一级分类」；同组关键词重复返回 false 不关闭；键盘上方「保存」可见可点；删除时旧弹窗先收、确认弹窗再滑入无叠影。反馈：编辑面板与删除确认截图/录屏。
6. **JSON 编辑器校验、格式化与键盘适配**
   - 前置：主页右上角 `+`。步骤：进新建页删一个引号 → 点「保存并应用」或「校验」→ 修正后点「格式化」→ 点「载入示例」→ 试「按我的分类生成预置词库模板」→ 修改内容后按系统返回键 → 点取消「继续编辑」。预期：语法/路径错误红字展示且原文本不丢；格式化变 2 空格规范 JSON；底部按钮始终贴键盘上方可见；覆盖示例前弹确认；返回弹「放弃未保存的修改？」，取消后留在原页且文本不丢。反馈：错误提示与确认弹窗截图。
7. **新建与编辑本组 JSON**
   - 前置：两个规则组。步骤：在组二级页点「编辑本组 JSON」→ 改某条 `category`/`subCategory` 并加一条规则保存 → 再把 `name` 改成另一组同名保存 → 点「复制本组 JSON」到便签粘贴。预期：合法修改立即生效；同名组名被阻止提示重名；粘贴为带缩进单组 JSON，不含账户/账本/id 字段。反馈：粘贴出的文本片段。
8. **导入预览与合并/替换策略**
   - 前置：准备一份整包 JSON：含 1 个新组名 + 1 个现有同名组（同名组只写 2 条规则，1 条改分类，且故意把其中 2 条 keyword 写成大小写/空格等价重复）→ 通过「导入 / 导出 JSON → 粘贴或文件导入」进入导入预览。步骤：先观察重复错误下按钮禁用 → 在编辑器修掉重复后再进预览 → 选「合并追加」确认 → 进该组检查 → 再次导入同一份切「替换同名组」确认 → 再进该组检查并返回。预期：阻断错误时「确认导入」禁用并列出含路径的错误（多行完整不截断）；修正后展示新增/更新统计与汇总警告；合并后未写进 JSON 的旧规则仍在、改动条目已更新；替换后组内只剩 JSON 规则；返回路由正常。反馈：阻断态与两种策略结果对比截图。
9. **SAF 文件导入导出**
   - 前置：在「下载」目录准备一个 <2MB 的 `.json` 和一个 >2MB 的假 `.json` 文件。步骤：点「从 .json 文件导入」看文件是否可选 → 分别选正常文件和超大文件 → 点「导出全部 JSON 文件」和组内「导出 .json 文件」另存后，再用导入读回。预期：`.json` 非灰可选；>2MB 提示「文件过大，请选择不超过 2MB 的 JSON 文件」不卡死；导出文件能原样读回且含停用组/停用单条。反馈：文件选择器截图与导出文件内容前 20 行。
10. **规则试算**
    - 前置：同组/不同组有「瑞幸咖啡」「瑞幸」「咖啡」等长短关键词（可导入示例组）。步骤：进「规则试算」输入或下拉填入含长短关键词的商户 → 看未采用列表 → 连选两次同一个最近商户 → 关掉命中组开关再试算（分别在设置里开/关「未命中规则时调起钱迹选分类」状态下看未命中文案）→ 切浅色/深色看配色。预期：最长关键词胜出，未采用列表无开关且分类名不被省略号截断；连续两次选同一商户都能重新填入；停用组不参与；未命中文案与 `catechoose` 开关状态一致；深浅色无硬编码刺眼色块。反馈：命中与未采用列表截图、未命中两态截图。
11. **识别记录详情保存为规则**
    - 前置：识别记录里至少 1 笔有分类、1 笔无分类（merchant 非空）的记录。步骤：点记录 → 先点「删除记录」看删除确认态再取消 → 点「保存为规则」 → 选「＋ 新建规则组」空名保存 → 改同名现有组名保存 → 改新名保存 → 对另一笔同商户记录再次存到同一组 → 再试一次原有「复制重记」。预期：删除确认态不显示「保存为规则」；详情先退出弹层再进入无叠影；分类有则预填无则空并提示必选；新建空名/重名分别提示必填与已存在；首次提示「已添加到规则组…」，再次提示「已更新组内同名规则…」且组内条数不增加；原记录状态/金额不变，「复制重记」正常拉起。反馈：详情入口、保存弹层与重复提示截图。
12. **分类清理与调试功能回归**
    - 前置：建一个停用规则组并在其中放一条引用某分类的规则，启用组也放一条引用同一分类的规则。步骤：在「本地分类与账户」删除该分类并勾选「同时删除关联识别规则」 → 查看两个组的剩余规则 → 测试「数据与清理」中原有两行清理入口。预期：两个组里引用该分类的规则都被清理（含停用组里的），其余停用规则保留不被误删；原清理弹窗正常；（若使用 Debug 包测试夹具）调试预置规则导入/删除不报错。反馈：清理后组内规则截图。
