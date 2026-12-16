# 项目当前状态

## 已交付

业务基线为 [PRD v1.1](requirements/PRD.md)。`9e8c791` 固定[双端契约](../contracts/api.ts)，`421a8f8` 完成住客 Web、前台工作台、后端、数据库与本机启动入口，`2564d21` 增加独立 HTTP 和浏览器验收。运行方法见 [README](../README.md)。[技术设计](design/README.md)解释门店事务、库存与交付取舍，[实现思路](implementation.md)串联主要决策。

2026-12-16，完整构建及干净源码重建均通过 23 项后端测试、8 组 HTTP 测试和双窗口浏览器回归。已测的五类操作均在 5 秒内同步。查看[验收记录和截图](validation.md)区分已测子项与整条 AC。禁止按自动化测试数量推断 PRD 全量通过。

## 仍需复核

- 优先复测 AC06、AC16、AC17、AC26，关注多个看板同时更新、断网恢复、真实手机联动和待安排分支。其余差距按验收记录逐项补齐。
- Ubuntu 上已完成 Docker 镜像构建、Compose 启动与局域网双端验证，详见[容器验证](validation.md#ubuntu-容器验证)。公网访问和真实手机仍待验证。O08 未启用，AC30 条件排除。当前无待裁定的范围变更。
- [角色演练](engineering/agent-exercises.md)区分显式委派和原生按名启动。后者和 Skill 自动触发均未验证。原始会话留在本地，未导出至仓库。公开会话材料须先单独确认范围并脱敏。

## 接手入口

按 [项目约定](../AGENTS.md) 和 [协作说明](engineering/ai-collaboration.md) 核对现场。业务反例、需求追踪、阶段交接分别使用 [hotel-business-review](../.agents/skills/hotel-business-review/SKILL.md)、[acceptance-review](../.agents/skills/acceptance-review/SKILL.md)、[session-handoff](../.agents/skills/session-handoff/SKILL.md)。业务调研中的单店、仅本人预订等早期建议已被 PRD 取代。

下一轮可直接从这项任务开始。

> 阅读 AGENTS.md、docs/STATUS.md 和 docs/validation.md，核对 Git 现场。对照 PRD 的 X03、X04、AC06、AC16 与 AC26，使用隔离样例库补查房态卡片、统计、日历和住客列表的同步及恢复。记录成功响应到页面更新的时间、失败条件及证据。保持现有需求和公开范围，按当前授权处理代码与提交，不发布原始会话。
