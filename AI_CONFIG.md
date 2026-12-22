# AI 接口配置与任务路由

用户现有：PG 反代 Gemini（4N、4H、HE 三个可用别名）、Kiro Claude（具体型号未知）、硅基流动；可选 OpenAI。以下是初始测试分工，不代表官方模型 ID、能力排序、价格或接口授权已验证。严禁把此前聊天中的模型价格、完整名称或猜测 ID 写成事实。真实数据的外发开关默认关闭，不能通过普通用户选择路由绕过安全策略。

## 1. Provider 配置

| Provider | 配置与实现 |
|---|---|
| PG Gemini | 用户填写实际 Base URL、协议（OpenAI-compatible 或 Gemini native，依端点）、Key、HE/4H/4N 各自真实 ID；能力探测后启用 |
| Kiro Claude | 用户填写授权允许的端点与协议、实际 Claude ID；Kiro 订阅不是通用 API 授权，默认禁用真实患者，若条款不允许则禁用该渠道 |
| 硅基流动 | Base URL 可预填候选 `https://api.siliconflow.cn/v1`；`BAAI/bge-m3`、`BAAI/bge-reranker-v2-m3` 作为候选 ID，实测模型可用性；聊天/视觉模型自选 |
| OpenAI | 可选官方 `https://api.openai.com/v1`；Responses 或支持的接口；实际 model ID 按当前账户模型列表、官方文档验证，不写死 GPT-6.2 的 API ID；ChatGPT 会员不视作 API 额度 |
| 本地 | OCR、PDF 文本解析、FTS、单位换算、规则/计算器、打印；可选本地 embedding/runtime，需实测性能 |

每个 provider 独立：name、baseUrl、protocol、keyAlias、enabled、allowDataClasses（默认 public/synthetic，且需批准）、capabilities、modelAliases、connectionTimeout/readTimeout、maxRetries、concurrency、maxInput/output、reasoning 参数映射、限额、费用配置、代理配置（受安全审核）、健康状态。凭据仅 Keystore 保护的加密存储，不显示在日志或备份明文。HTTPS 默认必须有效证书；禁止任意关闭 TLS 验证。

## 2. 任务分配（初始候选）

| Task | 主模型/实现 | 备用/升级 | 输出 |
|---|---|---|---|
| LAB_OCR | 本地 OCR + HE（仅获准资料） | 4N/4H 独立核查 | OCR schema |
| LAB_NORMALIZE | 本地字典+HE | 4H/人工 | 项目候选，不自动确认 |
| LABEL_OCR | 本地解析/OCR+4N | 4H/人工 | 说明书章节、证据定位 |
| PRODUCT_RECOGNITION | HE | 4H/人工 | 药品候选，不猜规格 |
| DOCUMENT_PARSE | 本地解析+HE | 4N（复杂表格/流程图） | 文献结构 |
| CLASSIFY_TRANSLATE | HE 或硅基流动轻量模型 | 4H | 原文+分类/译文 |
| QUERY_PLAN | 4H | HE | 中英医学检索词 |
| EMBEDDING | 硅基流动 BGE-M3 | 本地模型/FTS | 向量；模型变更重建索引 |
| RERANK | 硅基流动候选重排模型 | 本地 FTS/排序 | 排名及分数 |
| LAB_ANALYSIS | 4N 或经批准 GPT/Claude | 另一已验证模型 | ClinicalReport |
| DIFFERENTIAL | Claude 或 4N/可选 GPT | 经验证的同级模型 | ClinicalReport |
| MECHANISM_RESEARCH | Claude/4N | 可选 GPT | 机制节点与证据 |
| MEDICATION_REVIEW | 本地规则 + Claude/4N/可选 GPT | 独立复核 | MedicationReview |
| SAFETY_RULES | 本地、无 AI 依赖 | 不得绕过 | RuleEvaluation |
| FOLLOWUP | 本地审核规则 + 4H/Claude | 4N | FollowupDraft |
| HIGH_RISK_REVIEW | 独立 4N/Claude/可选 GPT | 无合格接口则标未完成 | ReviewReport |
| REPORT_PRINT | 本地模板 | 无需 AI | PDF/打印 |
| CRITICAL_ALERT/CALCULATE | 本地审核规则/公式 | 无需 AI | 确定性结果 |

用户可按任务修改 primary、fallback、推理强度、最大输出和双模型开关。HE/4H/4N 的真实能力、是否支持图片/推理参数需验证；不支持就明确标记。默认标准模式采用轻量录入、较强临床分析；省流仅减少重复解析/缓存，不降低高风险审查；深度模式多轮证据检索；会诊模式独立分析、展示共同点与分歧。仅在确有预算配置时估算费用，不能从别名推断价格。

## 3. 接口适配与探测

统一 adapter：chat/generate、vision、structured output、embed、rerank、stream、tools（可选）；模型列表 `/models` 仅在兼容端点实际支持时使用。原生协议按官方/实际接口规格适配，不假定所有反代都支持 JSON Schema、PDF、reasoning、tool calls 或联网。连接测试使用合成样例（不含 PHI）：最小文本、测试图片、结构化 JSON、长上下文边界、embedding 维度/重排、stream、错误码、可选 grounding 引用。记录 provider/model/protocol/测试日期/结果，不能因文本通过就判定视觉可用。禁止发送真实 API Key 给第三方诊断服务。

示例抽象配置（不含真实地址或密钥）：

```json
{
  "providers": [{"id":"pg-test","protocol":"OPENAI_COMPATIBLE","baseUrl":"https://example.invalid/v1","keyAlias":"keystore:pg-test","enabled":false,"aliases":{"HE":"<verified-model-id>","4H":"<verified-model-id>","4N":"<verified-model-id>"},"approvedDataClasses":[],"maxRetries":2,"concurrency":2}],
  "routes": [{"task":"LAB_OCR","primary":{"provider":"pg-test","alias":"HE"},"fallback":[],"requires":["VISION","STRUCTURED_OUTPUT"],"highRisk":false}],
  "defaultExternalPatientDataAllowed":false
}
```

## 4. 可靠性、隐私与计费

- 按任务/用户/患者授权，调用前校验 data classification 与最小必要字段；未获准真实数据外发即 blocked，允许纯本地流程。
- 429/503/暂时网络异常采用有限指数退避+jitter、尊重 Retry-After；401/403/400/能力不支持停止并提示，不能无限重试；记录失败阶段，用户取消后不落地迟到结果。
- 同一文献内容 hash+parser/model/indexVersion 缓存；公共检索缓存需记录日期和版本。真实患者缓存本地加密，不跨患者/服务商复用。
- 高风险模型失败时保留本地预警，标记 AI 审核未完成；只有同级、获批准、已实测路由允许切换。双模型各自先独立分析同一证据/快照，再比较；分歧不可自动合并成确定医嘱。
- 每次调用记录 task、provider/model、tokens（接口可得时）、延时、状态、重试、费用估计（按用户录入当前费率）、prompt/证据版本；不记录原始病历与 Key。额度未配置显示未知。
- 独立联网检索适配器参见 RAG_DESIGN；聊天模型不是搜索引擎。只有真实工具返回的来源才允许引用。Gemini Grounding/OpenAI Web Search 等若可用且已批准可作为可选连接器。

## 0.1.1 需求增补

文章识别和整理任务分配、隐私门控及降级见 `WECHAT_ARTICLE_IMPORT.md` 第3节。
