# 智慧血透 SmartHemodialysis

Android 血液透析专科临床辅助工作站 · Codex 开发资料包

- 需求基线：2026-12-21，文档版本 0.1.1。
- 工程状态：0.1.0-dev01，P0-1 开发中。仅供全合成测试，禁止真实患者数据及真实诊疗。无已审核医学规则、临床验证或外部接口验证。
- 目标：医生上传资料、描述病情、审核治疗方案；系统尽量自动完成结构化、历史比较、循证检索、风险提示、用药审核、复查追踪与打印。
- 默认定位：成人维持性血液透析专业人员单机工作站；不面向患者自主诊疗，不自动下达医嘱。其他人群/模式需单独验证。
- 暂定技术选型：Kotlin、Jetpack Compose、Room、Android Keystore、加密数据库、Android 原生打印。使用 GitHub 私有仓库与 Actions。服务器非首版必需；本地优先，可插拔合规服务端。
- 本包不含真实患者姓名、图片、检验结果、API Key 或病历；测试数据必须完全合成。此前聊天中的原始报告不得复制入仓库。

## 给 Codex 的使用方式（保留原始交接流程）

1. 解压本包，将全部 15 个 Markdown 文件放在新的私有 GitHub 仓库根目录，或本地工程根目录。不要上传真实患者数据或密钥。
2. 在 Codex 连接该仓库，先阅读 AGENTS.md、ROADMAP.md，再阅读其余设计文件。使用下面的启动指令。
3. 先完成 P0-1 基础工程并实际构建；按阶段逐步实现完整需求。每次提交保留版本及测试记录。不能因未配置 API 就伪造成功结果。
4. GitHub Actions 首先生成 debug APK（仅合成数据测试）；正式签名、数据处理授权、医学审核、临床与合规验证是另外的发布门槛。

### 启动指令（复制到 Codex）

> 请完整阅读仓库根目录全部 15 个 Markdown 文件，特别是 AGENTS.md、REQUIREMENTS.md、SECURITY.md、MEDICAL_RULES.md 和 ROADMAP.md。先检查现有工程和构建环境，按 P0-1 实际创建或修改 Android 原生工程，不要只给代码示例。建立可扩展模块、加密数据库边界、合成数据测试、CI 和版本日志。不要擅自删减需求，也不要试图在一次提交完成全部阶段。运行可运行的编译及测试，记录真实结果；未完成或未配置项标为未实现，不用空按钮、假 API 或虚构医学内容冒充完成。更新 REQUIREMENTS.md 中的覆盖追踪状态、ROADMAP.md 和 CHANGELOG.md。真实患者信息和 API 密钥不得进入仓库或未获批准的服务。医学规则默认未审核停用，所有候选医嘱需人工审核。先提交第一阶段可验收成果，并汇报变更文件、构建测试结果及阻塞项。

## 文件导航

| 文件 | 职责 |
|---|---|
| README.md | 项目入口与交接指令 |
| AGENTS.md | Codex 工作规范及不可违反的约束 |
| REQUIREMENTS.md | 需求清单、流程、覆盖追踪 |
| ARCHITECTURE.md | 组件、数据流、错误处理及工程结构 |
| DATABASE.md | 数据模型、字段、约束与迁移 |
| UI_DESIGN.md | 页面、交互、打印、无障碍 |
| AI_CONFIG.md | 多渠道 API、模型分配及配置 |
| AI_PROMPTS.md | 提示词、结构化输出和上下文隔离 |
| MEDICAL_RULES.md | 医学规则、审查门槛、用药及复查 |
| RAG_DESIGN.md | 文献/说明书/微信检索与证据核查 |
| SECURITY.md | 隐私、授权、密钥、审计、备份及发布 |
| TEST_PLAN.md | 具体用例、验证及验收 |
| ROADMAP.md | 依赖、阶段与完成定义 |
| WECHAT_ARTICLE_IMPORT.md | 公众号导入与知识卡片增补 W01–W09 |
| CHANGELOG.md | 文档与工程状态追踪 |

## 尚待决策（可先按保守默认值实现）

| 决策 | 默认 |
|---|---|
| 使用范围 | 医生个人单机、成人维持性血透；不启用多人同步 |
| 设备 | Android 手机优先，横屏/平板适配；minSdk 暂拟 26，由 Codex 验证依赖后记录 |
| 知识库 | 本地保存全文与索引；外部向量化只允许经批准的资料 |
| 临床 AI | 默认禁用真实患者外发；反代仅合成病例/公开资料测试 |
| API 名称 | PG 4N/4H/HE、Kiro Claude 为用户提供的别名，准确 ID 和能力须从实际端点验证；OpenAI 可选 |
| 微信检索 | 优先分享/链接入库，独立合规搜索适配器；不承诺全文覆盖 |
| 地区 | 中国大陆临床场景作为暂定设计目标，实际部署地法规另行评估 |
| 数据与阈值 | 医学规则、说明书版权与正式剂量、监测周期需临床人员审核后发布 |

## 构建与运行

使用 JDK 17、Android SDK Platform 35、Build Tools 35.0.0，设置 ANDROID_HOME 或本地 local.properties。最低 API 26。Gradle Wrapper 8.11.1，AGP 8.9.2，Kotlin 2.1.20，Room 2.7.1。首次下载依赖和 Robolectric 镜像需要网络，App 本身没有网络权限。

```sh
python3 scripts/check_privacy.py
./gradlew clean :core:domain:test testDebugUnitTest lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
sha256sum app/build/outputs/apk/debug/app-debug.apk
# 仅在空白、可丢弃的模拟器运行，测试需要没有已创建的工作区
./gradlew :app:connectedDebugAndroidTest
```

- 启动后设置 6–16 位本地 PIN，至少 3 种数字。首页新建档案，编号、虚构姓名与机构均须以 SYNTH- 开头。仅录入完全合成资料。前缀校验无法鉴别自由文本中的真实信息。
- 患者页可按编号、姓名、机构或班次检索，在管与归档分开。相同机构与编号不能重复，同名需确认。病史中的用药与透析处方均为摘要，不能作为医嘱。
- 退到后台或闲置 5 分钟会锁定并清除当前界面，离开前请保存。设置页可用系统文件选择器写入或读取加密 .shd 文件。切回后重新解锁再输入独立口令。恢复替换全部合成档案及模型偏好，不合并。请先备份，并只选择可信本地存储。
- 设备密钥或 PIN 丢失后不能直接解锁旧库。保留原数据，在另一台受控测试设备全新安装、设置新 PIN，再选择经过验证的备份恢复。无备份或遗失独立口令无法恢复。不要把任何密钥、备份或真实数据提交到 Git。
- AI 助手可保存本地候选模型，知识库可分配五类任务。没有 API Key 输入、网络连接、模型能力验证或推理，别名与真实 ID 分开。临床规则、告警、复查、导入均未启用，详见 REQUIREMENTS.md。
- 工作流在 PR、main 推送及手动触发时检查合成开发版，只有检查通过才上传 Debug APK 和校验值。构建结果和未验项见 TEST_PLAN.md，正式签名及临床发布不在此工作流中。

## 0.1.1 需求增补

新增需求增补：`WECHAT_ARTICLE_IMPORT.md`（公众号文章导入、OCR、知识卡及验收）。本资料包为 0.1.1 文档版本，非 App 版本。

## 0.1.0-rebuild01 · 应用重建

新版从 P0-1 安全基础分支出发，删除旧 Workbench.kt，重新实现 ClinicalWorkspace.kt：独立首页、患者目录、AI 助手状态页、知识库状态页、设置导航。保留加密存储、患者档案编辑、PIN、备份与模型偏好实现；无 schema 变化，不删除旧数据。旧分支保留以便回滚。版本为仅合成数据开发版，尚未通过新版构建与临床验证。

## 0.1.0-network01 · OpenAI 合成连接测试

新增 INTERNET / ACCESS_NETWORK_STATE，继续禁止明文 HTTP。AI 助手 → 管理候选模型 → OpenAI 连接测试，填写本人控制且获批准的 HTTPS `/openai/probe` 地址和独立探测令牌；确认仅合成测试后发起请求。`server/README.md` 提供自有后端部署说明。OpenAI Key 与模型 ID 仅由服务端环境变量配置，App 不接触官方 Key。测试配置仅当前页面内存，退出后重新输入；不进入患者数据库或备份。未部署后端、未配置官方 Key、未验证真实接口或新版 APK；临床分析、其他 provider、完整 R25/P0-5 仍待实现。当前仅供合成数据工程测试。
