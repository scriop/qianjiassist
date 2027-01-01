---
name: qianjiassist-repo-sync
description: 钱迹自动记账助手（com.qianjiassistant.app）源码同步与提交约定：源码只同步到 GitHub origin（https://github.com/scriop/qianjiassist.git）的 main 分支，不同步到 Gitee 源码仓库，也不把源码推入 Gitee 发布仓库 scrip_shr/release。凡涉及 commit、push、配置/修改远端、同步 GitHub、上传源码或发版前整理提交时使用。
type: prompt
whenToUse: 当用户要求提交代码、push、同步 GitHub、同步源码、配置远端、修改 git remote，或发版涉及源码推送时使用。
---

# 钱迹自动记账助手源码同步规则（项目级 Skill）

## 1. 唯一源码远端与发布仓库隔离

1. 本项目的源码托管与同步目标固定为 GitHub 远端 `origin` → `https://github.com/scriop/qianjiassist.git`，本地分支 `main`。
   - 不新增、不配置、不推送任何 Gitee 源码仓库，不给 `origin` 追加第二 push URL（禁止 `git remote set-url --add origin ...` 形成双推）。
   - 用户未明确改口前该规则长期有效；用户明确要求改远端时，先同步更新本 Skill 与根 `AGENTS.md`。
2. Gitee `https://gitee.com/scrip_shr/release` 只用于正式版／Beta 的 Release 条目、规范命名 APK 附件、`latest.json`、根 `README.md` 与 `QianjiAssistant-README-<version>.md` 日志档案。
   - 严禁向该仓库推送本仓库源码、源码目录、源码 ZIP/TAR、分支引用、`qianji-icons/`、`qianji-re-work/`、APK 反编译产物或个人账单/账户数据。
   - 发布脚本创建 Release 时的 `target_commitish=main` 指 `scrip_shr/release` 仓库自己的 `main` 分支，绝不能把本源码仓库的 `main` 推过去或指过去。
3. 源码在 GitHub、安装包在 Gitee 是两套独立通道。未经用户明确指示，不把 App 检查更新源改为 GitHub Releases。

## 2. 未经明确要求不 commit / push

- 用户只说「配置远端」「参考发版与同步规范」「先准备好」时，只允许修改配置、Skill、`AGENTS.md` 或 `.gitignore`，不执行 `git add`、`git commit`、`git push`。
- 用户明确说「提交代码」时，先给出拟提交范围与提交信息，在已授权范围内执行 `git add` 与 `git commit`；只提交本任务相关文件，不擅自夹带其他会话未确认改动。
- 用户明确说「同步 GitHub」「推送代码」时才执行 `git push origin main`（首次可 `git push -u origin main`）。发正式版或 Beta 本身不等于授权推送本源码仓库，除非用户同时要求。

## 3. 提交／推送前安全检查（每次必做）

1. 执行 `git remote -v` 与 `git branch --show-current`：确认 push 目标是 `github.com/scriop/qianjiassist.git`、当前为预期分支；不得指向 Gitee 或 `scrip_shr/release`。
2. 执行 `git status --short`，核对 `.gitignore` 已生效，以下内容绝不入库：
   - `key.properties`、`*.jks`、`*.keystore`、签名密码文件；
   - `local.properties`、`.gradle/`、`build/`、`app/build/`；
   - `qianji-icons/`、`qianji-re-work/`（钱迹 APK、反编译证据与官方原版图标库）；
   - `app/src/main/assets/icons/`、`app/src/main/assets/icon_indexes/`（官方图标本地副本）；
   - 已忽略的原型内嵌官方图标文件与目录，如 `prototype/icon-config/interactive/assets/icons.js`、`prototype/icon-config/assets/light/`、`prototype/icon-config/assets/dark/`、`prototype/rules-redesign/assets/`；
   - `.tmp-release/`、`.tmp-repo-sync/`、`.verification/` 与任何含个人账单明细、账户余额、卡号截图的临时文件。
3. 检查待提交文件列表中是否含 APK、源码 ZIP、超大文件或调试原始截图；发现异常先停下报告，不擅自扩大 `.gitignore` 忽略用户业务源码。
4. 用本地脚本扫描待提交文本中的常见密钥特征（如私钥头标记、`ghp_`、`github_pat_`、`GITEE_TOKEN=`、`storePassword=`），只报告文件路径与模式类型，不打印疑似 token 明文；扫描器排除本 Skill 文档中的规则说明文字或允许仅报告后人工确认。
5. 若本次任务依赖 `qianji-icons/` 中生成的本机图标索引／图片副本，只让忽略目录参与本机编译，绝不能为了让别人能编译而把官方 PNG 加进 Git。仓库源码对缺失本机图标的回退路径必须仍然可编译、可运行。

## 4. 历史保护与凭据安全

- 默认禁止 `git push --force`、`--force-with-lease` 与删除远端分支/tag；只有用户明确点名强制推送并知晓风险时才执行。
- 凭据交给本机 Git Credential Manager（GCM）。禁止把 token 或密码写进远端 URL、命令参数、脚本文件、commit message 或日志输出。
- 推送失败（认证、非快进、网络）如实报告并停下，不反复重试、不通过重置远端历史绕过冲突。

## 5. 汇报要求

如实列出：当前分支与 `origin`、实际执行的 git 命令、commit hash（如有）、push 结果、尚未推送的文件范围。未执行 commit／push 时明确写“未提交／未推送”。