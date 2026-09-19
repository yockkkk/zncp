---
name: miniprogram-whitescreen-fix-and-hotupdate
overview: 复现并修复微信小程序真机/预览白屏问题，随后完成后端 jar 热更新（systemd 重启）与小程序体验版上传。
todos:
  - id: repro-white-screen
    content: 用 [skill:diagnose] 复现小程序白屏：经开发者工具 CLI 与 miniprogram-ci preview 抓取真实编译/运行报错并定位根因
    status: completed
  - id: harden-package-config
    content: 用 [subagent:code-explorer] 审计打包风险点后修复根因，补齐 project.config.json 的 packOptions.ignore 与编译设置并同步 upload.cjs 的 ignores
    status: completed
    dependencies:
      - repro-white-screen
  - id: local-regress-bump
    content: 本地回归 npm run lint 与 npm test，新增 preview 脚本验证编译无报错，版本号提升至 1.1.4
    status: completed
    dependencies:
      - harden-package-config
  - id: backend-hot-update
    content: 核验线上后端版本：比对 source 产物与线上 JAR，必要时备份后在服务器重打包替换并 systemctl restart food-backend，验证健康检查与关键接口
    status: completed
  - id: upload-miniprogram
    content: 执行 npm run upload 上传体验版并产出预览二维码，交用户真机验证白屏是否消除
    status: completed
    dependencies:
      - local-regress-bump
  - id: commit-push-verify
    content: 同步文档、语义化提交并推送 origin/main，核对远端 SHA 与线上接口做最终确认
    status: completed
    dependencies:
      - upload-miniprogram
      - backend-hot-update
---

## 用户需求

小程序真机/体验版白屏或报错问题一直未解决，需要在排查定位根因并修复后，连接线上服务器完成后端与小程序的**热更新**，并做验证。

## 产品概述

围绕「微信小程序服务员端 + Spring Boot 后端」这一已上线系统（线上域名 `food.hynu.site`）做一次问题闭环修复与热更新发布：先定位白屏根因并修复小程序端，再把后端与小程序的线上产物替换为新版本，最后给出可核验的结果。

## 核心功能

- **白屏根因定位**：复现小程序预览/真机的白屏现象，拿到真实编译或运行时错误，形成明确根因结论（而非猜测）。
- **小程序打包合规加固**：修正导致白屏的工程配置问题，清理会被误打包进代码包的测试脚本与密钥类文件，保证预览与上传两条链路行为一致。
- **本地回归验证**：小程序的代码检查与用例执行全部通过，本地编译/预览不再报错。
- **后端热更新**：核验线上后端（`food-backend.service`）与当前代码版本的一致性，按需在服务器上重新打包、备份并替换 JAR、重启服务，确认健康检查与关键业务接口可用。
- **小程序体验版发布**：版本号提升后上传体验版，产出可扫码的二维码供真机验证。
- **交付与追溯**：变更以语义化提交推送到远端主干，并核对远端状态与线上最终效果。

## 视觉与交互效果

小程序端白屏消除后，冷启动应直接进入「点单中心」首页并正常渲染点单卡片与餐桌全景；顾客端扫码进入就餐页可正常展示分类与菜品列表、AI 悬浮管家与服务卡片；录音交互可正常唤起、松手后完成识别，页面不再出现空白页或控制台报错弹窗。

## 技术栈

沿用现有工程，不引入新技术：

- 小程序端：微信小程序原生（`app.js` + `pages/*`），构建/上传依赖 `miniprogram-ci`，本地校验用 `node`（`npm test`）+ `eslint`（`npm run lint`）
- 后端：Spring Boot（Java 17）+ Maven，产物 `/opt/food-recommend/food-recommend.jar`，由 systemd 单元 `food-backend.service` 托管
- 线上拓扑：Nginx 1.24 反代（`/` → `127.0.0.1:8080`，`/ws` WebSocket 长连接，`/admin/` → `/var/www/food-admin/`），本机 MariaDB 3306 + Redis 6379
- 代码托管：GitHub `git@github.com:yockkkk/zncp.git`，本地身份 `starflowerH <codel323529@163.com>`，SSH 免密已可用

## 实施方案

**策略：先复现、再修复、后发布；每一步都以可核验证据收尾。**

1. **复现与定位（先拿证据）**：不要凭静态猜测改代码。用两条确定性的复现通道取得真实报错：

- 通道 A：微信开发者工具 CLI（本机已存在 `C:\Program Files (x86)\Tencent\微信web开发者工具\cli.bat`）打开项目并触发编译，读取其编译错误输出（需在 IDE「设置 → 安全设置」开启服务端口）。
- 通道 B：新增 `food-recommend-miniprogram/preview.cjs`，复用 `upload.cjs` 的密钥解析逻辑（`MINIPROGRAM_PRIVATE_KEY_PATH` → `private.<appid>.key` → `private.key`），改调 `ci.preview()`，从命令行拿到"编译是否通过 + 错误详情 + 预览二维码"。通道 B 不依赖 IDE 端口，稳定可重复，且与 `upload.cjs` 共用参数体系，能同时验证上传链路。
- 定位时按假设优先级逐项排除：① 代码包混入非运行时文件（`project.config.json` 的 `packOptions.ignore` 当前为空数组，`pages/**` 下 16 个 `*.test.cjs` 与 `upload.cjs` 在预览/真机调试链路会被打包，约 250KB；`upload.cjs` 的 ignores 只对 `miniprogram-ci` 生效）；② 编译设置不一致（`project.config.json` 中 `es6:true` 但 `es7`/`enhance` 未开、`disableSWC:true`，而 CI 上传用的是 `es6+es7`；代码中已大量使用对象展开 `{...o}`、`async/await`）；③ 上传期 `codeProtect:true`（代码保护）与运行期特性冲突；④ 上次 `.cjs→.js` 修复后**是否真的重新上传过**体验版（版本停在 1.1.3）。

2. **修复原则：只做与根因相关的最小改动**。优先通过配置层面收敛（`packOptions.ignore` + 编译设置与 `upload.cjs` 对齐），不动业务逻辑；仅当复现证据表明 `pages/**/*.test.cjs` 确实参与编译并报错时，才考虑把测试脚本迁出小程序目录（需同步约 20 处 `require` 相对路径与 `package.json` 的 `test` 脚本，属高风险动作，非必要不做）。

3. **热更新顺序：后端先行，小程序随后**。后端先确认"是否真的需要重打"——已验证 `git diff --stat 97c8367..HEAD -- food-recommend-backend` 为空，且线上 JAR 时间戳（09-19 23:29）晚于后端最后提交（23:27），即线上很可能已是最新；因此后端任务以**核验为主、重打为辅**（对比 `/opt/food-recommend/source/target` 产物与线上 JAR 的校验和；若不一致或源码有差异才在服务器上用 Maven 重打包）。替换前必须备份，重启后立即用 `journalctl` 与 `curl 127.0.0.1:8080/actuator/health` 及关键业务接口验证，验证失败可秒级回滚。

4. **发布与追溯**：小程序版本号从 1.1.3 提升到 1.1.4 后上传体验版并产出二维码；最后以语义化提交推送 `origin/main`，核对远端 SHA。

## 关键实现说明

- **严禁输出敏感信息**：小程序上传密钥（`c:\Users\29602\Desktop\cany\food-recommend-miniprogram\private.wxccfa9c28c40e97e7.key`）、`WX_SECRET`、`MYSQL_PASSWORD`、JWT/隐私密钥等一律不得打印到日志或交付文档；涉及服务器单元文件时只引用键名不引用值。
- **本机 DNS 被代理接管**：`hynu.site` 在本机解析为 `198.18.0.37`（保留网段），本地对 `https://food.hynu.site` 的探测结果不可信。所有线上接口验证一律在服务器侧 `curl 127.0.0.1:8080` 执行。
- **爆炸半径控制**：服务器为多用户共用（存在 8088/8090/8000、1panel、redis、mariadb 及其他用户进程）。任何重启动作仅限 `food-backend.service`，绝不 `docker/systemctl` 全局操作；替换 JAR 前先 `cp food-recommend.jar food-recommend.jar.bak-<时间戳>`，回滚方式为还原备份 + 重启服务。
- **性能与体积**：主包体积上限 2MB，剔除 250KB 测试脚本可显著降低预览/真机加载与编译耗时；服务器 Maven 打包使用 `-DskipTests` 避免长时间占用 8G 内存机器（测试在本地与 CI 完成）。
- **工程一致性**：`upload.cjs` 的 ignores 与 `project.config.json` 的 `packOptions.ignore` 必须保持同一份排除语义，避免"CI 上传正常、开发者工具预览白屏"这类双链路不一致问题复发。

## 架构设计

沿用现有分层与部署形态，不新增架构模式：

- **客户端**：小程序原生页面（`pages/index` 点单中心、`pages/dining` 顾客就餐、`pages/login` 双模式登录）→ `utils/api.js` 统一请求 → `config.js` 统一环境地址（开发工具走 `127.0.0.1:8080`，真机走 `https://food.hynu.site`）
- **服务端**：Nginx → 8080 Spring Boot（systemd 常驻，`Restart=always`，`WorkingDirectory=/opt/food-recommend`），数据库 MariaDB、缓存 Redis 同机
- **构建/发布链**：本地 `miniprogram-ci` → 微信体验版；服务器 `/opt/food-recommend/source`（非 git 目录，源码副本）→ Maven → `/opt/food-recommend/food-recommend.jar` → `systemctl restart food-backend`

## 目录结构

```
cany/
├── food-recommend-miniprogram/
│   ├── project.config.json        # [MODIFY] 补齐 packOptions.ignore（排除 **/*.test.cjs、upload.cjs、preview.cjs、*.key、private.*.key、config.local.js、project.private.config.json、eslint.config.mjs、.eslintrc.js、README.md、node_modules、miniprogram_npm），并把 setting 中的 es6/es7/enhance 与 upload.cjs 的上传设置对齐，消除"预览与上传行为不一致"。
│   ├── upload.cjs                 # [MODIFY] ignores 补齐 config.local.js、project.private.config.json、preview.cjs，使其与 packOptions.ignore 语义一致；保持密钥多路径解析能力不变。
│   ├── preview.cjs                # [NEW] 复用 upload.cjs 的 appid + 密钥解析逻辑，调用 miniprogram-ci 的 preview 接口输出编译校验结果与预览二维码；作为白屏复现与修复后验证的确定性通道，并在忽略清单中排除。
│   ├── package.json               # [MODIFY] version 1.1.3 → 1.1.4；新增 scripts.preview（node preview.cjs）；如测试脚本位置有调整则同步 test 脚本路径。
│   ├── pages/dining/dining.js     # [MODIFY 条件] 仅在复现证据指向该页运行时异常时改动，否则保持不动。
│   └── utils/                     # [不变] api.js / auth.js / customerIdentity.js / voiceRecorder.js / waiterSocket.js 本次不预期修改。
├── .github/workflows/ci.yml       # [MODIFY 条件] 仅当测试脚本路径变更时同步 npm test 路径，否则不动。
├── docs/
│   └── deployment.md              # [MODIFY] 补充本次白屏根因结论、打包忽略规则、后端 JAR 备份/替换/回滚与 systemctl 重启的标准热更新步骤（沿用仓库现有文档同步习惯）。
└── （服务器侧，非仓库文件）
    ├── /opt/food-recommend/food-recommend.jar          # 替换前生成 .bak-<时间戳> 备份
    ├── /opt/food-recommend/source/                     # 如确需重打，先同步后端源码再 mvn package -DskipTests
    └── /etc/systemd/system/food-backend.service        # 只读核验，默认不改动
```

## Agent 扩展

### Skill

- **diagnose**
- Purpose: 用于小程序白屏这一"难复现缺陷"的纪律化诊断闭环（复现 → 最小化 → 提假设 → 加观测 → 修复 → 回归验证），避免无证据的试错式改动。
- Expected outcome: 产出可复核的根因结论（含触发路径与报错原文）及回归验证结果，明确白屏是否由测试脚本被打包、编译设置不一致、代码保护或旧包未重新上传导致。

### SubAgent

- **code-explorer**
- Purpose: 在修复前对小程序工程做一次系统性风险扫描，覆盖 `pages/**`、`utils/**` 的模块加载链、`app.json` 页面与 tabBar 资源配置、`.gitignore` 与 `packOptions.ignore` 的排除差异、以及 `node_modules`/构建产物是否混入代码包。
- Expected outcome: 输出一份"会进入代码包的文件清单 + 与白屏相关的可疑点排序清单"，用于交叉印证诊断结论并确认加固清单无遗漏。