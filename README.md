# 栖序 QIXU · 酒店预订与入住管理

一套可在本地运行的双端 Web 系统。住客用手机或电脑查找酒店、本人预订或代订、查单和取消。门店前台用电脑管理房态、核验入住、办理退房并确认清洁。两端共用同一套订单和库存，支持同一浏览器的两个窗口同时登录。

[产品需求](docs/requirements/PRD.md) · [技术设计](docs/design/README.md) · [测试与截图](docs/validation.md) · [实现思路与技术亮点](docs/implementation.md) · [Skill 与 Agent](docs/engineering/agent-exercises.md)

![栖序住客端首页，支持按地点、酒店名称和日期查找酒店](docs/screenshots/home.png)

## 本地运行

在仓库根目录执行。首次构建需要网络，准备 Node.js 20.18+、JDK 21 和 Maven 3.9，并确保命令行能找到它们。

```sh
git clone https://github.com/yeqiangx/hworld-ai-coding.git
cd hworld-ai-coding
node start.mjs
```

脚本安装前端依赖、检查 TypeScript、构建 Vue、运行后端测试，将页面与 Spring Boot 一起打包并启动。等出现 `Started Application` 后，在同一浏览器分别打开 [住客端](http://127.0.0.1:8080/#/) 和 [前台工作台](http://127.0.0.1:8080/#/admin)。按 Ctrl+C 停止。

| 需要 | 根目录命令 |
| --- | --- |
| 再次运行已构建版本，保留订单 | `node start.mjs --skip-build` |
| 临时使用全新样例，停止后丢弃本轮数据 | `node start.mjs --skip-build --fresh` |
| 只构建和测试 | `node start.mjs --build-only` |
| 已取得构建包，只用 Java 21 运行 | `java -jar backend/target/qixu-1.0.jar` |
| 使用 Docker Compose 构建并启动 | `docker compose up --build` |

默认使用当前目录下的 `data/qixu.mv.db` 文件。Docker 版本使用独立卷，退出用 `docker compose down`。同一端口仅启动一个实例。需要换端口时，本地启动前设置环境变量 `SERVER_PORT`，Compose 使用 `PORT`。本机已实测的构建路径和环境限制见[验证记录](docs/validation.md)。

**从旧版本升级**。先停服务，备份文件库或复制数据卷，再启动新版本。首次启动会补齐设置版本和取消类型两列，已有订单保留。请刷新已打开的页面并重新登录。详见[升级验证](docs/validation.md#异常恢复与并发回归)。

## 自己跑一笔订单

登录页点击身份标签即可填入演示账户。所有账号共用虚构演示密码 `Stay2026!`。仅使用样例资料，请勿录入真实个人信息或将服务暴露在公网。

| 入口 | 账户 | 对应身份 |
| --- | --- | --- |
| 住客端 | `guest1` ～ `guest5` | 张三、李四、陈雨、林夕、周宁，依次为星、银、玫瑰金、金、铂金会员 |
| 前台端 | `desk1`、`desk2`、`desk3` | 上海外滩里、上海静安庭、杭州西湖畔，每个账户只管理所属门店 |

1. 前台选择**外滩里**进入工作台，打开**订单管理**。住客端搜索上海，进**栖序·外滩里**，选景观套房，登录星会员，按默认日期订一晚。
2. 保留住客订单详情页。前台按订单号或姓名查单，核对入住人，选择同型空净房并确认入住。住客端应自动显示**已入住**。
3. 门店按上海时间执行标准入住时间。若还没到当天 14:00，今天的新单可以查单、取消。要体验入住，选择新样例中 401 的跨夜待入住订单，使用张三核验。
4. 在房态页打开 301，选择在住订单办理到期退房。核实房态变为**待清洁**，确认清洁完成后再查后续预排。可在七天日历查看房间安排及各房型可售数。

![前台七天房态日历](docs/screenshots/calendar.png)

## 验证与项目结构

```sh
node start.mjs --build-only
node qa/api/run.mjs
npm ci --prefix qa/ui
npm test --prefix qa/ui
```

浏览器测试默认使用本机 Chrome，也可以设置 `BROWSER_CHANNEL=msedge` 使用已安装的 Edge。HTTP 验收、双端主流程和[异常场景回归](qa/ui/regressions.mjs)各自启动临时 JVM 和独立样例内存库，使用随机本机端口，不复用日常服务。

- [frontend](frontend) 包含 Vue 3、TypeScript 和 Vite 构建的住客端与前台端。[接口契约](contracts/api.ts) 定义共享数据形状。
- [backend](backend) 包含 Java 21、Spring Boot、Spring JDBC、H2 [关系表](backend/src/main/resources/schema.sql)和测试。单进程交付免去独立数据库配置。
- [qa](qa) 包含独立 HTTP 验收与 Playwright 浏览器回归。[验证记录](docs/validation.md) 说明自动化边界和待补项。
- [协作约定](AGENTS.md)、[项目 Skill](.agents/skills)、[角色配置](.codex/agents)、[交接状态](docs/STATUS.md) 记录 AI Coding 工作方式。原始会话在本地单独保留，未随公开仓库提供。

栖序为个人实践中的虚构品牌。业务决策参考[华住会公开资料调研](docs/research/hworld-business-research.md)，具体参数和规则以本项目 PRD 为准。项目与华住集团及官方产品无隶属关系。[照片来源](docs/images.md)
