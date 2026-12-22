window.SH_API = (function () {
  function cleanMarkup(text) {
    if (!text) return "";
    return text.replace(/<[^>]+>/g, " ").replace(/&lt;/g, "<").replace(/&gt;/g, ">")
      .replace(/&amp;/g, "&").replace(/&quot;/g, '"').replace(/&#39;/g, "'")
      .replace(/\s+/g, " ").trim();
  }

  async function searchPapers(query, openAccessOnly) {
    const q = (query || "").trim();
    if (!q) throw new Error("请填写检索词");
    const fullQuery = openAccessOnly ? `(${q}) AND OPEN_ACCESS:y` : q;
    const url = `https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=${encodeURIComponent(fullQuery)}&format=json&pageSize=8&resultType=core`;
    const res = await fetch(url);
    if (!res.ok) throw new Error(`Europe PMC 请求失败 (HTTP ${res.status})`);
    const data = await res.json();
    const items = (data.resultList && data.resultList.result) || [];
    return items.map((item) => {
      const title = cleanMarkup(item.title);
      if (!title) return null;
      const ji = item.journalInfo || {};
      const journal = (ji.journal && ji.journal.title) || item.source || "";
      const date = ji.dateOfPublication || item.firstPublicationDate || item.pubYear || "";
      const urls = (item.fullTextUrlList && item.fullTextUrlList.fullTextUrl) || [];
      const oa = urls.filter((u) => String(u.availabilityCode || "").toUpperCase() === "OA");
      const pick = (style) => (oa.concat(urls).find((u) => String(u.documentStyle || "").toLowerCase() === style) || {}).url || "";
      const pmcid = item.pmcid || "";
      const pmid = item.pmid || "";
      const openAccess = String(item.isOpenAccess || "").toUpperCase() === "Y";
      const inEpmc = String(item.inEPMC || "").toUpperCase() === "Y";
      return {
        id: item.id || "",
        source: item.source || "",
        title,
        authors: item.authorString || "",
        journal: cleanMarkup(journal),
        date,
        abstractText: cleanMarkup(item.abstractText || ""),
        pmid,
        pmcid,
        doi: item.doi || "",
        canReadFullText: /^PMC\d+$/.test(pmcid) && (openAccess || inEpmc),
        badge: pmcid || (pmid ? `PMID ${pmid}` : `${item.source || ""} ${item.id || ""}`).trim(),
        htmlUrl: pick("html") || (pmcid ? `https://europepmc.org/articles/${pmcid}` : (pmid ? `https://europepmc.org/article/MED/${pmid}` : (item.doi ? `https://doi.org/${item.doi}` : "https://europepmc.org/"))),
        pdfUrl: pick("pdf")
      };
    }).filter(Boolean);
  }

  function parseFullTextXml(xml) {
    const parser = new DOMParser();
    const doc = parser.parseFromString(xml, "application/xml");
    if (doc.querySelector("parsererror")) throw new Error("全文 XML 解析失败");
    const titleEl = doc.querySelector("article-meta > title-group > article-title");
    const articleTitle = titleEl ? cleanMarkup(titleEl.textContent) : "";
    const sections = [];
    const skipSelector = "ref-list, table-wrap, fig, fn-group, ack, glossary";

    function extractParagraphs(container) {
      return Array.from(container.querySelectorAll(":scope > p"))
        .map((p) => cleanMarkup(p.textContent))
        .filter(Boolean);
    }

    doc.querySelectorAll("article-meta > abstract").forEach((abs) => {
      const topParas = extractParagraphs(abs);
      if (topParas.length) sections.push({ heading: "Abstract", paragraphs: topParas });
      abs.querySelectorAll(":scope > sec").forEach((s) => {
        const h = s.querySelector(":scope > title");
        const ps = extractParagraphs(s);
        if (ps.length) sections.push({ heading: h ? `Abstract · ${cleanMarkup(h.textContent)}` : "Abstract", paragraphs: ps });
      });
    });

    const body = doc.querySelector("body");
    if (body) {
      const walk = (node) => {
        Array.from(node.children).forEach((el) => {
          if (el.matches(skipSelector)) return;
          if (el.tagName.toLowerCase() === "sec") {
            const h = el.querySelector(":scope > title");
            const ps = extractParagraphs(el);
            if (ps.length) sections.push({ heading: h ? cleanMarkup(h.textContent) : "", paragraphs: ps });
            walk(el);
          } else if (el.tagName.toLowerCase() === "p" && node === body) {
            const t = cleanMarkup(el.textContent);
            if (t) sections.push({ heading: "", paragraphs: [t] });
          }
        });
      };
      walk(body);
    }
    if (!sections.length) throw new Error("未解析出开放全文正文，请打开网页或 PDF");
    return { title: articleTitle, sections };
  }

  async function fetchFullText(pmcid) {
    if (!/^PMC\d+$/i.test(pmcid)) throw new Error("该文献暂无有效 PMC 编号");
    const url = `https://www.ebi.ac.uk/europepmc/webservices/rest/${pmcid.toUpperCase()}/fullTextXML`;
    const res = await fetch(url);
    if (!res.ok) throw new Error(`拉取全文失败 (HTTP ${res.status})`);
    return parseFullTextXml(await res.text());
  }

  async function searchDrugLabels(query) {
    const clean = (query || "").trim().replace(/"/g, "");
    if (!clean) throw new Error("请输入英文药名");
    const term = encodeURIComponent(clean);
    const url = `https://api.fda.gov/drug/label.json?search=openfda.generic_name:%22${term}%22+OR+openfda.brand_name:%22${term}%22&limit=6`;
    const res = await fetch(url);
    if (res.status === 404) return [];
    if (!res.ok) throw new Error(`openFDA 请求失败 (HTTP ${res.status})`);
    const data = await res.json();
    const join = (v) => Array.isArray(v) ? v.filter(Boolean).join("\n") : "";
    return (data.results || []).map((item) => {
      const fda = item.openfda || {};
      const brand = join(fda.brand_name).replace(/\n/g, ", ");
      const generic = join(fda.generic_name).replace(/\n/g, ", ");
      if (!brand && !generic) return null;
      return {
        id: item.id || brand || generic,
        title: [brand, generic].filter(Boolean).filter((v, i, a) => a.indexOf(v) === i).join(" · "),
        route: join(fda.route).replace(/\n/g, ", "),
        indications: join(item.indications_and_usage),
        dosage: join(item.dosage_and_administration),
        warnings: join(item.warnings_and_cautions) || join(item.warnings),
        contraindications: join(item.contraindications),
        adverseReactions: join(item.adverse_reactions),
        interactions: join(item.drug_interactions)
      };
    }).filter(Boolean);
  }

  async function googleTranslate(text) {
    const clean = (text || "").trim();
    if (!clean) return "";
    const url = `https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=zh-CN&dt=t&q=${encodeURIComponent(clean.slice(0, 1800))}`;
    const res = await fetch(url);
    if (!res.ok) throw new Error(`Google 翻译不可用 (HTTP ${res.status})`);
    const data = await res.json();
    if (!Array.isArray(data) || !Array.isArray(data[0])) throw new Error("翻译返回格式异常");
    return data[0].map((s) => (s && s[0]) || "").join("").trim();
  }

  async function translateLong(text) {
    const paras = String(text || "").trim().split(/\n{2,}/);
    const chunks = [];
    let cur = "";
    for (const p of paras) {
      if (cur && cur.length + p.length + 2 > 1400) {
        chunks.push(cur);
        cur = "";
      }
      cur = cur ? `${cur}\n\n${p}` : p;
    }
    if (cur) chunks.push(cur);
    const out = [];
    for (const c of chunks) out.push(await googleTranslate(c));
    return out.join("\n\n");
  }

  async function translateTitles(entries) {
    if (!entries.length) return {};
    const map = {};
    const joined = entries.map((e) => e.title.replace(/\n/g, " ").trim()).join("\n");
    const zh = await googleTranslate(joined);
    const lines = zh.split("\n").map((s) => s.trim()).filter(Boolean);
    if (lines.length === entries.length) {
      entries.forEach((e, i) => { map[e.htmlUrl] = lines[i]; });
      return map;
    }
    for (const e of entries) map[e.htmlUrl] = await googleTranslate(e.title);
    return map;
  }

  async function translateFullText(doc, onProgress) {
    const titleZh = doc.title ? await (async () => { if (onProgress) onProgress("正在翻译标题…"); return googleTranslate(doc.title); })() : "";
    const sections = [];
    for (let i = 0; i < doc.sections.length; i++) {
      const s = doc.sections[i];
      if (onProgress) onProgress(`正在翻译章节 ${i + 1} / ${doc.sections.length}`);
      const hZh = s.heading ? await googleTranslate(s.heading) : "";
      const pJoined = s.paragraphs.join("\n\n");
      const pZh = pJoined ? (await translateLong(pJoined)).split(/\n\s*\n/).map((x) => x.trim()).filter(Boolean) : [];
      sections.push({ heading: hZh, paragraphs: pZh });
    }
    return { title: titleZh, sections };
  }

  async function askAI(cfg, question) {
    if (!cfg || !cfg.base || !cfg.key || !cfg.model) throw new Error("请先在设置中配置 AI 接口");
    const base = cfg.base.trim().replace(/\/+$/, "");
    const sys = "仅用于公开医学知识学习。用中文解释概念、机制和证据局限。不得提供个体化诊疗、处方或剂量。不要编造文献或声称已联网查证。";
    const headers = { "Content-Type": "application/json" };
    let url = base, body = {};
    if (cfg.protocol === "Gemini 原生") {
      headers["x-goog-api-key"] = cfg.key;
      url = `${base}/models/${cfg.model}:generateContent`;
      body = { system_instruction: { parts: [{ text: sys }] }, contents: [{ parts: [{ text: question }] }] };
    } else if (cfg.protocol === "Claude 原生") {
      headers["x-api-key"] = cfg.key;
      headers["anthropic-version"] = "2023-06-01";
      url = `${base}/messages`;
      body = { model: cfg.model, max_tokens: 2048, system: sys, messages: [{ role: "user", content: question }] };
    } else {
      headers["Authorization"] = `Bearer ${cfg.key}`;
      url = `${base}/chat/completions`;
      body = { model: cfg.model, messages: [{ role: "system", content: sys }, { role: "user", content: question }] };
    }
    const res = await fetch(url, { method: "POST", headers, body: JSON.stringify(body) });
    if (!res.ok) throw new Error(`HTTP ${res.status} · 请检查接口地址、密钥或 CORS 设置`);
    const data = await res.json();
    let ans = "";
    if (cfg.protocol === "Gemini 原生") ans = (data.candidates?.[0]?.content?.parts || []).map((p) => p.text || "").join("\n");
    else if (cfg.protocol === "Claude 原生") ans = (data.content || []).filter((c) => c.type === "text").map((c) => c.text || "").join("\n");
    else ans = data.choices?.[0]?.message?.content || "";
    if (!ans.trim()) throw new Error("未收到有效文本回复");
    return ans.trim();
  }

  return { searchPapers, fetchFullText, searchDrugLabels, googleTranslate, translateLong, translateTitles, translateFullText, askAI };
})();
