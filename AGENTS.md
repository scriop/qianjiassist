# 项目规范

## 依赖与本地源码

- 添加任何库、引擎、模型或工具前，先检查 `C:\3.Personal\develop` 是否已有兼容实现，核实版本、Android/ABI、接入方式和许可证后优先复用。
- 钱迹原版图标（分类、账户类型、银行 Logo）与逆向工程资料已放在项目内 `qianji-icons/` 与 `qianji-re-work/`，取用前先加载项目 Skill `qianji-icons`（目录 `.agents/skills/qianji-icons/`）；这两个目录已在 `.gitignore` 排除，禁止提交 Git 或上传公开仓库。
- UI 必须以本地 `C:\3.Personal\develop\miuix` 的 `0.9.5-rc08` 源码、Demo 和默认值为准。
- 所有 UI/UX、视觉、布局、组件、滚动和动画改造，必须先加载项目的 `miuix-components` 与 `miuix-guidelines`，并阅读受影响页面及其共享宿主，不能直接按 Material 3 或其他项目的样式改造。

## Miuix 组件优先

- **每个组件在选用前都必须先检查本地 Miuix 是否已有可用实现**：按钮、图标、卡片、文本、输入框、选择器、弹窗、导航、列表、顶栏和动画均须先核对组件目录、源码、Demo 及 Defaults，再决定复用或自定义。已有组件不得用 Material 控件或自定义 View 替代。
- 颜色使用 `MiuixTheme.colorScheme`，文字使用 `MiuixTheme.textStyles`，不得在各页面散落硬编码色值和字号。
- 按钮使用 Miuix `Button` / `TextButton` / `IconButton`，普通按钮保持默认 `50dp` 高度、`16dp` 圆角，图标按钮至少 `44dp` 触控区。
- 普通卡片使用 `Card`（默认 `16dp`），Glass 弹窗内使用 `GlassCard`（默认 `20dp`）；分组使用 `SmallTitle + Card`，页面左右和卡片底部间距为 `12dp`。
- 设置和表单选择优先使用对应的 Preference、Dropdown、Switch、SearchBar、TabRow 等组件，不用文字块模拟控件。
- 仅当本地组件确实缺少所需能力时才允许自定义，并记录缺失能力、替代方案和验证结果。

## 分类选择专项

- 一级分类容器使用 `GlassCard`，分类项使用 Miuix `Button` / `IconButton` 或其他适用组件及其默认按压、选中、禁用状态，禁止用裸 `Column.clickable` 或普通文字块冒充分类按钮。
- 五列网格只用于数量较少的分类；长列表必须可滚动或改用下拉选择，不能为保持五列而裁切分类和破坏可读性。
- 二级分类默认优先使用 `TabRowWithContour` 或合适的 Glass 分段组件。确认面板（`ConfirmPanel`）采用已确认的钱迹布局改进版：一级五列网格（`Miuix Button`，选中 32dp `tertiaryContainer` 圆形底衬 + 20dp 图标 + 12sp 文字 + 与二级面板同色的 `secondaryVariant` 小三角），二级面板紧跟所选一级所在行下方内嵌展开（`secondaryVariant` 背景五列网格），仅在分类卡内部垂直滚动。
- 分类提交路径继续使用钱迹 `一级/::/二级` 格式，视觉样式不得改变业务校验。
- 参考钱迹的信息层级和操作流程时，只借鉴结构，不复制其非 Miuix 的按钮、颜色、卡片或动画实现。

## 布局、弹窗与动画

- 每页只有一个主要垂直滚动所有者和一个匹配的 `MiuixScrollBehavior`，`nestedScrollConnection` 只挂载一次。
- 顶栏、内容、底部导航和 IME 的 Insets 只计算并消费一次，最后一条内容和保存操作必须可达。
- 弹窗使用对应的 Overlay/Window/Glass 宿主，保持 `show: Boolean` 控制及退出动画，不用 `if (show)` 销毁弹窗。
- 页面切换、导航胶囊、按钮反馈、弹窗和列表动画优先使用 Miuix 默认行为，不添加无必要的自定义时长、透明度和缩放。
- 同步悬浮操作条不得反复创建窗口、切换透明度或闪烁；普通点击和滚动保持稳定，只在图标截图批次期间隐藏。

## 性能与验证

- 新增或修改页面时检查首次组合、隐藏页释放、Backdrop 录制范围、主线程图片解码和全屏模糊开销，避免切换时重复创建和全屏重绘。
- 构建、单元测试和静态检查由 AI 执行，不向用户甩 Gradle 或环境配置命令。
- 真机测试优先提供手动测试清单，包含前置条件、步骤、预期结果和需反馈的截图或节点树；未验证项明确标记“待真机验证”，不得宣称完成。

## Git 仓库与代码同步规范（参考 hupu / yiyu-repo-sync 落地）

- 本仓库源码唯一同步远端为 GitHub `origin` → `https://github.com/scriop/qianjiassist.git`，本地分支 `main`。当前已配置，**未经用户明确要求不得擅自改远端、添加 Gitee 源码仓库、添加第二 push URL、执行 `git add` / `git commit` / `git push`**。
- 源码托管与安装包发布严格分离：GitHub 存源码，Gitee `https://gitee.com/scrip_shr/release` 只放 Release、APK 附件、`latest.json`、根 `README.md` 与 `QianjiAssistant-README-<version>.md` 日志文档。**严禁向 `scrip_shr/release` 推送任何应用源码、目录、压缩包或本仓库分支**；发布脚本的 `target_commitish=main` 指 `release` 仓库自己的 `main`。
- 凡涉及 commit、push、同步 GitHub、配置/修改 git remote，先加载并遵守项目 Skill `.agents/skills/qianjiassist-repo-sync/SKILL.md`：
  - 用户只说「提交代码」时才 commit；只说「同步 GitHub / 推送」时才 `git push origin main`（首次可 `-u`）。说「发布正式版 / 发 Beta」不等于授权推送本源码仓库，除非用户同时要求。
  - 推送前检查 `git remote -v`、`git status --short` 与 `.gitignore` 生效情况；扫描待提交文件中的私钥、token 与明文密码模式（只报路径和模式，不回显疑似密钥）。
  - `key.properties`、`*.jks`、`*.keystore`、`local.properties`、`.gradle/`、`build/`、`app/build/` 绝不入库；`qianji-icons/`、`qianji-re-work/`、`app/src/main/assets/icons/`、`app/src/main/assets/icon_indexes/` 以及原型里内嵌钱迹官方图标的生成文件也已忽略，**禁止 `git add -f`**。原型里引用了官方图标的展示脚本可以提交，但缺失本地图标时的构建/出图脚本应给出清晰提示，不能为了可复现而上传官方 PNG。
  - 默认禁止 `git push --force` / `--force-with-lease`。凭据只用 Git Credential Manager，不写入 URL、命令参数或日志；完成后如实汇报实际 git 命令、HEAD commit 与是否已推送。

## 发版与构建配置约定（参考 hupu，并遵循本机全局规范）

### 1. 固定身份与发布工具

- **包名 `applicationId`**：固定 `com.qianjiassistant.app`，不得随意变更（变更会导致无法覆盖安装）。
- **`<AppName>`**：固定 `QianjiAssistant`（无空格 ASCII，所有版本不变）；**`<app-id>` / Tag 前缀**：固定 `qianjiassist/`（已登记到全局 `C:\Users\scrip\.agents\AGENTS.md` 与 `app-release-publish` Skill 的 `<app-id>` 表）。
- 正式版 Tag：`qianjiassist/v<versionName>`，Release 标题：`QianjiAssistant <versionName>`（不带 v），正式版 APK：`QianjiAssistant-<versionName>-release.apk`；Beta APK：`QianjiAssistant-<完整Beta版本>-debug.apk`（如 `QianjiAssistant-1.0.1-beta.1-debug.apk`）。
- 发布仓库根目录日志文档：`QianjiAssistant-README-<最新版本号>.md`（仓库内始终只有该 App 一份，内容累积全部历史）。
- 发布统一调用全局 `app-release-publish` Skill 和脚本 `C:\Users\scrip\.kimi-code\skills\app-release-publish\scripts\gitee_release.py`，发布参数固定使用 `--app-id qianjiassist --app-name QianjiAssistant`（禁止用包名、中文名或临时前缀代替）。**AI 负责全部命令与发布执行，绝不把 Python/Gradle 命令甩给用户**。

### 2. 签名一致性（当前状态与红线）

- `app/build.gradle.kts` 已按 `hupu` 方式接入根目录 `key.properties`（字段 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`），配置名 `qianjiSigning`：当 `key.properties` 存在时 `debug` 与 `release` 共用同一把签名，不存在时回退默认 debug 签名。
- **当前仓库没有 `key.properties`，属于 debug 回退签名状态**。2026-12-31 实测本机回退生成的 debug 与 release 证书 SHA-256 均为 `259b405f17495f7ff9c15495130303e2281b9528fcc4e018c4e60e26d39c1482`（与 `hupu` 记录的 OneField 证书指纹一致），说明本机 `debug.keystore` 并非 Android 默认指纹或已被本机统一替换；**换电脑或更换 debug.keystore 后指纹会改变**。`storeFile` 推荐写绝对路径并放在仓库外（如 `C:/3.Personal/<app>-signing/` 下），密码只存于 `key.properties` 或离线备份目录，不写入任何仓库文件（公开证书指纹除外）。
- **首次正式发版前必须先固定正式签名并记录公开证书 SHA-256**：若本机已有用户安装的旧包是默认 debug 签名，换用新正式 keystore 后不能覆盖安装，必须先明确告知用户并备份数据。之后不得再换签名。
- 发布前用 `C:\3.Personal\develop\android-sdk\build-tools\36.0.0\apksigner.bat verify --print-certs` 对比新 APK 与上一正式版/线上 APK 的证书指纹；用 `aapt.exe dump badging` 核对包内 `versionName` 与发布参数完全一致。绝不打印 `key.properties` 内容或密码。

### 3. 版本号与 Beta 生成（与 `hupu` 同一机制）

- 正式基线写在 `app/build.gradle.kts` 顶部 `releaseVersionCode` 与 `releaseVersionName`（`1.0.1` 正式版（内置图标库重发）对应 `releaseVersionCode = 144` / `"1.0.1"`，高于全部已分发 Beta 的 versionCode；后续正式版必须在此基础上继续严格递增）。发新正式版前先更新这两处，**`releaseVersionCode` 必须严格递增，且同时大于所有已分发/已装机 Beta 与本机 `build/beta-version.properties` 记录的最大 `versionCode`**（机制与 `huJrs` 完全一致，正式包取手动基线、不自动取持久化最大值；绝不能低于本机已分发的高 `versionCode` Beta）。
- 只有 Gradle 任务请求了 `assembleDebug` 或 `installDebug` 时才生成 Beta：基线为下一补丁号 `X.Y.(Z+1)-beta.N`，`versionName` 与递增后的 `versionCode` 持久化到 `build/beta-version.properties`（已被 `build/` 忽略），每次 `assembleDebug` 递增 Beta 序号且 `versionCode` 严格递增。`assembleRelease` 将 Beta 显示序号重置为 0，但不回退持久化最大 `versionCode`。
- `testDebugUnitTest`、`lintDebug`、IDE sync 等非 APK 打包任务不修改 `beta-version.properties`，版本字段使用正式基线，保证单测版本稳定。
- **不要把 `assembleDebug` 与 `assembleRelease` 放在同一条 Gradle 命令里混跑**（Beta 判定按整个 Gradle 调用的任务列表计算）。正式发版前分开执行：
  - `.\gradlew.bat testDebugUnitTest lintDebug --no-daemon`
  - `.\gradlew.bat assembleRelease --no-daemon --max-workers=1 -Dkotlin.compiler.execution.strategy=in-process`（本机实测默认并发构建在 `lintVitalAnalyzeRelease` 中触发 lint 自身 `AsyncExecutionService` 异常；加上述参数后含 `lintVitalRelease` 完整通过，不要直接关闭 lint）
- 本地原始产物仍是 `app/build/outputs/apk/debug/app-debug.apk` / `release/app-release.apk`；需要分发时复制重命名到临时目录，不修改或覆盖原始构建产物。

### 4. 正式版与 Beta 发布闭环

1. **用户确认门槛**：未经用户明确确认版本号与当前版本更新内容，绝不加 `--yes` 真实发布、绝不删除远端 Release 记录。发布意图与版本已明确时，先跑 `--dry-run` 预览；摘要无误后由 AI 自己加 `--yes` 执行，不向用户甩脚本命令。
2. **发版前法律检查**：每次正式发版前调用/参考 `app-legal-disclaimer`，确认用户协议、免责声明（含非商业与自愿赞助边界或许可证边界）、隐私政策与真实代码行为一致。应用内「关于」页已提供用户协议、免责声明、隐私政策与第三方许可（`core/AboutLegalContent.kt`），发版前须核对其与当前代码行为一致（含仅用于检查更新的 INTERNET 权限）。
3. **官方图标版权边界**：钱迹原版分类、账户类型与银行 Logo 只限用户本人本机个人使用。不得把 `qianji-icons/`、`qianji-re-work/`、`app/src/main/assets/icons/` 或 `icon_indexes/` 目录及其中 PNG 提交进 GitHub 源码仓库（`.gitignore` 必须保持忽略）。**用户已于 2027-01-02 明确指示**：正式安装包需要内置该图标库供图标选择器与分类/账户/银行匹配使用（用户声明仅个人自用、不滥用），因此本机 `assembleRelease` 构建正式 APK 时保留 `src/main/assets/icons/` 与 `icon_indexes/` 一起打包；Gitee Release 链接虽技术上可匿名访问，但发布说明与用户协议/免责声明中继续保留第三方图标版权归属与仅限个人使用声明，不在 Git 仓库散播图标源文件。
4. **正式版标准**：
   - Release 列表中 `qianjiassist/` 前缀下只保留 1 条最新正式 Release、1 个规范命名 APK 附件，其他 App 的 Release 一律不动；不 `git push --delete` tag。
   - Release 正文只写当前版本，按 `**新增**`、`**优化**`、`**修复**`、`**其他**` 分组、组间空行、空组省略；同一文本写入 `latest.json` 的 `notes`。仓库根目录 `QianjiAssistant-README-<版本>.md` 累积全部历史并按全局规范写 `> 最近更新` 与 `> 更新时间`（`### vX.Y.Z` 标题行绝不加时间）。
   - 严格按全局安全顺序：文档提交（不改 `latest.json`）→ 新 Release + 单 APK → 回下载验证字节大小与 SHA-256 → 提交 `latest.json`（只改 `apps["qianjiassist"]`，保留其他 App 键）并匿名验证 `raw/main/latest.json` 与下载 SHA-256 → 最后才清理本前缀其他旧 Release 并断言恰好剩 1 条。任一步失败保留旧 Release 兜底。
5. **Beta 隔离**：Beta 默认只在本地／真机 `adb install -r` 分发，不上传共享仓库。用户明确要求共享 Beta 时走 `--channel beta`、`prerelease=true`、tag `qianjiassist/v<完整Beta版本>`、单个 `-debug.apk` 附件，**绝不删除现有正式版 Release**。下一次正式版发布清理本前缀下非当前旧条目（含残留 Beta），恢复每 App 一条正式版。
6. **凭据**：Gitee 写操作 token 由发布脚本从 `GITEE_TOKEN`（可选）或 GCM 内存自动读取，禁止打印、落盘或写进命令行历史；文档提交走 Git push（GCM，`GIT_TERMINAL_PROMPT=0`、`GCM_INTERACTIVE=never`）。

### 5. 检查更新与本项目离线隐私边界

- 用户已于 **2027-01-01 明确批准**新增 `INTERNET` 权限，仅用于匿名「检查更新」与下载更新 APK（同时声明 `REQUEST_INSTALL_PACKAGES` 用于调起系统安装器）。记账识别、规则匹配、离线 OCR 与钱迹同步仍然完全在本机离线运行，**绝不联网上传任何账单、金额、商户、截图或设备数据**，也不引入 OkHttp / Ktor 网络框架（用 JDK `HttpURLConnection` + IO 协程）。
- App 内检查更新已实现并遵守全局规范：仅匿名请求、不带 `Authorization` / `Cookie`、绝不读取数据同步 token；首选 `https://gitee.com/scrip_shr/release/raw/main/latest.json`（强制校验 `schemaVersion == 1`、`apps["qianjiassist"]`、64 位 hex `sha256`、`https://gitee.com/` 开头 `apkUrl`、无路径分隔符的 `.apk` 文件名），失败或缺项回退分页 Releases API 并按 `tag_name.startsWith("qianjiassist/")` 过滤（排除 `prerelease=true` 与 `-beta`）；版本比较按分段整数、正式版高于同基线 Beta（禁止字符串字典序、禁用仓库级 `/releases/latest`）；下载统一走系统 `DownloadManager` 并在 IO 线程流式 SHA-256 校验（不一致删文件）；启动自动检查失败全部静默，手动检查遇 403/429 提示「检查更新繁忙，请稍后再试」，手动无更新提示「当前已是最新版本」。代码入口：`core/update/`、`data/UpdateChecker.kt`、`data/UpdateController.kt`、`ui/UpdateAvailableDialog.kt`。
- 应用内「关于 → 当前版本日志」**只保留当前版本**（唯一正文来源 `app/src/main/assets/release_notes/current.md`）；完整历史只在 Gitee 仓库 `QianjiAssistant-README-<version>.md`。关于页已内置用户协议、免责声明与隐私政策，发版前若新增权限或联网行为须同步更新隐私政策与 README。
