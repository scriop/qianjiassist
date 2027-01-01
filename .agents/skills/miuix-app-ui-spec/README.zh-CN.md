# miuix-app-ui-spec（可跨项目复用的 Miuix 组件与动画配方 Skill）

本 Skill 从当前已经上线并经过真机验证的 MyStock 应用 UI 代码中提炼出**与业务无关、其他 Compose Multiplatform / Android 项目可直接复用**的 Miuix 组件、布局与动画配方，所有参数已对齐 **Miuix `0.9.5-rc08`**（本地 tag 源码核对 + 项目真机落地实现）。

母版独立存放在 `C:\3.Personal\miuix-app-ui-spec\`，**未安装为全局 skill**，不会在普通会话里自动加载；其他项目按需复制或引入即可使用。片段中不含任何 MyStock 数据库、ViewModel、行情接口或业务路由依赖（路由示例使用通用 `AppRoute` 占位，业务页面名以注释/说明提示替换）。

## 一、包含哪些内容（文件清单）

- **`SKILL.md`**：适用范围与模块坐标说明（KMP `commonMain` 无后缀坐标）、8 条核心不可违背不变量（含按钮/卡片/弹窗/一镜到底/顶栏折叠规则）、参考文件路由表、交付前检查清单。
- **`references/tokens-and-components.md`**：自包含 `AppTheme` + `AppColors` 色板（浅底 `#F7F7F7` / 深底纯黑）、`colorScheme` 角色选用表（含 `tertiaryContainer` 激活浅蓝胶囊色对）、字体层级、12dp 间距网格与 `SmallTitle` 间距、当前默认 `18.dp` 内边距 20dp `squircleBorder` `AppCard` 完整代码（`PressFeedbackType.None` + `showIndication`）、完整 `FilterChips`（`TabRowWithContour` + 外描边）代码、40dp 首字兜底头像、涨跌色与 `formatPrice` 金额/币种格式与全局 `******` 打码规则。
- **`references/buttons-and-cards.md`（新增专篇）**：
  - **按钮选型决策表 + 可拷代码**：主色/次色 `Button`（`ButtonDefaults`）、等宽取消/确认 `FormActions`、紧凑 `AppTextAction`（`TextButton` 36dp）、44dp/24dp 扁平 `IconButton`（含 `ActionIconButton` 通用封装与状态色）、顶栏 `GlassIconButton` + 28dp `ChevronBackward` 返回路径、`GlassFloatingActionButton`（48dp 添加按钮）、编辑态顶栏 4 图标组（全选/删除/取消/确认，6dp 间距）的规范。
  - **菜单锚点按钮**：带 `glassPopupAnchor` + `glassPopupAnchorContent` 的图标触发按钮、72×45dp 固定宽文字下拉胶囊触发器（`Button` 内容 lambda + `DropdownArrowEndAction` + `squircleBorder`（`TextButton` 仅字符串重载），激活时 `tertiaryContainer` 色对）及其整胶囊 `anchorContent` 对应规则。
  - **卡片配方**：KPI 自由卡、固定 22dp 高度可交叉淡入的信息行（不跳行高）、72dp 列表卡浏览态（`BasicComponent` slots + 迷你折线）与编辑态（`Checkbox` + 红删除按钮）完整代码、分组 `SmallTitle` 外置卡片。
- **`references/animations-and-transitions.md`（新增动画专篇）**：
  - **动效令牌速查表**：`folmeSpring` 参数（0.3 / 0.22 response）、`PagerNavigationSpringSpec`、`tween(200)`、rc08 `commit` 弹簧刚度 300 等精确来源与用途。
  - **一镜到底（Expansion）完整闭环**：`NavTransitions.expansion` + `entry(transition, swipeDismiss = LeftToRight)` + `navTransitionSource` 可拷代码（含通用 `@Serializable sealed interface AppRoute : NavKey` 示例）；路由相等、多入口 `sourceKey` 前缀、整卡 20dp 与组内行 12dp 圆角、不透明 `surfaceContainer` 源色、目标页防跳行、键盘/编辑态/防重复压栈规则；底部悬浮栏在 Expansion 中隐藏与动画结束后恢复（`LocalNavTransitionScope.isRunning` + `shouldShowFloatingTabBar` 代码）并给出禁用反模式。
  - **点击/按压反馈规范**：卡片只给按压色反馈不缩放、列表 `animateItem`、底栏原生胶囊过渡与自定义图标覆盖对齐公式代码。
  - **长按拖拽排序**：完整 `reorderGesture` 代码（`detectDragGesturesAfterLongPress` + 64dp 阈值相邻交换 + `folmeSpring(0.3)` 回弹），`canDrag` 全量非筛选限制、与 `animateItem` 挂载顺序、独立草稿排序二级页变体。
  - **`HorizontalPager` 与悬浮栏动画**：原生 Pager 拦截与弹簧参数、**首帧后逐帧预热页面**（`beyondViewportPageCount` 1→4 按帧递增）可拷代码、`keepConstraintsWhile` 约束冻结、`MainPagerState` 选择协调器完整代码、底部栏 `AnimatedVisibility` 滑入滑出与回顶部并行弹簧展开。
  - **顶栏折叠与刷新/搜索动效**：右上角 actions 按 `collapsedFraction` 位移淡入淡出精确公式、短内容 `heightOffset` 拉回、冷启动状态栏 inset 竞态防首卡重叠规则、`PullToRefresh` 单消费链 + rc08 仍有 36dp 预留槽的抵消代码、`GlassSearchOverlay` 原生 400ms 配合参数、更新日志文字上下 `DstIn` 渐变渐隐代码（附顺序与颜色坑）。
- **`references/shells-pager-and-motion.md`**：`rememberPageBackdrop()` 与不共享 `LayerBackdrop` 规则、`deferredPageContentPadding` 延迟读取 Padding 代码、当前版 `MainPage` 与 `SecondaryPage` 完整骨架（含 `overlay` 在录制层之外、状态栏 inset 门控）、**顶栏渐变模糊（Progressive Blur）专节**（`progressiveBlur` 默认 false 需显式 true、两要素生效条件、`bandOverhang`/`titleBlurRadius`/`ProgressiveBlurRadius` 区别、模糊带强度随大标题折叠或内容滚动两种进度来源）、`GlassNavigationBar` 尺寸常量与 rc08 `GlassCapsule(1f)` 说明。
- **`references/forms-dialogs-menus.md`**：`rememberSyncedTextFieldState` 双向同步、`AppSingleLineTextField`（`GlassTextField`）与数字过滤 `NumberField`、密码/Key 等长掩码显示建议、等宽表单动作与校验位置、`Selector`（`GlassDropdownPreference` + `entry` 重载说明（RC07 引入、RC08 沿用））、`GlassIconDropdownMenu` 完整宿主代码（单选 `collapseOnSelection` 与多开关 `false` 配合动作项手动关菜单的区别、anchor 副本规则）、`GlassDialog` 与 `OverlayDialog(surface = glassDialogSurface(backdrop), motion = DialogMotion.Default)` 经 rc08 签名核实的完整代码。
- **`references/lists-charts-and-states.md`**：`BasicComponent` 列表与当前顶栏编辑态操作归属、切筛选清空选中安全规则、`Canvas` 图表精确线宽/渐变/光晕/虚线/买卖点叠加参数（含美股盘前盘中盘后分隔做法）、原生启动页 + 本地快照一次读取再订阅 Flow 的无占位冷启动、当前 `EmptyState` 精确代码、筛选空与数据空文案区分、有缓存失败与无缓存失败不同表现、无障碍/减少动画/深浅色验证规范。

## 二、刻意剔除的 MyStock 业务专属内容

没有写进通用 Skill：股票/基金代码、持仓与 XIRR 财务公式、东财/腾讯/CNBC/Gitee 接口与令牌规则、MyStock 专属路由与深链细节、提醒阈值去重规则、Beta 版本自增脚本等。通用的是**组件选型、尺寸参数、层级/录制关系、动画参数与状态编排手法**。

## 三、优先级约定

**用户明确需求 > 目标项目 `AGENTS.md` 与专属 UIUX Skill > 本通用 Skill**。在 MyStock 仓库内改 UI 仍以项目 `mystock-uiux` 为准；在其他 App 中应用本配方时，如与目标项目既有强制规范冲突，以目标项目规范为准。

## 四、在其他项目 / 其他工具中如何使用（已按 Kimi Code 官方文档核对）

**“用不用放到其他项目自己的 skill 路径下”取决于你想用哪种方式加载，不是必须放。** 四种方式按推荐度排序：

### 方式 1：复制进目标项目自己的 skill 目录（最标准，适合希望自动触发）

把整个 `miuix-app-ui-spec/` 文件夹复制到目标项目的下面任一位置（注意保持子目录下有 `SKILL.md`）：

- `<目标项目>/.agents/skills/miuix-app-ui-spec/`（推荐，各 AI 工具通用的项目 skill 目录）
- 或 `<目标项目>/.kimi-code/skills/miuix-app-ui-spec/`

效果与注意点：
- 注册为 **Project 级 skill**（优先级 Project > User > Extra > Built-in），只在那个项目里生效；模型按 `description`/`whenToUse` 自动调用，也可手动 `/skill:miuix-app-ui-spec` 调用。
- 官方说明：扫描目录中 skill 文件变化会自动重载 skill 目录，改文件本身通常无需重启。
- 缺点：它是副本——母版 `C:\3.Personal\miuix-app-ui-spec` 以后更新时，各项目的副本不会自动跟着更新，需要重新复制覆盖。

### 方式 2：不复制，在目标项目 `AGENTS.md` 加一行母版路径（免复制、永远同步母版，且不全局暴露）

在目标项目根目录的 `AGENTS.md` 加一行：

```markdown
- 涉及 Miuix UI、按钮、卡片、组件、动画（一镜到底、滑动、点击、拖拽）设计或实现时，先读取 `C:/3.Personal/miuix-app-ui-spec/SKILL.md`，并按其 Reference Map 用 Read 读取对应的 references/*.md。
```

效果：每次会话自动注入 `AGENTS.md`，模型会自动去读这个外部母版；不复制文件、母版改了立刻生效，也不会把 skill 暴露给其他项目。代价是不会出现在 `/` 的 skill 菜单里，不能用 `/skill:miuix-app-ui-spec` 手动调用。

### 方式 3：临时用一次——开发提示词里直接给路径（零配置）

在任意项目会话里写：

```text
请参考 C:/3.Personal/miuix-app-ui-spec/SKILL.md 及其 references/ 下相关文档（按钮卡片看 buttons-and-cards.md，动画看 animations-and-transitions.md），完成本次界面开发。
```

无需放进任何 skill 目录，也不用改配置；只是每次新任务要自己提一句（写进 `AGENTS.md` 后连这一步也省了）。

### 方式 4：用户级 `extra_skill_dirs` 或用户 skill 目录（跨项目自动注册，全局生效）

官方文档核实（`skills.html`、`config-files.html`、`overrides.html`）：

- **`extra_skill_dirs`** 字段真实存在，但 **Kimi Code 只读取用户级 `~/.kimi-code/config.toml`，没有项目级 `config.toml` 机制**（之前旧版 README 写“在项目 `.kimi-code/config.toml` 里配置”有误，已修正）。
- 它指向的是 **skill 扫描父目录**（结构是 `父目录/子目录/SKILL.md`），不是 skill 文件夹本身。想作为 Extra 加载时在 `~/.kimi-code/config.toml` 顶层写：
  ```toml
  extra_skill_dirs = ["C:/3.Personal"]
  ```
  当前 `C:\3.Personal` 一级子目录里只有 `miuix-app-ui-spec/` 带 `SKILL.md`，所以只会扫到这一个；若以后在 `C:\3.Personal` 一级放了其他 skill 目录也会一并扫入（也可单独建一个干净父目录专门放它）。
- 因为写在**用户级配置**里，它对**所有项目**生效（作用域为 Extra，优先级最低，不会顶掉同名 Project/User skill）。如果你不想全局暴露，用方式 1 或方式 2 即可。
- 若以后确实希望所有项目高优先级自动加载它，也可把整个文件夹复制到用户级目录 `C:/Users/scrip/.agents/skills/` 或 `~/.kimi-code/skills/`（跨所有项目可见）。

### 其他 AI 工具（Claude Code / Codex 等）

复制整个目录到对应项目的 skills 目录（如 `<项目>/.claude/skills/miuix-app-ui-spec/`），或直接读取 `SKILL.md` 和 `references/*.md`。纯 Markdown + Kotlin 片段，不依赖平台脚本或钩子。

## 五、维护建议

- 本目录是**唯一母版**。以后 MyStock 又沉淀出经过真机验证的通用组件或动画模式，只更新本目录并保持 `Miuix` 版本 pin 与当时真实依赖一致。
- 查 Miuix 源码核对参数时，按本机规则读取本地源码目录 `C:\3.Personal\develop\miuix`（不从 GitHub 读取 Miuix 项目内容）。
