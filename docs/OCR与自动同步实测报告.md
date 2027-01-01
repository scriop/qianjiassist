# 离线截图 OCR 与自动遍历同步实测报告

测试日期：2026-12-29  
测试真机：小米 15 Ultra（型号 `25019PNF3C`，Android 16 / API 36，分辨率 1440×3200，600dpi，CPU ABI `arm64-v8a`）

---

## 一、离线 OCR 选型与许可证核实

| 项目 | 选型 | 版本 | 许可证 | 说明 |
|---|---|---|---|---|
| 本机推理引擎 | Microsoft ONNX Runtime（`com.microsoft.onnxruntime:onnxruntime-android`） | `1.22.0` | MIT（原文见 `assets/ocr/licenses/ONNXRuntime-LICENSE-MIT.txt`） | 纯本机 CPU 推理，AAR 本身无任何联网与下载行为 |
| 文字检测模型 | PaddleOCR `ch_PP-OCRv4_det_infer`（以 `det.onnx` 打包） | PP-OCRv4 | Apache License 2.0 | 原始文件 4,745,517 B |
| 文字方向分类 | PaddleOCR `ch_ppocr_mobile_v2.0_cls_infer`（以 `cls.onnx` 打包） | mobile v2.0 | Apache License 2.0 | 原始文件 585,532 B |
| 文字识别模型 | PaddleOCR `ch_PP-OCRv4_rec_infer`（以 `rec.onnx` 打包） | PP-OCRv4 | Apache License 2.0 | 原始文件 10,857,958 B，输出 6625 类（CTC blank + 6623 字 + 末尾空格） |
| 中文字典 | `assets/ocr/keys.txt`（6623 行） | 与 rec 模型匹配 | 随 PaddleOCR Apache-2.0 | 直接从 rec 模型 protobuf `metadata_props` 原始 UTF-8 字节提取，避免 Java/ONNX Modified UTF-8 解码 4 字节字符时错位 |
| 模型打包来源 | RapidOCR 官方 PyPI 包 `rapidocr-onnxruntime-1.4.4`（`rapidocr-onnxruntime-1.4.4-py3-none-any.whl`） | `1.4.4` | Apache License 2.0（标准 Apache 2.0 全文随包附带） | wheel 已按 PyPI 官方元数据核对 SHA-256：`971d7d5f223a7a808662229df1ef69893809d8457d834e6373d3854bc1782cbf` |

- 完整署名与文件哈希说明：`app/src/main/assets/ocr/NOTICE.txt` 及 `assets/ocr/licenses/` 下三份许可证原文。
- **ABI 与包体控制**：ONNX Runtime AAR 自带 `arm64-v8a`、`armeabi-v7a`、`x86`、`x86_64` 四种 ABI 的原生库。本 App `minSdk 30` 面向真机，在 `app/build.gradle.kts` 中通过 `ndk { abiFilters += setOf("arm64-v8a") }` 只打包 `arm64-v8a`，避免多打约 50MB 的其他 ABI 原生库（x86 模拟器或 ChromeOS 需另行去掉过滤）。小米 15 Ultra 即为 `arm64-v8a`。
- **运行时零下载**：三个模型与字典均在 `assets/ocr/` 内，APP 无 `INTERNET` 权限（经 `aapt dump permissions` 核实仅 `SYSTEM_ALERT_WINDOW` 与 `POST_NOTIFICATIONS`），不可能在运行时下载模型或上传截图。

---

## 二、包体大小增量（实测）

| 项目 | 字节数 | MiB |
|---|---:|---:|
| 加入 OCR 模型前 Debug APK 基准（同一工程 UI 版构建产物） | 39,426,395 | 37.59 |
| 加入 OCR 与自动同步后的 Debug APK（当前构建） | 73,150,868 | 69.76 |
| **APK 总体积增量** | **+33,724,473** | **+32.16** |

增量构成（当前 APK 内实测 ZIP 占用）：

- 三个 ONNX 模型 + 字典在 APK 内压缩后合计 **14,953,073 B（14.26 MiB）**：
  - `rec.onnx` 压缩后 10,023,337 B；`det.onnx` 压缩后 4,399,180 B；`cls.onnx` 压缩后 513,266 B；`keys.txt` 压缩后 17,290 B。
- `lib/arm64-v8a/libonnxruntime.so`（18,214,224 B）与 `libonnxruntime4j_jni.so`（75,720 B）以**未压缩方式（store）**存入 APK，便于 Android 直接 mmap 加载，ZIP 内合计 **18,289,944 B（17.44 MiB）**。
- 模型+字典压缩后合计 14,953,073 B、原生库 18,289,944 B（实测）；CPU 推理引擎依赖本身无法像纯 Java 库一样压缩。

---

## 三、真机内存占用与识别耗时（小米 15 Ultra 实测）

测量方法：杀掉应用后台进程后启动干净进程，在 `DebugFixtureActivity` 后台线程通过 `Debug.getNativeHeapAllocatedSize()` 与 `Debug.getPss()` 读取加载前与 4 次完整识别后的值；引擎耗时由 `SystemClock.elapsedRealtime()` 计量（纯 det+cls+rec 推理耗时，不含页面等待与规则匹配）。

| 指标 | 实测数值 |
|---|---|
| 模型冷加载耗时（首次创建 ONNX Session，det/cls/rec 三个会话） | **149 ms** |
| 模型冷加载 native heap 增量 | **22.19 MB** |
| 加载 + 连续完成 4 次识别后的累计 native heap 增量 | **27.73 MB** |
| 同一次自测前后 Total PSS 变化 | 81.89 MB → 169.23 MB（**+87.34 MB**，含文件映射的原生 `.so` 共享页与推理期间被触碰的内存页；进程模型常驻后不会按每次重复叠加） |
| 热识别单次耗时（1080×1700 合成页面） | **646 ms、473 ms**（平均 **559.5 ms**；另有模糊与聊天样本分别 353 ms、432 ms） |
| 真实截图 OCR 端到端（真机 ROI 高度 6%~68%） | 用户点击到弹确认面板约 **2~4 秒**（含 250ms 窗口稳定等待 + 系统截屏 + 图像预处理 + 推理 + 建库弹窗） |

推理并发安全：外层 `busy` 原子锁 + 协程超时（10s）配合 `invokeOnCompletion` 延迟释放锁，即使 native 推理超时未完成也**绝不并发启动第二个引擎实例**；内存不足/异常时捕获并回退提示。

---

## 四、OCR 识别准确率与解析规则实测

### 1. 合成页面四组样本（干净进程实测）

| 样本 | 识别耗时 | 解析结果 | 金额（分） | 商户 | 置信度 | 冲突 |
|---|---:|---|---:|---|---:|---|
| 中文商户 + 千分位小数（`¥1,234.56`） | 646 ms | 命中账单 | 123456 | 星巴克臻选咖啡 | 0.952 | 否 |
| 英文商户 + 小数（`Starbucks Reserve` / `¥88.50`） | 473 ms | 命中账单 | 8850 | Starbucks Reserve | 0.904 | 否 |
| 温和模糊放大样本 | 353 ms | 命中账单（置信度仍 0.919，高于 0.80 阈值，见下方边界说明） | 5820 | 某模糊测试商店 | 0.919 | 否 |
| 非账单聊天页（无「支付成功/付款成功」特征） | 432 ms | **拒绝，不建账单** | — | — | — | — |

### 2. 真机端到端测试（通过真实无障碍服务 `takeScreenshot` + 内置离线引擎）

在 `src/debug` 下用 `SimulatedOcrOnlyActivity` 纯 Canvas 像素绘制页面，并对自身 View 与根节点设置 `importantForAccessibility = NO`（使无障碍节点树为空，复现微信 8.0.81 清空节点的表现），通过真实无障碍服务截图与正式 `OcrCoordinator` 链路验证（测试期间临时屏蔽 GKD 与钱迹自带无障碍的干扰并恢复原设置；测试后已清除全部测试记录、规则并恢复初始 20 个本地分类）：

| 场景 | 实测结果 | 证据截图 |
|---|---|---|
| A. 节点全空白的像素支付成功页手动触发截图 OCR | 生成 `sourceChannel="OCR"`、`status=PENDING` 记录：金额 **8860 分（¥88.60）**、商户 **「线下测试咖啡门店」**、置信度 **0.91**；弹出 Miuix 悬浮确认面板并显示「截图离线 OCR 识别 · 置信度 91%（仅本机处理）」 | `11-phone-ocr-confirm-clean.png` |
| B. 同一账单重复触发截图 OCR | 金额 8860 的记录仍只有 **1 条**（Dedup + 附近金额查重生效） | 同上 |
| C. 同页两个金额（¥88.60 与 ¥66.60）字段冲突，且「无需确认直接提交」已开启 | 记录为 `PENDING`，红字提示 `OCR 检出多个金额候选（¥66.6 与 ¥88.6）；已禁止静默提交，请核对后手动保存`；`debug_launch_times` 未变、钱迹未被调起、焦点在助手确认面板 | `12-phone-ocr-conflict-blocked.png` |
| D1. `FLAG_SECURE` 安全窗口 | 0 条新记录，弹出「当前页面暂不支持自动识别」提示 | `13-phone-secure-window-fallback.png` |
| D2. 纯黑屏页面 | 0 条新记录，提示原因「截图为黑屏或空白（可能被系统遮蔽）。未进行 OCR。」 | `13b-phone-black-fallback.png` |
| D3. 非账单聊天像素页 | 0 条新记录，提示原因「未识别到微信『支付成功/付款成功』账单特征（非目标账单页），已丢弃结果」 | `13c-phone-chat-fallback.png` |
| E. 开启飞行模式 → 离线安装 APK → `pm clear` 清数据首次冷启动 → 截图识别 | 飞行模式全程保持开启；APK 离线安装成功；清数据后首次冷启动直接加载本地模型识别成功（金额 8860 分、商户正确、置信度 0.91）；测试后自动关闭飞行模式恢复原网络状态 | `14-phone-ocr-airplane-mode.png`（可见飞行模式图标） |

测试期间顺带发现并修复的真实缺陷：

1. `AutoOcrThrottle` 初始时间戳用 `Long.MIN_VALUE` 导致减法溢出，`allow()` 永远返回 false，自动 OCR 节流形同虚设——改为可空时间戳后由单测验证通过。
2. 截图前临时 `dismiss()` 底部浮窗在 HyperOS 上会触发窗口移除竞态，导致约 250ms 后 `takeScreenshot` 取到黑帧误判「黑屏或空白」。已改为截图期间不动浮窗，并把 ROI 限制在高度 6%~68%（底部提示卡天然在 ROI 之外），彻底消除该竞态。
3. 无障碍 `rootInActiveWindow` 会被助手自身弹出的确认面板抢占，节点解析改用按目标包名匹配的 `TYPE_APPLICATION` 窗口根节点，避免把助手自己的面板当成微信页面解析。

### 5. OCR 已知边界（如实说明，未宣称解决）

- **纯低置信度真实图像样本**：本机 PP-OCRv4 模型对温和模糊合成样本的字符置信度仍给出 0.919，未能在合成样本上压到 `< 0.80` 阈值；`< 0.80` 强制进入确认面板的逻辑已由 JVM 单元测试直接覆盖（0.5 → 必须确认；0.95 + 冲突 → 必须确认；0.95 无冲突 → 可直提）。真机上若遇到低置信或金额候选冲突，面板红字提示与禁静默提交已实测生效。
- **小米支付保护开关两种状态**：属于系统级保护开关，需用户按 T20 手动开关系统「支付保护」后验证回退表现，AI 未改动用户该开关，标记为**待真机验证**。
- **真微信 8.0.81 真实支付成功页**：节点被微信服务端限制返回空根树已实测确认；真实扣款后的支付成功页像素布局（含隐藏敏感信息折叠、数字字体差异）未用真实交易验证 OCR 全链路准确率，按手动清单 T13/T15/T12 验证。

---

## 六、自动遍历同步实现要点

### 1. 状态机与记录字段

状态枚举严格采用：

`IDLE → EXPENSE_PARENTS → EXPENSE_CHILDREN → INCOME_PARENTS → INCOME_CHILDREN → ACCOUNTS → PREVIEW → APPLY / CANCEL`

状态机实例（纯 Kotlin `AutoSyncMachine`，无 Android 依赖可直接单测）在每次 `step(SyncObservation)` 中维护并对外暴露：

- 当前收支类型 `billType`、当前一级分类 `currentParent`
- 当前页面摘要 `pageDigest`（节点文本+位置序列 SHA-256 前 12 hex；列表结束判定用可见分类标签与坐标摘要）
- 已处理项目键 `processedKeys`（包含父分类处理键 `p|type|name` 与分类/账户/分组键，重名不会反复点击）
- 连续无变化次数 `consecutiveNoChange`、总步骤数 `totalSteps`、是否已采集图标 `iconCaptured`、`skippedAlreadyExpandedCount`（已展开跳过计数）

### 2. 终止与防改数据安全红线

- 终止条件全覆盖：列表末尾（连续 2 次摘要不变）、当前可见已处理项全完成、最大项目数（600）/最大步骤数（220）/最大时长（240s）硬上限、用户停止（`requestStop()` 同步立即把状态置为 `PREVIEW` 部分结果，不再发任何点击）、切到其他 App、未知弹窗（成对出现「取消」与「确定/删除/允许」）、密码节点界面、截图或遍历异常。
- 点击安全：`ACTION_CLICK` 优先（失败才 `dispatchGesture` 点安全区内的 bounds 中心）；滚动 `ACTION_SCROLL_FORWARD` 优先（失败才滚动容器内滑动）；不使用硬编码坐标作为主要定位，按 label + bounds 容差匹配当前窗口节点。展开前先判断 `isExpanded == true`（含 `ACTION_COLLAPSE` 语义）或已有子项，已展开绝不点击；机器不生成任何指向 `添加/新增/编辑/删除/保存/新建/清空` 的 `ClickNode`，执行器层二次拦截这些词并跳过账户行点击（只展开 `isExpanded == false` 的分组头）。
- 页面特征防误判：分类页必须同时具备「支出」与「收入」页签及分类标题（避免把「我的」页或含「资产管理」按钮的页误判为分类/资产页）；账单编辑页（含「保存」+「再记」）绝不点击写入，直接 `PressBack` 返回。

### 3. 防遮挡、图标采集与数据安全

- **覆盖物处理**：同步期间屏幕只保留 `AutoSyncStopOverlay`（右上角可竖向拖动、可点「收起」变成 44dp 最小化小块「停」）。在每条点击、滚动与截图命令前，先通过 `removeViewImmediate` **把该窗口从 WindowManager 移除**（比 `View.INVISIBLE` 更彻底，不留下半透明残影或 HyperOS 白帧），等待 300~320ms 动画/图层释放后再操作，完成后若同步仍在进行才恢复显示。浮窗默认纵向位置在约 30% 屏高处、贴右缘，且可任意拖动，不会遮挡左上角返回与顶部页签。
- **图标裁剪**：按 `IconBoxFinder` 在标签同行左侧（优先）或正上方匹配 24~200px 小方块图标，裁剪坐标直接用节点 `bounds` 并限制在屏幕内，保存为 PNG 到私有目录 `files/icons/`；完整截图与裁剪小图都在 `finally` 中 `recycle()`，**只保存裁剪图标、不保存完整截图、不上传**。截图失败、安全窗口拒绝或裁剪异常返回空结果，分类/账户名称照常写入暂存区并保留本地图标映射（`iconKey` 兜底），不阻断名称同步。
- **暂存与预览**：所有采集只进 `SyncSession`（内存暂存 Map），预览前对 `LocalStore` 的 `categories`/`accounts` 零写入。停止、超时、切走其他 App 或异常中断得到的都是 `partial=true` 的「部分结果」，默认不允许 `applySync(false)`（返回 null）；只有完整遍历完成（`partial=false`）或用户在 UI 明确勾选「允许应用部分结果」后才能合并写入。合并逻辑 `confirmMerge()` 以现有本地数据为底做 map 合并，**缺失项完整保留、绝不自动删除**。

---

## 七、自动遍历同步测试验证记录

### 1. JVM 单元测试（已通过）

`AutoSyncMachineTest`（8 项）+ 原有与 OCR 单测共 **34 项全部通过**（`testDebugUnitTest` 0 失败 0 错误）：

- 一键自动走完支出 → 收入 → 账户与图标并进入 `PREVIEW(partial=false)`，应用后存在 `餐饮/::/三餐`、`工资/::/基本工资` 与账户项。
- 原本已展开的一级分类（`餐饮`、`交通`）**0 次被点击、不被折叠**，`skippedAlreadyExpandedCount >= 2`。
- 长列表滚动到末尾在不超过 2 次无变化滚动内停止，末尾分类也被处理到，总步骤数在上限内。
- 中途 `requestStop()` 立即进入部分预览，后续 `step` 无任何 `ClickNode`/`ScrollForward`，`applySync(false)` 返回 null 保持预览，只有 `applySync(true)` 才应用且保留原有缺失分类。
- 切换到外部包名（`com.android.settings`）与出现未知弹窗（取消+确定）立即终止，后续不再发点击/滚动/返回命令。
- `cancel()` 清空暂存区且不能产生应用结果；重名与恒定页面摘要下在上限内终止。
- 图标框匹配同行左侧图标，不错位到相邻行。

### 2. 真机模拟钱迹页端到端测试

> **状态：__AUTO_SYNC_PHONE_STATUS__**

__AUTO_SYNC_PHONE_DETAIL__
