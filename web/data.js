window.SH_DATA = {
  medGroups: ["贫血", "钙磷", "血压", "心血管", "血糖", "透析相关", "其他"],
  bookGroups: ["公众号", "文献", "指南", "说明书", "临床经验", "笔记"],
  kinds: ["化验", "用药", "复查", "症状", "透析"],
  taskFilters: ["复查中心", "今日复查", "七天内", "已逾期", "已完成"],
  accessQuick: ["左前臂 AVF", "右前臂 AVF", "肘部 AVF", "人工血管 AVG", "右颈内 TCC", "左颈内 TCC", "临时导管 NCC"],
  symptomChips: ["透析中腹痛", "透析中低血压", "胸闷", "头痛", "肌肉痉挛", "皮肤瘙痒", "恶心呕吐", "透析后乏力", "心悸", "发热"],
  vascularAccessOptions: [
    {
      code: "AVF", priority: "首选 · 第 1 选择", name: "自体动静脉内瘘 (AVF)",
      quickValue: "左前臂自体动静脉内瘘 (AVF)", searchQuery: "arteriovenous fistula hemodialysis",
      summary: "将自身动脉与浅表静脉吻合（常用腕部桡动脉-头静脉、肘部肱动脉-头静脉等），成熟期通常 ≥6 周。",
      indications: "拟行或已行长期维持性血液透析且血管条件合适者；先上肢后下肢、先远心端后近心端、先非惯用侧后惯用侧。",
      prosAndCons: "优势：通畅率最高、感染与血栓率最低、长期生存获益最好。局限：成熟耗时较长。",
      monitoring: "每次透析前听诊杂音、触诊震颤，定期超声评估血流量与内径；避免内瘘侧手臂测血压、抽血或输液。"
    },
    {
      code: "AVG", priority: "第 2 选择", name: "移植物动静脉内瘘 (AVG)",
      quickValue: "前臂人工血管动静脉内瘘 (AVG)", searchQuery: "arteriovenous graft hemodialysis",
      summary: "采用人工血管（常用 PTFE）桥接动脉与静脉，无需自身浅表静脉长期扩张成熟。",
      indications: "自身静脉条件差、反复 AVF 失败或血管耗竭，但动脉与流出道静脉尚可建立桥接通路的患者。",
      prosAndCons: "优势：穿刺启用较快，穿刺区域规整。局限：狭窄、血栓与感染风险高于 AVF。",
      monitoring: "重点监测静脉端吻合口狭窄、静脉压升高及局部红肿热痛；严格无菌穿刺。"
    },
    {
      code: "TCC", priority: "第 3 选择 · 长期导管", name: "带涤纶套带隧道中心静脉导管 (TCC)",
      quickValue: "右颈内静脉 TCC 长期导管", searchQuery: "tunneled cuffed hemodialysis catheter",
      summary: "经皮下隧道置入并带涤纶套（Dacron cuff），首选右颈内静脉。",
      indications: "自体及人工血管通路均无法建立、严重心衰不能耐受高流量内瘘、预期短期肾移植等患者。",
      prosAndCons: "优势：即插即用、不增加心脏分流负荷。局限：感染、血栓及中心静脉狭窄风险高于内瘘。",
      monitoring: "严格无菌换药与封管，警惕寒战发热、出口渗液红肿及血流量下降。"
    },
    {
      code: "NCC", priority: "急性 / 临时过渡", name: "无涤纶套无隧道中心静脉导管 (NCC)",
      quickValue: "右颈内静脉临时导管 (NCC)", searchQuery: "non-tunneled central venous catheter hemodialysis",
      summary: "无皮下隧道及涤纶套的临时双腔导管，常用右颈内静脉或股静脉。",
      indications: "急性肾损伤（AKI）急诊透析或无成熟永久通路的紧急过渡。",
      prosAndCons: "优势：床旁快速置入、即刻透析。局限：感染与血栓风险最高，严禁长期作为维持性通路。",
      monitoring: "限制留置时间（颈内静脉一般 ≤2–4 周），尽早过渡至 AVF/AVG/TCC。"
    }
  ],
  commonDrugs: [
    { name: "重组人促红素 (rHuEPO)", enName: "epoetin alfa", group: "贫血", spec: "3000/4000/10000 IU", indication: "慢性肾脏病引起的肾性贫血。", usage: "皮下或静脉注射，一般每周 2–3 次；配合铁状态评估。", contraindications: "未控制的严重高血压、过敏、PRCA 史慎用/禁用。", adverse: "血压升高、头痛、通路血栓风险、高钾。", monitoring: "定期复查 Hb、血压、SF、TSAT 及血钾。", presetNotes: "皮下/静脉（透析后） · 每周 2–3 次（以医嘱为准）" },
    { name: "罗沙司他", enName: "roxadustat", group: "贫血", spec: "20 mg / 50 mg 胶囊", indication: "CKD（透析及非透析）肾性贫血（HIF-PHI）。", usage: "口服每周 3 次（TIW）；与磷结合剂/补铁剂间隔 ≥1 小时。", contraindications: "过敏；重度肝功能不全详见说明书。", adverse: "高血压、高钾血症、恶心腹泻、血栓风险。", monitoring: "定期复查 Hb、血钾、血压及肝功能。", presetNotes: "口服 · 每周 3 次（TIW），与磷结合剂间隔 ≥1 小时" },
    { name: "蔗糖铁注射液", enName: "iron sucrose", group: "贫血", spec: "5 mL:100 mg 元素铁", indication: "口服铁不耐受或需快速补铁的血透贫血。", usage: "仅限透析中静脉管路慢滴，严禁肌注或皮下。", contraindications: "非缺铁性贫血、铁过负荷、严重铁剂过敏。", adverse: "过敏反应、低血压、金属味。", monitoring: "首次用药观察 ≥30 分钟；复查 SF、TSAT、Hb。", presetNotes: "透析中静脉慢滴 · 严禁肌注/皮下" },
    { name: "碳酸司维拉姆", enName: "sevelamer carbonate", group: "钙磷", spec: "0.8 g/片", indication: "维持性血透高磷血症（不含钙）。", usage: "随餐整片吞服，不可嚼碎或压碎。", contraindications: "低磷血症、肠梗阻、过敏。", adverse: "恶心、腹胀、便秘或腹泻。", monitoring: "复查血磷、血钙、碳酸氢根；与其他口服药错开。", presetNotes: "口服 · 随餐整片吞服，不可嚼碎" },
    { name: "盐酸西那卡塞", enName: "cinacalcet", group: "钙磷", spec: "25 mg/片", indication: "维持性血透继发性甲旁亢（SHPT）。", usage: "随餐口服，小剂量起始并依据 iPTH/钙滴定。", contraindications: "校正血钙低于下限不得起始。", adverse: "低钙血症（抽搐、QT 延长）、恶心呕吐。", monitoring: "密切监测校正血钙、血磷、iPTH。", presetNotes: "随餐口服 · 监测血钙与 iPTH" },
    { name: "骨化三醇", enName: "calcitriol", group: "钙磷", spec: "0.25/0.5 μg 胶丸", indication: "肾性骨病及中重度 SHPT。", usage: "口服或透析后静注，按钙磷及 iPTH 调整。", contraindications: "高钙血症、维 D 中毒。", adverse: "高钙血症、高磷血症、血管钙化。", monitoring: "定期监测血钙、血磷、iPTH。", presetNotes: "口服/透析后静注 · 监测钙、磷、iPTH" },
    { name: "碳酸钙", enName: "calcium carbonate", group: "钙磷", spec: "0.5/0.6/0.75 g 片", indication: "含钙磷结合剂，用于控磷或补钙。", usage: "随餐服用；高钙倾向限制总元素钙。", contraindications: "高钙血症、严重血管钙化。", adverse: "高钙血症、便秘、腹胀。", monitoring: "复查血钙、血磷、iPTH；与罗沙司他/铁剂错开。", presetNotes: "口服 · 随餐服用，监测血钙血磷" },
    { name: "低分子肝素 (LMWH)", enName: "enoxaparin", group: "透析相关", spec: "依诺/那屈/达肝素（单位不可互换）", indication: "血液透析体外循环抗凝。", usage: "透前动脉端一次性团注。", contraindications: "活动性出血、近期脑出血、HIT 史。", adverse: "出血、血小板减少、淤青。", monitoring: "观察止血时间、出血征象及血小板。", presetNotes: "透析前动脉端团注 · 注明具体制剂" },
    { name: "普通肝素 (UFH)", enName: "heparin", group: "透析相关", spec: "2 mL:12500 U", indication: "血液透析体外循环常规抗凝。", usage: "透前首剂静注 + 持续泵入，结束前 30–60 分钟停药。", contraindications: "活动性出血、HIT 史。", adverse: "出血、HIT、骨质疏松。", monitoring: "监测 APTT/ACT、PLT；可用鱼精蛋白拮抗。", presetNotes: "首剂静注 + 透中维持（结束前 30–60 分钟停）" },
    { name: "枸橼酸钠（局部抗凝 RCA）", enName: "sodium citrate", group: "透析相关", spec: "4% 枸橼酸钠注射液", indication: "高出血风险患者体外循环局部抗凝。", usage: "动脉端局部泵入 + 静脉端补钙。", contraindications: "严重肝衰竭、重度休克低灌注慎用/禁用。", adverse: "低钙、枸橼酸蓄积、酸碱失衡。", monitoring: "严密监测游离钙、总钙/游离钙比值与 pH。", presetNotes: "动脉端局部泵入 + 静脉端补钙" },
    { name: "左卡尼汀注射液", enName: "levocarnitine", group: "透析相关", spec: "5 mL:1 g", indication: "血透肉碱缺乏（低血压、肌痉挛等）。", usage: "每次透析结束时经静脉管路慢推。", contraindications: "过敏；癫痫史慎用。", adverse: "偶见恶心、体味改变。", monitoring: "静脉推注不宜过快。", presetNotes: "透析结束时静脉管路慢推" },
    { name: "苯磺酸氨氯地平", enName: "amlodipine", group: "血压", spec: "5 mg/片", indication: "高血压、心绞痛。", usage: "口服每日 1 次；不易被透析清除。", contraindications: "二氢吡啶过敏、严重低血压。", adverse: "踝部水肿、潮红、头痛。", monitoring: "监测透前/中/后及家庭血压。", presetNotes: "口服每日 1 次 · 不易被透析清除" },
    { name: "硝苯地平控释片", enName: "nifedipine", group: "血压", spec: "30 mg/片", indication: "高血压、稳定型心绞痛。", usage: "整片吞服不可掰开，每日 1 次。", contraindications: "心源性休克、重度低血压。", adverse: "水肿、头痛、面红、牙龈增生。", monitoring: "监测血压波动与透中低血压。", presetNotes: "口服 · 整片吞服不可掰开" },
    { name: "琥珀酸美托洛尔缓释片", enName: "metoprolol", group: "血压", spec: "47.5 mg/片", indication: "高血压、心绞痛、心衰及心率控制。", usage: "口服每日 1 次；避免骤停。", contraindications: "严重心动过缓、二度以上房室阻滞、重度哮喘。", adverse: "心动过缓、乏力、掩盖低血糖。", monitoring: "监测心率与血压。", presetNotes: "口服每日 1 次 · 勿骤停" },
    { name: "阿托伐他汀钙", enName: "atorvastatin", group: "心血管", spec: "10 mg / 20 mg 片", indication: "高胆固醇血症与心血管风险管理。", usage: "口服每日 1 次；透析患者通常无需减量。", contraindications: "活动性肝病、妊娠哺乳期。", adverse: "转氨酶升高、肌痛、罕见横纹肌溶解。", monitoring: "复查血脂与 ALT/AST；警惕肌痛。", presetNotes: "口服每日 1 次 · 监测血脂肝酶" },
    { name: "利格列汀", enName: "linagliptin", group: "血糖", spec: "5 mg/片", indication: "2 型糖尿病血糖控制。", usage: "口服每日 1 次；各期 CKD 及透析无需调剂。", contraindications: "1 型糖尿病、DKA。", adverse: "鼻咽炎、罕见胰腺炎。", monitoring: "监测血糖与 HbA1c。", presetNotes: "口服每日 1 次 · 透析无需调剂" }
  ],
  labAliases: {
    Hb: ["hb", "hgb", "血红蛋白", "血色素"],
    K: ["血钾", "k", "k+", "钾", "血清钾"],
    Na: ["血钠", "na", "na+", "钠", "血清钠"],
    Ca: ["血钙", "ca", "总钙", "血清钙", "钙"],
    P: ["血磷", "p", "phos", "磷", "血清磷"],
    iPTH: ["ipth", "pth", "甲状旁腺激素"],
    ALB: ["白蛋白", "alb", "血清白蛋白"],
    SF: ["铁蛋白", "sf", "ferritin", "血清铁蛋白"],
    TSAT: ["tsat", "转铁蛋白饱和度"],
    "Kt/V": ["kt/v", "ktv", "spkt/v"],
    ALT: ["alt", "谷丙转氨酶", "丙氨酸氨基转移酶"],
    AST: ["ast", "谷草转氨酶", "天门冬氨酸氨基转移酶"],
    TBil: ["tbil", "总胆红素"],
    PLT: ["plt", "血小板", "血小板计数"]
  }
};
