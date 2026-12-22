(function () {
  const D = window.SH_DATA;
  const API = window.SH_API;
  const STORE_KEY = "smarthemo_web_v1";

  const uid = () => Math.random().toString(36).slice(2, 10) + Date.now().toString(36).slice(-4);
  const today = () => new Date().toISOString().slice(0, 10);
  const addDays = (n) => new Date(Date.now() + n * 86400000).toISOString().slice(0, 10);
  const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));

  function loadDesk() {
    try {
      const raw = localStorage.getItem(STORE_KEY);
      if (raw) {
        const parsed = JSON.parse(raw);
        if (parsed && Array.isArray(parsed.people) && Array.isArray(parsed.records)) return parsed;
      }
    } catch (_) {}
    return { people: [], records: [], ai: { protocol: "Chat Completions", base: "https://api.siliconflow.cn/v1", key: "", model: "" } };
  }
  function saveDesk() {
    try { localStorage.setItem(STORE_KEY, JSON.stringify(state.desk)); } catch (_) {}
  }

  const state = {
    desk: loadDesk(),
    stack: [{ page: "首页" }],
    patientTab: "化验",
    patientSearch: "",
    patientArchive: false,
    labPhase: "",
    labFilter: "全部指标",
    labMetric: "",
    taskFilter: "复查中心",
    kbQuery: "",
    kbGroup: "全部",
    calcTab: "超滤率 UFR",
    calcVals: { a: "", b: "", c: "" },
    toast: "",
    toastTimer: null,
    // Persistent AI assistant session across tabs!
    online: {
      mode: "医学检索",
      query: "",
      oaOnly: true,
      results: [],
      titlesZh: {},
      status: "",
      busy: false,
      question: "",
      response: ""
    },
    modal: null // { type: 'reader'|'access'|'lit'|'drug'|'snippet'|'print'|'recheck', ... }
  };

  function showToast(msg) {
    state.toast = msg;
    render();
    clearTimeout(state.toastTimer);
    state.toastTimer = setTimeout(() => { state.toast = ""; render(); }, 2400);
  }

  function current() { return state.stack[state.stack.length - 1]; }
  function push(page, extra = {}) { state.stack.push({ page, ...extra }); render(); window.scrollTo(0, 0); }
  function root(page) { state.stack = [{ page }]; render(); window.scrollTo(0, 0); }
  function back() { if (state.stack.length > 1) state.stack.pop(); else state.stack = [{ page: "首页" }]; render(); }

  // ---- Domain & Clinical Rules ----
  function canonicalLab(name) {
    const n = String(name || "").trim().toLowerCase();
    for (const [k, aliases] of Object.entries(D.labAliases)) {
      if (aliases.includes(n)) return k;
    }
    return String(name || "").trim();
  }
  function parseNum(raw) {
    const v = parseFloat(String(raw || "").replace(/^[<>≤≥~≈]/, "").replace(/,/g, "").trim());
    return Number.isFinite(v) ? v : null;
  }
  function forPerson(pid) {
    return state.desk.records.filter((r) => r.owner === pid && r.kind !== "资料").sort((a, b) => (b.date || "").localeCompare(a.date || ""));
  }
  function latestLab(recs, key) {
    const labs = recs.filter((r) => r.kind === "化验").sort((a, b) => (b.date || "").localeCompare(a.date || ""));
    for (const rec of labs) {
      const m = (rec.rows || []).find((row) => canonicalLab(row.key).toLowerCase() === key.toLowerCase());
      if (m) return { row: m, date: rec.date };
    }
    return null;
  }
  function normHb(row) { const v = parseNum(row.value); return v == null ? null : (String(row.unit).toLowerCase() === "g/dl" ? v * 10 : v); }
  function normP(row) { const v = parseNum(row.value); return v == null ? null : (String(row.unit).toLowerCase().includes("mg") ? v * 0.323 : v); }
  function normCa(row) { const v = parseNum(row.value); return v == null ? null : (String(row.unit).toLowerCase().includes("mg") ? v * 0.25 : v); }

  function coreMetrics(recs) {
    const specs = [
      ["Hb", "血红蛋白", 110, 130, "110–130 g/L", normHb],
      ["P", "血磷", 1.13, 1.78, "1.13–1.78", normP],
      ["Ca", "血钙", 2.10, 2.50, "2.10–2.50", normCa],
      ["iPTH", "iPTH", 150, 600, "150–600", (r) => parseNum(r.value)],
      ["K", "血钾", 3.5, 5.5, "3.5–5.5", (r) => parseNum(r.value)],
      ["ALB", "白蛋白", 35, 55, "≥35 g/L", (r) => parseNum(r.value)],
      ["SF", "铁蛋白", 200, 500, "200–500", (r) => parseNum(r.value)],
      ["TSAT", "TSAT", 20, 50, "20–50%", (r) => parseNum(r.value)],
      ["Kt/V", "Kt/V", 1.2, 3.0, "≥1.2", (r) => parseNum(r.value)]
    ];
    return specs.map(([key, display, low, high, target, fn]) => {
      const f = latestLab(recs, key);
      if (!f) return { key, display, value: "—", unit: "", status: "empty", target };
      const v = fn(f.row);
      const status = v == null ? "empty" : v < low ? "low" : v > high ? "high" : "normal";
      return { key, display, value: f.row.value, unit: f.row.unit, status, target };
    });
  }

  function evalSafety(recs, extraMed) {
    const meds = recs.filter((r) => r.kind === "用药" && !r.done).concat(extraMed ? [extraMed] : []);
    if (!meds.length) return [];
    const alerts = [];
    const has = (m, ...ts) => ts.some((t) => `${m.title} ${m.notes}`.toLowerCase().includes(t.toLowerCase()));
    const hb = latestLab(recs, "Hb"), k = latestLab(recs, "K"), ca = latestLab(recs, "Ca"), p = latestLab(recs, "P");
    const alt = latestLab(recs, "ALT"), ast = latestLab(recs, "AST"), sf = latestLab(recs, "SF"), plt = latestLab(recs, "PLT");
    const altV = alt ? parseNum(alt.row.value) : null, astV = ast ? parseNum(ast.row.value) : null;
    const kV = k ? parseNum(k.row.value) : null, caV = ca ? normCa(ca.row) : null, pV = p ? normP(p.row) : null;
    const hbV = hb ? normHb(hb.row) : null, sfV = sf ? parseNum(sf.row.value) : null, pltV = plt ? parseNum(plt.row.value) : null;

    meds.forEach((m) => {
      if (has(m, "他汀", "atorvastatin", "rosuvastatin", "statin")) {
        if ((altV != null && altV >= 120) || (astV != null && astV >= 120))
          alerts.push({ level: "高风险警告", rank: 2, drug: m.title, title: "肝酶显著升高（≥3×ULN）", trigger: [altV != null && `ALT ${altV}`, astV != null && `AST ${astV}`].filter(Boolean).join(" · "), advice: "建议医生复核是否暂停或减量，并排查肝损伤原因。" });
        else if ((altV != null && altV > 40) || (astV != null && astV > 40))
          alerts.push({ level: "谨慎使用", rank: 3, drug: m.title, title: "肝酶轻度异常", trigger: [altV != null && `ALT ${altV}`, astV != null && `AST ${astV}`].filter(Boolean).join(" · "), advice: "注意动态复查肝功能及肌痛反应。" });
      }
      if (has(m, "西那卡塞", "cinacalcet") && caV != null) {
        if (caV < 1.88) alerts.push({ level: "明确禁忌", rank: 1, drug: m.title, title: "重度低钙血症警示", trigger: `血钙 ${caV} mmol/L`, advice: "建议立即评估暂停给药及补钙监测。" });
        else if (caV < 2.1) alerts.push({ level: "高风险警告", rank: 2, drug: m.title, title: "低钙血症风险", trigger: `血钙 ${caV} mmol/L`, advice: "建议复查校正血钙与 iPTH。" });
      }
      if (has(m, "骨化三醇", "calcitriol", "碳酸钙", "calcium carbonate") && caV != null && caV > 2.65)
        alerts.push({ level: "高风险警告", rank: 2, drug: m.title, title: "高钙血症风险", trigger: `血钙 ${caV} mmol/L`, advice: "建议评估减停活性维 D 或改用不含钙磷结合剂。" });
      if (has(m, "骨化三醇", "calcitriol") && pV != null && pV > 2.0)
        alerts.push({ level: "谨慎使用", rank: 3, drug: m.title, title: "伴明显高磷血症", trigger: `血磷 ${pV} mmol/L`, advice: "建议配合强化控磷后复核。" });
      if (has(m, "沙坦", "普利", "valsartan", "benazepril", "螺内酯", "spironolactone") && kV != null) {
        if (kV >= 6.0) alerts.push({ level: "明确禁忌", rank: 1, drug: m.title, title: "高钾血症高危（≥6.0）", trigger: `血钾 ${kV} mmol/L`, advice: "需立即评估心电监护与暂停保钾/RAS 阻断药。" });
        else if (kV > 5.5) alerts.push({ level: "高风险警告", rank: 2, drug: m.title, title: "血钾偏高", trigger: `血钾 ${kV} mmol/L`, advice: "建议复查血钾并排查饮食及合并用药。" });
      }
      if (has(m, "促红素", "epo", "罗沙司他", "roxadustat") && hbV != null && hbV > 130)
        alerts.push({ level: "高风险警告", rank: 2, drug: m.title, title: "血红蛋白偏高（>130 g/L）", trigger: `Hb ${hbV} g/L`, advice: "警惕血栓风险，建议医生复核减量或暂停。" });
      if (has(m, "蔗糖铁", "iron sucrose") && sfV != null && sfV > 800)
        alerts.push({ level: "高风险警告", rank: 2, drug: m.title, title: "铁蛋白显著升高（>800）", trigger: `SF ${sfV} ng/mL`, advice: "警惕铁过负荷或炎症，建议暂缓静脉补铁。" });
      if (has(m, "肝素", "heparin", "enoxaparin", "依诺肝素") && pltV != null && pltV < 100)
        alerts.push({ level: "高风险警告", rank: 2, drug: m.title, title: "血小板偏低（<100）", trigger: `PLT ${pltV}`, advice: "评估出血风险与 HIT，考虑替代抗凝。" });
    });
    if (meds.some((m) => has(m, "促红素", "epo")) && meds.some((m) => has(m, "罗沙司他", "roxadustat")))
      alerts.push({ level: "谨慎使用", rank: 3, drug: "促红素 / 罗沙司他", title: "两类升 Hb 药物同时启用", trigger: "ESA + HIF-PHI", advice: "请核对是否为切换过渡期，避免 Hb 升高过快。" });
    return alerts.sort((a, b) => a.rank - b.rank);
  }

  function suggestRechecks(title) {
    const t = String(title || "").toLowerCase();
    if (t.includes("西那卡塞") || t.includes("cinacalcet")) return [{ title: "复查血钙与血磷", days: 7, reason: "调量期 1 周内评估低钙风险", checked: true }, { title: "复查 iPTH", days: 28, reason: "评估 SHPT 控制效果", checked: true }];
    if (t.includes("骨化三醇") || t.includes("calcitriol")) return [{ title: "复查血钙与血磷", days: 7, reason: "警惕高钙/高磷血症", checked: true }, { title: "复查 iPTH", days: 28, reason: "评估甲状旁腺抑制疗效", checked: true }];
    if (t.includes("司维拉姆") || t.includes("sevelamer") || t.includes("碳酸钙")) return [{ title: "复查血磷与血钙", days: 28, reason: "评估控磷疗效", checked: true }];
    if (t.includes("促红素") || t.includes("epo") || t.includes("罗沙司他") || t.includes("roxadustat")) return [{ title: "复查血常规（Hb）", days: 14, reason: "每 2–4 周评估 Hb 变化速率", checked: true }, { title: "复查铁蛋白与 TSAT", days: 28, reason: "排查铁缺乏", checked: true }];
    if (t.includes("蔗糖铁") || t.includes("iron sucrose")) return [{ title: "复查 Hb、铁蛋白、TSAT", days: 28, reason: "评估补铁反应与铁负荷", checked: true }];
    if (t.includes("他汀") || t.includes("atorvastatin")) return [{ title: "复查肝功能（ALT/AST）", days: 28, reason: "监测他汀类肝酶", checked: true }];
    if (t.includes("肝素") || t.includes("heparin") || t.includes("enoxaparin")) return [{ title: "复查血小板计数（PLT）", days: 7, reason: "监测血小板与出血征象", checked: true }];
    if (t.includes("沙坦") || t.includes("普利") || t.includes("螺内酯")) return [{ title: "复查血钾（K）", days: 7, reason: "监测高钾风险", checked: true }];
    return [];
  }

  function symptomQuery(s) {
    if (s.includes("腹痛")) return "hemodialysis intradialytic abdominal pain mesenteric ischemia";
    if (s.includes("低血压")) return "intradialytic hypotension hemodialysis management";
    if (s.includes("胸闷")) return "hemodialysis chest pain dyspnea";
    if (s.includes("头痛")) return "hemodialysis headache dialysis disequilibrium";
    if (s.includes("痉挛")) return "hemodialysis muscle cramps prevention";
    if (s.includes("瘙痒")) return "chronic kidney disease associated pruritus hemodialysis";
    if (s.includes("恶心") || s.includes("呕吐")) return "hemodialysis nausea vomiting intradialytic";
    if (s.includes("乏力")) return "post-dialysis fatigue hemodialysis";
    if (s.includes("心悸")) return "hemodialysis arrhythmia palpitations potassium";
    if (s.includes("发热")) return "hemodialysis catheter related bloodstream infection fever";
    return "hemodialysis complication management";
  }

  function parseLabsText(text) {
    const rows = [];
    const seen = new Set();
    const normUnit = (u) => String(u || "").replace(/10-9\/L/i, "10^9/L").replace(/10-12\/L/i, "10^12/L").replace(/fl/i, "fL").replace(/g\/l/i, "g/L").trim();
    const findRef = (name) => (D.labReferences || []).find((x) => x.name.toLowerCase() === name.toLowerCase() || x.aliases.some((a) => a.toLowerCase() === name.toLowerCase()));
    String(text || "").split(/\r?\n/).map((l) => l.trim()).filter(Boolean).forEach((line) => {
      const segs = line.split(/\s+(?=\d{1,2}\s+[\u4e00-\u9fa5A-Za-z])/);
      segs.forEach((seg) => {
        const s = seg.replace(/[|｜]/g, " ").replace(/\s+/g, " ").trim();
        const m1 = s.match(/^(?:\d{1,3}\s*[.)、]?\s*)?([\u4e00-\u9fa5A-Za-z][\u4e00-\u9fa5A-Za-z0-9()（）.\-+%/*★※]{0,24})\s+([<>≤≥]?[+-]?\d+(?:\.\d+)?)(?:\s*[↑↓HLhl偏高低]{1,2})?\s+(?:\d+(?:\.\d+)?\s*[-~～–—]\s*\d+(?:\.\d+)?\s*)?([a-zA-Zμµ×%‰/0-9^·⁹¹²\-]+)/);
        if (m1) {
          const key = m1[1].replace(/[*★※]+/g, "").trim();
          const val = m1[2];
          const unit = normUnit(m1[3]);
          if (key && !seen.has(key)) { seen.add(key); rows.push({ key, value: val, unit }); }
          return;
        }
        const m2 = s.match(/^(?:\d{1,3}\s*[.)、]?\s*)?([\u4e00-\u9fa5A-Za-z][\u4e00-\u9fa5A-Za-z0-9()（）.\-+%/*★※]{0,24})\s+([<>≤≥]?[+-]?\d+(?:\.\d+)?)$/);
        if (m2) {
          const key = m2[1].replace(/[*★※]+/g, "").trim();
          const ref = findRef(key);
          if (ref && ref.unit && !seen.has(key)) { seen.add(key); rows.push({ key, value: m2[2], unit: ref.unit }); }
        }
      });
    });
    if (!rows.length) throw new Error("未识别出有效化验行，请按「项目 数值 单位」或粘贴医院报告表格");
    return rows;
  }

  function seedExample() {
    const p1 = { id: uid(), code: "SYNTH-01", name: "示例甲", sex: "男", age: "58", schedule: "周一、三、五 · 上午", firstDate: "2023-05-12", history: "合成档案，仅供体验", archived: false, reviews: [{ date: today(), access: "左前臂自体动静脉内瘘 (AVF)", signs: "双下肢无明显水肿", hd: "2次/周", hdf: "1次/周", hp: "", hdModel: "FX80", hdfModel: "FX800", anticoagulant: "低分子肝素", dryKg: "62.5" }] };
    const p2 = { id: uid(), code: "SYNTH-02", name: "示例乙", sex: "女", age: "64", schedule: "周二、四、六 · 下午", firstDate: "2024-02-01", history: "合成档案，仅供体验", archived: false, reviews: [{ date: today(), access: "右颈内静脉 TCC 长期导管", signs: "偶有透后乏力", hd: "3次/周", hdf: "", hp: "", hdModel: "160H", hdfModel: "", anticoagulant: "普通肝素", dryKg: "54" }] };
    const m2 = addDays(-60), m1 = addDays(-30);
    state.desk.people = [p1, p2];
    state.desk.records = [
      { id: uid(), owner: p1.id, kind: "复查", title: "核对本月化验报告", date: today(), done: false, notes: "示例待办" },
      { id: uid(), owner: p2.id, kind: "复查", title: "整理透析记录", date: addDays(2), done: false, notes: "" },
      { id: uid(), owner: p1.id, kind: "用药", title: "盐酸西那卡塞", group: "钙磷", date: m1, done: false, notes: "随餐口服 · 监测血钙与 iPTH" },
      { id: uid(), owner: p1.id, kind: "用药", title: "阿托伐他汀钙", group: "心血管", date: m2, done: false, notes: "口服每日 1 次 · 监测血脂肝酶" },
      { id: uid(), owner: p1.id, kind: "化验", title: "月度化验", group: "透析前", date: m2, rows: parseLabsText("Hb 102 g/L\n血钾 4.4 mmol/L\n白蛋白 34 g/L\n血磷 1.95 mmol/L\n血钙 2.05 mmol/L\nALT 48 U/L") },
      { id: uid(), owner: p1.id, kind: "化验", title: "月度化验", group: "透析前", date: m1, rows: parseLabsText("Hb 109 g/L\n血钾 4.6 mmol/L\n白蛋白 35 g/L\n血磷 1.82 mmol/L\n血钙 2.12 mmol/L\nALT 126 U/L") },
      { id: uid(), owner: p1.id, kind: "化验", title: "月度化验", group: "透析前", date: today(), rows: parseLabsText("Hb 106 g/L\n血钾 5.7 mmol/L\n白蛋白 36 g/L\n血磷 1.72 mmol/L\n血钙 2.02 mmol/L\nALT 138 U/L") }
    ];
    saveDesk();
    showToast("已载入合成示例");
  }

  // ---- SVG Trend Chart ----
  function renderTrendSvg(points, ys) {
    if (ys.length < 2) return `<div class="muted small">需要不同日期的数值才能查看趋势。</div>`;
    const min = Math.min(...ys), max = Math.max(...ys), range = max - min || 1;
    const W = 560, H = 150, padX = 16, padY = 18;
    const coords = [];
    points.forEach((p, idx) => {
      if (p.val == null) return;
      const x = padX + (W - padX * 2) * (idx / Math.max(1, points.length - 1));
      const y = max === min ? H / 2 : padY + (H - padY * 2) * (1 - (p.val - min) / range);
      coords.push({ x, y, v: p.val, d: p.date });
    });
    const lineD = coords.map((c, i) => `${i === 0 ? "M" : "L"}${c.x.toFixed(1)},${c.y.toFixed(1)}`).join(" ");
    const fillD = `${lineD} L${coords[coords.length - 1].x.toFixed(1)},${H - padY} L${coords[0].x.toFixed(1)},${H - padY} Z`;
    const grids = [0, 1, 2, 3].map((i) => `<line x1="${padX}" y1="${padY + (H - padY * 2) * i / 3}" x2="${W - padX}" y2="${padY + (H - padY * 2) * i / 3}" stroke="#dae6ee" stroke-width="1"/>`).join("");
    const dots = coords.map((c) => `<circle cx="${c.x.toFixed(1)}" cy="${c.y.toFixed(1)}" r="5" fill="#00786c"/><circle cx="${c.x.toFixed(1)}" cy="${c.y.toFixed(1)}" r="2.2" fill="#fff"/>`).join("");
    return `<svg viewBox="0 0 ${W} ${H}" style="width:100%;height:auto;display:block">
      <defs><linearGradient id="areaG" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stop-color="#00786c" stop-opacity="0.26"/><stop offset="100%" stop-color="#00786c" stop-opacity="0.02"/></linearGradient></defs>
      ${grids}
      <path d="${fillD}" fill="url(#areaG)"/>
      <path d="${lineD}" fill="none" stroke="#00786c" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>
      ${dots}
    </svg>
    <div class="row between small muted"><span>${esc(points[0].date)}</span><span>${esc(points[points.length - 1].date)}</span></div>`;
  }

  // ---- Screen Renderers ----
  function renderHome() {
    const active = state.desk.people.filter((p) => !p.archived);
    const tasks = state.desk.records.filter((r) => r.kind === "复查" && !r.done && active.some((p) => p.id === r.owner)).sort((a, b) => (a.date || "").localeCompare(b.date || ""));
    const due = tasks.filter((t) => t.date === today()).length;
    const late = tasks.filter((t) => t.date < today()).length;
    const riskCount = active.filter((p) => evalSafety(forPerson(p.id)).length > 0).length;
    const dStr = new Date().toLocaleDateString("zh-CN", { month: "long", day: "numeric", weekday: "long" });
    return `
      <div class="row between">
        <div class="col"><span class="small muted">${esc(dStr)}</span><h2 class="title-lg">今日工作台</h2></div>
        <div class="row">
          <button class="btn ghost" data-nav="风险筛查" title="风险筛查">🛡️${riskCount ? ` <span class="pill p-peach">${riskCount}</span>` : ""}</button>
          <button class="btn ghost" data-nav="复查中心" title="复查中心">🔔${due + late ? ` <span class="pill p-ocean">${due + late}</span>` : ""}</button>
        </div>
      </div>
      <div class="stats-grid">
        <button class="stat-item" data-nav="患者"><span class="stat-num">${active.length}</span><span class="stat-label">管理患者</span></button>
        <button class="stat-item" data-nav="风险筛查"><span class="stat-num ${riskCount ? "peach" : "teal"}">${riskCount}</span><span class="stat-label">待处理风险</span></button>
        <button class="stat-item" data-nav="今日复查"><span class="stat-num ocean">${due}</span><span class="stat-label">今日复查</span></button>
        <button class="stat-item" data-nav="已逾期"><span class="stat-num ${late ? "peach" : ""}">${late}</span><span class="stat-label">已逾期</span></button>
      </div>
      <button class="hero" data-pick-mode="化验">
        <div class="grow">
          <div style="font-size:20px;font-weight:700">录入化验单与对比</div>
          <div style="font-size:13px;color:#caebf5;margin-top:3px">3×3 核心指标 · 异常筛选 · 趋势图</div>
          <span class="hero-cta">开始录入 →</span>
        </div>
        <div class="hero-icon">🧪</div>
      </button>
      <div class="quick-grid">
        <button class="quick-item" data-pick-mode="化验"><span class="glyph g-ocean">📊</span><span>化验录入</span></button>
        <button class="quick-item" data-pick-mode="用药"><span class="glyph g-teal">💊</span><span>新增用药</span></button>
        <button class="quick-item" data-pick-mode="复查"><span class="glyph g-purple">📅</span><span>复查安排</span></button>
        <button class="quick-item" data-nav="临床计算器"><span class="glyph g-ocean">🧮</span><span>临床计算器</span></button>
        <button class="quick-item" data-nav="风险筛查"><span class="glyph g-peach">🛡️</span><span>风险筛查</span></button>
        <button class="quick-item" data-nav="新建档案"><span class="glyph g-teal">➕</span><span>新建档案</span></button>
      </div>
      <div class="row between"><h3 class="title-md">复查待办</h3><button class="btn ghost small" data-nav="复查中心">查看全部</button></div>
      ${active.length === 0 ? `
        <div class="card">
          <div class="title-sm">${state.desk.people.length ? "档案已全部归档" : "从第一份演示档案开始"}</div>
          <div class="muted small">新建测试档案，或载入两位虚拟患者，体验跨月化验对比、安全筛查和复查安排。</div>
          <button class="btn" id="btn-seed">${state.desk.people.length ? "管理档案" : "载入合成示例"}</button>
        </div>` : (tasks.length === 0 ? `<div class="card muted small">暂无待办。点击「复查安排」添加项目。</div>` : `
        <div class="card">${tasks.slice(0, 4).map((r) => {
          const p = state.desk.people.find((x) => x.id === r.owner);
          const tag = r.date < today() ? "逾期" : r.date === today() ? "今天" : "待复查";
          return `<button class="list-item" data-open-rec="${esc(r.id)}" data-pid="${esc(r.owner)}">
            <span class="glyph ${r.date < today() ? "g-peach" : "g-teal"}">📋</span>
            <span class="grow col"><span class="bold">${esc((p ? p.name + " · " : "") + r.title)}</span><span class="small muted">${tag} · ${esc(r.date)}</span></span>
            <span class="muted">›</span>
          </button>`;
        }).join("")}</div>`)}
      ${active.length ? `
        <div class="row between"><h3 class="title-md">最近的档案</h3><button class="btn ghost small" data-nav="患者">患者列表</button></div>
        <div class="card">${active.slice(0, 4).map((p) => {
          const alerts = evalSafety(forPerson(p.id));
          return `<button class="list-item" data-open-p="${esc(p.id)}">
            <span class="glyph ${alerts.length ? "g-peach" : "g-ocean"}">👤</span>
            <span class="grow col">
              <span class="row" style="gap:6px"><span class="bold">${esc(p.name)}</span>${alerts.length ? `<span class="pill p-peach">${alerts.length} 预警</span>` : ""}</span>
              <span class="small muted">${esc([p.code, p.sex, p.age ? p.age + "岁" : "", p.schedule].filter(Boolean).join(" · "))}</span>
            </span>
            <span class="muted">›</span>
          </button>`;
        }).join("")}</div>` : ""}`;
  }

  function renderPatients(pickMode) {
    const list = state.desk.people.filter((p) => Boolean(p.archived) === state.patientArchive && (`${p.name} ${p.code} ${p.schedule}`).toLowerCase().includes(state.patientSearch.trim().toLowerCase()));
    return `
      <div class="card">
        <div class="field"><label>搜索姓名、编号或班次</label><input id="p-search" value="${esc(state.patientSearch)}" placeholder="输入关键词"></div>
        ${pickMode ? `<div class="small ocean bold">请选择要录入「${esc(pickMode)}」的患者</div>` : `
          <div class="chips">
            <button class="chip ${!state.patientArchive ? "active" : ""}" data-p-arch="0">使用中</button>
            <button class="chip ${state.patientArchive ? "active" : ""}" data-p-arch="1">已归档</button>
          </div>`}
        <button class="btn primary" data-nav="新建档案">＋ 新建档案</button>
      </div>
      ${list.length ? `<div class="card">${list.map((p) => `
        <button class="list-item" ${pickMode ? `data-pick-p="${esc(p.id)}" data-pick-target="${esc(pickMode)}"` : `data-open-p="${esc(p.id)}"`}>
          <span class="glyph g-ocean">👤</span>
          <span class="grow col"><span class="bold">${esc(p.name)}</span><span class="small muted">${esc([p.code, p.sex, p.age ? p.age + "岁" : "", p.schedule].filter(Boolean).join(" · "))}</span></span>
          <span class="muted">›</span>
        </button>`).join("")}</div>` : `<div class="card muted small">未找到对应档案。</div>`}`;
  }

  function renderPatientForm(pid) {
    const existing = state.desk.people.find((p) => p.id === pid);
    const rv = (existing && existing.reviews && existing.reviews[0]) || { date: today(), access: "", signs: "", hd: "", hdf: "", hp: "", hdModel: "", hdfModel: "", anticoagulant: "", dryKg: "" };
    return `
      <form id="patient-form" class="col" style="gap:12px" data-pid="${esc(existing ? existing.id : "")}">
        <div class="card">
          <div class="title-sm">基本信息</div>
          <div class="field"><label>姓名 *</label><input name="name" required value="${esc(existing ? existing.name : "")}"></div>
          <div class="row">
            <div class="field"><label>性别</label><select name="sex"><option ${!existing?.sex ? "selected" : ""}>未填</option><option ${existing?.sex === "男" ? "selected" : ""}>男</option><option ${existing?.sex === "女" ? "selected" : ""}>女</option></select></div>
            <div class="field"><label>年龄（岁）</label><input name="age" type="number" min="0" max="150" value="${esc(existing?.age || "")}"></div>
          </div>
          <div class="row">
            <div class="field"><label>首次透析时间</label><input name="firstDate" type="date" value="${esc(existing?.firstDate || "")}"></div>
            <div class="field"><label>透析班次</label><input name="schedule" placeholder="如 周一三五上午" value="${esc(existing?.schedule || "")}"></div>
          </div>
          <div class="field"><label>背景、过敏史与备注</label><textarea name="history">${esc(existing?.history || "")}</textarea></div>
        </div>
        <div class="card">
          <div class="title-sm">透析记录与血管通路</div>
          <div class="field"><label>记录日期</label><input name="rdate" type="date" value="${esc(rv.date || today())}"></div>
          <div class="field"><label>血管通路</label><input id="pf-access" name="access" value="${esc(rv.access || "")}" placeholder="如 左前臂自体动静脉内瘘 (AVF)"></div>
          <div class="chips">${D.accessQuick.map((q) => `<button type="button" class="chip" data-fill-access="${esc(q)}">${esc(q)}</button>`).join("")}</div>
          <div class="row wrap">
            <button type="button" class="btn" id="btn-access-guide">📖 主流通路指南</button>
            <button type="button" class="btn" id="btn-access-lit">🔍 检索通路文献</button>
          </div>
          <div class="field"><label>临床表现/体征（水肿、积液）</label><textarea name="signs">${esc(rv.signs || "")}</textarea></div>
        </div>
        <div class="card">
          <div class="title-sm">频率、透析器与干体重</div>
          <div class="row">
            <div class="field"><label>HD 频率</label><input name="hd" value="${esc(rv.hd || "")}" placeholder="2次/周"></div>
            <div class="field"><label>HDF 频率</label><input name="hdf" value="${esc(rv.hdf || "")}"></div>
            <div class="field"><label>HP 频率</label><input name="hp" value="${esc(rv.hp || "")}"></div>
          </div>
          <div class="row">
            <div class="field"><label>HD 型号</label><input name="hdModel" value="${esc(rv.hdModel || "")}"></div>
            <div class="field"><label>HDF 型号</label><input name="hdfModel" value="${esc(rv.hdfModel || "")}"></div>
          </div>
          <div class="row">
            <div class="field"><label>抗凝剂</label><input name="anticoagulant" value="${esc(rv.anticoagulant || "")}"></div>
            <div class="field"><label>干体重（kg）</label><input name="dryKg" type="number" step="0.1" value="${esc(rv.dryKg || "")}"></div>
          </div>
        </div>
        <button class="btn primary" type="submit">✓ 保存档案</button>
        ${existing ? `<button type="button" class="btn danger" id="btn-toggle-arch">${existing.archived ? "恢复档案" : "归档（保留历史记录）"}</button>` : ""}
      </form>`;
  }

  function renderPatientDetail(pid) {
    const p = state.desk.people.find((x) => x.id === pid);
    if (!p) return `<div class="card muted">未找到档案。</div>`;
    const all = forPerson(pid);
    const alerts = evalSafety(all);
    const rv = (p.reviews && p.reviews[0]) || null;
    const tabList = all.filter((r) => state.patientTab === "时间轴" || r.kind === state.patientTab);
    let extraHtml = "";

    if (state.patientTab === "化验") {
      const labs = tabList;
      if (!labs.length) extraHtml = `<div class="card muted small">尚无化验记录，点上方按钮录入。</div>`;
      else {
        const metrics = coreMetrics(labs);
        const groups = [...new Set(labs.map((r) => r.group || "未标明"))];
        if (!groups.includes(state.labPhase)) state.labPhase = groups[0];
        const set = labs.filter((r) => (r.group || "未标明") === state.labPhase);
        const allPairs = [];
        set.forEach((r) => (r.rows || []).forEach((row) => {
          if (!allPairs.some((x) => x.key === row.key && x.unit === row.unit)) allPairs.push({ key: row.key, unit: row.unit });
        }));
        const filteredPairs = state.labFilter === "仅看异常"
          ? allPairs.filter((pr) => { const m = metrics.find((x) => x.key.toLowerCase() === canonicalLab(pr.key).toLowerCase()); return m && (m.status === "high" || m.status === "low"); })
          : allPairs;
        const pairs = filteredPairs.length ? filteredPairs : allPairs;
        const curPair = pairs.find((x) => `${x.key}|${x.unit}` === state.labMetric) || pairs[0];
        const points = set.slice().reverse().map((r) => {
          const hit = (r.rows || []).find((x) => x.key === curPair.key && x.unit === curPair.unit);
          return { date: r.date, val: hit ? parseNum(hit.value) : null };
        });
        const ys = points.map((x) => x.val).filter((x) => x != null);
        const delta = ys.length >= 2 ? (ys[ys.length - 1] - ys[ys.length - 2]) : null;
        extraHtml = `
          <div class="card">
            <div class="row between"><span class="title-sm">核心指标概览</span><button class="btn ghost small" id="btn-lab-guide">指标解读</button></div>
            <div class="metrics-grid">${metrics.map((m) => `
              <button type="button" class="metric-cell ${m.status}" style="text-align:left;cursor:pointer;font-family:inherit" data-guide-key="${esc(m.display)}">
                <div class="row between"><span class="tiny muted">${esc(m.display)}</span><span class="tiny bold ${m.status === "high" ? "peach" : m.status === "low" ? "" : m.status === "normal" ? "teal" : "muted"}">${m.status === "high" ? "↑偏高" : m.status === "low" ? "↓偏低" : m.status === "normal" ? "达标" : "待录"}</span></div>
                <div class="metric-val">${esc(m.value)}</div>
                <div class="tiny muted">${esc(m.unit || m.target)}</div>
              </button>`).join("")}
            </div>
          </div>
          ${groups.length > 1 ? `<div class="chips">${groups.map((g) => `<button class="chip ${state.labPhase === g ? "active" : ""}" data-lab-phase="${esc(g)}">${esc(g)}</button>`).join("")}</div>` : ""}
          <div class="card">
            <div class="row between"><span class="title-sm">化验对比</span><button class="btn ghost small" id="btn-export-csv">导出 CSV</button></div>
            <div class="chips">
              <button class="chip ${state.labFilter === "全部指标" ? "active" : ""}" data-lab-filter="全部指标">全部指标</button>
              <button class="chip ${state.labFilter === "仅看异常" ? "active" : ""}" data-lab-filter="仅看异常">仅看异常</button>
            </div>
            <div class="table-scroll"><table class="lab-table">
              <thead><tr><th>项目 / 单位</th>${set.map((r) => `<th><button class="btn ghost small" data-open-rec="${esc(r.id)}" data-pid="${esc(pid)}">${esc(r.date)}</button></th>`).join("")}</tr></thead>
              <tbody>${pairs.map((pr) => {
                const id = `${pr.key}|${pr.unit}`;
                const sel = curPair && id === `${curPair.key}|${curPair.unit}`;
                return `<tr class="${sel ? "selected" : ""}"><td><button class="btn ghost small" style="padding:0;text-align:left" data-lab-metric="${esc(id)}"><div>${esc(pr.key)}</div><div class="tiny muted">${esc(pr.unit)}</div></button></td>${set.map((r) => {
                  const hit = (r.rows || []).find((x) => x.key === pr.key && x.unit === pr.unit);
                  return `<td>${esc(hit ? hit.value : "—")}</td>`;
                }).join("")}</tr>`;
              }).join("")}</tbody>
            </table></div>
          </div>
          ${curPair ? `<div class="card">
            <div class="row between">
              <div><div class="title-sm">${esc(curPair.key)} · ${esc(curPair.unit)}</div>
                ${ys.length ? `<div class="small teal bold">最新 ${ys[ys.length - 1]}${delta != null ? ` · ${delta >= 0 ? "↑ +" : "↓ "}${delta.toFixed(2).replace(/\.?0+$/, "")}` : ""}</div>` : ""}
              </div>
              ${ys.length >= 2 ? `<span class="pill p-ocean">${Math.min(...ys)} ~ ${Math.max(...ys)}</span>` : ""}
            </div>
            ${renderTrendSvg(points, ys)}
          </div>` : ""}`;
      }
    } else if (state.patientTab === "用药" && tabList.length) {
      extraHtml = `<button class="btn" id="btn-print-meds" data-pid="${esc(pid)}">🖨️ 打印用药清单 / PDF（3 模板）</button>`;
    }

    return `
      <div class="card">
        <div class="row">
          <span class="glyph g-teal" style="width:48px;height:48px;font-size:22px">👤</span>
          <div class="grow"><div class="title-md">${esc(p.name)}</div><div class="small muted">${esc([p.code, p.sex, p.age ? p.age + "岁" : "", p.schedule].filter(Boolean).join(" · "))}</div></div>
          <button class="btn ghost" data-edit-p="${esc(pid)}">编辑</button>
        </div>
        ${p.firstDate ? `<div class="small muted">首次透析：${esc(p.firstDate)}</div>` : ""}
        ${p.history ? `<div class="small muted">${esc(p.history)}</div>` : ""}
        ${rv ? `<div class="divider"></div>
          <div class="small bold">血管通路：${esc(rv.access || "—")}</div>
          ${rv.signs ? `<div class="small">临床表现/体征：${esc(rv.signs)}</div>` : ""}
          <div class="small muted">频率 HD ${esc(rv.hd || "—")} · HDF ${esc(rv.hdf || "—")} · HP ${esc(rv.hp || "—")}</div>
          <div class="small muted">透析器 HD ${esc(rv.hdModel || "—")} · HDF ${esc(rv.hdfModel || "—")}</div>
          <div class="small muted">抗凝剂 ${esc(rv.anticoagulant || "—")} · 干体重 ${esc(rv.dryKg || "—")} kg</div>` : ""}
      </div>
      ${alerts.length ? `<div class="card">
        <div class="row"><span class="glyph g-peach" style="width:32px;height:32px">🛡️</span><span class="title-sm peach">用药安全审查（${alerts.length} 项需复核）</span></div>
        ${alerts.map((a) => `<div class="alert-box ${a.rank === 3 ? "caution" : ""}">
          <div class="row wrap"><span class="pill ${a.rank === 3 ? "p-ocean" : "p-peach"}">${esc(a.level)}</span><span class="small bold">${esc(a.drug)}</span></div>
          <div class="small ${a.rank === 3 ? "ocean" : "peach"}">${esc(a.title)} · ${esc(a.trigger)}</div>
          <div class="tiny muted">${esc(a.advice)}</div>
        </div>`).join("")}
      </div>` : ""}
      <div class="chips">${D.kinds.concat(["时间轴"]).map((k) => `<button class="chip ${state.patientTab === k ? "active" : ""}" data-p-tab="${esc(k)}">${esc(k)}</button>`).join("")}</div>
      ${state.patientTab !== "时间轴" ? `<button class="btn primary" data-new-rec="${esc(state.patientTab)}" data-pid="${esc(pid)}">＋ ${state.patientTab === "化验" ? "录入化验单" : "新增" + state.patientTab}</button>` : ""}
      ${extraHtml}
      ${tabList.length ? `<div class="title-sm" style="margin-top:4px">记录明细</div>
        <div class="card">${tabList.map((r) => `
          <button class="list-item" data-open-rec="${esc(r.id)}" data-pid="${esc(pid)}">
            <span class="glyph g-ocean">📄</span>
            <span class="grow col"><span class="bold">${esc(r.title)}</span><span class="small muted">${esc([r.date, r.kind, r.group, r.done ? (r.kind === "用药" ? "已停用" : "已完成") : ""].filter(Boolean).join(" · "))}</span></span>
            <span class="muted">›</span>
          </button>`).join("")}</div>` : (state.patientTab !== "化验" ? `<div class="card muted small">暂无记录</div>` : "")}`;
  }

  function renderRecordForm(kind, pid, rid) {
    const existing = rid ? state.desk.records.find((r) => r.id === rid) : null;
    const r = existing || { owner: kind === "资料" ? "" : pid, kind, title: kind === "化验" ? "化验报告" : "", date: today(), group: kind === "化验" ? "透析前" : kind === "用药" ? D.medGroups[0] : kind === "资料" ? D.bookGroups[0] : "", notes: "", source: "", tags: "", rows: [] };
    const rowsText = (r.rows || []).map((x) => `${x.key} ${x.value} ${x.unit}`).join("\n");
    return `
      <form id="rec-form" class="col" style="gap:12px" data-kind="${esc(kind)}" data-pid="${esc(pid || "")}" data-rid="${esc(existing ? existing.id : "")}">
        <div class="card">
          <div class="field"><label>日期</label><input name="date" type="date" value="${esc(r.date || today())}"></div>
          <div class="field"><label>${kind === "用药" ? "药名与规格 *" : kind === "复查" ? "复查项目 *" : kind === "症状" ? "症状 *" : "标题 *"}</label><input id="rf-title" name="title" required value="${esc(r.title)}"></div>
          ${kind === "化验" ? `
            <div class="field"><label>阶段</label><select name="group">${["未标明", "透析前", "透析中", "透析后"].map((g) => `<option ${r.group === g ? "selected" : ""}>${g}</option>`).join("")}</select></div>
            <div class="field"><label>化验明细（每行一项：项目 数值 单位，如 Hb 106 g/L）</label><textarea name="rowsText" style="min-height:130px">${esc(rowsText)}</textarea></div>` : ""}
          ${kind === "用药" ? `
            <div class="field"><label>药物分类</label><select id="rf-med-group" name="group">${D.medGroups.map((g) => `<option ${r.group === g ? "selected" : ""}>${g}</option>`).join("")}</select></div>
            <div class="chips wrap" id="rf-med-quick">${D.commonDrugs.map((d) => `<button type="button" class="chip" data-pick-drug="${esc(d.name)}">${esc(d.name)}</button>`).join("")}</div>
            <div class="row wrap">
              <button type="button" class="btn" id="btn-drug-local">📖 常用药说明书</button>
              <button type="button" class="btn" id="btn-drug-online">🔍 在线查 FDA/文献</button>
            </div>
            <div id="rf-live-alerts"></div>` : ""}
          ${kind === "症状" ? `
            <div class="chips wrap">${D.symptomChips.map((s) => `<button type="button" class="chip" data-fill-sym="${esc(s)}">${esc(s)}</button>`).join("")}</div>
            <button type="button" class="btn" id="btn-sym-lit">🔍 查病因机制与文献（Europe PMC）</button>` : ""}
          ${kind === "资料" ? `
            <div class="field"><label>分类</label><select name="group">${D.bookGroups.map((g) => `<option ${r.group === g ? "selected" : ""}>${g}</option>`).join("")}</select></div>
            <div class="field"><label>来源链接</label><input name="source" value="${esc(r.source || "")}"></div>
            <div class="field"><label>标签</label><input name="tags" value="${esc(r.tags || "")}"></div>` : ""}
          <div class="field"><label>${kind === "用药" ? "用法、频次、时间与途径" : kind === "资料" ? "原文 / 摘录" : kind === "透析" ? "时长、体重、超滤量与血压" : kind === "症状" ? "发作时间、表现与经过" : "备注"}</label><textarea id="rf-notes" name="notes">${esc(r.notes || "")}</textarea></div>
        </div>
        <button class="btn primary" type="submit">✓ ${kind === "资料" ? "保存到知识库" : "保存记录"}</button>
      </form>`;
  }

  function renderRecordDetail(pid, rid) {
    const r = state.desk.records.find((x) => x.id === rid);
    if (!r) return `<div class="card muted">未找到记录。</div>`;
    return `
      <div class="card">
        <span class="pill p-teal">${esc(r.group || r.kind)}</span>
        <div class="title-md">${esc(r.title)}</div>
        <div class="small muted">${esc(r.date)}</div>
        ${r.tags ? `<div class="small teal">${esc(r.tags)}</div>` : ""}
        ${(r.rows || []).map((v) => `<div class="row between"><span>${esc(v.key)}</span><span class="ocean bold">${esc(v.value)} ${esc(v.unit)}</span></div>`).join("")}
        ${r.notes ? `<div style="white-space:pre-wrap;font-size:15px;user-select:text">${esc(r.notes)}</div>` : ""}
        ${r.source ? `<div class="small muted" style="word-break:break-all">${r.source.startsWith("http") ? `<a href="${esc(r.source)}" target="_blank" rel="noopener" class="ocean">${esc(r.source)}</a>` : esc(r.source)}</div>` : ""}
      </div>
      ${r.kind === "复查" || r.kind === "用药" ? `<button class="btn primary" id="btn-toggle-done" data-rid="${esc(r.id)}">${r.kind === "用药" ? (r.done ? "恢复启用" : "标为停用") : (r.done ? "重新打开复查" : "标为已完成")}</button>` : ""}
      <button class="btn" data-edit-rec="${esc(r.id)}" data-kind="${esc(r.kind)}" data-pid="${esc(r.owner)}">编辑记录</button>
      <button class="btn danger" id="btn-del-rec" data-rid="${esc(r.id)}">删除记录</button>`;
  }

  function renderTasks() {
    const active = state.desk.people.filter((p) => !p.archived);
    const list = state.desk.records.filter((r) => r.kind === "复查" && active.some((p) => p.id === r.owner) && (
      state.taskFilter === "已完成" ? r.done :
      state.taskFilter === "今日复查" ? (!r.done && r.date === today()) :
      state.taskFilter === "七天内" ? (!r.done && r.date >= today() && r.date <= addDays(6)) :
      state.taskFilter === "已逾期" ? (!r.done && r.date < today()) : !r.done
    )).sort((a, b) => (a.date || "").localeCompare(b.date || ""));
    return `
      <div class="chips">${D.taskFilters.map((f) => `<button class="chip ${state.taskFilter === f ? "active" : ""}" data-task-f="${esc(f)}">${esc(f)}</button>`).join("")}</div>
      ${list.length ? `<div class="card">${list.map((r) => {
        const p = state.desk.people.find((x) => x.id === r.owner);
        return `<button class="list-item" data-open-rec="${esc(r.id)}" data-pid="${esc(r.owner)}">
          <span class="glyph ${r.done ? "g-teal" : r.date < today() ? "g-peach" : "g-ocean"}">${r.done ? "✓" : "📅"}</span>
          <span class="grow col"><span class="bold">${esc((p ? p.name + " · " : "") + r.title)}</span><span class="small muted">${esc(r.date)}</span></span>
          <span class="muted">›</span>
        </button>`;
      }).join("")}</div>` : `<div class="card muted small">该范围内暂无复查记录。</div>`}
      <button class="btn primary" data-pick-mode="复查">＋ 添加复查</button>`;
  }

  function renderCalculators() {
    const tabs = ["超滤率 UFR", "体重增长 IDWG", "血压 MAP", "充分性 URR", "铁代谢 TSAT", "校正血钙", "阴离子间隙", "BMI", "肝损伤 R"];
    const t = state.calcTab, v = state.calcVals;
    const n = (k) => { const x = parseFloat(v[k]); return Number.isFinite(x) ? x : null; };
    let fields = "", result = "";
    if (t === "超滤率 UFR") {
      fields = fieldHtml("a", "超滤量 (mL)", v.a) + fieldHtml("b", "干体重 (kg)", v.b) + fieldHtml("c", "治疗时长 (小时)", v.c);
      if (n("a") != null && n("b") > 0 && n("c") > 0) { const ufr = n("a") / n("b") / n("c"); result = badgeRes(ufr >= 13 ? "偏高 · 警惕低血压" : "常规区间", ufr >= 13 ? "peach" : "teal", `${ufr.toFixed(2)} mL/kg/h`, "≥13 mL/kg/h 显著增加透中低血压与内脏低灌注风险。"); }
    } else if (t === "体重增长 IDWG") {
      fields = fieldHtml("a", "透前体重 (kg)", v.a) + fieldHtml("b", "干体重 (kg)", v.b);
      if (n("a") != null && n("b") > 0) { const d = n("a") - n("b"), pct = d / n("b") * 100; result = badgeRes(pct > 5 ? "增长过多 (>5%)" : pct > 4 ? "偏高 (4%–5%)" : "控制良好", pct > 5 ? "peach" : "teal", `${d.toFixed(2)} kg (${pct.toFixed(1)}%)`, "建议透析间期体重增长控制在干体重的 3%–5% 以内。"); }
    } else if (t === "血压 MAP") {
      fields = fieldHtml("a", "收缩压 SBP (mmHg)", v.a) + fieldHtml("b", "舒张压 DBP (mmHg)", v.b);
      if (n("a") != null && n("b") != null) { const m = n("b") + (n("a") - n("b")) / 3; result = badgeRes(m < 65 ? "偏低 (<65)" : "常规区间", m < 65 ? "peach" : "teal", `${m.toFixed(1)} mmHg`, "MAP = DBP + (SBP - DBP) / 3。"); }
    } else if (t === "充分性 URR") {
      fields = fieldHtml("a", "透前尿素", v.a) + fieldHtml("b", "透后尿素（同单位）", v.b);
      if (n("a") > 0 && n("b") != null && n("b") >= 0 && n("b") < n("a")) { const urr = (n("a") - n("b")) / n("a") * 100; result = badgeRes(urr >= 65 ? "达标 (≥65%)" : "低于目标 (<65%)", urr >= 65 ? "teal" : "peach", `URR ${urr.toFixed(1)}%`, `粗估 -ln(R) ≈ ${(-Math.log(n("b") / n("a"))).toFixed(2)}。`); }
    } else if (t === "铁代谢 TSAT") {
      fields = fieldHtml("a", "血清铁 SI", v.a) + fieldHtml("b", "总铁结合力 TIBC", v.b);
      if (n("a") != null && n("b") > 0) { const ts = n("a") / n("b") * 100; result = badgeRes(ts < 20 ? "偏低（缺铁可能）" : ts > 50 ? "偏高" : "目标范围", ts < 20 || ts > 50 ? "peach" : "teal", `${ts.toFixed(1)}%`, "常见目标 20%–50%，需结合铁蛋白判断。"); }
    } else if (t === "校正血钙") {
      fields = fieldHtml("a", "总血钙 (mmol/L)", v.a) + fieldHtml("b", "白蛋白 (g/L)", v.b);
      if (n("a") != null && n("b") != null) { const c = n("a") + 0.02 * (40 - n("b")); result = badgeRes(c < 2.1 ? "偏低" : c > 2.5 ? "偏高" : "常规区间", c < 2.1 || c > 2.5 ? "peach" : "teal", `${c.toFixed(2)} mmol/L`, "Payne 公式，透析人群精准评估仍以离子钙为准。"); }
    } else if (t === "阴离子间隙") {
      fields = fieldHtml("a", "Na⁺ (mmol/L)", v.a) + fieldHtml("b", "Cl⁻ (mmol/L)", v.b) + fieldHtml("c", "HCO₃⁻ (mmol/L)", v.c);
      if (n("a") != null && n("b") != null && n("c") != null) { const ag = n("a") - n("b") - n("c"); result = badgeRes(ag > 16 ? "增高 (>16)" : "常规参考", ag > 16 ? "peach" : "teal", `${ag.toFixed(1)} mmol/L`, "参考 8–16 mmol/L。"); }
    } else if (t === "BMI") {
      fields = fieldHtml("a", "干体重 (kg)", v.a) + fieldHtml("b", "身高 (cm)", v.b);
      if (n("a") != null && n("b") > 0) { const bmi = n("a") / Math.pow(n("b") / 100, 2); result = badgeRes(bmi < 18.5 ? "偏低" : bmi < 24 ? "正常" : bmi < 28 ? "超重" : "肥胖", bmi < 18.5 ? "peach" : "teal", `${bmi.toFixed(1)} kg/m²`, "建议采用干体重评估营养状态。"); }
    } else {
      fields = fieldHtml("a", "ALT 实测值 (U/L)", v.a) + fieldHtml("b", "ALT 上限 ULN (默认 40)", v.b) + fieldHtml("c", "ALP / ULN 比值", v.c);
      if (n("a") != null && n("c") > 0) { const r = (n("a") / (n("b") || 40)) / n("c"); result = badgeRes(r >= 5 ? "肝细胞损伤型" : r <= 2 ? "胆汁淤积型" : "混合型", "ocean", `R = ${r.toFixed(2)}`, "辅助药物性肝损伤（DILI）分型。"); }
    }
    return `
      <div class="card">
        <div class="title-sm">临床计算器（纯本地离线）</div>
        <div class="chips wrap">${tabs.map((x) => `<button class="chip ${t === x ? "active" : ""}" data-calc-tab="${esc(x)}">${esc(x)}</button>`).join("")}</div>
      </div>
      <div class="card">${fields}<div id="calc-result">${result}</div></div>`;
  }
  function fieldHtml(k, label, val) {
    return `<div class="field"><label>${esc(label)}</label><input type="number" step="any" data-calc-in="${k}" value="${esc(val || "")}"></div>`;
  }
  function badgeRes(tag, tone, big, desc) {
    return `<div class="divider" style="margin:6px 0"></div><span class="pill p-${tone}">${esc(tag)}</span><div class="title-lg" style="margin-top:6px">${esc(big)}</div><div class="small muted">${esc(desc)}</div>`;
  }

  function renderRisk() {
    const active = state.desk.people.filter((p) => !p.archived);
    const findings = active.map((p) => ({ p, alerts: evalSafety(forPerson(p.id)) })).filter((x) => x.alerts.length).sort((a, b) => a.alerts[0].rank - b.alerts[0].rank);
    const high = findings.reduce((s, f) => s + f.alerts.filter((a) => a.rank <= 2).length, 0);
    return `
      <div class="stats-grid" style="grid-template-columns:repeat(3,1fr)">
        <div class="stat-item"><span class="stat-num">${active.length}</span><span class="stat-label">筛查人数</span></div>
        <div class="stat-item"><span class="stat-num ${findings.length ? "peach" : "teal"}">${findings.length}</span><span class="stat-label">预警患者</span></div>
        <div class="stat-item"><span class="stat-num ${high ? "peach" : ""}">${high}</span><span class="stat-label">高风险/禁忌</span></div>
      </div>
      ${findings.length ? findings.map(({ p, alerts }) => `
        <div class="card">
          <button class="list-item" style="padding:0" data-open-p="${esc(p.id)}">
            <span class="grow col"><span class="title-sm">${esc(p.name)}</span><span class="small muted">${esc(p.code)}</span></span><span class="muted">›</span>
          </button>
          <div class="divider"></div>
          ${alerts.map((a) => `<div class="alert-box ${a.rank === 3 ? "caution" : ""}">
            <div class="row wrap"><span class="pill ${a.rank === 3 ? "p-ocean" : "p-peach"}">${esc(a.level)}</span><span class="small bold">${esc(a.drug)}</span></div>
            <div class="small ${a.rank === 3 ? "ocean" : "peach"}">${esc(a.title)} · ${esc(a.trigger)}</div>
            <div class="tiny muted">${esc(a.advice)}</div>
          </div>`).join("")}
        </div>`).join("") : `<div class="card muted small">暂未发现已知药物–化验冲突。</div>`}`;
  }

  function renderOnline() {
    const o = state.online;
    const cfg = state.desk.ai || {};
    return `
      <div class="chips">
        <button class="chip ${o.mode === "医学检索" ? "active" : ""}" data-on-mode="医学检索">医学检索</button>
        <button class="chip ${o.mode === "在线问答" ? "active" : ""}" data-on-mode="在线问答">在线问答</button>
      </div>
      ${o.mode === "医学检索" ? `
        <div class="card">
          <div class="title-sm">Europe PMC 文献检索</div>
          <div class="small muted">免密钥直连开放全文（含 medRxiv 预印本），支持标题与全文 Google 翻译、选中知识点一键入库。切换页面后结果自动保留。</div>
          <div class="field"><input id="on-query" value="${esc(o.query)}" placeholder="例如 hemodialysis anemia"></div>
          <div class="chips">${["hemodialysis", "CKD-MBD", "dialysis hypotension", "vascular access"].map((q) => `<button class="chip" data-on-q="${esc(q)}">${esc(q)}</button>`).join("")}</div>
          <div class="row wrap">
            <button class="chip ${o.oaOnly ? "active teal-active" : ""}" id="btn-on-oa">${o.oaOnly ? "✓ 仅看免费全文 (OA)" : "全部文献（含收费题录）"}</button>
            ${o.results.length && !o.busy ? `<button class="btn" id="btn-on-trans-all">🌐 翻译全部标题</button>` : ""}
          </div>
          ${o.busy ? `<div class="progress"></div>` : `<button class="btn primary" id="btn-on-search">🔍 检索 Europe PMC</button>`}
          ${o.status ? `<div class="small ocean">${esc(o.status)}</div>` : ""}
        </div>
        ${o.results.map((item, idx) => {
          const zh = o.titlesZh[item.htmlUrl] || "";
          const saved = state.desk.records.some((r) => r.kind === "资料" && r.source === item.htmlUrl);
          return `<div class="card">
            <div class="row wrap"><span class="pill p-teal">${esc(item.badge)}</span>${item.canReadFullText ? `<span class="pill p-ocean">开放全文</span>` : ""}</div>
            <div class="bold" style="font-size:15px">${esc(item.title)}</div>
            ${zh ? `<div class="ocean bold" style="font-size:14px">${esc(zh)}</div>` : ""}
            <div class="small muted">${esc([item.authors, item.journal, item.date].filter(Boolean).join(" · "))}</div>
            ${item.abstractText ? `<div class="small" style="display:-webkit-box;-webkit-line-clamp:4;-webkit-box-orient:vertical;overflow:hidden">${esc(item.abstractText)}</div>` : ""}
            <div class="row wrap" style="gap:4px">
              ${item.canReadFullText ? `<button class="btn ghost small" data-read-idx="${idx}">阅读原文</button>` : ""}
              <button class="btn ghost small" data-trans-idx="${idx}">${zh ? "重译" : "翻译"}</button>
              ${item.pdfUrl ? `<a class="btn ghost small" href="${esc(item.pdfUrl)}" target="_blank" rel="noopener">PDF</a>` : ""}
              <a class="btn ghost small" href="${esc(item.htmlUrl)}" target="_blank" rel="noopener">网页</a>
              <button class="btn ghost small" data-save-idx="${idx}" ${saved ? "disabled" : ""}>${saved ? "已收藏" : "收藏"}</button>
            </div>
          </div>`;
        }).join("")}` : `
        <div class="card">
          <div class="row between"><span class="title-sm">在线问答</span><button class="btn ghost small" data-nav="设置">接口配置</button></div>
          <div class="small muted">${cfg.model ? `当前模型：${esc(cfg.model)}` : "请先到「设置」填写 API 地址、密钥和模型 ID"}</div>
          <div class="field"><textarea id="on-question" placeholder="输入公开医学知识问题（请勿包含个人病历）">${esc(o.question)}</textarea></div>
          ${o.busy ? `<div class="progress"></div>` : `<button class="btn primary" id="btn-on-ask">发送提问</button>`}
          ${o.status ? `<div class="small ocean">${esc(o.status)}</div>` : ""}
        </div>
        ${o.response ? `<div class="card"><span class="pill p-peach">模型回答 · 证据未核验</span><div style="white-space:pre-wrap;font-size:14px">${esc(o.response)}</div></div>` : ""}`}`;
  }

  function renderKB() {
    const terms = state.kbQuery.trim().toLowerCase().split(/\s+/).filter(Boolean);
    const books = state.desk.records.filter((r) => r.kind === "资料" && (state.kbGroup === "全部" || r.group === state.kbGroup) && terms.every((t) => `${r.title} ${r.group} ${r.source} ${r.notes} ${r.tags}`.toLowerCase().includes(t)));
    return `
      <div class="row wrap">
        <button class="btn primary" style="flex:1;min-width:140px" data-new-rec="资料">＋ 新建知识笔记</button>
        <label class="btn" style="cursor:pointer">📁 上传文件<input id="kb-file-in" type="file" style="display:none"></label>
      </div>
      <div class="card">
        <div class="title-sm">导入微信公众号文章</div>
        <div class="field"><input id="kb-wx-url" placeholder="粘贴 mp.weixin.qq.com 链接或公众号文章 HTML"></div>
        <button class="btn" id="btn-kb-wx">自动提取文字与图片</button>
      </div>
      <div class="card">
        <div class="field"><input id="kb-search" value="${esc(state.kbQuery)}" placeholder="搜索原文、标题与标签，空格分词"></div>
        <div class="chips">${["全部"].concat(D.bookGroups).map((g) => `<button class="chip ${state.kbGroup === g ? "active" : ""}" data-kb-g="${esc(g)}">${esc(g)}</button>`).join("")}</div>
      </div>
      ${books.length ? books.map((r) => `
        <div class="card">
          <span class="pill p-teal">${esc(r.group || "文献")}</span>
          <button class="list-item" style="padding:2px 0" data-open-rec="${esc(r.id)}" data-pid="">
            <span class="grow col"><span class="bold">${esc(r.title)}</span><span class="small muted" style="display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden">${esc(r.notes || r.source)}</span></span>
            <span class="muted">›</span>
          </button>
          ${r.tags ? `<div class="tiny ocean">${esc(r.tags)}</div>` : ""}
        </div>`).join("") : `<div class="card muted small">暂无匹配资料。可在「AI 助手」阅读原文后选中知识点一键入库。</div>`}`;
  }

  function renderSettings() {
    const cfg = state.desk.ai || {};
    return `
      <div class="card">
        <div class="title-sm">AI 接口配置</div>
        <form id="ai-form" class="col" style="gap:8px">
          <div class="field"><label>协议</label><select name="protocol">${["Chat Completions", "Gemini 原生", "Claude 原生"].map((p) => `<option ${cfg.protocol === p ? "selected" : ""}>${p}</option>`).join("")}</select></div>
          <div class="field"><label>Base URL</label><input name="base" value="${esc(cfg.base || "")}" placeholder="https://api.siliconflow.cn/v1"></div>
          <div class="field"><label>API Key</label><input name="key" type="password" value="${esc(cfg.key || "")}" placeholder="填写你的 API Key"></div>
          <div class="field"><label>模型 ID</label><input name="model" value="${esc(cfg.model || "")}" placeholder="如 deepseek-ai/DeepSeek-V3"></div>
          <button class="btn primary" type="submit">保存接口配置</button>
        </form>
      </div>
      <div class="card">
        <div class="title-sm">本机数据与备份</div>
        <div class="small muted">${state.desk.people.length} 份档案 · ${state.desk.records.length} 条记录</div>
        <div class="row wrap">
          <button class="btn" id="btn-export-json">导出 JSON 备份</button>
          <label class="btn" style="cursor:pointer">导入备份<input id="inp-import-json" type="file" accept="application/json" style="display:none"></label>
          <button class="btn danger" id="btn-clear-all">清空全部演示数据</button>
        </div>
      </div>
      <div class="card">
        <div class="title-sm">关于网页版 & 安卓版</div>
        <div class="small muted">仅供合成数据学习演示，不能用于诊疗或正式处方。</div>
        <a class="btn" href="https://github.com/taoqiqi111/SmartHemodialysis/releases/latest" target="_blank" rel="noopener">📦 下载 Android 17 最新 APK</a>
      </div>`;
  }

  // ---- Modals ----
  function renderModal() {
    const m = state.modal;
    if (!m) return "";
    if (m.type === "reader") {
      const zh = m.zh;
      const mode = m.mode || "原文";
      const tEn = m.doc.title || m.paper.title;
      const tZh = zh ? zh.title : "";
      return `<div class="modal-backdrop"><div class="modal-sheet">
        <div class="modal-header">
          <button class="btn ghost" id="m-close">✕</button>
          <div class="grow bold small" style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap">${esc(m.paper.badge)}</div>
          <button class="btn ghost small" id="m-trans" ${m.busy ? "disabled" : ""}>${m.busy ? "翻译中" : (zh ? mode : "翻译")}</button>
          ${m.paper.pdfUrl ? `<a class="btn ghost small" href="${esc(m.paper.pdfUrl)}" target="_blank" rel="noopener">PDF</a>` : ""}
          <a class="btn ghost small" href="${esc(m.paper.htmlUrl)}" target="_blank" rel="noopener">网页</a>
        </div>
        ${m.busy ? `<div class="progress"></div><div class="small ocean" style="padding:4px 14px;background:#fff">${esc(m.status || "翻译中…")}</div>` : ""}
        ${zh ? `<div class="chips" style="padding:8px 14px;background:#fff;border-bottom:1px solid var(--edge)">
          ${["原文", "双语对照", "中文"].map((x) => `<button class="chip ${mode === x ? "active" : ""}" data-r-mode="${x}">${x}</button>`).join("")}
        </div>` : (m.status ? `<div class="small peach" style="padding:6px 14px;background:#fff">${esc(m.status)}</div>` : "")}
        <div class="modal-body reader-text" id="reader-body">
          ${mode === "中文" && tZh ? `<h2 class="title-md">${esc(tZh)}</h2>` : mode === "双语对照" && tZh ? `<h2 class="title-md">${esc(tEn)}</h2><div class="ocean bold">${esc(tZh)}</div>` : `<h2 class="title-md">${esc(tEn)}</h2>`}
          <div class="small muted">${esc([m.paper.authors, m.paper.journal, m.paper.date].filter(Boolean).join(" · "))}</div>
          ${m.doc.sections.map((s, si) => {
            const sz = zh && zh.sections[si];
            let h = "";
            if (s.heading) {
              if (mode === "中文" && sz?.heading) h += `<h3>${esc(sz.heading)}</h3>`;
              else if (mode === "双语对照" && sz?.heading) h += `<h3>${esc(s.heading)}</h3><h3 class="zh">${esc(sz.heading)}</h3>`;
              else h += `<h3>${esc(s.heading)}</h3>`;
            }
            h += s.paragraphs.map((p, pi) => {
              const pz = sz && sz.paragraphs[pi];
              if (mode === "中文" && pz) return `<p>${esc(pz)}</p>`;
              if (mode === "双语对照" && pz) return `<p>${esc(p)}</p><p class="zh">${esc(pz)}</p>`;
              return `<p>${esc(p)}</p>`;
            }).join("");
            return h;
          }).join("")}
          <div class="small muted">提示：选中任意关键句子后点击底部「选中入库」，可一键翻译并保存到知识库。</div>
        </div>
        <div class="modal-footer">
          <button class="btn" id="m-save-sel">📌 选中入库</button>
          <button class="btn primary" style="min-height:40px" id="m-save-full">收藏全文</button>
        </div>
      </div></div>`;
    }
    if (m.type === "snippet") {
      return `<div class="modal-backdrop"><div class="modal-sheet">
        <div class="modal-header"><button class="btn ghost" id="m-close">✕</button><div class="grow bold">加入关键知识点到知识库</div></div>
        <div class="modal-body">
          <div class="field"><label>标题</label><input id="sn-title" value="${esc(m.title)}"></div>
          <div class="field"><label>分类</label><select id="sn-group">${D.bookGroups.map((g) => `<option ${m.group === g ? "selected" : ""}>${g}</option>`).join("")}</select></div>
          <div class="field"><label>标签</label><input id="sn-tags" value="${esc(m.tags)}"></div>
          <div class="card"><div class="tiny muted">选中原文</div><div class="small" style="white-space:pre-wrap">${esc(m.text)}</div></div>
          ${m.zh ? `<div class="card"><div class="tiny teal bold">中文译文</div><div class="small ocean" style="white-space:pre-wrap">${esc(m.zh)}</div></div>` : ""}
          <button class="btn" id="sn-trans" ${m.busy ? "disabled" : ""}>${m.busy ? "翻译中…" : "🌐 Google 翻译这段"}</button>
        </div>
        <div class="modal-footer"><button class="btn" id="m-close-2">取消</button><button class="btn primary" style="min-height:40px" id="sn-save">保存到知识库</button></div>
      </div></div>`;
    }
    if (m.type === "access") {
      return `<div class="modal-backdrop"><div class="modal-sheet">
        <div class="modal-header"><button class="btn ghost" id="m-close">✕</button><div class="grow bold">主流血管通路选择指南</div></div>
        <div class="modal-body">
          <div class="card"><div class="small ocean bold">推荐优先顺序（KDOQI / 中国血液净化 SOP）</div><div class="bold">AVF → AVG → TCC → NCC</div></div>
          ${D.vascularAccessOptions.map((o) => `<div class="card">
            <div class="row wrap"><span class="pill p-ocean">${esc(o.code)}</span><span class="pill ${o.code === "AVF" ? "p-teal" : "p-muted"}">${esc(o.priority)}</span></div>
            <div class="title-sm">${esc(o.name)}</div>
            <div class="small">${esc(o.summary)}</div>
            <div class="small muted">适用人群：${esc(o.indications)}</div>
            <div class="small">${esc(o.prosAndCons)}</div>
            <div class="small muted">监测要点：${esc(o.monitoring)}</div>
            <div class="row wrap"><button class="btn" data-use-access="${esc(o.quickValue)}">填入该通路</button><button class="btn ghost" data-lit-q="${esc(o.searchQuery)}">检索相关文献</button></div>
          </div>`).join("")}
        </div>
      </div></div>`;
    }
    if (m.type === "drug") {
      const tab = m.tab || "内置说明书";
      const q = (m.query || "").trim().toLowerCase();
      const filtered = D.commonDrugs.filter((d) => !q || `${d.name} ${d.enName} ${d.group} ${d.indication}`.toLowerCase().includes(q));
      return `<div class="modal-backdrop"><div class="modal-sheet">
        <div class="modal-header"><button class="btn ghost" id="m-close">✕</button><div class="grow bold">常用药说明书与在线检索</div></div>
        <div class="modal-body">
          <div class="chips"><button class="chip ${tab === "内置说明书" ? "active" : ""}" data-dm-tab="内置说明书">内置说明书</button><button class="chip ${tab === "openFDA" ? "active" : ""}" data-dm-tab="openFDA">在线 FDA 说明书</button></div>
          ${tab === "内置说明书" ? `
            <div class="field"><input id="dm-local-q" value="${esc(m.query || "")}" placeholder="筛选药名、分类或适应证"></div>
            ${filtered.map((d) => `<div class="card">
              <div class="row"><span class="pill p-ocean">${esc(d.group)}</span><span class="tiny muted">${esc(d.enName)}</span></div>
              <div class="title-sm">${esc(d.name)}</div>
              <div class="small muted">规格：${esc(d.spec)}</div>
              <div class="small">适应证：${esc(d.indication)}</div>
              <div class="small">用法：${esc(d.usage)}</div>
              <div class="small peach">禁忌：${esc(d.contraindications)}</div>
              <div class="small">不良反应：${esc(d.adverse)}</div>
              <div class="small muted">监测：${esc(d.monitoring)}</div>
              <div class="row wrap">
                <button class="btn" data-use-drug="${esc(d.name)}">选用并填入</button>
                <button class="btn ghost" data-fda-q="${esc(d.enName)}">查 openFDA</button>
              </div>
            </div>`).join("")}` : `
            <div class="card">
              <div class="field"><input id="dm-fda-q" value="${esc(m.fdaQuery || "")}" placeholder="英文通用名，如 heparin / iron sucrose / sevelamer"></div>
              <button class="btn primary" id="btn-fda-go" ${m.busy ? "disabled" : ""}>${m.busy ? "检索中…" : "检索 openFDA 说明书"}</button>
              ${m.status ? `<div class="small ocean">${esc(m.status)}</div>` : ""}
            </div>
            ${(m.labels || []).map((l) => `<div class="card">
              <span class="pill p-teal">openFDA</span>
              <div class="title-sm">${esc(l.title)}</div>
              ${l.route ? `<div class="tiny muted">途径：${esc(l.route)}</div>` : ""}
              ${l.indications ? `<div class="small" style="white-space:pre-wrap">${esc(l.indications.slice(0, 1200))}</div>` : ""}
              ${l.dosage ? `<div class="small"><b class="ocean">用法用量：</b>${esc(l.dosage.slice(0, 900))}</div>` : ""}
              ${l.warnings ? `<div class="small"><b class="peach">警告：</b>${esc(l.warnings.slice(0, 700))}</div>` : ""}
              <button class="btn" data-use-fda="${esc(l.title)}">填入药名</button>
            </div>`).join("")}`}
        </div>
      </div></div>`;
    }
    if (m.type === "print") {
      const p = state.desk.people.find((x) => x.id === m.pid);
      const all = forPerson(m.pid).filter((r) => r.kind === "用药");
      const rows = m.tpl === "含已停用" ? all : all.filter((r) => !r.done);
      const fs = m.large ? "16px" : "13px";
      const slot = (r) => r.notes.includes("透析") ? "透析期间" : (r.notes.includes("早") || r.notes.includes("晨")) ? "晨起/早餐" : r.notes.includes("午") ? "午餐/随餐" : (r.notes.includes("晚") || r.notes.includes("睡")) ? "晚餐/睡前" : "其他/未标明";
      const grouped = m.tpl === "时间版" ? rows.map((r) => ({ ...r, col1: slot(r) })) : rows.map((r) => ({ ...r, col1: r.group || "其他" }));
      return `<div class="modal-backdrop"><div class="modal-sheet">
        <div class="modal-header"><button class="btn ghost" id="m-close">✕</button><div class="grow bold">用药清单 · 打印预览</div></div>
        <div class="modal-body">
          <div class="chips no-print">${["分类版", "时间版", "含已停用"].map((t) => `<button class="chip ${m.tpl === t ? "active" : ""}" data-pr-tpl="${t}">${t}</button>`).join("")}
            <button class="chip ${m.large ? "active teal-active" : ""}" id="pr-large">${m.large ? "✓ 大字版" : "大字版"}</button>
          </div>
          <div class="paper-preview" style="font-size:${fs}">
            <h3 style="margin:0">患者用药清单（${esc(m.tpl)} · 仅供核对）</h3>
            <div class="small muted">编号：${esc(p?.code || "")}　姓名：${esc(p?.name || "")}　班次：${esc(p?.schedule || "—")}　日期：${today()}</div>
            <table><thead><tr><th style="width:36%">${m.tpl === "时间版" ? "服药时间 / 药品" : "分类 / 药品"}</th><th>用法、频次、时间与备注</th></tr></thead>
              <tbody>${grouped.map((r) => `<tr><td><b>${esc(r.col1)}</b><br>${esc(r.title + (r.done ? " [已停用]" : ""))}</td><td style="white-space:pre-wrap">${esc(r.notes)}</td></tr>`).join("")}</tbody>
            </table>
            <div class="small muted" style="margin-top:14px">请以医生当面确认的正式处方为准。　医生签字：____________　下次复查：____________</div>
          </div>
        </div>
        <div class="modal-footer"><button class="btn primary" style="min-height:42px" id="pr-go">🖨️ 打印 / 保存 PDF</button></div>
      </div></div>`;
    }
    if (m.type === "recheck") {
      return `<div class="modal-backdrop"><div class="modal-sheet">
        <div class="modal-header"><button class="btn ghost" id="m-close">✕</button><div class="grow bold">同时生成复查计划？</div></div>
        <div class="modal-body">
          <div class="small muted">根据「${esc(m.medTitle)}」推荐以下监测项目：</div>
          ${m.items.map((it, i) => `<label class="card" style="flex-direction:row;align-items:center;cursor:pointer">
            <input type="checkbox" data-rc-idx="${i}" ${it.checked ? "checked" : ""}>
            <div class="col"><span class="bold">${esc(it.title)}（${addDays(it.days)}）</span><span class="small muted">${esc(it.reason)}</span></div>
          </label>`).join("")}
        </div>
        <div class="modal-footer">
          <button class="btn" id="rc-skip">仅保存用药</button>
          <button class="btn primary" style="min-height:40px" id="rc-save">保存并添加复查</button>
        </div>
      </div></div>`;
    }
    if (m.type === "labguide") {
      const q = (m.query || "").trim().toLowerCase();
      const cat = m.cat || "全部";
      const cats = ["全部", "血常规", "电解质", "钙磷代谢", "营养炎症", "铁代谢", "充分性", "肾功能", "肝功能"];
      const list = (D.labReferences || []).filter((x) => (cat === "全部" || x.category === cat) && (!q || `${x.name} ${x.aliases.join(" ")} ${x.range} ${x.high} ${x.low} ${x.fix}`.toLowerCase().includes(q)));
      return `<div class="modal-backdrop"><div class="modal-sheet">
        <div class="modal-header"><button class="btn ghost" id="m-close">✕</button><div class="grow bold">化验指标参考与异常解读</div></div>
        <div class="modal-body">
          <div class="field"><input id="lg-q" value="${esc(m.query || "")}" placeholder="搜索指标名（如 血小板 / 血钾 / Hb）"></div>
          <div class="chips">${cats.map((c) => `<button class="chip ${cat === c ? "active" : ""}" data-lg-cat="${c}">${c}</button>`).join("")}</div>
          ${list.map((info) => `<div class="card">
            <div class="row wrap"><span class="pill p-ocean">${esc(info.category)}</span><span class="tiny muted">${esc(info.aliases.join(" / "))}</span></div>
            <div class="title-sm">${esc(info.name)}</div>
            <div class="small teal bold">参考值：${esc(info.range)}</div>
            <div class="small peach">偏高原因：${esc(info.high)}</div>
            <div class="small ocean">偏低原因：${esc(info.low)}</div>
            <div class="small">排查与处理：${esc(info.fix)}</div>
          </div>`).join("")}
        </div>
      </div></div>`;
    }
    return "";
  }

  // ---- Main Render ----
  function render() {
    const s = current();
    const isRoot = state.stack.length === 1;
    let body = "";
    if (s.page === "首页") body = renderHome();
    else if (s.page === "患者" || s.page === "选择患者") body = renderPatients(s.mode || "");
    else if (s.page === "新建档案" || s.page === "编辑档案") body = renderPatientForm(s.pid);
    else if (s.page === "患者详情") body = renderPatientDetail(s.pid);
    else if (s.page === "记录详情") body = renderRecordDetail(s.pid, s.rid);
    else if (D.kinds.includes(s.page) || s.page === "资料") body = renderRecordForm(s.page, s.pid, s.rid);
    else if (D.taskFilters.includes(s.page)) body = renderTasks();
    else if (s.page === "临床计算器") body = renderCalculators();
    else if (s.page === "风险筛查") body = renderRisk();
    else if (s.page === "AI 助手") body = renderOnline();
    else if (s.page === "知识库") body = renderKB();
    else if (s.page === "设置") body = renderSettings();

    const tabs = [["首页", "🏠"], ["患者", "👥"], ["AI 助手", "✨"], ["知识库", "📖"], ["设置", "⚙️"]];
    document.getElementById("app").innerHTML = `
      <div class="app-shell">
        <header class="topbar">
          ${isRoot ? (s.page === "首页" ? `<span class="brand-dot">H</span>` : "") : `<button class="btn ghost" id="btn-back" style="font-size:20px;padding:4px 8px">‹</button>`}
          <h1>${esc(s.page === "首页" ? "SmartHemodialysis" : s.page)}</h1>
        </header>
        <main class="content">${body}
          <div class="tiny muted" style="text-align:center;padding:8px 0">仅供合成数据体验 · 不用于诊疗</div>
        </main>
        ${isRoot ? `<nav class="bottom-nav"><div class="bottom-nav-inner">
          ${tabs.map(([name, ico]) => `<button class="nav-btn ${s.page === name ? "active" : ""}" data-root="${name}"><span class="nav-ico">${ico}</span><span>${name}</span></button>`).join("")}
        </div></nav>` : ""}
      </div>
      ${renderModal()}
      ${state.toast ? `<div class="toast">${esc(state.toast)}</div>` : ""}`;
    bindEvents();
  }

  async function doOnlineSearch(q) {
    state.online.query = q;
    state.online.busy = true;
    state.online.status = "正在检索 Europe PMC…";
    state.online.results = [];
    state.online.titlesZh = {};
    render();
    try {
      const list = await API.searchPapers(q, state.online.oaOnly);
      state.online.results = list;
      state.online.status = list.length ? `已获取 ${list.length} 条文献，其中 ${list.filter((x) => x.canReadFullText).length} 篇可直接阅读原文` : "暂无匹配结果";
    } catch (e) {
      state.online.status = e.message || "检索失败";
    } finally {
      state.online.busy = false;
      render();
    }
  }

  function bindEvents() {
    const $ = (sel) => document.querySelector(sel);
    const $$ = (sel) => document.querySelectorAll(sel);

    $("#btn-back")?.addEventListener("click", back);
    $$("[data-root]").forEach((el) => el.addEventListener("click", () => root(el.dataset.root)));
    $$("[data-nav]").forEach((el) => el.addEventListener("click", () => {
      const dest = el.dataset.nav;
      if (["首页", "患者", "AI 助手", "知识库", "设置"].includes(dest)) root(dest);
      else push(dest);
    }));
    $$("[data-pick-mode]").forEach((el) => el.addEventListener("click", () => push("选择患者", { mode: el.dataset.pickMode })));
    $$("[data-open-p]").forEach((el) => el.addEventListener("click", () => push("患者详情", { pid: el.dataset.openP })));
    $$("[data-edit-p]").forEach((el) => el.addEventListener("click", () => push("编辑档案", { pid: el.dataset.editP })));
    $$("[data-pick-p]").forEach((el) => el.addEventListener("click", () => push(el.dataset.pickTarget, { pid: el.dataset.pickP })));
    $$("[data-open-rec]").forEach((el) => el.addEventListener("click", () => push("记录详情", { pid: el.dataset.pid, rid: el.dataset.openRec })));
    $$("[data-new-rec]").forEach((el) => el.addEventListener("click", () => push(el.dataset.newRec, { pid: el.dataset.pid || "" })));
    $$("[data-edit-rec]").forEach((el) => el.addEventListener("click", () => push(el.dataset.kind, { pid: el.dataset.pid, rid: el.dataset.editRec })));
    $("#btn-seed")?.addEventListener("click", () => state.desk.people.length ? root("患者") : seedExample());

    // Patients filter
    $("#p-search")?.addEventListener("input", (e) => { state.patientSearch = e.target.value; renderKeepFocus("p-search", e.target.selectionStart); });
    $$("[data-p-arch]").forEach((el) => el.addEventListener("click", () => { state.patientArchive = el.dataset.pArch === "1"; render(); }));

    // Patient form
    $$("[data-fill-access]").forEach((el) => el.addEventListener("click", () => { $("#pf-access").value = el.dataset.fillAccess; }));
    $("#btn-access-guide")?.addEventListener("click", () => { state.modal = { type: "access" }; render(); });
    $("#btn-access-lit")?.addEventListener("click", () => {
      const a = ($("#pf-access")?.value || "").toLowerCase();
      const q = a.includes("avg") || a.includes("人工血管") ? "arteriovenous graft hemodialysis" : a.includes("tcc") ? "tunneled cuffed hemodialysis catheter" : a.includes("ncc") ? "non-tunneled central venous catheter hemodialysis" : "hemodialysis vascular access arteriovenous fistula";
      state.online.mode = "医学检索";
      root("AI 助手");
      doOnlineSearch(q);
    });
    $("#btn-toggle-arch")?.addEventListener("click", () => {
      const pid = $("#patient-form").dataset.pid;
      const p = state.desk.people.find((x) => x.id === pid);
      if (p) { p.archived = !p.archived; saveDesk(); root("患者"); }
    });
    $("#patient-form")?.addEventListener("submit", (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      const pid = e.target.dataset.pid;
      const existing = state.desk.people.find((x) => x.id === pid);
      const name = String(fd.get("name") || "").trim();
      if (!name) return showToast("请填写姓名");
      const rv = {
        date: String(fd.get("rdate") || today()), access: String(fd.get("access") || "").trim(),
        signs: String(fd.get("signs") || "").trim(), hd: String(fd.get("hd") || "").trim(),
        hdf: String(fd.get("hdf") || "").trim(), hp: String(fd.get("hp") || "").trim(),
        hdModel: String(fd.get("hdModel") || "").trim(), hdfModel: String(fd.get("hdfModel") || "").trim(),
        anticoagulant: String(fd.get("anticoagulant") || "").trim(), dryKg: String(fd.get("dryKg") || "").trim()
      };
      const person = {
        id: existing ? existing.id : uid(),
        code: existing ? existing.code : "HD-" + uid().slice(0, 8).toUpperCase(),
        name,
        sex: fd.get("sex") === "未填" ? "" : String(fd.get("sex") || ""),
        age: String(fd.get("age") || "").trim(),
        firstDate: String(fd.get("firstDate") || ""),
        schedule: String(fd.get("schedule") || "").trim(),
        history: String(fd.get("history") || "").trim(),
        archived: existing ? Boolean(existing.archived) : false,
        reviews: [rv].concat((existing?.reviews || []).filter((x) => x.date !== rv.date)).sort((a, b) => b.date.localeCompare(a.date))
      };
      state.desk.people = [person].concat(state.desk.people.filter((x) => x.id !== person.id));
      saveDesk();
      showToast("档案已保存");
      state.stack = [{ page: "患者" }, { page: "患者详情", pid: person.id }];
      render();
    });

    // Patient details
    $$("[data-p-tab]").forEach((el) => el.addEventListener("click", () => { state.patientTab = el.dataset.pTab; render(); }));
    $$("[data-lab-phase]").forEach((el) => el.addEventListener("click", () => { state.labPhase = el.dataset.labPhase; state.labMetric = ""; render(); }));
    $$("[data-lab-filter]").forEach((el) => el.addEventListener("click", () => { state.labFilter = el.dataset.labFilter; render(); }));
    $$("[data-lab-metric]").forEach((el) => el.addEventListener("click", () => { state.labMetric = el.dataset.labMetric; render(); }));
    $("#btn-print-meds")?.addEventListener("click", (e) => { state.modal = { type: "print", pid: e.target.dataset.pid, tpl: "分类版", large: true }; render(); });
    $("#btn-export-csv")?.addEventListener("click", () => {
      const pid = current().pid;
      const labs = forPerson(pid).filter((r) => r.kind === "化验" && (r.group || "未标明") === state.labPhase);
      const keys = [];
      labs.forEach((r) => (r.rows || []).forEach((row) => { if (!keys.some((k) => k.key === row.key && k.unit === row.unit)) keys.push({ key: row.key, unit: row.unit }); }));
      const csvRow = (arr) => arr.map((v) => `"${String(v).replace(/"/g, '""')}"`).join(",") + "\r\n";
      const csv = "\uFEFF" + csvRow(["项目", "单位"].concat(labs.map((r) => r.date))) + keys.map((k) => csvRow([k.key, k.unit].concat(labs.map((r) => (r.rows.find((x) => x.key === k.key && x.unit === k.unit) || {}).value || "")))).join("");
      const a = document.createElement("a");
      a.href = URL.createObjectURL(new Blob([csv], { type: "text/csv;charset=utf-8" }));
      a.download = `labs-${today()}.csv`;
      a.click();
    });

    // Record form
    $$("[data-pick-drug]").forEach((el) => el.addEventListener("click", () => {
      const d = D.commonDrugs.find((x) => x.name === el.dataset.pickDrug);
      if (d) { $("#rf-title").value = d.name; $("#rf-med-group").value = d.group; if (!$("#rf-notes").value) $("#rf-notes").value = d.presetNotes; updateLiveAlerts(); }
    }));
    $$("[data-fill-sym]").forEach((el) => el.addEventListener("click", () => { $("#rf-title").value = el.dataset.fillSym; }));
    $("#btn-sym-lit")?.addEventListener("click", () => {
      const q = symptomQuery($("#rf-title")?.value || "");
      state.online.mode = "医学检索"; root("AI 助手"); doOnlineSearch(q);
    });
    $("#btn-drug-local")?.addEventListener("click", () => { state.modal = { type: "drug", tab: "内置说明书", query: "" }; render(); });
    $("#btn-drug-online")?.addEventListener("click", () => {
      const t = ($("#rf-title")?.value || "").toLowerCase();
      const hit = D.commonDrugs.find((x) => t.includes(x.name.slice(0, 2).toLowerCase()) || t.includes(x.enName.toLowerCase()));
      state.modal = { type: "drug", tab: "openFDA", fdaQuery: hit ? hit.enName : "", labels: [], status: "" };
      render();
    });
    function updateLiveAlerts() {
      const box = $("#rf-live-alerts");
      const form = $("#rec-form");
      if (!box || !form || form.dataset.kind !== "用药") return;
      const pid = form.dataset.pid;
      if (!pid) return;
      const alerts = evalSafety(forPerson(pid), { title: $("#rf-title")?.value || "", notes: $("#rf-notes")?.value || "" });
      box.innerHTML = alerts.map((a) => `<div class="alert-box ${a.rank === 3 ? "caution" : ""}">
        <span class="pill ${a.rank === 3 ? "p-ocean" : "p-peach"}">${esc(a.level)}</span>
        <div class="small">${esc(a.title)} · ${esc(a.trigger)}</div>
        <div class="tiny muted">${esc(a.advice)}</div>
      </div>`).join("");
    }
    if ($("#rec-form")?.dataset.kind === "用药") {
      $("#rf-title")?.addEventListener("input", updateLiveAlerts);
      $("#rf-notes")?.addEventListener("input", updateLiveAlerts);
      updateLiveAlerts();
    }
    $("#rec-form")?.addEventListener("submit", (e) => {
      e.preventDefault();
      const f = e.target, fd = new FormData(f);
      const kind = f.dataset.kind, pid = f.dataset.pid, rid = f.dataset.rid;
      let rows = [];
      if (kind === "化验") {
        try { rows = parseLabsText(fd.get("rowsText")); } catch (err) { return showToast(err.message); }
        if (!rows.length) return showToast("请至少填写一项化验");
      }
      const rec = {
        id: rid || uid(),
        owner: kind === "资料" ? "" : pid,
        kind,
        title: String(fd.get("title") || "").trim(),
        date: String(fd.get("date") || today()),
        group: String(fd.get("group") || ""),
        notes: String(fd.get("notes") || "").trim(),
        source: String(fd.get("source") || "").trim(),
        tags: String(fd.get("tags") || "").trim(),
        rows,
        done: rid ? Boolean(state.desk.records.find((x) => x.id === rid)?.done) : false
      };
      if (kind === "用药" && !rid) {
        const items = suggestRechecks(rec.title);
        if (items.length) { state.modal = { type: "recheck", medTitle: rec.title, rec, items }; render(); return; }
      }
      state.desk.records = [rec].concat(state.desk.records.filter((x) => x.id !== rec.id));
      saveDesk();
      showToast("已保存");
      state.stack = kind === "资料" ? [{ page: "知识库" }] : [{ page: "患者" }, { page: "患者详情", pid }];
      render();
    });

    // Record detail
    $("#btn-toggle-done")?.addEventListener("click", (e) => {
      const r = state.desk.records.find((x) => x.id === e.target.dataset.rid);
      if (r) { r.done = !r.done; saveDesk(); showToast("状态已更新"); render(); }
    });
    $("#btn-del-rec")?.addEventListener("click", (e) => {
      if (!confirm("确定删除这条记录？")) return;
      state.desk.records = state.desk.records.filter((x) => x.id !== e.target.dataset.rid);
      saveDesk(); back();
    });

    // Tasks
    $$("[data-task-f]").forEach((el) => el.addEventListener("click", () => { state.taskFilter = el.dataset.taskF; render(); }));

    // Calculators
    $$("[data-calc-tab]").forEach((el) => el.addEventListener("click", () => { state.calcTab = el.dataset.calcTab; state.calcVals = { a: "", b: "", c: "" }; render(); }));
    $$("[data-calc-in]").forEach((el) => el.addEventListener("input", (e) => {
      state.calcVals[e.target.dataset.calcIn] = e.target.value;
      const tmp = document.createElement("div");
      tmp.innerHTML = renderCalculators();
      const resEl = tmp.querySelector("#calc-result");
      if (resEl && $("#calc-result")) $("#calc-result").innerHTML = resEl.innerHTML;
    }));

    // Online / AI assistant
    $$("[data-on-mode]").forEach((el) => el.addEventListener("click", () => { state.online.mode = el.dataset.onMode; state.online.status = ""; render(); }));
    $("#on-query")?.addEventListener("input", (e) => { state.online.query = e.target.value; });
    $$("[data-on-q]").forEach((el) => el.addEventListener("click", () => { state.online.query = el.dataset.onQ; render(); }));
    $("#btn-on-oa")?.addEventListener("click", () => { state.online.oaOnly = !state.online.oaOnly; render(); });
    $("#btn-on-search")?.addEventListener("click", () => doOnlineSearch(state.online.query));
    $("#btn-on-trans-all")?.addEventListener("click", async () => {
      state.online.busy = true; state.online.status = "正在调用 Google 翻译全部标题…"; render();
      try { state.online.titlesZh = await API.translateTitles(state.online.results); state.online.status = "全部标题已翻译"; }
      catch (e) { state.online.status = e.message; }
      finally { state.online.busy = false; render(); }
    });
    $$("[data-trans-idx]").forEach((el) => el.addEventListener("click", async () => {
      const item = state.online.results[Number(el.dataset.transIdx)];
      if (!item) return;
      state.online.status = "正在翻译标题…"; render();
      try { state.online.titlesZh[item.htmlUrl] = await API.googleTranslate(item.title); state.online.status = "标题已翻译"; }
      catch (e) { state.online.status = e.message; }
      render();
    }));
    $$("[data-read-idx]").forEach((el) => el.addEventListener("click", async () => {
      const item = state.online.results[Number(el.dataset.readIdx)];
      if (!item) return;
      state.online.busy = true; state.online.status = "正在加载开放全文…"; render();
      try {
        const doc = await API.fetchFullText(item.pmcid);
        state.online.status = "";
        state.modal = { type: "reader", paper: item, doc, zh: null, mode: "原文", busy: false, status: "" };
      } catch (e) { state.online.status = e.message; }
      finally { state.online.busy = false; render(); }
    }));
    $$("[data-save-idx]").forEach((el) => el.addEventListener("click", () => {
      const item = state.online.results[Number(el.dataset.saveIdx)];
      if (!item) return;
      state.desk.records.unshift({ id: uid(), owner: "", kind: "资料", title: item.title, group: "文献", date: today(), source: item.htmlUrl, tags: [item.badge, "Europe PMC"].filter(Boolean).join(" · "), notes: `${item.authors} · ${item.journal} · ${item.date}\n\n${item.abstractText || "仅收藏题录"}` });
      saveDesk(); showToast("已收藏到知识库"); render();
    }));
    $("#on-question")?.addEventListener("input", (e) => { state.online.question = e.target.value; });
    $("#btn-on-ask")?.addEventListener("click", async () => {
      if (!state.online.question.trim()) return showToast("请输入问题");
      state.online.busy = true; state.online.status = "正在请求 AI 接口…"; render();
      try { state.online.response = await API.askAI(state.desk.ai, state.online.question); state.online.status = ""; }
      catch (e) { state.online.status = e.message; }
      finally { state.online.busy = false; render(); }
    });

    // KB
    $("#kb-search")?.addEventListener("input", (e) => { state.kbQuery = e.target.value; renderKeepFocus("kb-search", e.target.selectionStart); });
    $$("[data-kb-g]").forEach((el) => el.addEventListener("click", () => { state.kbGroup = el.dataset.kbG; render(); }));
    $("#kb-file-in")?.addEventListener("change", (e) => {
      const file = e.target.files?.[0];
      if (!file) return;
      const ext = (file.name.split(".").pop() || "TXT").toUpperCase();
      const title = file.name.replace(/\.[^.]+$/, "") || "导入资料";
      if (/^(TXT|MD|CSV|JSON|XML|HTML|HTM)$/i.test(ext)) {
        const reader = new FileReader();
        reader.onload = () => {
          let text = String(reader.result || "");
          if (/^HTML?$/i.test(ext)) text = text.replace(/<script[\s\S]*?<\/script>/gi, " ").replace(/<style[\s\S]*?<\/style>/gi, " ").replace(/<[^>]+>/g, " ").replace(/\s+/g, " ").trim();
          state.desk.records.unshift({ id: uid(), owner: "", kind: "资料", title, group: "文献", date: today(), source: file.name, tags: ext, notes: text.slice(0, 45000) });
          saveDesk(); showToast(`已识别 ${ext} 并加入知识库`); render();
        };
        reader.readAsText(file, "UTF-8");
      } else {
        state.desk.records.unshift({ id: uid(), owner: "", kind: "资料", title, group: "文献", date: today(), source: file.name, tags: ext, notes: `已登记 ${ext} 文件（${Math.round(file.size / 1024)} KB）。如需自动 OCR 提取 PDF/DOCX/图片正文，请使用 Android 版「上传文件」。` });
        saveDesk(); showToast(`已识别 ${ext} 文件`); render();
      }
    });
    $("#btn-kb-wx")?.addEventListener("click", () => {
      const val = ($("#kb-wx-url")?.value || "").trim();
      if (!val) return showToast("请粘贴公众号链接或文章内容");
      if (/^https?:\/\/mp\.weixin\.qq\.com/i.test(val)) {
        state.desk.records.unshift({ id: uid(), owner: "", kind: "资料", title: "微信公众号文章", group: "公众号", date: today(), source: val, tags: "公众号", notes: `来源链接：${val}\n浏览器因跨域限制无法直接抓取微信正文，请在 Android 版「知识库 → 读取公众号链接」中自动提取文字与图片，或直接复制正文粘贴到此框。` });
        saveDesk(); showToast("已收藏公众号链接"); render();
      } else {
        const text = val.replace(/<script[\s\S]*?<\/script>/gi, " ").replace(/<style[\s\S]*?<\/style>/gi, " ").replace(/<[^>]+>/g, " ").replace(/\s+/g, " ").trim();
        state.desk.records.unshift({ id: uid(), owner: "", kind: "资料", title: text.slice(0, 32) || "公众号文章", group: "公众号", date: today(), source: "", tags: "公众号", notes: text.slice(0, 45000) });
        saveDesk(); showToast("已提取正文并加入知识库"); render();
      }
    });
    $("#btn-lab-guide")?.addEventListener("click", () => { state.modal = { type: "labguide", query: "", cat: "全部" }; render(); });
    $$("[data-guide-key]").forEach((el) => el.addEventListener("click", () => { state.modal = { type: "labguide", query: el.dataset.guideKey, cat: "全部" }; render(); }));
    if (state.modal?.type === "labguide") {
      $("#lg-q")?.addEventListener("input", (e) => { state.modal.query = e.target.value; renderKeepFocus("lg-q", e.target.selectionStart); });
      $$("[data-lg-cat]").forEach((el) => el.addEventListener("click", () => { state.modal.cat = el.dataset.lgCat; render(); }));
    }

    // Settings
    $("#ai-form")?.addEventListener("submit", (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      state.desk.ai = { protocol: String(fd.get("protocol")), base: String(fd.get("base")).trim(), key: String(fd.get("key")).trim(), model: String(fd.get("model")).trim() };
      saveDesk(); showToast("AI 接口配置已保存");
    });
    $("#btn-export-json")?.addEventListener("click", () => {
      const a = document.createElement("a");
      a.href = URL.createObjectURL(new Blob([JSON.stringify(state.desk, null, 2)], { type: "application/json" }));
      a.download = `SmartHemodialysis-backup-${today()}.json`;
      a.click();
    });
    $("#inp-import-json")?.addEventListener("change", (e) => {
      const file = e.target.files?.[0];
      if (!file) return;
      const reader = new FileReader();
      reader.onload = () => {
        try {
          const parsed = JSON.parse(String(reader.result));
          if (!Array.isArray(parsed.people) || !Array.isArray(parsed.records)) throw new Error();
          state.desk = parsed; saveDesk(); showToast("备份已导入"); render();
        } catch (_) { showToast("备份文件格式无效"); }
      };
      reader.readAsText(file);
    });
    $("#btn-clear-all")?.addEventListener("click", () => {
      if (!confirm("确定清空全部本机演示数据？无法撤销。")) return;
      state.desk = { people: [], records: [], ai: state.desk.ai };
      saveDesk(); showToast("已清空"); root("首页");
    });

    // Modal handlers
    $("#m-close")?.addEventListener("click", () => { state.modal = null; render(); });
    $("#m-close-2")?.addEventListener("click", () => { state.modal = null; render(); });
    if (state.modal?.type === "reader") {
      $$("[data-r-mode]").forEach((el) => el.addEventListener("click", () => { state.modal.mode = el.dataset.rMode; render(); }));
      $("#m-trans")?.addEventListener("click", async () => {
        const m = state.modal;
        if (m.zh) { m.mode = m.mode === "原文" ? "双语对照" : m.mode === "双语对照" ? "中文" : "原文"; render(); return; }
        m.busy = true; m.status = "正在调用 Google 翻译…"; render();
        try { m.zh = await API.translateFullText(m.doc, (msg) => { if (state.modal === m) { m.status = msg; render(); } }); m.mode = "双语对照"; m.status = ""; }
        catch (e) { m.status = e.message; }
        finally { m.busy = false; render(); }
      });
      $("#m-save-sel")?.addEventListener("click", () => {
        const sel = String(window.getSelection?.() || "").trim();
        if (!sel) return showToast("请先选中一段原文或译文");
        const p = state.modal.paper;
        state.modal = { type: "snippet", paper: p, text: sel, title: sel.slice(0, 38), group: "文献", tags: `${p.badge} · 知识点摘录`, zh: "", busy: false };
        render();
      });
      $("#m-save-full")?.addEventListener("click", () => {
        const m = state.modal;
        const body = m.doc.sections.map((s) => (s.heading ? `## ${s.heading}\n` : "") + s.paragraphs.join("\n\n")).join("\n\n");
        const zhBody = m.zh ? m.zh.sections.map((s) => (s.heading ? `## ${s.heading}\n` : "") + s.paragraphs.join("\n\n")).join("\n\n") : "";
        state.desk.records.unshift({ id: uid(), owner: "", kind: "资料", title: m.paper.title, group: "文献", date: today(), source: m.paper.htmlUrl, tags: `${m.paper.badge} · Europe PMC`, notes: m.mode === "中文" && zhBody ? zhBody : (m.mode === "双语对照" && zhBody ? `${body}\n\n--- 中文译文 ---\n\n${zhBody}` : body) });
        saveDesk(); showToast("全文已收藏到知识库");
      });
    }
    if (state.modal?.type === "snippet") {
      $("#sn-trans")?.addEventListener("click", async () => {
        const m = state.modal;
        m.title = $("#sn-title").value; m.group = $("#sn-group").value; m.tags = $("#sn-tags").value;
        m.busy = true; render();
        try { m.zh = await API.translateLong(m.text); } catch (e) { showToast(e.message); }
        finally { m.busy = false; render(); }
      });
      $("#sn-save")?.addEventListener("click", () => {
        const m = state.modal;
        const notes = `${m.text}${m.zh ? `\n\n【中文译文】\n${m.zh}` : ""}\n\n来源：${m.paper.title}`;
        state.desk.records.unshift({ id: uid(), owner: "", kind: "资料", title: $("#sn-title").value.trim() || m.paper.title.slice(0, 40), group: $("#sn-group").value, date: today(), source: m.paper.htmlUrl, tags: $("#sn-tags").value.trim(), notes });
        saveDesk(); state.modal = null; showToast("知识点已加入知识库"); render();
      });
    }
    if (state.modal?.type === "access") {
      $$("[data-use-access]").forEach((el) => el.addEventListener("click", () => { state.modal = null; render(); const inp = document.getElementById("pf-access"); if (inp) inp.value = el.dataset.useAccess; }));
      $$("[data-lit-q]").forEach((el) => el.addEventListener("click", () => { state.modal = null; state.online.mode = "医学检索"; root("AI 助手"); doOnlineSearch(el.dataset.litQ); }));
    }
    if (state.modal?.type === "drug") {
      $$("[data-dm-tab]").forEach((el) => el.addEventListener("click", () => { state.modal.tab = el.dataset.dmTab; state.modal.status = ""; render(); }));
      $("#dm-local-q")?.addEventListener("input", (e) => { state.modal.query = e.target.value; renderKeepFocus("dm-local-q", e.target.selectionStart); });
      $$("[data-use-drug]").forEach((el) => el.addEventListener("click", () => {
        const d = D.commonDrugs.find((x) => x.name === el.dataset.useDrug);
        state.modal = null; render();
        if (d) { const t = document.getElementById("rf-title"), g = document.getElementById("rf-med-group"), n = document.getElementById("rf-notes"); if (t) t.value = d.name; if (g) g.value = d.group; if (n) n.value = d.presetNotes; }
      }));
      $$("[data-fda-q]").forEach((el) => el.addEventListener("click", async () => {
        state.modal.tab = "openFDA"; state.modal.fdaQuery = el.dataset.fdaQ; state.modal.busy = true; state.modal.status = "检索中…"; render();
        try { const ls = await API.searchDrugLabels(el.dataset.fdaQ); state.modal.labels = ls; state.modal.status = ls.length ? `找到 ${ls.length} 份说明书` : "未找到匹配的 FDA 说明书"; }
        catch (e) { state.modal.status = e.message; }
        finally { state.modal.busy = false; render(); }
      }));
      $("#btn-fda-go")?.addEventListener("click", async () => {
        const q = $("#dm-fda-q").value.trim();
        state.modal.fdaQuery = q; state.modal.busy = true; state.modal.status = "检索中…"; render();
        try { const ls = await API.searchDrugLabels(q); state.modal.labels = ls; state.modal.status = ls.length ? `找到 ${ls.length} 份说明书` : "未找到匹配的 FDA 说明书"; }
        catch (e) { state.modal.status = e.message; }
        finally { state.modal.busy = false; render(); }
      });
      $$("[data-use-fda]").forEach((el) => el.addEventListener("click", () => {
        const tVal = el.dataset.useFda; state.modal = null; render();
        const t = document.getElementById("rf-title"); if (t) t.value = tVal;
      }));
    }
    if (state.modal?.type === "print") {
      $$("[data-pr-tpl]").forEach((el) => el.addEventListener("click", () => { state.modal.tpl = el.dataset.prTpl; render(); }));
      $("#pr-large")?.addEventListener("click", () => { state.modal.large = !state.modal.large; render(); });
      $("#pr-go")?.addEventListener("click", () => window.print());
    }
    if (state.modal?.type === "recheck") {
      $$("[data-rc-idx]").forEach((el) => el.addEventListener("change", (e) => { state.modal.items[Number(el.dataset.rcIdx)].checked = e.target.checked; }));
      const finish = (addExtras) => {
        const m = state.modal;
        state.desk.records.unshift(m.rec);
        if (addExtras) m.items.filter((x) => x.checked).forEach((x) => {
          state.desk.records.unshift({ id: uid(), owner: m.rec.owner, kind: "复查", title: x.title, date: addDays(x.days), done: false, notes: `由用药「${m.medTitle}」自动建议：${x.reason}` });
        });
        saveDesk(); state.modal = null;
        showToast(addExtras ? "已保存并添加复查计划" : "已保存用药");
        state.stack = [{ page: "患者" }, { page: "患者详情", pid: m.rec.owner }];
        render();
      };
      $("#rc-skip")?.addEventListener("click", () => finish(false));
      $("#rc-save")?.addEventListener("click", () => finish(true));
    }
  }

  function renderKeepFocus(id, pos) {
    render();
    const el = document.getElementById(id);
    if (el) { el.focus(); try { el.setSelectionRange(pos, pos); } catch (_) {} }
  }

  render();
})();
