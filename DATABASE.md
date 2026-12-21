# 数据库设计

Room/SQLite 加密。以下为逻辑 schema，实际迁移由 Codex 实现并验证。所有患者实体使用不可变随机 UUID；所有时间存 UTC epoch + 来源时区/原始日期文本与精度，按当地时区展示。金额、检验及剂量保留精确 decimal（字符串或 scaled integer），避免 float 作为权威数值。枚举、nullable、版本、外键、唯一索引和软删除明确。公共知识与患者数据物理或逻辑隔离；患者记录必须按 patientId 过滤。

## 1. 患者及资料

| 表 | 字段（核心） | 约束 |
|---|---|---|
| patient | id, displayNameEncrypted, birthDate/ageAt, sex, height, status, createdAt, updatedAt, rowVersion | UUID，不以姓名为键 |
| patient_identifier | id, patientId, facilityId, identifierType, identifierEncrypted, matchHmac | 机构+类型+标识联合匹配；密钥隔离 |
| condition | id, patientId, diagnosisCode/text, category, onset, status, certainty, sourceId, reviewedAt | 确诊/疑似/自述区分 |
| allergy_intolerance | id, patientId, ingredientId/text, manifestation, severity, status, sourceId | 未知与明确无过敏不同 |
| patient_profile | patientId, dialysisStart, weeklySchedule, primaryRenalDisease, residualUrineAmount/unit/date, otherHistory | 可缺失；透析龄动态计算 |
| clinical_memory | id, patientId, statement, factType, sourceId, observedAt, reviewState, validUntil, supersedes | AI 候选不可视为确诊事实 |
| clinical_event | id, patientId, kind, occurredAt, symptom/site/severity, narrative, actions, outcome, sessionId, sourceId, reviewState | 可关联多项症状/检查，保留原始文本 |
| observation | id, patientId, kind, value, unit, method, observedAt, sourceId, status | 血压、体重、血氧、体温等 |
| attachment | id, patientId nullable, scope, encryptedPath, mime, sha256, pages, origin, createdAt, permission | 不在 DB 存明文路径凭证；患者/公共资料分区 |
| import_job / import_draft | id, patientId?, attachmentId, state, stage, errorCode, revision, rawExtract, reviewedAt, idempotencyKey | 草稿隔离，断点续传 |

## 2. 检验

| 表 | 字段（核心） |
|---|---|
| lab_report | id, patientId, facility, reportNo, sampleTime, reportTime, timePrecision, specimen, dialysisPhase(PRE/INTRA/POST/UNKNOWN), sessionId?, attachmentId, state, supersedesId? |
| lab_analyte | id, canonicalName, category, standardCode?, canonicalUnit, specimen/method constraints, active |
| lab_alias | id, analyteId, alias, facility?, locale, matchConditions, reviewed |
| lab_result | id, patientId, reportId, analyteId?, rawName, rawValue, qualifier(<,>,=,text), decimalValue?, rawUnit, refLow?, refHigh?, rawRefText, rawFlag, specimen, method, normalizedValue?, normalizedUnit?, conversionRuleId?, confidence?, sourcePage, bbox, reviewState, revision, supersedesId? |
| unit_rule | id, analyteId, fromUnit, toUnit, formulaVersion, approvalState |
| clinical_target | id, analyteId, populationPredicate, targetExpression, evidenceId, version, approvalState |
| patient_lab_focus | patientId, analyteId, order, visible |

索引：patientId+sampleTime、patientId+analyteId+sampleTime（通过查询或受控冗余）；sourceId+page+row fingerprint、同一机构报告号校验。图片 hash 去重不等于同日不同报告合并。修订报告保留原记录、使用 supersedes 追踪。患者 ID、检验单位、日期、标本、关键数字须核验；不同方法和透析阶段默认分组，不填补缺失。原始参考区间按每次报告保存，标准化区间需同时换算。仅比较兼容项目。低于检出限数值保留 qualifier，不能当等号值参与无条件计算。

重点字典：Hb、RBC、HCT、MCV、MCH、MCHC、RDW-CV/SD、WBC及分类计数/百分比、PLT/MPV/PCT（血小板压积和降钙素原区分）/PDW；肌酐/尿素/尿素氮/尿酸；K/Na/Cl/Ca总量/离子钙/P/Mg；铁蛋白/TSAT/Fe/TIBC/网织红；iPTH/ALP/25-OH-D；ALB/前白蛋白/总蛋白；CRP/hsCRP/降钙素原；BNP/NT-proBNP/肌钙蛋白；PT/APTT/INR/D二聚体；血糖/HbA1c；前后尿素/Kt/V/URR；HCO3/CO2结合力；ALT/AST/GGT/ALP/胆红素/CK/血脂等。保留未知项目，不强行匹配。

## 3. 药品及处方

| 表 | 字段（核心） |
|---|---|
| drug_ingredient | id, genericName, normalizedName, aliases |
| drug_product | id, ingredientComposition, brand, manufacturer, strengthValue/unit, form, route, approvalNo, jurisdiction, barcode, availability, price?, reimbursement?, verified |
| drug_category / drug_category_link | id/name/parent/order, productId/categoryId/indication |
| drug_label | id, productId, jurisdiction, language, revisionDate, sourceUrl, attachmentId, sha256, retrievalDate, reviewState, supersedes |
| drug_label_section | id, labelId, sectionType, originalText, page, bbox/offset, extractionQuality, evidenceId |
| drug_pk | id, ingredientId/productId, population, modality, parameter, value/unit, evidenceId, confidence, approved |
| medication_order | id, patientId, currentVersionId, lifecycleState |
| medication_version | id, orderId, patientId, version, productId, indication, doseValue/unit, strengthSnapshot, frequencyCode, frequencyExpression, route, mealTiming, dialysisTiming, dayPattern, courseStart/end, prnConditions?, actualAdherence?, state, reason, reviewId, sourceSnapshotId, evidenceBundleId, supersedesId |
| medication_adherence | id, patientId, orderId, occurredAt, reportedDose, status, reason, sourceId |
| medication_draft | id, patientId, proposedOperation, payload, snapshotId, status, analysisId?, createdAt |

产品与成分多对多使用实际 join 表，防止复方遗漏；单位 mg/μg/IU/片/支 不自动猜测；剂量换算仅在产品规格、可分割性及途径明确时。处方状态 DRAFT/REVIEW_REQUIRED/APPROVED/ACTIVE/STOPPED/SUPERSEDED/REJECTED。生效版本不可原地覆盖，修正产生新版本。药品版本变更不会改写历史说明书引用。

## 4. 透析、通路与计算

| 表 | 字段（核心） |
|---|---|
| dialysis_prescription | id, patientId, version, modality, durationMinutes, weeklyFrequency, targetWeight, bloodFlow, dialysateFlow, dialysateComposition, temperature, anticoagulant, effectiveFrom, reviewId |
| dialysis_session | id, patientId, prescriptionVersionId, start/end, pre/postWeight, prescribed/actualUF, machineDataSource, status |
| dialysis_session_measurement | id, patientId, sessionId, timestamp, BPsys/BPdia, HR, UFRate/accumulatedUF, arterialPressure/venousPressure, note, sourceId |
| vascular_access | id, patientId, type, location, createdAt, state |
| vascular_access_event | id, patientId, accessId, type, time, finding, intervention, sourceId |
| calculated_metric | id, patientId, formulaId/version, inputRefs, value/unit, asOf, applicability, approved |

## 5. 文献与证据

| 表 | 字段（核心） |
|---|---|
| document | id, title, sourceType, publisher, authors, language, jurisdiction, publicationDate, revision, DOI/PMID?, URL?, retrievalDate, contentHash, license, attachmentId, fulltextStatus, scope, enabled, approvalState, supersedes |
| document_section / chunk | id, documentId, sectionHeading, pageStart/end, text, charStart/end, bbox?, tableStructure?, contextHeader, quality, chunkHash |
| document_fts | rowId/chunkId, indexedText, aliases | 
| embedding | chunkId, provider, modelId, dimensions, vector, indexVersion, contentHash |
| source_subscription | id, sourceType, accountName/id, enabled, cursor, lastChecked, permission |
| evidence_bundle | id, query, searchPlanVersion, scope, asOf, connectorStatus, snapshotId? |
| evidence_item | id, bundleId, documentId?, chunkId?, originalExcerpt, location, sourceUrl, retrievalDate, accessLevel, population, evidenceGradeRaw, applicability, verificationState |
| annotation | id, documentId, location, note, userId, createdAt, kind |

对模型引用使用 evidence_item.id 而不是让模型生成 DOI；验证位置与摘要/全文状态。FTS 及向量索引也必须在加密边界内。文献禁用/替代后不用于新决策，但保留历史报告证据快照。

## 6. 规则、复查、AI 与审计

| 表 | 字段（核心） |
|---|---|
| medical_rule | id, version, triggerType, predicateJson, applicability, missingPolicy, severity, evidenceIds, effectiveFrom, state, reviewers, supersedes |
| safety_alert | id, patientId, ruleId/version, triggerRef, snapshotId, severity, explanation, status, fingerprint, first/lastSeen, reviewId |
| followup_plan / item | id, patientId, originMedicationVersionId, testCode, purpose, baselineRequired, earliest/latestDue, recurrence, samplingPhase, sourceRuleVersion, evidenceId, state, reviewedBy |
| followup_result_link | itemId, labResultId/observationId, matchState, reviewId |
| clinical_snapshot | id, patientId, asOf, referencedRecordVersions, hash |
| ai_conversation / analysis | id, patientId nullable, snapshotId, task, provider/model, promptVersion, rulePackVersion, evidenceBundleId, structuredDraft, status, createdAt |
| review | id, patientId?, objectType/id/version, reviewer, decision, reason, timestamp, dataHash |
| audit_event | id, actor, action, objectType/id, patientId?, time, outcome, reasonCode, priorHash?, currentHash? |
| provider_config | id, baseUrl, protocol, keyAlias, models, capabilities, enabled, approvedDataClasses, limits |
| task_route | task, primaryProvider/model, fallbackList, reasoningOption, reviewMode, version |
| export_record / outbox | id, patientId?, type, state, version, createdAt, retryCount, idempotencyKey |

复查状态 PROPOSED/CONFIRMED/DUE/OVERDUE/PARTIAL/COMPLETED/CANCELLED/REPLACED；只在检验项目、患者、时间窗及采样阶段满足后核验完成。规则告警状态 OPEN/ACKNOWLEDGED/RESOLVED/REOPENED，确认不等于消除风险。分析历史冻结输入快照。

## 7. 数据约束与恢复

外键、事务、乐观版本锁、唯一幂等键；患者数据跨表一致性测试，所有关联验证 patientId 相等。数据库 migration 与 schema export 纳入 Git（不含数据）；迁移前加密备份、失败回滚。备份包含 DB、附件、索引版本/可重建信息，使用完整性校验及加密；恢复先隔离验证再切换，不自动合并两个患者库。删除遵循当地记录保存要求及授权；导出和删除均审计。任何 fixture 使用 SYNTH- 开头 ID 与独立 demo 库。

## 0.1.1 需求增补

公众号文章导入、来源块、知识卡、引用关系增补：见 `WECHAT_ARTICLE_IMPORT.md` 第6节。

## 工程映射 · 0.1.0-dev01（仅 SYNTH）

Room 导出的实际 schema 位于 `core/data/schemas/cn.smarthemodialysis.data.WorkspaceDatabase/`。v1 是内部模型偏好基线，v2 使用 Room AutoMigration 增表，保留原模型与任务关系。无破坏性迁移回退。v1 未向临床或用户发布。

- `patient.id` 使用 SYNTH- + 随机 UUID，编号、姓名与 UUID 分离。patient_identifier、patient_profile 目前分别为一对一外键。机构、标识类型、以独立密钥计算的 HMAC 组合唯一。姓名只参与本地显示和同名提醒。标识和姓名由整库加密保护。
- `patient_revision` 主键为 patientId 与 version，冻结每次合成档案快照。保存、归档、恢复以当前选中 ID 及旧快照版本校验，在同一 Room 事务更新索引列、关联表、快照与审计。归档不删除身份。时间使用 epoch 毫秒和来源时区，出生年月、透析起始日期按原精度保存。身高、体重及尿量用精确十进制文本，缺失不补零。
- 现阶段病史类字段为手动输入的档案摘要，不产生正式 condition、allergy_intolerance、medication_order、dialysis_prescription、vascular_access 或审批记录。多标识与上述结构化历史仍按本文原计划实施。models/assignments 是 provider_config/task_route 的本机候选偏好子集，模型删除时级联解除分配。
- `audit_event` 保留本机操作、患者 UUID、记录版本、时间、结果和 SHA-256 前后摘要链。当前只能提供有限的完整性检查，未实现独立审计权限或外部可信锚点。恢复保留本机审计，导入其他来源历史时重建链。
- 当前使用 TRUNCATE 日志，首次升级到 v2 前在应用私有 noBackup 目录保留加密主库副本。恢复文件使用独立的逻辑格式 SHD-SYNTH-01，包含 schema、档案全版本、偏好及审计，最大 16 MiB。本版无附件、启用规则和检索索引。只接受同 schema 的合成备份，内存验证后在单一事务替换，错误回滚。后续跨版恢复和迁移须先增加兼容测试。
