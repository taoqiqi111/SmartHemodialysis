package cn.hemo.desk

data class VascularAccessOption(
    val code:String,
    val priority:String,
    val name:String,
    val quickValue:String,
    val searchQuery:String,
    val summary:String,
    val indications:String,
    val prosAndCons:String,
    val monitoring:String
)

val vascularAccessOptions=listOf(
    VascularAccessOption(
        code="AVF",
        priority="首选 · 第 1 选择",
        name="自体动静脉内瘘 (AVF)",
        quickValue="左前臂自体动静脉内瘘 (AVF)",
        searchQuery="arteriovenous fistula hemodialysis",
        summary="将患者自身动脉与浅表静脉吻合（常用腕部桡动脉-头静脉、肘部肱动脉-头静脉等），成熟期通常 ≥6 周。",
        indications="拟行或已行长期维持性血液透析且血管条件合适者；原则：先上肢后下肢、先远心端后近心端、先非惯用侧后惯用侧。",
        prosAndCons="优势：通畅率最高、感染与血栓率最低、长期生存获益最好。\n局限：成熟耗时较长，部分糖尿病/老年或静脉细小患者成熟失败率高。",
        monitoring="每次透析前听诊杂音、触诊震颤，定期超声评估血流量与内径；避免内瘘侧手臂测血压、抽血或静脉输液。"
    ),
    VascularAccessOption(
        code="AVG",
        priority="第 2 选择",
        name="移植物动静脉内瘘 (AVG)",
        quickValue="前臂人工血管动静脉内瘘 (AVG)",
        searchQuery="arteriovenous graft hemodialysis",
        summary="采用人工血管（常用 PTFE）桥接动脉与静脉，无需自身浅表静脉长期扩张成熟。",
        indications="自身静脉条件差、反复 AVF 失败或血管耗竭，但动脉与流出道静脉尚可建立桥接通路的患者。",
        prosAndCons="优势：穿刺启用较快（部分新型材料可早穿刺），穿刺区域规整。\n局限：狭窄、血栓与感染风险高于 AVF，远期通畅率低于 AVF。",
        monitoring="重点监测静脉端吻合口狭窄、静脉压持续升高与局部红肿热痛；严格无菌穿刺，按压止血力度适中防血栓。"
    ),
    VascularAccessOption(
        code="TCC",
        priority="第 3 选择 · 长期导管",
        name="带涤纶套带隧道中心静脉导管 (TCC)",
        quickValue="右颈内静脉 TCC 长期导管",
        searchQuery="tunneled cuffed hemodialysis catheter",
        summary="经皮下隧道置入并带涤纶套（Dacron cuff），首选右颈内静脉，次选左颈内、颈外或股静脉。",
        indications="自体及人工血管通路均无法建立、严重心衰不能耐受高流量内瘘、预期短期肾移植或老年低预期生存期患者。",
        prosAndCons="优势：即插即用、无需穿刺、不增加心脏额外分流负荷。\n局限：导管相关血流感染、血栓及中心静脉狭窄风险显著高于内瘘。",
        monitoring="严格无菌换药与封管，警惕寒战发热、出口渗液红肿及血流量下降；封管液浓度与剂量按规程执行。"
    ),
    VascularAccessOption(
        code="NCC",
        priority="急性 / 临时过渡",
        name="无涤纶套无隧道中心静脉导管 (NCC)",
        quickValue="右颈内静脉临时导管 (NCC)",
        searchQuery="non-tunneled central venous catheter hemodialysis",
        summary="无皮下隧道及涤纶套的临时双腔导管，常用右颈内静脉或股静脉（卧床/急诊）。",
        indications="急性肾损伤（AKI）急诊透析、无成熟永久通路的紧急过渡或永久通路失功期间的短期替代。",
        prosAndCons="优势：床旁可快速置入、即刻开始透析。\n局限：感染与脱管/血栓风险最高，不适合长期维持性透析，应尽快过渡至 AVF/AVG/TCC。",
        monitoring="严格限制留置时间（颈内静脉一般 ≤2–4 周，股静脉更短），每日观察敷料清洁与体温变化，尽早规划永久通路。"
    )
)

val vascularAccessQuickChoices=listOf(
    "左前臂 AVF",
    "右前臂 AVF",
    "肘部 AVF",
    "人工血管 AVG",
    "右颈内 TCC",
    "左颈内 TCC",
    "临时导管 NCC"
)

data class DrugInfo(
    val name:String,
    val enName:String,
    val group:String,
    val spec:String,
    val indication:String,
    val usage:String,
    val contraindications:String,
    val adverse:String,
    val monitoring:String,
    val presetNotes:String
)

val commonDrugs=listOf(
    DrugInfo(
        name="重组人促红素 (rHuEPO)",
        enName="epoetin alfa",
        group="贫血",
        spec="常见 3000 IU / 4000 IU / 10000 IU 预充式注射液",
        indication="慢性肾脏病（含血液透析与腹膜透析）引起的肾性贫血。",
        usage="皮下或静脉注射，一般每周 2–3 次（如每次透析结束时）；按 Hb 水平与变化速率个体化滴定，需配合铁状态评估。",
        contraindications="未控制的严重高血压、对本品成分过敏者；纯红细胞再生障碍性贫血（PRCA）史慎用/禁用。",
        adverse="血压升高、头痛、血管通路血栓风险增加、偶见高钾或过敏反应。",
        monitoring="定期监测 Hb（避免升高过快）、血压、铁蛋白（SF）、转铁蛋白饱和度（TSAT）及血钾。",
        presetNotes="给药途径：皮下/静脉（透析后） · 频次：每周 2–3 次（示例，以医嘱为准）"
    ),
    DrugInfo(
        name="罗沙司他",
        enName="roxadustat",
        group="贫血",
        spec="常见 20 mg / 50 mg 胶囊",
        indication="慢性肾脏病（透析及非透析）成人患者的肾性贫血（HIF-PHI 类）。",
        usage="口服，通常每周 3 次（TIW），可与或不与食物同服；需与磷结合剂（尤其含金属/司维拉姆）或补铁剂错开服用（间隔 ≥1 小时）。",
        contraindications="对本品成分过敏者；重度肝功能不全等参见完整说明书。",
        adverse="高血压、高钾血症、恶心/腹泻、上呼吸道感染、血栓栓塞事件风险。",
        monitoring="定期复查 Hb、血钾、血压及肝功能；关注血栓风险及合并用药间隔。",
        presetNotes="给药途径：口服 · 频次：每周 3 次（TIW），与磷结合剂间隔 ≥1 小时（以医嘱为准）"
    ),
    DrugInfo(
        name="蔗糖铁注射液",
        enName="iron sucrose",
        group="贫血",
        spec="常见 5 mL:100 mg（元素铁）",
        indication="口服铁剂不耐受或吸收不佳、以及血液透析需快速补铁的缺铁性/肾性贫血。",
        usage="仅限静脉途径（透析中经静脉管路缓慢静滴或稀释静滴），严禁肌内或皮下注射。",
        contraindications="非缺铁性贫血、铁过负荷/铁利用障碍、对本品或其他静脉铁剂严重过敏者。",
        adverse="过敏或类过敏反应、低血压、金属味、恶心、注射部位不适。",
        monitoring="首次及用药期间备急救措施，观察 ≥30 分钟；复查 SF、TSAT 及 Hb。",
        presetNotes="给药途径：透析中静脉管路慢滴 · 严禁肌注/皮下（以医嘱为准）"
    ),
    DrugInfo(
        name="碳酸司维拉姆",
        enName="sevelamer carbonate",
        group="钙磷",
        spec="常见 0.8 g/片",
        indication="控制慢性肾脏病维持性血液透析患者的高磷血症（不含钙、不含金属）。",
        usage="随餐整片吞服，不得压碎、嚼碎或掰开；剂量按血磷水平与饮食磷负荷调整。",
        contraindications="低磷血症、肠梗阻、对本品成分过敏者。",
        adverse="恶心、呕吐、腹胀、便秘、腹泻等胃肠道反应；少见严重胃肠道梗阻。",
        monitoring="定期复查血磷、血钙、碳酸氢根及脂溶性维生素状态；注意与其他口服药间隔给药。",
        presetNotes="给药途径：口服，随餐整片吞服 · 不可嚼碎（以医嘱为准）"
    ),
    DrugInfo(
        name="盐酸西那卡塞",
        enName="cinacalcet",
        group="钙磷",
        spec="常见 25 mg/片",
        indication="维持性血液透析患者的继发性甲状旁腺功能亢进症（SHPT）。",
        usage="随餐口服（可提高生物利用度），通常小剂量起始，依据 iPTH 和校正血钙逐步滴定。",
        contraindications="校正血清钙低于正常下限时不得起始治疗；过敏者禁用。",
        adverse="低钙血症（手足麻木、抽搐、QT 间期延长）、恶心、呕吐、腹泻。",
        monitoring="密切监测校正血钙、血磷、iPTH 及心电图 QT 间期；低钙时需及时评估减量或停用。",
        presetNotes="给药途径：随餐口服 · 注意监测血钙与 iPTH（以医嘱为准）"
    ),
    DrugInfo(
        name="骨化三醇",
        enName="calcitriol",
        group="钙磷",
        spec="常见 0.25 μg / 0.5 μg 胶丸；注射液 1 μg",
        indication="肾性骨病及血液透析伴发的中重度继发性甲状旁腺功能亢进。",
        usage="口服或透析后静脉给药，需结合血钙、血磷及 iPTH 水平个体化调整。",
        contraindications="高钙血症、维生素 D 中毒迹象、对本品过敏者禁用。",
        adverse="高钙血症、高磷血症、血管/软组织钙化风险、口渴、食欲下降、便秘。",
        monitoring="定期监测血钙、血磷、iPTH 及钙磷乘积，警惕高钙血症与转移性钙化。",
        presetNotes="给药途径：口服或透析后静注 · 监测钙、磷、iPTH（以医嘱为准）"
    ),
    DrugInfo(
        name="碳酸钙",
        enName="calcium carbonate",
        group="钙磷",
        spec="常见 0.5 g / 0.6 g / 0.75 g 片（含钙量不同）",
        indication="含钙磷结合剂，用于控制高磷血症或补充钙质。",
        usage="作为磷结合剂时随餐嚼服/吞服；高钙倾向患者应限制总元素钙摄入。",
        contraindications="高钙血症、严重血管钙化倾向患者慎用/禁用。",
        adverse="高钙血症、便秘、胃肠胀气、反跳性胃酸分泌。",
        monitoring="定期复查血钙、血磷及 iPTH；与罗沙司他、铁剂、左甲状腺素等错开服用。",
        presetNotes="给药途径：口服，随餐服用 · 监测血钙、血磷（以医嘱为准）"
    ),
    DrugInfo(
        name="低分子肝素 (LMWH)",
        enName="enoxaparin",
        group="透析相关",
        spec="依诺肝素 / 那屈肝素 / 达肝素等（不同制剂单位不同，不可直接等量互换）",
        indication="血液透析体外循环抗凝，预防管路与透析器凝血。",
        usage="一般透析开始前经动脉端一次性团注，长时透析必要时追加；具体剂量与品牌制剂密切相关。",
        contraindications="活动性严重出血、近期脑出血、严重血小板减少或 HIT 史、过敏者禁用。",
        adverse="出血、血小板减少（HIT，风险低于普通肝素）、注射部位淤青。",
        monitoring="观察穿刺点止血时间、牙龈/消化道出血征象、血小板计数及透析器凝血分级。",
        presetNotes="给药途径：透析开始前动脉端团注 · 需注明具体制剂名（以医嘱为准）"
    ),
    DrugInfo(
        name="普通肝素 (UFH)",
        enName="heparin",
        group="透析相关",
        spec="常见 2 mL:12500 U",
        indication="血液透析体外循环常规抗凝。",
        usage="透析开始前首剂静注，继以持续泵入维持，通常透析结束前 30–60 分钟停药。",
        contraindications="活动性出血、严重凝血障碍、肝素诱导血小板减少症（HIT）史禁用。",
        adverse="出血、HIT、血脂异常、长期使用致骨质疏松。",
        monitoring="监测 APTT/ACT、血小板及管路凝血情况；过量可用鱼精蛋白拮抗。",
        presetNotes="给药途径：首剂静注 + 透析中泵入维持（结束前 30–60 分钟停，以医嘱为准）"
    ),
    DrugInfo(
        name="枸橼酸钠（局部抗凝 RCA）",
        enName="sodium citrate",
        group="透析相关",
        spec="常用 4% 枸橼酸钠注射液（配合钙剂补充）",
        indication="高出血风险患者的血液透析 / CRRT 体外循环局部抗凝。",
        usage="经动脉端持续泵入螯合游离钙，同时在静脉端精准补充氯化钙或葡萄糖酸钙恢复体内游离钙。",
        contraindications="严重肝功能衰竭伴枸橼酸代谢障碍、重度休克低灌注者慎用/禁用。",
        adverse="低钙血症、枸橼酸蓄积（总钙/游离钙比值升高）、代谢性碱中毒或酸中毒。",
        monitoring="密切监测管路与体内游离钙、总钙/游离钙比值、pH 及碳酸氢根。",
        presetNotes="给药途径：动脉端局部泵入 + 静脉端补钙 · 监测游离钙与酸碱平衡（以医嘱为准）"
    ),
    DrugInfo(
        name="左卡尼汀注射液",
        enName="levocarnitine",
        group="透析相关",
        spec="常见 5 mL:1 g",
        indication="维持性血液透析患者肉碱缺乏相关表现（透析低血压、肌痉挛、心肌病、促红素低反应等）。",
        usage="每次血液透析结束时经静脉管路缓慢推注。",
        contraindications="对本品过敏者禁用；有癫痫病史者慎用。",
        adverse="总体耐受性好，偶见恶心、呕吐、腹部痉挛、特殊体味。",
        monitoring="静脉推注不宜过快；结合临床症状与营养状态评估疗效。",
        presetNotes="给药途径：透析结束时静脉管路慢推（以医嘱为准）"
    ),
    DrugInfo(
        name="苯磺酸氨氯地平",
        enName="amlodipine",
        group="血压",
        spec="常见 5 mg/片",
        indication="高血压（含透析患者合并高血压）、冠心病心绞痛。",
        usage="口服，每日 1 次；不易被血液透析清除，无需透析后补服，透析前是否服用应结合透析低血压史个体化评估。",
        contraindications="对二氢吡啶类药物过敏、严重低血压或休克者禁用。",
        adverse="踝部水肿、面部潮红、头痛、心悸、头晕。",
        monitoring="记录透析前/中/后血压及家庭血压，警惕透析相关性低血压。",
        presetNotes="给药途径：口服 · 不易被透析清除（是否透前服药以医嘱为准）"
    ),
    DrugInfo(
        name="硝苯地平控释片",
        enName="nifedipine",
        group="血压",
        spec="常见 30 mg/片",
        indication="高血压、慢性稳定型心绞痛。",
        usage="整片吞服，不可嚼碎或掰开；每日 1 次。不易被透析清除。",
        contraindications="心源性休克、重度低血压、过敏者禁用；避免与利福平等强 CYP3A4 诱导剂联用。",
        adverse="外周水肿、头痛、面红、心悸、牙龈增生。",
        monitoring="监测血压波动及透中低血压；粪便中出现空药壳属正常现象。",
        presetNotes="给药途径：口服，整片吞服不可掰开（以医嘱为准）"
    ),
    DrugInfo(
        name="琥珀酸美托洛尔缓释片",
        enName="metoprolol",
        group="血压",
        spec="常见 47.5 mg/片",
        indication="高血压、心绞痛、慢性心力衰竭及心率控制。",
        usage="口服，每日 1 次；避免突然停药。",
        contraindications="严重心动过缓、二度及以上房室传导阻滞、失代偿期心衰、重度支气管哮喘禁用。",
        adverse="心动过缓、乏力、低血压、支气管痉挛、掩盖低血糖症状。",
        monitoring="监测心率、透中血压及糖尿病患者低血糖反应。",
        presetNotes="给药途径：口服 · 监测心率与血压，勿突然停药（以医嘱为准）"
    ),
    DrugInfo(
        name="阿托伐他汀钙",
        enName="atorvastatin",
        group="心血管",
        spec="常见 10 mg / 20 mg 片",
        indication="高胆固醇血症及心血管风险管理。",
        usage="口服，每日 1 次，任何时间均可；经肝代谢，肾功能减退/透析患者通常无需减量。",
        contraindications="活动性肝病、妊娠或哺乳期、过敏者禁用。",
        adverse="转氨酶升高、肌痛、横纹肌溶解（罕见）、消化道不适。",
        monitoring="定期复查血脂、肝功能（ALT/AST）；出现不明原因肌痛或乏力及时报告。",
        presetNotes="给药途径：口服，每日 1 次 · 定期监测血脂与肝酶（以医嘱为准）"
    ),
    DrugInfo(
        name="利格列汀",
        enName="linagliptin",
        group="血糖",
        spec="常见 5 mg/片",
        indication="2 型糖尿病患者的血糖控制（DPP-4 抑制剂）。",
        usage="口服，每日 1 次；主要经胆汁/肠道排泄，CKD 各期及透析患者无需调整剂量。",
        contraindications="1 型糖尿病、糖尿病酮症酸中毒、过敏者禁用。",
        adverse="鼻咽炎、低血糖（联用胰岛素/磺脲类时）、罕见急性胰腺炎及严重关节痛。",
        monitoring="监测空腹/餐后血糖及 HbA1c（注意贫血/EPO 可能影响 HbA1c 解读），警惕胰腺炎症状。",
        presetNotes="给药途径：口服，每日 1 次 · 透析患者无需调剂（以医嘱为准）"
    )
)
