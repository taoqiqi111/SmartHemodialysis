# 药品数据来源与授权（2026-12-22）
- openFDA: https://open.fda.gov/apis/drug/label/ ，字段 https://open.fda.gov/apis/drug/label/searchable-fields/ 。企业提交标签，FDA不保证与实际批准标签一致，不应据此做医疗决定。查询结果按版本保存、原始来源可追溯，不自动审方。
- DailyMed: https://dailymed.nlm.nih.gov/dailymed/app-support-web-services.cfm ，支持 SETID、历史、SPL、批量下载；本次打开原文而非完整镜像。
- RxNorm: https://lhncbc.nlm.nih.gov/RxNav/APIs/api-RxNorm.getDrugs.html ，使用 /REST/drugs.json 产品概念；RxNav DDI 服务已于2024-01-02停用，不调用旧接口。
- DDInter 2.0: https://ddinter2.scbdd.com/download/ ，https://ddinter2.scbdd.com/terms/ 。许可 CC BY-NC-SA 4.0；仅符合许可的用途，自行导入，不随仓库分发数据。引用论文 https://academic.oup.com/nar/article/53/D1/D1356/7740584 。论文报告2310药物条目、302516 DDI记录；公开CSV覆盖可能不同，以实际导入统计为准。五字段CSV只提供药名、ID、等级，机制及管理建议须查原站。缺失记录不能认定无相互作用。
- 中国 NMPA: https://datasearch.nmpa.gov.cn/ ，核对批准文号和厂家；未确认完整说明书公开批量 API，不爬取受限网站。
- DrugBank: https://go.drugbank.com/clinical/drug_drug_interaction_checker/ ，需要取得适用授权/API 密钥后才能接入；本次未实现。
- 版本快照/导入哈希只是来源记录，不代表医学核验。独立公用SQLite索引不包含患者资料，不参加患者加密备份，可重新导入。正式临床使用、商业用途及完整国内药品库需相应授权和验证。

## 中文名称及复方
- WHODrug Global Chinese: https://who-umc.org/whodrug-global-chinese/ ，订阅授权，不随仓库分发；自定义CSV不是原生文件解析器。
- RxNorm IN/MIN/PIN: https://www.nlm.nih.gov/research/umls/rxnorm/faq.html 与 https://lhncbc.nlm.nih.gov/RxNav/APIs/api-RxNorm.getRelatedByType.html 。仅明确产品概念查询 IN，不将 MIN/PIN 重复计算。
- 公开中文目录映射来源逐项记录在 DrugComposition.kt；仅用于核对名称与成分，不证明厂家、剂量或国内批准适应证。
- 摩熵数科中国批文接口 https://open.bcpmdata.com/api/12.html 提供中英文成分及产品信息，需授权，未接入。
