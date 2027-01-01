# Logo「方案 C · 正负反相环」替换说明与手动测试清单

> 本轮按约束**原样复制**设计会话已定稿的 `design/logo-redesign/adaptive-c/` 资源（全部复制文件经 SHA-256 校验与源文件字节级一致），未重画、未改写任何 `pathData` 坐标或颜色。未改动 `AndroidManifest.xml`、包名、签名或业务代码；**本轮未打包 APK、未递增 Beta 号（`build/beta-version.properties` 保持 `versionCode=54` / `betaVersion=7` 不变）、未安装到真机**。

## 一、实际新增 / 覆盖 / 删除文件清单

1. **新增 3 个 drawable 矢量 XML**（源目录新建目录 `app/src/main/res/drawable/` 后复制）：
   - `app/src/main/res/drawable/ic_launcher_bg.xml`（浅冰白 `#F2F7FF` 背景层）
   - `app/src/main/res/drawable/ic_launcher_fg.xml`（前景渐变蓝圆盘 + 钱迹原版 `$` 白标 + 轨道环 + 卫星珠）
   - `app/src/main/res/drawable/ic_launcher_mono.xml`（`evenOdd` 单色镂空 `$` 主题染色层）
2. **覆盖 2 个 adaptive-icon 声明 XML**（SHA-256 与源一致，`background`/`foreground`/`monochrome` 均改指 `@drawable/ic_launcher_*`）：
   - `app/src/main/res/mipmap-anydpi/ic_launcher.xml`
   - `app/src/main/res/mipmap-anydpi/ic_launcher_round.xml`
3. **覆盖 legacy PNG 回退图标（实际共 10 张）**：
   - 5 个密度目录（`mipmap-mdpi`、`mipmap-hdpi`、`mipmap-xhdpi`、`mipmap-xxhdpi`、`mipmap-xxxhdpi`）各 2 张：`ic_launcher.png` 与 `ic_launcher_round.png`（48 / 72 / 96 / 144 / 192 正方形像素已逐张用 PNG IHDR 校验）。
   - 说明：源目录 `adaptive-c/mipmap-*` 总共只有这 5×2=10 张 PNG，已全部复制且 SHA-256 一致；提示词第 3/6 节写的「共 20 张」为把旧版每目录 4 张位图混算的数量笔误，源目录中不存在另外 10 张 legacy PNG。
4. **删除已无引用的 10 张旧位图**（确认 0 引用后删除）：
   - 覆盖 anydpi 后先用脚本扫描 `app/src/main/` 全部非 PNG 文件（覆盖 `@mipmap/ic_launcher_*` 与 `R.mipmap.*` 引用形式），结果 0 引用；删除后再用 ripgrep 全目录复核 `ic_launcher_foreground|ic_launcher_background` 仍为 0 匹配。
   - 删除 `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher_foreground.png` 与 `ic_launcher_background.png` 共 10 张。各密度目录现仅保留 `ic_launcher.png` 与 `ic_launcher_round.png`。
5. **未打包进 res 的参考图**：`verify-fg-stack-1024.png`、`verify-monochrome-1024.png` 仍留在 `design/` 下未复制进 `app/src/main/res`。

## 二、编译与资源 / 测试 / lint 结果（AI 已执行）

- `.\gradlew.bat :app:packageDebugResources --no-daemon` → **BUILD SUCCESSFUL**（aapt2 成功编译 3 个 VectorDrawable 含 `<aapt:attr>` 渐变与 adaptive-icon 引用，资源语法与 `@drawable/` 引用全部有效）。
- `.\gradlew.bat testDebugUnitTest lintDebug --no-daemon` → **BUILD SUCCESSFUL**
  - 单元测试：**186 项，0 失败、0 错误**。
  - `lintDebug`：**0 Error、37 Warning**。其中 36 条为原有存量警告，新增 1 条为定稿矢量 `drawable/ic_launcher_mono.xml` 自带的 `VectorPath`（路径长度 3165 字符的性能建议提示）。按本任务「不得改写任何 `pathData` 坐标」红线保留原文件字节不变，未做 suppress 或改坐标。
- 未运行 `assembleDebug` / `installDebug`，未执行任何 `adb install`，未做任何 `git add` / `commit` / `push`。

## 三、间距与字体大小 Miuix 规范核查结果（已顺手落地的修正）

对照本地 `miuix-guidelines/references/rules/design-system.md` 与 `AppTheme.kt` 的 `textStyles` 映射：
- 分组卡片外部间距：统一为左右 `12.dp`、底部 `12.dp`（关于页 `ver_card`、`lic_list_card` 原先 `bottom = 0.dp` 已修正为 `12.dp`，卡后说明文字/页脚去掉额外 `top` 偏移，改为卡自带 `12.dp` 间距 + 底部 `12.dp`）。
- `SmallTitle` 内外边距：设置主页 4 处原先硬编码压缩为 `top/bottom = 3.dp` 的小标题内边距已恢复 Miuix 默认 `SmallTitleDefaults.InsideMargin = PaddingValues(28.dp, 8.dp)`。
- 字体角色统一使用 `MiuixTheme.textStyles`（项目已在 `AppTheme.kt` 集中映射：`footnote2 = 11.sp`、`footnote1 = 12.sp`）：
  - 规则 AI 弹层的「关键步骤」标签与隐私提示由 `footnote2.copy(fontSize = 11.sp)` 改为直接使用 `textStyles.footnote2`（11.sp 不变，去掉散落 `.sp` 覆盖）。
  - 许可证原文正文由 `body2.copy(fontSize = 12.sp, ...)` 改为 `textStyles.footnote1.copy(fontFamily = FontFamily.Monospace)`（使用项目 12.sp 的 footnote 角色，不硬编码字号）。
- 顶栏图标尺寸规范（`design-system.md`：Glass 顶栏图标 28.dp）：四个主页右上 `GlassIconButton` 图标（首页 `+`、规则 `+`、识别记录垃圾桶与放大镜）与多选左上 `Close` 统一为 **28.dp**；二级页返回 `GlassIconButton` 在 `navigationIcon` 槽内也是 28.dp `ChevronBackward`。
- 已确认保留的「用户明确指定例外」（不改）：批量栏紧凑按钮 40dp/14dp、AI 弹层「关键步骤」胶囊 `7dp/2dp` 内边距（均为用户提示词明确指定尺寸并经真机确认）；Logo 矢量内部尺寸属系统 adaptive-icon 规范。
- 另外确认「关于本软件」二级页的 Miuix 规范修改已在源码与**手机当前已安装的 `versionCode=54`** 包中生效：返回钮放回 `GlassTopAppBar` 原生 `navigationIcon` 槽（静止无圆底轮廓只显示 28.dp 箭头、上滑触发模糊后玻璃圆底淡入）；关于主页与许可证空态、JSON 编辑器原先强制的 `expandable = false` 已全部改为 `expandable = true`（大标题在返回钮下一行，不再与返回按钮挤同一行，上滑后折叠为居中小标题）。

## 四、手动真机测试清单（全部「待真机验证」）

> 本轮新 Logo 尚未打包安装到手机，待用户明确要求装机（`assembleDebug` + `adb install -r`）后执行以下验证。手机上当前 `versionCode=54` 包可直接复核「关于本软件」的返回钮与大标题布局及下述间距修正（间距修正除已装部分外，AI 页面与 28.dp 顶栏图标需下次装机生效）。

1. **桌面默认图标效果**：前置条件：已安装包含本轮资源的新包。步骤：回桌面查看图标，若桌面缓存旧图标则长按桌面空白处刷新或切换一次图标风格，并与钱迹 App 图标并排对比。预期：显示「浅冰白底 + 蓝色渐变圆盘白 `$` + 外圈蓝色闭合轨道环与右上卫星珠」，与钱迹原版「蓝底白圆蓝 `$`」明显区分。需反馈：桌面截图。
2. **图标形状遮罩适配**：步骤：在系统桌面/主题设置切换图标形状为圆角矩形（超椭圆）与正圆形。预期：轨道环、右上卫星珠与蓝圆 `$` 完整显示，不被圆形或圆角遮罩裁切掉卫星珠。需反馈：两种形状下的图标特写截图。
3. **HyperOS / Android 主题染色（monochrome）图标**：步骤：开启系统「图标染色 / 单色图标 / 主题图标」选项。预期：显示单色圆环 + 右上圆珠 + 圆盘内镂空 `$`，轮廓清晰，无实心糊块、不缺 `$` 镂空。需反馈：开启染色后的桌面截图。
4. **应用信息页与 legacy 回退入口一致性**：步骤：长按图标进「应用信息」（或系统设置-应用管理）查看图标，与桌面图标对比。预期：应用信息页与各处系统入口图标均为新方案 C 设计，`ic_launcher.png` / `ic_launcher_round.png` 为新 PNG，无旧图残留。
5. **（顺带复核已装机 v54 的关于页与顶栏规范）**：步骤：设置 → 关于本软件，观察静止态再向上滑动，再进用户协议/当前版本日志上滑。预期：返回钮与标题位置符合 Miuix——「关于」大标题独占一行位于返回钮下方；返回钮静止时无圆底只有 28.dp 箭头、上滑出毛玻璃后玻璃圆底淡入；上滑后小标题居中。预期外的样式请附页面名与截图。
