# 更新记录

## 0.1.0-draft — 2026-12-21

### 已交付（文档）

- 从当前对话合并 Android 血液透析专科临床工作站的全部已讨论模块，形成 32 条需求、14 份 Markdown 文件。
- 核心：患者档案、批量化验 OCR/自动归档/横向比较、药品库/说明书识别、临床用药安全审查、复查与疗效追踪、A4 用药表、RAG 与微信临床经验检索、症状鉴别及病理机制、透析/通路/记忆/群体筛查、计算器及报告。
- API：PG Gemini 4N/4H/HE、Kiro Claude、硅基流动、可选 OpenAI，任务调度、能力探测、故障处理和隐私门槛。
- 新增明确的临床规则审批、证据核验、患者隔离、备份恢复、测试矩阵及临床发布条件。
- 统一设计：本地优先、成人维持性血透医生个人工作站作为默认，Android 原生；多人/服务器/真实数据使用须另行决定及批准。

### 修订与限制

- 不沿用聊天中未验证的具体模型全名、ID、价格、医学阈值、说明书/指南版本或引用。保留为待核验候选，不作为正式临床数据。
- 不包含真实患者姓名、化验图片、病历或由真实患者化验复制的测试数据；示例为合成。
- 当前仅为开发规格，无实际源码、构建、APK、联网服务配置、临床规则审批或验证。不能声称 App 已实现或可用于真实临床。

## 后续版本记录模板

```text
## <version> — <date>
commit / PR:
Added: [Rxx] ...
Changed: ...
Fixed: ...
Data/schema migration: ...
Medical rule / prompt / source changes: ...
Tests run (commands + actual results): ...
Skipped/failed tests and blockers: ...
Clinical approval state: NOT_VALIDATED / ...
APK and checksum (if actually built): ...
Remaining requirements: ...
```

所有未实现需求继续保留在 REQUIREMENTS.md 与 ROADMAP.md；每次更新区分文档、工程及医学验证状态。

## 0.1.1 需求增补

0.1.1 文档增补：公众号文章分享、多图/长图OCR、自动整理与可检索临床知识卡；尚未实现或编译。

## 0.1.0-dev01 · 2026-12-21 · P0-1 IN_PROGRESS

- 基于文档 0.1.1 的 81a44de，在 development/p0-1-foundation 分步开发。R01、R27、R29 均为部分实现。保留 R01–R32、W01–W09 完整范围。医学状态 NOT_VALIDATED。
- R01 增加全合成档案建立、编辑、搜索、详情、同名确认、归档与恢复、透析龄计算、版本冲突检查和历史快照。用药与透析处方为档案摘要，不产生生效记录。
- R27 增加本机 PIN、Keystore 包装、SQLCipher、后台锁定、独立合成库、范围检查、审计及加密备份恢复。Room v1→v2 保留模型偏好并新增患者关联与审计表，未启用破坏性迁移。
- R29 增加 Kotlin/Compose 工程、Gradle Wrapper、依赖锁、隐私扫描、GitHub Actions、Debug APK 和测试。无生产签名、网络权限、实际医学规则、提示词或来源变更。R25 仅有本地模型与知识任务分配偏好，外部调用未配置。
- 本地 clean 构建、14 个主机测试与 lint 通过。构建命令、失败与修复、设备测试状态、APK 校验值和未验项见 TEST_PLAN.md。后续仍需人工工程验收、安全验证、医学审核和适用合规审批。
- CI 修复：首轮 SDK 安装失败，显式指定 platform-tools，移除安装器对已下架 tools 的默认请求。详见 TEST_PLAN.md。
- T29 复验：API 28 软件模拟器完成安装、锁定与重开、合成建档及归档恢复，仪器测试 1 通过。独立冷启动首次等待超时，随后确认锁屏界面并重复冷启动验证。耗时不作为真机性能结论。
