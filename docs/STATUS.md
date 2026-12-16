# 项目当前状态

## 已交付

业务基线为 [PRD v1.1](requirements/PRD.md)。`9e8c791` 固定[双端契约](../contracts/api.ts)，`421a8f8` 完成住客 Web、前台工作台、后端、数据库与本机启动入口，`2564d21` 增加独立 HTTP 和浏览器验收。运行方法见 [README](../README.md)。[技术设计](design/README.md)解释门店事务、库存与交付取舍，[实现思路](implementation.md)串联主要决策。

2026-12-16，`66e104a` 修复断网查单、代订入口、住客可见备注、到店后误取消及设置覆盖问题，兼容旧订单快照。`fb04663` 补齐铂金为金会员代订的浏览器断言。24 项后端测试、10 组 HTTP 验收、双端主流程及 5 个浏览器异常场景均通过。详见[验收与截图](validation.md)。尚未完成全部 P0 验收。

## 仍需复核

- 优先复测 AC06、AC16、AC17、AC26，关注多个看板同时更新、断网恢复、真实手机联动和待安排分支。其余差距按验收记录逐项补齐。
- Ubuntu 已升级到 `66e104a`，保留切换前的数据卷，3 店 36 间房、18 笔订单及设置校验一致。详见[容器验证](validation.md#ubuntu-容器验证)。[公网入口](validation.md#公网入口验证)已通过桌面 Chrome 双端登录、查询及退出验证。真实手机、独立外网和公网写入联动待测。O08 未启用，AC30 条件排除。当前无待裁定的范围变更。
- [角色演练](engineering/agent-exercises.md)区分显式委派和原生按名启动。后者和 Skill 自动触发均未验证。原始会话留在本地，未导出至仓库。公开会话材料须先单独确认范围并脱敏。

## 接手入口

按 [项目约定](../AGENTS.md) 和 [协作说明](engineering/ai-collaboration.md) 核对现场。业务反例、需求追踪、阶段交接分别使用 [hotel-business-review](../.agents/skills/hotel-business-review/SKILL.md)、[acceptance-review](../.agents/skills/acceptance-review/SKILL.md)、[session-handoff](../.agents/skills/session-handoff/SKILL.md)。业务调研中的单店、仅本人预订等早期建议已被 PRD 取代。

下一轮可直接从这项任务开始。

> 阅读 AGENTS.md、docs/STATUS.md 和 docs/validation.md，核对 Git 现场。对照 PRD 的 X03、X04、AC06、AC16 与 AC26，使用隔离样例库补查房态卡片、统计、日历和住客列表的同步及恢复。记录成功响应到页面更新的时间、失败条件及证据。保持现有需求和公开范围，按当前授权处理代码与提交，不发布原始会话。
