# 系统架构

## 1. 技术边界与分层

Android 原生、离线优先。Kotlin + Compose + Room/SQLite（选用与 Room 兼容且经验证的加密实现，不误认为 Room 自带加密）、Coroutines/Flow、WorkManager、Android Keystore、系统 SAF/Photo Picker/Print Framework。依赖注入可选 Hilt；图表可原生 Canvas 或维护良好的库。版本由实际构建环境确认。先在一个 Gradle 多模块工程中实现，避免微服务过度设计。

```text
app (navigation, app lock, DI)
core/model        domain types, units, IDs, snapshots
core/database     Room entities, migrations, encrypted persistence
core/security     key management, authorization, redaction, export
core/network      approved transport, timeout, retry, cancellation
core/observability redacted audit, metrics
core/clinical     deterministic rules, calculations, evidence validation
core/ai           provider adapters, routing, schemas, orchestration
core/retrieval    parser, OCR, FTS, embeddings, rerank, web connectors
feature/dashboard
feature/patients
feature/labs
feature/medications
feature/dialysis
feature/access
feature/knowledge
feature/clinicalassistant
feature/followup
feature/reports
feature/settings
```

Feature → domain use cases → repository interfaces → implementations。UI 不直接访问网络/SQL。模块可按阶段物理拆分，但 API 边界保持清晰。避免全部业务集中在 Activity/ViewModel。

## 2. 核心接口（概念签名）

```kotlin
interface PatientRepository { suspend fun snapshot(patientId: PatientId, asOf: Instant): PatientSnapshot }
interface ImportPipeline { suspend fun prepare(source: ImportSource): ImportDraft; suspend fun confirm(id: DraftId, review: Review): CommitResult }
interface RuleEngine { fun evaluate(snapshot: PatientSnapshot, proposed: MedicationDraft?, trigger: Trigger): RuleEvaluation }
interface EvidenceRetriever { suspend fun retrieve(query: SearchPlan, scope: EvidenceScope): EvidenceBundle }
interface AiProvider { suspend fun capabilities(): Capabilities; suspend fun generate(request: ApprovedRequest): ModelResult }
interface ClinicalAssistant { suspend fun analyze(request: AnalysisRequest): AnalysisDraft }
interface MedicationService { suspend fun confirm(draft: MedicationDraft, reviewedSnapshot: SnapshotId, approval: Approval): MedicationVersionId }
interface FollowupPlanner { fun propose(version: MedicationVersion, snapshot: PatientSnapshot): FollowupDraft }
```

具体类型及方法依实际实现定义，禁止绕开授权直接调用底层。Snapshot 包含患者 ID、时间、数据版本、来源、最新且有时间窗的数据、缺失字段；禁止跨患者读取。后台任务携带 ID 和授权上下文，不携带全量病历到 WorkManager 参数。

## 3. 数据流与状态

```mermaid
flowchart TD
 A[照片或文件] --> B[本地身份识别与脱敏]
 B --> C[解析和识别候选]
 C --> D[校验与人工确认]
 D --> E[加密患者数据库]
 E --> F[本地规则和任务中心]
 E --> G[患者临床快照]
 H[已批准知识库] --> I[全文和向量检索]
 J[合规联网检索] --> I
 G --> K[AI候选分析]
 I --> K
 F --> K
 K --> L[证据核验和安全审查]
 L --> M[医生确认]
 M --> E
 M --> N[复查计划和打印]
```

导入任务：QUEUED → PARSING → NEEDS_REVIEW → CONFIRMED 或 FAILED/CANCELLED。只有 CONFIRMED 可触发临床数据更新。失败时保留草稿及已完成页，重试幂等。文献索引：IMPORTED→PARSED→INDEXING→READY/FAILED；文献启用与规则审批独立。

AI 分析：LOCAL_TRIAGE→CONTEXT_READY→RETRIEVING→GENERATING→VERIFYING→DRAFT / PARTIAL / BLOCKED / FAILED。显示哪些来源成功/失败，禁止把部分结果冒充全部检索。用户切换患者或数据更新时，结果绑定原 snapshot，显示过期；重新审核前不得采用。

用药确认事务：检查权限、草案当前版本、规则版本与证据有效性 → 更新用药生效版本与审计 → outbox 事件（生成复查草案、风险重算、报告刷新）。重复提交返回已存在结果；失败整体回滚。不得自动将 AI 草案写入正式处方。

## 4. 本地规则与 AI 的独立性

本地规则仅使用已审核的规则包，可在无网络状态运行。危急值通知独立于 AI 和通知定时任务。AI 不直接修改数据库，只返回结构化草案。规则与 AI 冲突时保留阻断，提示医师审查证据。对所有生效用药在新化验、剂量变更、症状记录、规则更新后重新计算；去重但不屏蔽升级风险。

## 5. API 调度与任务可靠性

按任务能力、用户配置、数据级别、许可、可用性选择主/备接口。真实患者外发默认禁止；PG/Kiro 等测试接口不可因故障切换接收真实数据。统一请求 ID，记录阶段、延迟和错误类型；超时、429/503 退避重试，允许取消、有限次数、尊重 Retry-After。认证/参数错误不盲重试。任务分批、限流、缓存非敏感文献片段；高风险任务不能静默降级。Android 后台受系统限制，WorkManager 适合可延期工作，不承诺准点执行或持续联网；通知权限未开启时首页仍提示。急症不依赖后台。

## 6. 构建、分发与可维护性

Gradle Wrapper、版本目录、依赖锁定、CI runner 安装兼容 SDK/JDK；PR 执行 unit/lint/build，仪器测试可单独 job。生成 debug APK + checksum、测试报告；发布签名密钥只在受控环境。版本化 schema、规则、prompt、索引、报告模板。严禁 CI 使用真实资料或生产 API Key；网络集成测试 opt-in。临床版单独受控分发，开发版明显水印且不允许真实数据。

## 已落地边界 · P0-1

- `:app` 负责 Compose 导航、应用锁生命周期、文件选择及界面状态。离开前保存，退后台或闲置锁定。界面通过 PatientRepository 与偏好接口访问数据，不执行 SQL。未引入网络客户端或后台传输。
- `:core:domain` 为 JVM Kotlin，定义合成档案、输入约束、日期精度、患者仓库契约、模型偏好、默认禁止临床使用的独立安全策略和备份加密格式。
- `:core:data` 负责 Room、SQLCipher、Android Keystore、迁移、档案事务、审计、备份与恢复。Workspace 为单次解锁会话，锁定撤销访问并关闭数据库。授权范围仅单机合成库。后续拆分沿用原模块规划。
