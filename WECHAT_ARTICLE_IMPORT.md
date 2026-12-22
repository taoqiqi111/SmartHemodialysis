# 公众号文章与临床知识卡片导入整理（R16 扩展）
版本：0.1.1 需求增补；状态：PLANNED，未实现、未临床验证。
本文件是既有智慧血透开发规格的强制补充，纳入 R14/R16/R28、P0-5，保留原有全部功能。空仓库时先完成基础工程；不要把本文件或演示 UI 标为实现。

## 1. 用户目标与入口
在微信阅读医学文章时，通过分享至智慧血透、复制文章链接、单张截图、连续截图、长截图、PDF、粘贴正文快速收藏。相册多选允许调整截图顺序，明确选择合并为一篇或分别导入，不混合不同文章。知识库首页提供「文章导入」「临床知识卡」「公众号收藏」「待整理」；患者照片/病历走独立患者资料入口，禁止自动混入公共知识库。分享目标支持 Android ACTION_SEND/ACTION_SEND_MULTIPLE (text/plain,image/*,获准 PDF)，SAF/Photo Picker；复制 URI 到加密应用私有区，失败显式提示。禁止自动读取剪贴板、微信私聊、登录凭证；链接抓取仅公开且授权内容，不绕过限制。

## 2. 原文与整理分离
识别标题、作者、公众号名称、发布日期/时刻、原文 URL、来源类型、正文、章节、图表/图注、文末参考文献；未知留空，截图只有片段则标 PARTIAL，不推断缺页。OCR 保留原图页/块坐标与文本；自动识别微信 UI、阅读数、点赞、分享、广告及底部导航并从正文派生视图排除，原始资料不改动。连续截图通过重叠文本及图像定位去重，保留不同段落、脚注、剂量、单位、上下标与表格；冲突时人工选择，不自动改原文。支持分段重识别、图片裁剪旋转、漏页补充、手动编辑与版本回滚。保留原文（许可允许时）、原始截图、AI 摘要和用户笔记四层；原文纠错与 AI 整理分别版本化。禁止把摘要当原文。

## 3. AI 自动整理工作流
导入 -> 元数据识别 -> OCR/正文解析 -> 去重/完整性核验 -> 按结构切段 -> 自动分类/标签 -> 提取可检索知识卡 -> 用户审核 -> 建立全文与向量索引。
支持一键整理/批量整理、队列进度、取消、失败重试、部分成功、保存草稿；不可将失败标为完成。AI 默认使用已授权的 Gemini HE/4H 做基础解析和分类，复杂图表/机制用 4N 或可配置模型；硅基流动 embedding/rerank 用于已获准的公开资料，真实患者内容一律遵守 SECURITY.md 的外发门控；本地 OCR/FTS 降级可用。API 能力与型号须探测，不能写死未验证 ID。
每篇文章输出：核心摘要、关键知识点、涉及疾病/症状/治疗、原理和病理生理、临床经验、适用人群、操作/处置思路（原文确实提到时）、注意事项/不良反应、证据类型与局限、参考文献及待核验问题。无内容不生成；公式、机制图可选，区分原文与AI推断。临床经验不等于指南，不能自动生成处方或启用医学规则。药品剂量/明确治疗建议必须从可靠原始说明书/指南另行核验。

## 4. 知识卡、分类及检索
默认分类：血液净化原理（弥散、对流、吸附、HD/HDF/HP）、透析并发症、CKD-MBD、贫血、容量血压、电解质、营养、血管通路、药理药代、临床病例、指南解读、其他；允许多标签、收藏、置顶、个人批注、自定义文件夹、搜索、按公众号/时间/主题/来源/审核/完整性过滤。同篇多个知识卡可互相跳转，卡片字段：标题、要点、来源文献版本/块ID、原文位置、证据类型、适用人群、局限、审核状态、关联关键词、更新时间。支持「原文/整理/知识卡/引用」四个页签，点击要点跳到原截图或正文；全文与知识卡分开索引并按同源去重。知识卡默认待审核，审核启用后可在独立医学研究与患者鉴别诊断检索；未经审核的内容只可作为线索，不支持确定性用药。可在文章上发起问答、对比同主题文章、追踪参考文献到原始研究，展示摘要/全文/截图片段状态及证据冲突。删除/撤回或停用后从新检索排除，历史引用遵循授权和审计策略。

## 5. 示例（仅合成，不包含用户截图全文）
输入：一篇讨论透析灌流与吸附的公众号文章截图。可提取文章标题、账号及时间（若可读）、有关物理吸附/化学吸附等已见段落，自动分类「血液净化原理 / 血液灌流 / 吸附」，生成术语卡与机制卡。仅有首屏时应显示「部分正文，待补充」，不编造后续内容、灌流适应证、治疗频次或具体疗效；文章中的类比不能直接当严谨临床机制。临床问题如「血液灌流的吸附原理是什么」检索时显示该文章对应截图段落，并可另查指南及原始研究，分别列出支持和不足。

## 6. 数据及接口契约
复用既有 SourceDocument/DocumentVersion/DocumentChunk/EvidenceRef（按 DATABASE.md 实际命名映射，不重复创建文献库）。新增或扩展 ArticleImportJob(id, status, stage, errorCode, progress, retryCount, createdAt), ArticleMetadata(documentVersionId, accountName, author, publishedAt, originalUrl, completeness, sourceKind, licenseStatus), SourcePage(id, documentVersionId, encryptedAssetRef, pageOrder, sha256), SourceBlock(id, pageId, bounds, rawText, correctedText, role, confidenceNullable), KnowledgeCard(id, documentVersionId, kind, title, summary, tags, reviewStatus, createdAt, updatedAt), CardEvidence(cardId, chunkId, sourceBlockId, quoteLocator), Tag/DocumentTag, UserNote, Favorite；实际采用外键、事务、FTS索引、迁移测试、唯一约束。记录内容hash/规范化URL/截图hash，区分同篇不同版本及重复截图；缺URL可人工合并，不能仅因标题相同覆盖。引用使用稳定ID，存储提取模型/提示词/版本、来源定位及审核轨迹。任何患者标识疑似出现在公开资料时隔离至待审，不外发、不自动入索引。
结构化整理输出 JSON: metadata{title,author,account,published_at,url,completeness}, sections[{title,block_ids,text}], cards[{kind,title,summary,block_ids,tags,population,limitations}], references[{raw,doi,pmid,url,verified}], unresolved[], warnings[]；模型不得编造 block_ids、原文、引用或事实。校验 ID/原文覆盖、必填字段及隐私策略后保存草稿。临床规则审批独立。

## 7. 验收清单（P0-5 / T16-T17 扩展）
W01 分享链接可入队，访问拒绝显示书签/原因及截图兜底；不绕过登录。
W02 单截图提取元数据与正文，UI干扰不入正文，部分内容不补造，原图定位正确。
W03 多截图重叠去重、顺序调整、分篇及补页；相似文章不被误合并，图表/脚注不丢。
W04 AI 摘要与原文分离，知识卡每项关联真实块ID，低置信度标记、可编辑回滚。
W05 分类/标签/收藏/全文搜索/知识卡检索及原文跳转持久有效；禁用及删除同步索引。
W06 RAG 只引用可追溯原文，清楚标记公众号经验、片段及指南差异；未审核文章不能支持确定性处方或启用规则。
W07 API 429/503、断网、重启、取消、重复导入、索引失败可恢复且不重复入库；离线本地路径可用。
W08 隐私、版权、提示注入、恶意链接/SSRF、文件类型/大小、真实患者资料隔离均通过负面测试；不将截图或密钥提交 Git。
W09 实际运行 Android 分享到 App、相册多选、文章详情、知识卡和搜索的真机或仪器测试；记录 build/test/lint 结果，未验证不得标完成。
完成后更新 REQUIREMENTS、RAG_DESIGN、DATABASE、UI_DESIGN、AI_CONFIG、AI_PROMPTS、TEST_PLAN、ROADMAP 和 CHANGELOG，保持全部原需求。临床安全及授权验证仍是独立发布门槛。
