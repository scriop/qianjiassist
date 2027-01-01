# 确认面板钱迹设计改进版、银行 Logo 与报销/优惠说明

## 改动概要

- 宿主保持 `GlassBottomSheet` + `ConfirmPanelContent`，`show: Boolean` 与关闭动画、`TimePickerDialogContent`（月/日/时/分四列 `NumberPicker`）均保留。
- 分类：`GlassCard` 内一级五列 `Button` 网格（58dp，选中 32dp `tertiaryContainer` 圆形底衬、20dp 图标、12sp 文字），小三角与二级面板同为 `secondaryVariant`，二级面板紧跟所选一级所在行下方展开（50dp 项高、20dp 图标、12sp 文字），仅分类区域内部垂直滚动。
- 备注金额卡与优惠输入卡固定同高 62dp（padding `14dp`/`10dp`）；优惠色集中在 `AppTheme.kt`（`discountSemanticColor` / `discountContainerColor`）。
- 四枚工具胶囊同一行：账户（20dp 银行/账户 Logo + 名称 + 下拉）／时间（今天 HH:mm 或 MM-dd HH:mm）／报销（支出可切换，开启为 `primary` 蓝底白勾 + 蓝字 + `tertiaryContainer` 底）／优惠（开启为浅绿底绿字 + 22dp 绿圆白 ×）。切到转账清空报销与优惠，报销在非支出类型关闭。
- 银行 Logo 本地资源（仅本机，Git 忽略）：`app/src/main/assets/icon_indexes/bank.json`（632 条银行条目，已排除数字货币/coin）与 `app/src/main/assets/icons/` 下 606 张银行 PNG；`AssetIconIndex.banks` 缓存加载，`IconLibraryMatcher.accountIcon` 按“同步 `iconFileName` 优先 → 银行精确/简称/词干/name2/name3 匹配 → 原通用账户图标回退”匹配，彩色原图不染色。

## 钱迹 URI 协议变化

- `BillDraft` 末尾新增 `reimburse: Boolean = false`、`couponCents: Long? = null`；`toDraft` 默认 false/null，不改数据库。
- `reimburse=true` 仅允许 `EXPENSE`，提交 `type=5`；禁止 `catechoose=1`，降级使用非空 `categoryPath`（`catename=一级/::/二级`）或不传分类让钱迹走默认分类。非支出传 `reimburse=true` 返回失败。
- `couponCents` 非空时必须 `> 0` 且 `<= amountCents`，否则返回失败（文案“优惠金额必须大于 0 且不能超过账单金额”），通过则传 `coupon`（`Money.centsToString`），绝不传 `fee`、`coupon=0` 或空串。未开启/未填写优惠不传 `coupon`。
- 转账不携带报销或优惠，原有 `money/time/remark/bookname/accountname/accountname2/showresult/tags/catename` 与 3 秒串行限制不变。

## 手动真机测试清单

前置条件：
1. 使用本机打包含本地 assets 的 Debug 包（`app/build/outputs/apk/debug/app-debug.apk`），包名 `com.qianjiassistant.app`；设备安装钱迹 App，已开启本助手无障碍/悬浮窗权限与自动记账服务。
2. 已同步或本地存在分类、账本与账户（至少含“招行信用卡”或“招商银行信用卡(8461)”及“微信”）；深浅色模式均可切换测试。

| 编号 | 步骤 | 预期结果 | 失败需反馈材料 |
|---|---|---|---|
| 1 | 打开确认弹窗，查看账户胶囊；切换账户到“微信” | 招行显示钱迹官方红圆 M 带条纹彩色 Logo（非橙色通用信用卡），20dp 原色不染色；“招行信用卡”全称不被过度截断；切到微信后变为微信图标。下拉列表项也带对应小 Logo | 浅色/深色截图 + 无障碍节点树（含账户 Button contentDescription） |
| 2 | 分别点第一行（如餐饮）与第二行（如住房等第二行一级）一级分类 | 二级面板紧跟所选一级所在行下一行展开，后续一级行顺延；小三角颜色与二级面板背景完全一致；一级 20dp 图标+12sp 字、二级 20dp+12sp 字，选中不铺整块背景；长列表只在分类卡内滚动，保存按钮始终可达 | 对应行展开截图 + 节点树 |
| 3 | 开启优惠，对比备注金额卡与优惠输入卡；切换浅色/深色 | 两卡严格等高（均 62dp），圆角一致；优惠标题/副标题两行不撑高卡片；金额 24sp 粗体右对齐、优惠 26sp 绿色右对齐，深浅色文字均清晰 | 浅/深对比截图 |
| 4 | 支出下点“报销”（出现蓝圆白勾+蓝字）后保存，并到钱迹查看生成的账单 | 钱迹实际生成报销账单（`type=5`），而非普通支出（`type=0`）；不弹钱迹选分类器，分类使用面板所选 `一级/::/二级`（或面板未选时钱迹默认分类） | 钱迹账单详情页截图 + 本面板提交前截图 |
| 5 | 开启优惠输入 `2.5` 保存并查看钱迹账单；再次打开弹窗开启优惠输入后点右侧绿色 ×，再保存 | 第一次钱迹账单原金额为 8.2（含优惠），带 `coupon=2.5`；点绿色 × 立即清空并收起优惠输入卡（不触发保存、不误拉钱迹），再保存的 URI 不含 `coupon` | 钱迹账单金额/优惠截图 + 本面板操作录屏或截图 |
| 6 | 优惠开启时分别输入 `0`、`-1`、`999`（大于金额 8.2）点保存 | 本面板提示“优惠金额必须大于 0 且不能超过账单金额”（或其他清晰校验错误），不拉起钱迹、不关闭弹窗、不置为提交中；输入框留空则不传 `coupon` 可正常保存 | 错误提示截图 |
| 7 | 切到“转账”，确认转入/转出账户并保存；另测试带 `tags` 的规则账单与非报销分类保存 | 转账不显示分类、报销、优惠，工具区显示转出/时间与转入账户；提交 URI 无 `type=5`、无 `coupon`、无 `catechoose`，`accountname`/`accountname2` 与 `tags` 透传正确；非报销时 `type` 仍为 0/1，`catename` 保持 `一级/::/二级` | 转账界面截图与钱迹结果截图 |
| 8 | 在未同步图标到钱迹（本机 `filesDir/icons/` 无对应文件）的账户上测试银行 Logo；再在已同步真实图标的账户上对比 | 未同步时也能从本机 assets 匹配显示银行彩色 Logo；用户已同步的真实 `iconFileName` 图标优先显示，不被内置银行 Logo 覆盖 | 两账户胶囊对比截图 |

## 验证记录

- `gradlew.bat testDebugUnitTest assembleDebug lintDebug --no-daemon`：通过（116 项单元测试 0 失败；lint 0 error）。
- 真机界面与钱迹实际落账结果：待真机验证。
