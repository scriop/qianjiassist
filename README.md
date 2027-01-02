# 钱迹自动记账助手

包名：`com.qianjiassistant.app` · 原生 Android + Kotlin + Jetpack Compose + Miuix `0.9.5-rc08` · `minSdk 30`（Android 11）。

记账识别、规则匹配、离线 OCR 与钱迹分类同步完全本机离线运行、不上传任何数据，不接入统计或云端 OCR 服务，不读取钱迹账号密码、支付密码或聊天内容。App 声明 `INTERNET` 权限仅用于匿名「检查更新」与下载 Gitee 发布仓库的安装包（不读取 Cookie / 同步 Token，下载后校验 SHA-256），安装 APK 另需系统「未知来源安装」授权。

## 目录说明

- `app/`：完整 Android 源码（Kotlin + Compose）。
  - `core/`：纯 Kotlin 核心逻辑（无 Android 依赖，可直接 JVM 单元测试）
    - 数据模型、金额分/`BigDecimal` 计算、时间校验、钱迹 URL 契约与互斥校验、去重、规则匹配、微信/支付宝节点解析器与独立扩展接口、3 秒串行提交队列。
    - `core/ocr/OcrLogic.kt`：离线 OCR 纯 Kotlin 后处理（DBNet 检测框后处理、CTC 贪心解码、文字行位置/关键词/正则金额与商户提取、千分位与小数转整数分、提示词商户过滤、页面特征确认、图像哈希冷却与自动截屏节流、低置信/冲突强制确认门控）。
    - `core/sync/`：自动遍历同步状态机 `AutoSyncMachine`（`IDLE → EXPENSE_PARENTS → EXPENSE_CHILDREN → INCOME_PARENTS → INCOME_CHILDREN → ACCOUNTS → PREVIEW → APPLY / CANCEL`）、图标坐标匹配 `IconBoxFinder`；`SyncLogic.kt` 负责暂存会话、差异统计与缺失保留合并。
  - `ocr/PaddleOcrEngine.kt`：基于 ONNX Runtime Android `1.22.0` 的本机 CPU 推理引擎（打包 PP-OCRv4 det/rec + cls 轻量模型与 6623 字字典，全部内置在 `assets/ocr/`）。
  - `data/`：`LocalStore`（SharedPreferences + JSON 本地持久化与 StateFlow）、`QianjiLauncher`（`Uri.Builder` 构造 `qianji://publicapi/addbill` 并通过 `ACTION_VIEW` 调用，3 秒串行限频）。
  - `service/`：
    - `QianjiAccessibilityService`：无障碍识别（`canTakeScreenshot=true`，配置放行微信、支付宝、钱迹及拼多多、京东、淘宝、唯品会包名）与事件入口。
    - `OcrCapture` / `OcrCoordinator`：无障碍截屏（硬件缓冲转软件位图并立即回收原图）、ROI 裁剪、黑屏/空白检测、离线 OCR 调度、防重复、低置信/冲突强制确认与回退提示。
    - `OcrOverlays`：微信左边缘可拖动「截图/手动」小按钮条与底部「当前页面暂不支持自动识别」回退卡（「截图识别」「手动记账」）。
    - `AutoSyncController` / `AutoSyncStopOverlay`：自动遍历执行器（`ACTION_CLICK` / `ACTION_SCROLL_FORWARD` 优先，失败才手势；动作与截图前移除助手浮窗防遮挡；仅裁剪保存小图标并立即释放完整位图）、可竖拖可最小化的「停止同步」浮窗。
    - `FloatingWindows` / `ConfirmOverlayManager`：无障碍覆盖窗确认面板与手动记账面板（`TYPE_ACCESSIBILITY_OVERLAY`，无需悬浮窗权限也能弹）。
  - `ui/`：首页（服务状态/今日概览/正在监听/异常权限修复）、识别记录、识别规则（规则组、JSON 批量导入导出、规则试算与记录一键存为规则）、设置一级入口（`ArrowPreference`）与 7 个二级路由页（钱迹配置、钱迹数据、本地分类与账户、识别与自动化、后台运行、外观、数据与隐私，`miuix-nav` 根级 `NavDisplay`）、自动同步向导与预览页、共享确认面板、Miuix Symbol/品牌图标映射。
- `app/src/main/assets/ocr/`：内置离线 OCR 模型、字典、许可证文本与 `NOTICE.txt`（模型版权归属与来源哈希）。
- `docs/手动测试清单.md`：真机手动测试清单（T01~T31，未真机验证项均标「待真机验证」）与脱敏样本采集指南。
- `docs/OCR与自动同步实测报告.md`：模型/许可证/ABI/包体/内存/耗时实测数据与真机验证记录。
- `docs/screenshots/`：AI 真机与模拟器验证截图。
- `prototype/`、`design/`：原有交互原型和设计资料，完整保留未覆盖。

## 构建与测试

```bash
JAVA_HOME="C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot" ./gradlew assembleDebug testDebugUnitTest lintDebug
```

- Miuix 坐标：`top.yukonga.miuix.kmp:miuix-ui-android:0.9.5-rc08`（及 `preference`、`glass`、`material`、`icons-symbol` 的 `-android` 模块）。
- 代码同步、正式版／Beta 签名与版本规则、Gitee `QianjiAssistant` 发布约定：见 `AGENTS.md` 的「Git 仓库与代码同步规范」「发版与构建配置约定」及项目 Skill `.agents/skills/qianjiassist-repo-sync/SKILL.md`。当前 App 已按用户批准声明 `INTERNET` 权限，仅用于「检查更新」匿名查询 Gitee `latest.json` / Releases API 与下载 APK；内置「关于 → 当前版本日志」只展示当前版本。
- OCR 依赖：`com.microsoft.onnxruntime:onnxruntime-android:1.22.0`（MIT 许可证）。APK 仅打包 `arm64-v8a` ABI（小米 15 Ultra 等现代真机均为 arm64，控制包体）。
- Debug APK 路径：`app/build/outputs/apk/debug/app-debug.apk`（根目录另有同哈希交付副本 `QianjiAssistant-1.0.0-debug.apk`）。
- UI 比例按小米 15 Ultra（1440×3200、600dpi、384dp 逻辑宽）实机截图调优：在 `ui/AppTheme.kt` 的 `QianjiTheme` 中通过 `ThemeController(ColorSchemeMode.System/Light/Dark)` 接入 `settings.colorMode`（0 跟随系统、1 浅色、2 深色），定制 `textStyles` 与自定义浅/深 token，并同步系统栏图标与窗口背景。普通按钮 `50dp` 高、`16dp` 圆角，保存用 `primary`、普通键用 `secondaryVariant`，图标按钮 ≥`44dp` 触控区。
- 顶栏与滚动架构：三个主页面统一使用 Miuix `TopAppBar`（背景延伸至状态栏）并与本页唯一的 `LazyColumn` 共享同一个 `MiuixScrollBehavior`（每页只挂一次 `nestedScrollConnection`）；外壳为单一 `Scaffold` + 底部 `GlassNavigationBar`（对 `HorizontalPager` 施加 `overscrollEffect = null`，页面列表底部 `contentPadding` 使用外壳 `innerPadding` 底值 + 12.dp，使页面背景连续延伸到悬浮导航后方且末项不被遮挡）。`GlassBottomSheet` 内使用 `GlassCard`（默认 20.dp），普通页面卡片使用 `Card`（默认 16.dp），卡片外边距统一 `12.dp` 一次。弹窗全部保持组合通过 `show: Boolean` 控制，状态清理放在 `onDismissFinished`。确认面板仅保留「忽略/保存」底部固定操作（无自定义数字键盘与再记/删除按钮），标题与来源居中、类型胶囊分段居中，一级五列分类内行插入对应二级分类区（`GlassCard` 容器 + Miuix `Button` 分类项），中部唯一滚动区超高自缩，账户（带同步 Logo）/账本/时间胶囊与忽略/保存固定底部，系统输入法弹出时配合 `imePadding()` 保持在键盘上方可达。详细修复原因与实测见 `docs/UI滚动与Miuix修复说明.md` 与 `docs/UI滚动与Miuix规范手动测试清单.md`。

## 离线 OCR 备用链路（微信节点受限场景）

1. **优先节点**：节点解析成功直接用节点结果，不截屏。
2. **触发边界**：节点解析失败且当前为微信纯空白节点窗口（`AppBrandPluginUI` 等）时，在非滚动内容变化后自动触发离线 OCR（最小 1.2s 补拍间隔、不取消饿死的脏标记工作循环上限 6 轮、低文字白屏加载帧预检直接跳过推理、8s 稠密像素哈希防重 + 96×216 页面签名防重弹）。非账单页 OCR 结果静默丢弃，不显示遮挡左侧字段的悬浮小药丸；手动回退提示条提供「截图识别」「手动记账」。ONNX 使用 4 线程，rec 批次按宽高比排序减少补齐浪费。
3. **本机处理与隐私**：`AccessibilityService.takeScreenshot` → 检查黑屏/空白 → 裁剪高度 7%~75% ROI（避开状态栏，立即回收完整截图）→ 本机 PP-OCRv4 推理（det 输入最长边 1024，内存处理，ROI 用完即回收）→ `OcrBillParser` 支持「支付成功/付款成功」横幅与微信交易详情联合字段（真实交易时间支持 `yyyy年M月d日HH:mm:ss` 无空格格式、交易终态、业务字段标签含合并/折行单号容错）。默认不保存原图或 OCR 文本，日志与调试状态不含订单号数字/完整页面文本/截图。
4. **安全门控**：商户优先取商户标签或付款副标题收款人/金额上方商户名，过滤「主页/交易详情/留言/支付成功」等提示词；金额支持整数、小数、千分位和支出负号（取正数分）；低置信（<0.80）或字段冲突强制进入确认面板并提示核对，即使开启「无需确认直接提交」也绝不静默提交。去重以本地已有记录（订单号优先、无订单号用商户+金额+近邻时间）为准并同步清理陈旧防重键，已忽略/已提交不重复弹；确认面板被用户关闭（下滑拖拽、返回手势/按键或点遮罩）后按设置页「关闭后不重弹时长」（10秒~10分钟 或「直到离开当前页面」，默认 30 秒）抑制重弹；用户主动重新进入该详情页（列表重新点行、新窗口、换账单或 >1.2s 窗口级离开）会立即解除冷却并重新识别弹出，且复用原待确认记录不重复建单。确认面板宿主在 `onBackInvokedDispatcher` 注册 `PRIORITY_OVERLAY` 回调并在根布局兜底左右 32dp 边缘内滑返回识别，解决全屏 `TYPE_ACCESSIBILITY_OVERLAY`（层级 311000）盖住系统手势热区 `GestureStub`（层级 281000）导致边缘返回手势被截走的问题。
5. **回退顺序**：节点识别 → 提示「当前页面暂不支持自动识别」→ 一键「手动记账」面板。安全窗口（`FLAG_SECURE`）、黑屏/空白、截图失败、OCR 超时（10s）或异常均安全回退，绝不绕过微信限制、系统安全窗口或小米支付保护。

## 自动遍历同步（一键后脚本自动完成）

- 只有用户点击设置页固定按钮「同步钱迹分类和账户」进入向导、再点「开始自动同步」才启动；启动、识别、保存与定时器绝不自动同步。
- 状态机：`IDLE → EXPENSE_PARENTS → EXPENSE_CHILDREN → INCOME_PARENTS → INCOME_CHILDREN → ACCOUNTS → PREVIEW → APPLY / CANCEL`。每步记录收支类型、当前一级分类、页面摘要（SHA-256 前 12 位）、已处理项目键、连续无变化次数、总步骤数、是否采到图标。
- 安全点击：只点精确 `分类管理` / `资产管理` / `我的` / `支出` / `收入` 页签、未展开的父分类展开目标（已展开跳过不误折叠）与未展开分组头；绝不点击 `新增/添加/编辑/删除/保存/修改` 或账户行。优先 `ACTION_CLICK` / `ACTION_SCROLL_FORWARD` / `ACTION_SCROLL_BACKWARD`，节点动作不可用才 `dispatchGesture` 点 bounds 中心或列表区域。
- 终止条件：列表末尾（连续 2 次摘要不变）、所有可见项已处理完、达最大项目数（600）/最大步骤数（220）/最长时长（240s）、用户点停止、切到其他 App、出现未知弹窗、密码界面或异常。任何终止后不再盲目点击。
- 防遮挡：同步悬浮栏为底部居中单行 Glass 操作条（红色「停止」按钮 + 「收起」），用 `visible / compact / hiddenForCapture` 三态管理；普通点击和滚动保持显示不闪烁，只有截取图标批次进入 `hiddenForCapture` 截图，批次后恢复，收起态可竖向拖动。
- 数据安全：采集全部进 `SyncSession` 暂存区；未完整遍历或手动停止标记为「部分结果」且**默认不应用**（需用户显式勾选允许）；只有预览页点「应用同步」才合并写入 `LocalStore`；缺失项永不自动删除；取消/异常不改原有数据。真实钱迹页面层级尚未经真钱迹样本校准（见实测报告与手动清单 T22~T31）。

## 首版实现边界

- 正式支持：**微信支付成功页/交易详情页、支付宝支付成功页/已完成账单详情页**识别（账单列表静默不建单，点击行候选与详情联合校验）；微信读不到节点文字的页面由离线截图 OCR 兜底；另提供拼多多、京东、淘宝、唯品会已购订单详情识别（默认关闭，可在监听来源手动开启，支持部分退款净额与 7 天忽略去重）。
- 收入、转账、红包、信用卡还款、退款等场景：未做虚构适配；确认面板支持手动切换类型（转账强制双账户），解析器接口 `PaymentParser` 预留独立扩展点。
- 钱迹直接写入与分类选择：默认「在钱迹内选择分类」关闭（`useQianjiCategoryPicker=false`），通过 `qianji://publicapi/addbill` 由钱迹直接生成账单（底部提示「自动记账成功！」，不进记账页界面错乱）；用户在设置页开启该开关后，未命中明确分类规则时才附带 `catechoose=1` 打开钱迹原生分类面板。钱迹无结果回调：本地状态只记「已提交」，最终记账结果以钱迹提示和账单列表为准（URL 默认 `showresult=1` 便于核对）。钱迹限制 3 秒内只能提交一次，提交统一走 3 秒串行队列。
- 分类提交策略：`catename`（二级 `一级/::/二级`）与 `catechoose=1` 互斥不同时发送；分类与账户名称必须与钱迹完全一致（支付方式已自动按尾号/银行名归一到同步的钱迹账户名），否则钱迹归入「其它」或报账户参数错误。确认面板账户（带同步 Logo）/账本/时间胶囊用胶囊 `Button` + Miuix `OverlayDropdownPopup`（默认下拉弹出/退出动画）与 `OverlayDialog` + `NumberPicker` 滚轮组件选择时间，类型切换用胶囊样式 `TabRowWithContour`，分类区为 `GlassCard` 内一级五列行内插入二级网格（中部唯一滚动 owner），底部仅「忽略」「保存」等宽按钮。
