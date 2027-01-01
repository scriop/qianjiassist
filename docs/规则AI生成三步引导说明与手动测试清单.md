# 规则 JSON 编辑器「用 AI 生成规则」三步引导说明与手动测试清单

> 本轮新增「复制内置提示词 + 上传钱迹导出账单文件给外部 AI」三步引导，并保留「仅用本地高频商户样本生成」备选入口；同时按 `FIX_JSON_SAVE_BACK_PROMPT.md` 合并了保存/导入成功后返回不再误弹「放弃未保存的修改」的修复。未改动规则匹配逻辑、`parseAndValidateRuleJson` 校验规则、`ConfirmPanel.kt`、同步悬浮窗或同步状态机；未新增权限、未读取用户账单文件、未联网上传任何数据。

## 一、修改与新增文件清单

### 新增
1. `app/src/main/kotlin/com/qianjiassistant/app/core/rules/RuleAiPromptBuilder.kt`（纯 Kotlin，无 Android 依赖）
   - `MerchantCategorySample` / `buildMerchantSamples(records, limit = 80)`：只用 `merchant` 字段（不用 remark 兜底），剔除空白、短于 2 或长于 30 字、`未提取到商户`/`二维码收款`/`tradeDesc`、纯数字与转账记录；按 `(支出/收入, merchant)` 分组计数，统计最高频分类路径（`"/::/"` → `" / "`，空则 `未指定`），按次数降序（同次数按商户名）排序取前 `limit` 条。
   - `internal fun buildExampleJson(categories)`：动态挑选真实一级分类（优先「餐饮」「交通」及其真实二级），构造 `{"schemaVersion":1,"groups":[A,B]}` 2 组示例 JSON（共 3 条不重复关键词规则，`subCategory` 无真实二级时省略），已自测通过 `parseAndValidateRuleJson`（`isValid == true` 且 `groups.size == 2`）。
   - `buildPrompt(categories, samples, expectBillFile)`：
     * `expectBillFile = true`（默认主模式）：含【前置确认（先提醒上传账单文件）】【钱迹导出文件格式与字段说明（含 `remark`/`type`/末级分类反查/`QianJi_*.txt`）】【统计学习与清洗规则（报销/支出归 expense、≥3 次且 ≥80% 纯度过滤、长词优先、去重）】【我的钱迹分类完整分类树】【整包 groups 格式说明与自洽示例】【输出格式铁律（纯 JSON 不带三反引号）】；不含本地商户统计，模板与示例均不含三反引号字面量。
     * `expectBillFile = false`（本地样本备选模式）：含匹配引擎工作方式（忽略大小写包含匹配、不支持正则/排除词/金额/账户、长词优先、避歧义短词）、分类树、【我的本地高频商户统计样本（无需上传账单文件）】逐行样本摘要与说明、单组 `高频商户习惯规则` JSON 格式与输出格式铁律；不含「先提醒我上传文件」与导出字段说明段。
   - `extractJsonPayload(raw)`：剥离 ` ```json ` / ` ``` ` 代码块围栏提取正文；无闭合围栏时去掉开头围栏标记；非围栏输入原样 trim 返回，空串返回 `""`。
2. `app/src/main/kotlin/com/qianjiassistant/app/ui/RuleAiGeneratorSheet.kt`
   - `RuleAiGuideSheet`：三步引导 `GlassBottomSheet`（常驻 `show: Boolean`，`title = "用 AI 生成规则"`，手机默认底部滑入，消费一次 `sheetPadding` 并配 `navigationBarsPadding` / `imePadding`）。
   - `AiOverwriteConfirmDialog`：覆盖确认 `GlassDialog`（常驻 `show: Boolean`，Normal「取消」/ Primary「填入」）。
3. `app/src/test/kotlin/com/qianjiassistant/app/RuleAiPromptBuilderTest.kt`：6 项纯 JVM 单测。

### 局部修改
- `app/src/main/kotlin/com/qianjiassistant/app/core/rules/RuleJsonLogic.kt`：末尾新增纯函数 `internal fun isRuleEditorDirty(current, baseline, exitApproved)`（未改校验规则本身）。
- `app/src/main/kotlin/com/qianjiassistant/app/ui/RuleJsonEditorPage.kt`（全部局部 Edit，保留上一轮 Glass 顶栏与 `pageBackdrop`）：
  - 在 `create` / `import` 模式下，格式说明卡下方、「载入示例 / 格式化」上方插入「用 AI 生成规则 JSON」入口 `Card` + `ArrowPreference`（`edit` 模式不显示）。
  - 接线 `RuleAiGuideSheet` 与 `AiOverwriteConfirmDialog`：
    * 点 ③ 读取系统剪贴板：空则 Toast「剪贴板为空，请先复制 AI 返回的 JSON」；`extractJsonPayload` 剥离围栏后 trim，不以 `{`/`[` 开头仍填入并 Toast「剪贴板内容不像标准 JSON，已填入供你检查」；以 `{`/`[` 开头且当前编辑器非空且与初始快照不同则先弹覆盖确认弹窗，确认后执行填入。
    * 填入动作：`textState.setTextAndPlaceCursorAtEnd(payload)`、关闭弹层与覆盖弹窗、清 `actionError`，并立即在 `Dispatchers.Default` 跑 `parseAndValidateRuleJson` 刷新 `validation`，底部状态行即时显示「语法有效 · X 个规则组 · 共 Y 条规则（启用 Z 条）」或具体错误。
  - 合并 `FIX_JSON_SAVE_BACK_PROMPT.md` 保存返回修复：`initialSnapshot` 改为可更新状态，新增 `exitApproved` 与 `markPersistedAndExit()`；`BackHandler(enabled = !exitApproved)` 且 `attemptBack` 直接同步读 `textState.text` 判脏；`edit` / `create` 单组保存成功、导入预览确认写入成功后统一 `markPersistedAndExit()`（自动回上一页且不再误弹放弃框）；主动「放弃修改」确认也置 `exitApproved = true` 防退出动画期间重弹。

## 二、组件选用核对（Miuix 0.9.5-rc08）

- 卡片与入口：`top.yukonga.miuix.kmp.basic.Card` + `top.yukonga.miuix.kmp.preference.ArrowPreference`（复用项目现有 `Card` 圆角样式与 `ArrowPreference` 原生行尾箭头/按压反馈）。
- 按钮：`top.yukonga.miuix.kmp.basic.Button`（主按钮 `ButtonDefaults.buttonColorsPrimary()`，`minHeight = 48.dp`、`cornerRadius = 16.dp`）、`TextButton`（`textButtonColors(color = Transparent, textColor = primary)`、`textStyle = textStyles.footnote1`、`minHeight = 36.dp`）、弹窗按钮 `GlassDialogButton`（`Normal` / `Primary`）。未自绘按钮。
- 弹层：`top.yukonga.miuix.kmp.glass.GlassBottomSheet` 与 `GlassDialog` 均为 `Scaffold`-hosted Miuix 原生 Glass 弹层，保持 `show: Boolean` 常驻组合、不传 `largeScreen`。
- 步骤 2 右上「关键步骤」胶囊标签：已查本地 `miuix-ui/.../basic/Badge.kt`，Miuix `Badge` / `BadgedBox` 用于导航栏等数字角标锚点，不提供独立行内标签样式；按提示词回退方案用 `Text` 配 `MiuixTheme.colorScheme.tertiaryContainer` 背景、`RoundedCornerShape(10.dp)` 与 `11.sp` 主题字号。
- 钱迹导出路径提示条：`Text` 配 `MiuixTheme.colorScheme.secondaryVariant` 背景圆角块（纯展示容器非按钮）。所有文字用 `MiuixTheme.textStyles`，颜色全部取自 `MiuixTheme.colorScheme`，无 Material 3 组件、无硬编码 hex。

## 三、隐私边界

- App 仅将提示词文本写入系统剪贴板、从剪贴板读取 AI 返回文本（纯本地字符串处理与 JSON 校验）。
- App **不读取**用户钱迹导出的账单文件、**不联网**上传任何内容、**未新增任何权限**。上传账单文件完全由用户在钱迹 App 与外部 AI App 之间手动完成；备选样本模式弹 Toast 明确提示含本地商户名、外发前自行确认。

## 四、自动验证结果（AI 已执行）

- `.\gradlew.bat testDebugUnitTest lintDebug --no-daemon` → **BUILD SUCCESSFUL**
  - 单元测试：**186 项，0 失败、0 错误**（原 180 项全过 + 新增 `RuleAiPromptBuilderTest` 6 项：主模式分类树/字段关键字/无三反引号/无本地商户段；示例 JSON 通过自身 `parseAndValidateRuleJson` 且 2 组、分类与二级均在本地分类内、无二级降级也通过；备选模式含样本商户与样本段、不含上传提醒、无三反引号；脏词过滤/收支分开计数/Top 分类路径/排序与 `limit`；`extractJsonPayload` 纯 JSON / ` ```json ` 围栏 / 无标记围栏 / 空串 / 未闭合围栏；`isRuleEditorDirty` 脏检查与 `exitApproved` 边界）。
  - `lintDebug`：**0 Error、36 Warning**（与改前基线一致，无新增警告）。
- `.\gradlew.bat compileDebugKotlin --no-daemon` → **BUILD SUCCESSFUL**。
- `.\gradlew.bat assembleRelease --no-daemon --max-workers=1 -Dkotlin.compiler.execution.strategy=in-process`（单独运行，用于模拟器验证）→ **BUILD SUCCESSFUL**。
- 未单独运行 `assembleDebug`（未递增 `beta-version.properties`），未与 `assembleRelease` 混跑。

### 模拟器端到端冒烟（Release 包，`emulator-5554` 实测通过）
- 新建页出现「用 AI 生成规则 JSON」入口卡；三步弹层一屏完整展示（标题、三张步骤卡、关键步骤胶囊、导出路径提示条、隐私提示、底部小字均无裁切）。
- 「复制 AI 提示词」后剪贴板确含主提示词（`QianJi_` 等完整文本），复制与粘贴回路正常。
- 剪贴板预置带 ` ```json ` 围栏的多组 JSON → 点 ③ 自动剥除围栏填入编辑器，底部状态行立即显示「语法有效 · 2 个规则组 · 共 2 条规则（启用 2 条）」。
- 编辑器有未保存修改时粘贴：弹出「用 AI 返回的 JSON 覆盖当前内容？」GlassDialog；点「取消」后弹窗关闭、三步弹层保持打开、原内容不变；确认「填入」后覆盖为新 JSON 并校验通过。
- 多组结果点「保存并应用」→ 导入预览选合并追加并「确认导入」→ 自动返回规则主页，新分组出现且开关正常，全程未弹「放弃未保存的修改？」。未保存内容点返回时仍正常弹放弃框，「放弃修改」正常退出不重复弹。
- 空白剪贴板（空白字符）点 ③：弹层保持打开不崩溃、不弹覆盖框。模拟器测试导入的分组与临时剪贴板工具均已清理，未触碰用户真机。

## 五、手动真机测试清单（以下全部「待真机验证」）

1. **入口显示规则与弹层视觉**
   - 前置条件：规则页点右上 `+` 进「新建规则组 JSON」（`create` 模式）；从「导入 / 导出 JSON → 粘贴 JSON 导入」进「导入规则 JSON」（`import` 模式）；点规则行进编辑 → 进「编辑规则组 JSON」（`edit` 模式）。
   - 步骤：分别查看三种模式顶部区域，并在浅/深色主题下打开「用 AI 生成规则」弹层。
   - 预期：`create` 与 `import` 模式在格式说明卡下方、载入示例按钮上方显示「用 AI 生成规则 JSON」入口卡；`edit` 模式不显示。点击打开的三步弹层标题「用 AI 生成规则」，含步骤 1/2/3 三张卡与底部提示小字，浅色与深色文字清晰、无裁切、按钮均为 Miuix 样式，尽量一屏展示完整。
   - 需反馈：create 与 edit 页面对比截图、弹层浅色/深色截图。
2. **复制主提示词（配合账单文件）**
   - 步骤：弹层内点「复制 AI 提示词（配合账单文件）」，切到备忘录粘贴查看（弹层保持打开）。
   - 预期：Toast 提示「提示词已复制，请连同钱迹账单导出文件一起发给外部 AI」；备忘录中提示词含完整分类树、钱迹导出 JSON 字段说明（`remark`/`type`/`末级分类`/`QianJi_`）、清洗规则（≥3 次、80% 纯度）与示例 JSON，中文正常无乱码、无 Markdown 代码围栏。
   - 需反馈：备忘录内提示词首尾截图（如外发前可遮蔽敏感分类名）。
3. **高频商户样本备选提示词**
   - 步骤：在已有识别记录的情况下点「不上传文件？改用我的高频商户样本生成」，到备忘录粘贴；清空识别记录（或装无记录模拟器/新实例）后再点一次。
   - 预期：有样本时提示词含【我的本地高频商户统计样本】与 Top 商户次数列表、输出单组 JSON，并 Toast 提示含本地商户名外发前自行确认；无样本时 Toast 提示无足够样本并已回退复制主提示词。
   - 需反馈：备忘录样本段落截图 + 无样本 Toast 截图。
4. **粘贴带围栏多组 JSON 与覆盖确认**
   - 步骤：复制一段用 ` ```json ... ``` ` 包裹的合法多组 `groups` JSON（2~3 个主题组）到剪贴板 → 弹层点「③ 粘贴 AI 结果到编辑器」。第一次可先把编辑器初始内容改几个字（未保存）触发覆盖确认弹窗，先点「取消」再重试点「填入」。
   - 预期：取消时编辑器原内容不变；确认「填入」后弹层关闭、编辑器内代码围栏被自动剥除只留纯 JSON，底部立即刷新显示「语法有效 · X 个规则组 · 共 Y 条规则（启用 Z 条）」（无弹窗挡住看不清）。
   - 需反馈：覆盖确认 GlassDialog 截图 + 填入后底部状态行截图。
5. **多组整包导入保存与返回（合并 FIX_JSON_SAVE_BACK）**
   - 步骤：承接上一步多组 JSON，点底部「保存并应用」→ 进入导入预览（选「合并追加」）→ 点「确认导入 N 条」→ 回规则主页；随后再进入编辑器、修改后返回与保存后返回各测一次。
   - 预期：规则主页出现新导入的主题分组且可正常开关、匹配生效；确认导入后自动返回规则主页，不再误弹「放弃未保存的修改？」；单组保存成功也自动返回且不弹；真正改了内容未保存点返回时仍正常弹放弃框（「继续编辑」不丢内容、「放弃修改」退出不重复弹）。
   - 需反馈：导入预览页与返回后规则主页新分组截图。
6. **异常剪贴板输入**
   - 步骤：把剪贴板清空（或在系统剪贴板管理里清空）后点步骤 ③；再复制一段普通中文闲聊（不以 `{` 开头）后点步骤 ③。
   - 预期：空剪贴板 Toast 提示「剪贴板为空，请先复制 AI 返回的 JSON」，不关闭弹层、不崩溃；普通闲聊文本填入编辑器并 Toast「剪贴板内容不像标准 JSON，已填入供你检查」，底部显示校验失败原因，不崩溃。
   - 需反馈：两种情况的 Toast 与编辑器状态截图。
