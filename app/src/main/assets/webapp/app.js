(() => {
  "use strict";

  const bridge = window.StudyBridge || null;
  let files = [];
  let activePath = null;
  let activeContent = "";
  let currentMode = "reader";
  let fontSize = 16;

  // Quiz state
  let quizQuestions = [];
  let quizIndex = 0;
  let quizScore = 0;
  let quizMissed = [];
  let quizAnswered = false;

  // Mind map state
  let mmRoot = null;
  let mmScale = 0.9;
  let mmPanX = 36;
  let mmPanY = 40;
  let isPanning = false;
  let panStartX = 0;
  let panStartY = 0;
  const branchPalette = ["#22d3ee", "#34d399", "#fb923c", "#c084fc", "#fb7185", "#facc15"];

  // === Bridge Helpers ===
  function listWorkspaceFiles() {
    if (!bridge) {
      return [];
    }
    try {
      return JSON.parse(bridge.listFiles() || "[]");
    } catch {
      return [];
    }
  }

  function readWorkspaceFile(path) {
    if (!bridge) return "";
    try {
      const res = JSON.parse(bridge.readFile(path));
      return res.ok ? res.content : "";
    } catch {
      return "";
    }
  }

  function escapeHtml(str) {
    return String(str)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function safeUrl(url) {
    const trimmed = String(url || "").trim();
    if (/^https?:\/\//i.test(trimmed)) return trimmed;
    return "#";
  }

  // === Refresh & File Ribbon ===
  function refreshFiles() {
    files = listWorkspaceFiles();
    renderFileChips();
    renderQuizFileList();

    if (!activePath || !files.some(f => f.path === activePath)) {
      const preferred = files.find(f => f.ext === "md") || files[0];
      activePath = preferred ? preferred.path : null;
    }

    if (activePath) {
      selectFile(activePath);
    } else {
      document.getElementById("readerMeta").textContent = "";
      document.getElementById("readerContent").innerHTML =
        `<div class="empty-state"><h3>No study files yet</h3><p>Connect an MCP client or add Markdown/HTML files inside your StudyMCP folder.</p></div>`;
      document.getElementById("htmlPreview").classList.add("hidden");
    }
  }

  function renderFileChips() {
    const container = document.getElementById("fileChips");
    container.innerHTML = "";
    for (const f of files) {
      const btn = document.createElement("button");
      btn.className = "file-chip" + (f.path === activePath ? " active" : "");
      btn.innerHTML = `<span>${escapeHtml(f.name)}</span><span class="chip-ext">${escapeHtml(f.ext)}</span>`;
      btn.onclick = () => selectFile(f.path);
      container.appendChild(btn);
    }
  }

  function selectFile(path) {
    activePath = path;
    activeContent = readWorkspaceFile(path);
    renderFileChips();
    renderReader();
    if (currentMode === "mindmap") renderMindMap();
  }

  // === Mode Switching ===
  document.querySelectorAll(".mode-tab").forEach(tab => {
    tab.onclick = () => {
      currentMode = tab.dataset.mode;
      document.querySelectorAll(".mode-tab").forEach(t => t.classList.toggle("active", t === tab));
      document.querySelectorAll(".mode-panel").forEach(p => p.classList.toggle("active", p.id === `mode-${currentMode}`));
      if (currentMode === "mindmap") renderMindMap();
      if (currentMode === "quiz") renderQuizFileList();
    };
  });

  document.getElementById("refreshBtn").onclick = refreshFiles;

  // === Themes & Font Controls ===
  document.querySelectorAll(".theme-dot").forEach(dot => {
    dot.onclick = () => {
      const theme = dot.dataset.theme;
      document.documentElement.setAttribute("data-theme", theme);
      document.querySelectorAll(".theme-dot").forEach(d => d.classList.toggle("active", d === dot));
      try { localStorage.setItem("studymcp_theme", theme); } catch {}
    };
  });

  try {
    const savedTheme = localStorage.getItem("studymcp_theme");
    if (savedTheme) {
      document.documentElement.setAttribute("data-theme", savedTheme);
      document.querySelectorAll(".theme-dot").forEach(d => d.classList.toggle("active", d.dataset.theme === savedTheme));
    }
  } catch {}

  document.getElementById("fontDown").onclick = () => {
    fontSize = Math.max(12, fontSize - 1);
    document.getElementById("readerContent").style.fontSize = `${fontSize}px`;
  };
  document.getElementById("fontUp").onclick = () => {
    fontSize = Math.min(26, fontSize + 1);
    document.getElementById("readerContent").style.fontSize = `${fontSize}px`;
  };

  // === Markdown + Mermaid Renderer ===
  function renderReader() {
    const meta = document.getElementById("readerMeta");
    const mdEl = document.getElementById("readerContent");
    const iframe = document.getElementById("htmlPreview");
    const file = files.find(f => f.path === activePath);
    if (!file) return;

    meta.textContent = `${file.path} • ${file.sizeLabel} • Updated ${file.modified}`;

    if (file.ext === "html" || file.ext === "htm") {
      mdEl.classList.add("hidden");
      iframe.classList.remove("hidden");
      iframe.srcdoc = activeContent;
    } else {
      iframe.classList.add("hidden");
      mdEl.classList.remove("hidden");
      mdEl.style.fontSize = `${fontSize}px`;
      mdEl.innerHTML = renderMarkdown(activeContent);
      mdEl.querySelectorAll(".copy-code-btn").forEach(btn => {
        btn.onclick = () => {
          const code = btn.closest(".code-wrap").querySelector("code").textContent;
          navigator.clipboard?.writeText(code);
          btn.textContent = "Copied!";
          setTimeout(() => (btn.textContent = "Copy"), 1200);
        };
      });
    }
  }

  function formatInline(raw) {
    let s = escapeHtml(raw);
    s = s.replace(/`([^`]+)`/g, (_, c) => `<code>${c}</code>`);
    s = s.replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>");
    s = s.replace(/\*([^*]+)\*/g, "<em>$1</em>");
    s = s.replace(/~~([^~]+)~~/g, "<del>$1</del>");
    s = s.replace(/\[([^\]]+)\]\(([^)]+)\)/g, (_, label, url) =>
      `<a href="${safeUrl(url)}" target="_blank" rel="noopener">${label}</a>`
    );
    return s;
  }

  function renderMarkdown(md) {
    const lines = String(md || "").replace(/\r\n/g, "\n").split("\n");
    let out = [];
    let i = 0;

    while (i < lines.length) {
      const line = lines[i];

      // Fenced code / mermaid block
      if (line.trim().startsWith("```")) {
        const lang = line.trim().slice(3).trim().toLowerCase();
        const codeLines = [];
        i++;
        while (i < lines.length && !lines[i].trim().startsWith("```")) {
          codeLines.push(lines[i]);
          i++;
        }
        i++;
        const rawCode = codeLines.join("\n");
        if (lang === "mermaid") {
          out.push(renderMermaidCard(rawCode));
        } else {
          out.push(
            `<div class="code-wrap"><div class="code-bar"><span>${escapeHtml(lang || "code")}</span><button class="mini-btn copy-code-btn">Copy</button></div><pre><code>${escapeHtml(rawCode)}</code></pre></div>`
          );
        }
        continue;
      }

      // Headings
      const hMatch = line.match(/^(#{1,4})\s+(.*)$/);
      if (hMatch) {
        const lvl = hMatch[1].length;
        out.push(`<h${lvl}>${formatInline(hMatch[2])}</h${lvl}>`);
        i++;
        continue;
      }

      // Horizontal rule
      if (/^---+$/.test(line.trim())) {
        out.push("<hr />");
        i++;
        continue;
      }

      // Blockquote
      if (line.trim().startsWith(">")) {
        const qLines = [];
        while (i < lines.length && lines[i].trim().startsWith(">")) {
          qLines.push(formatInline(lines[i].trim().replace(/^>\s?/, "")));
          i++;
        }
        out.push(`<blockquote>${qLines.join("<br />")}</blockquote>`);
        continue;
      }

      // Table
      if (line.includes("|") && i + 1 < lines.length && /^\s*\|?[\s:-]+\|[\s|:-]+\s*$/.test(lines[i + 1])) {
        const headers = line.split("|").map(c => c.trim()).filter((_, idx, arr) => !(idx === 0 && !line.trim().startsWith("|") === false) && true);
        const cleanRow = r => r.trim().replace(/^\|/, "").replace(/\|$/, "").split("|").map(c => c.trim());
        const ths = cleanRow(line).map(c => `<th>${formatInline(c)}</th>`).join("");
        i += 2;
        const rows = [];
        while (i < lines.length && lines[i].includes("|") && lines[i].trim() !== "") {
          const tds = cleanRow(lines[i]).map(c => `<td>${formatInline(c)}</td>`).join("");
          rows.push(`<tr>${tds}</tr>`);
          i++;
        }
        out.push(`<table><thead><tr>${ths}</tr></thead><tbody>${rows.join("")}</tbody></table>`);
        continue;
      }

      // Lists (including task lists)
      if (/^\s*[-*]\s+/.test(line)) {
        const items = [];
        while (i < lines.length && /^\s*[-*]\s+/.test(lines[i])) {
          const rawItem = lines[i].replace(/^\s*[-*]\s+/, "");
          if (/^\[x\]\s+/i.test(rawItem)) {
            items.push(`<li class="task-item">☑ ${formatInline(rawItem.replace(/^\[x\]\s+/i, ""))}</li>`);
          } else if (/^\[\s\]\s+/.test(rawItem)) {
            items.push(`<li class="task-item">☐ ${formatInline(rawItem.replace(/^\[\s\]\s+/, ""))}</li>`);
          } else {
            items.push(`<li>${formatInline(rawItem)}</li>`);
          }
          i++;
        }
        out.push(`<ul>${items.join("")}</ul>`);
        continue;
      }

      if (line.trim() === "") {
        i++;
        continue;
      }

      // Paragraph
      out.push(`<p>${formatInline(line)}</p>`);
      i++;
    }

    return out.join("\n");
  }

  // Offline-capable SVG Mermaid Diagram Renderer (flowcharts, mindmaps, sequence diagrams)
  function renderMermaidCard(src) {
    const clean = src.trim();
    const firstLine = clean.split("\n")[0].trim().toLowerCase();
    let svg = "";
    if (firstLine.startsWith("flowchart") || firstLine.startsWith("graph")) {
      svg = renderFlowchartSvg(clean);
    } else if (firstLine.startsWith("mindmap")) {
      svg = renderSimpleMindmapSvg(clean);
    } else {
      svg = `<pre style="margin:0;white-space:pre-wrap;color:var(--text);font-size:0.82rem;">${escapeHtml(clean)}</pre>`;
    }
    return `<div class="mermaid-card"><div class="mermaid-label">Mermaid Diagram</div>${svg}</div>`;
  }

  function renderFlowchartSvg(src) {
    const lines = src.split("\n").slice(1);
    const nodes = new Map();
    const edges = [];

    function parseNode(tok) {
      const t = tok.trim();
      const m = t.match(/^([A-Za-z0-9_]+)\s*[\[\(\{]([^\]\)\}]+)[\]\)\}]$/);
      if (m) {
        nodes.set(m[1], m[2].trim());
        return m[1];
      }
      const id = t.replace(/[^A-Za-z0-9_]/g, "");
      if (id && !nodes.has(id)) nodes.set(id, id);
      return id;
    }

    for (const raw of lines) {
      const line = raw.trim();
      if (!line || line.startsWith("%%")) continue;
      const arrow = line.match(/(.+?)\s*(?:-->|==>|-.->|---)\s*(?:\|([^|]*)\|)?\s*(.+)/);
      if (arrow) {
        const from = parseNode(arrow[1]);
        const to = parseNode(arrow[3]);
        if (from && to) edges.push({ from, to, label: arrow[2] || "" });
      }
    }

    const nodeList = Array.from(nodes.entries());
    if (!nodeList.length) return `<pre>${escapeHtml(src)}</pre>`;

    const boxW = 148;
    const boxH = 44;
    const gapX = 34;
    const gapY = 30;
    const cols = Math.min(3, Math.max(2, nodeList.length));
    const rows = Math.ceil(nodeList.length / cols);
    const width = cols * boxW + (cols - 1) * gapX + 24;
    const height = rows * boxH + (rows - 1) * gapY + 24;

    const pos = {};
    nodeList.forEach(([id], idx) => {
      const col = idx % cols;
      const row = Math.floor(idx / cols);
      pos[id] = { x: 12 + col * (boxW + gapX), y: 12 + row * (boxH + gapY) };
    });

    const edgeSvg = edges.map(e => {
      const a = pos[e.from];
      const b = pos[e.to];
      if (!a || !b) return "";
      const x1 = a.x + boxW / 2;
      const y1 = a.y + boxH / 2;
      const x2 = b.x + boxW / 2;
      const y2 = b.y + boxH / 2;
      return `<line x1="${x1}" y1="${y1}" x2="${x2}" y2="${y2}" stroke="#38bdf8" stroke-width="2" marker-end="url(#mmArrow)" opacity="0.85" />`;
    }).join("");

    const nodeSvg = nodeList.map(([id, label], idx) => {
      const p = pos[id];
      const stroke = branchPalette[idx % branchPalette.length];
      const text = label.length > 20 ? label.slice(0, 19) + "…" : label;
      return `<g>
        <rect x="${p.x}" y="${p.y}" width="${boxW}" height="${boxH}" rx="10" fill="#131e33" stroke="${stroke}" stroke-width="1.8" />
        <text x="${p.x + boxW / 2}" y="${p.y + boxH / 2 + 4}" text-anchor="middle" fill="#e2e8f0" font-size="11.5" font-weight="600">${escapeHtml(text)}</text>
      </g>`;
    }).join("");

    return `<svg viewBox="0 0 ${width} ${height}" width="100%" style="max-width:${width}px;display:block;margin:auto;">
      <defs><marker id="mmArrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
        <path d="M 0 0 L 10 5 L 0 10 z" fill="#38bdf8" />
      </marker></defs>
      ${edgeSvg}${nodeSvg}
    </svg>`;
  }

  function renderSimpleMindmapSvg(src) {
    const items = src.split("\n").slice(1).filter(l => l.trim());
    return `<div style="padding:4px 8px;">${items.map(l => {
      const indent = l.search(/\S/);
      return `<div style="padding:3px 0 3px ${Math.min(indent * 10, 60)}px;color:var(--text);font-size:0.84rem;">• ${escapeHtml(l.trim().replace(/[()[\]]/g, ""))}</div>`;
    }).join("")}</div>`;
  }

  // === MCQ PARSER & RUNNER ===
  function parseMcqsFromContent(content, fileName, ext) {
    const questions = [];
    if (ext === "json") {
      try {
        const parsed = JSON.parse(content);
        const list = Array.isArray(parsed) ? parsed : (parsed.questions || []);
        list.forEach(item => {
          if (!item || !item.question || !Array.isArray(item.options)) return;
          let ansIdx = 0;
          if (typeof item.answer === "number") ansIdx = item.answer;
          else if (typeof item.answer === "string") {
            const letter = item.answer.trim().toUpperCase();
            const code = letter.charCodeAt(0) - 65;
            ansIdx = code >= 0 && code < item.options.length ? code : item.options.findIndex(o => String(o).toLowerCase() === item.answer.toLowerCase());
          }
          if (ansIdx >= 0) {
            questions.push({
              source: fileName,
              question: String(item.question),
              options: item.options.map(String),
              answerIndex: ansIdx,
              explanation: String(item.explanation || ""),
            });
          }
        });
      } catch {}
      return questions;
    }

    // Markdown MCQ Parser
    const lines = String(content || "").replace(/\r\n/g, "\n").split("\n");
    let current = null;

    function flush() {
      if (current && current.options.length >= 2 && current.answerIndex >= 0) {
        questions.push(current);
      }
      current = null;
    }

    for (const raw of lines) {
      const line = raw.trim();
      if (!line) continue;

      const qStart = line.match(/^(?:Q\d+[.:)]|#{2,3}\s*(?:Question\s*\d+[.:)]?|\d+[.)])|\d+[.)])\s+(.+)/i);
      if (qStart && !/^[A-D][.)]\s+/i.test(line)) {
        flush();
        current = {
          source: fileName,
          question: qStart[1].trim(),
          options: [],
          answerIndex: -1,
          explanation: "",
        };
        continue;
      }

      if (!current) continue;

      const optMatch = line.match(/^(?:[-*]\s*)?([A-F])[.)]\s+(.+)/i);
      if (optMatch) {
        current.options.push(optMatch[2].trim());
        continue;
      }

      const ansMatch = line.match(/^(?:\*\*)?(?:Answer|Ans|Correct)(?:\*\*)?\s*:\s*\(?([A-F])\)?/i);
      if (ansMatch) {
        current.answerIndex = ansMatch[1].toUpperCase().charCodeAt(0) - 65;
        continue;
      }

      const expMatch = line.match(/^(?:\*\*)?(?:Explanation|Note|Reason)(?:\*\*)?\s*:\s*(.+)/i);
      if (expMatch) {
        current.explanation = expMatch[1].trim();
      }
    }
    flush();
    return questions;
  }

  function renderQuizFileList() {
    const container = document.getElementById("quizFileList");
    container.innerHTML = "";
    const candidates = files.filter(f => f.ext === "md" || f.ext === "markdown" || f.ext === "json" || f.ext === "txt");
    let totalFiles = 0;

    candidates.forEach(f => {
      const content = readWorkspaceFile(f.path);
      const count = parseMcqsFromContent(content, f.name, f.ext).length;
      if (count === 0) return;
      totalFiles++;

      const label = document.createElement("label");
      label.className = "quiz-file-item";
      label.innerHTML = `
        <input type="checkbox" class="quiz-file-check" value="${escapeHtml(f.path)}" checked />
        <span>${escapeHtml(f.name)}</span>
        <span class="q-meta">${count} Qs</span>
      `;
      label.querySelector("input").onchange = updateQuizSelectionCount;
      container.appendChild(label);
    });

    if (totalFiles === 0) {
      container.innerHTML = `<div class="empty-state">No MCQ questions detected yet. Use <code>Q1. ...</code>, <code>- A) ...</code>, <code>Answer: B</code> in any Markdown file.</div>`;
    }
    updateQuizSelectionCount();
  }

  function updateQuizSelectionCount() {
    const checked = document.querySelectorAll(".quiz-file-check:checked").length;
    document.getElementById("detectedCount").textContent = `${checked} file${checked === 1 ? "" : "s"} selected`;
    document.getElementById("startQuizBtn").disabled = checked === 0;
  }

  document.getElementById("startQuizBtn").onclick = () => {
    const selected = Array.from(document.querySelectorAll(".quiz-file-check:checked")).map(i => i.value);
    let pool = [];
    selected.forEach(p => {
      const f = files.find(x => x.path === p);
      if (f) pool = pool.concat(parseMcqsFromContent(readWorkspaceFile(p), f.name, f.ext));
    });
    if (document.getElementById("shuffleToggle").checked) {
      for (let i = pool.length - 1; i > 0; i--) {
        const j = Math.floor(Math.random() * (i + 1));
        [pool[i], pool[j]] = [pool[j], pool[i]];
      }
    }
    if (!pool.length) return;
    startQuizSession(pool);
  };

  function startQuizSession(pool) {
    quizQuestions = pool;
    quizIndex = 0;
    quizScore = 0;
    quizMissed = [];
    document.getElementById("quizSetup").classList.add("hidden");
    document.getElementById("quizSummary").classList.add("hidden");
    document.getElementById("quizRunner").classList.remove("hidden");
    renderCurrentQuestion();
  }

  function renderCurrentQuestion() {
    quizAnswered = false;
    const q = quizQuestions[quizIndex];
    document.getElementById("quizProgressLabel").textContent = `Question ${quizIndex + 1} / ${quizQuestions.length}`;
    document.getElementById("quizScoreBadge").textContent = `Score: ${quizScore}`;
    document.getElementById("quizProgressBar").style.width = `${((quizIndex + 1) / quizQuestions.length) * 100}%`;
    document.getElementById("quizSourceTag").textContent = q.source;
    document.getElementById("quizQuestionText").textContent = q.question;

    const expBox = document.getElementById("quizExplanation");
    expBox.classList.add("hidden");
    expBox.textContent = "";

    const nextBtn = document.getElementById("nextQuestionBtn");
    nextBtn.disabled = true;
    nextBtn.textContent = quizIndex === quizQuestions.length - 1 ? "Finish Quiz" : "Next Question →";

    const stack = document.getElementById("quizOptions");
    stack.innerHTML = "";
    q.options.forEach((optText, idx) => {
      const btn = document.createElement("button");
      btn.className = "opt-btn";
      btn.innerHTML = `<span class="opt-letter">${String.fromCharCode(65 + idx)}</span><span>${escapeHtml(optText)}</span>`;
      btn.onclick = () => selectAnswer(idx);
      stack.appendChild(btn);
    });
  }

  function selectAnswer(chosenIdx) {
    if (quizAnswered) return;
    quizAnswered = true;
    const q = quizQuestions[quizIndex];
    const buttons = document.querySelectorAll("#quizOptions .opt-btn");
    buttons.forEach((b, i) => {
      if (i === q.answerIndex) b.classList.add("correct");
      else if (i === chosenIdx) b.classList.add("wrong");
      b.disabled = true;
    });

    if (chosenIdx === q.answerIndex) {
      quizScore++;
    } else {
      quizMissed.push(q);
    }
    document.getElementById("quizScoreBadge").textContent = `Score: ${quizScore}`;
    if (q.explanation) {
      const exp = document.getElementById("quizExplanation");
      exp.textContent = q.explanation;
      exp.classList.remove("hidden");
    }
    document.getElementById("nextQuestionBtn").disabled = false;
  }

  document.getElementById("nextQuestionBtn").onclick = () => {
    if (quizIndex < quizQuestions.length - 1) {
      quizIndex++;
      renderCurrentQuestion();
    } else {
      showQuizSummary();
    }
  };

  document.getElementById("quitQuizBtn").onclick = () => {
    document.getElementById("quizRunner").classList.add("hidden");
    document.getElementById("quizSetup").classList.remove("hidden");
  };

  function showQuizSummary() {
    document.getElementById("quizRunner").classList.add("hidden");
    document.getElementById("quizSummary").classList.remove("hidden");
    const pct = Math.round((quizScore / quizQuestions.length) * 100);
    const ring = document.getElementById("summaryRing");
    ring.textContent = `${pct}%`;
    ring.style.background = `conic-gradient(var(--accent) ${pct * 3.6}deg, var(--surface-2) 0deg)`;
    document.getElementById("summaryHeadline").textContent = pct >= 80 ? "Excellent Mastery!" : pct >= 50 ? "Solid Progress!" : "Keep Reviewing!";
    document.getElementById("summaryDetail").textContent = `You answered ${quizScore} of ${quizQuestions.length} correctly.`;
    document.getElementById("retryMissedBtn").disabled = quizMissed.length === 0;
  }

  document.getElementById("backToSetupBtn").onclick = () => {
    document.getElementById("quizSummary").classList.add("hidden");
    document.getElementById("quizSetup").classList.remove("hidden");
  };
  document.getElementById("retryMissedBtn").onclick = () => {
    if (quizMissed.length > 0) startQuizSession([...quizMissed]);
  };

  // === INTERACTIVE MIND-MAP VIEWER (NotebookLM Style) ===
  function parseMindMapTree(content, fallbackTitle) {
    const trimmed = String(content || "").trim();
    if (trimmed.startsWith("{")) {
      try {
        const obj = JSON.parse(trimmed);
        return normalizeTree(obj, 0, true);
      } catch {}
    }

    const lines = trimmed.replace(/\r\n/g, "\n").split("\n");
    const root = { label: fallbackTitle.replace(/\.[^.]+$/, ""), children: [], expanded: true, colorIdx: 0, path: "" };
    const stack = [{ depth: 0, node: root }];

    for (const raw of lines) {
      if (!raw.trim() || raw.trim().startsWith("```")) continue;

      const h = raw.match(/^(#{1,4})\s+(.+)/);
      if (h) {
        const depth = h[1].length;
        const label = h[2].replace(/[*_`]/g, "").trim();
        if (depth === 1 && root.children.length === 0) {
          root.label = label;
          continue;
        }
        const node = { label, children: [], expanded: depth <= 2, colorIdx: root.children.length, path: label };
        while (stack.length > 1 && stack[stack.length - 1].depth >= depth) stack.pop();
        stack[stack.length - 1].node.children.push(node);
        stack.push({ depth, node });
        continue;
      }

      const b = raw.match(/^(\s*)[-*]\s+(.+)/);
      if (b) {
        const indentLevel = Math.floor(b[1].length / 2);
        const depth = 4 + indentLevel;
        const label = b[2].replace(/[*_`]/g, "").trim();
        const node = { label, children: [], expanded: indentLevel < 1, colorIdx: stack[1] ? stack[1].node.colorIdx : 0, path: label };
        while (stack.length > 1 && stack[stack.length - 1].depth >= depth) stack.pop();
        stack[stack.length - 1].node.children.push(node);
        stack.push({ depth, node });
      }
    }
    return root;
  }

  function normalizeTree(obj, colorIdx, expanded) {
    return {
      label: String(obj.label || obj.title || obj.name || "Topic"),
      expanded,
      colorIdx,
      children: Array.isArray(obj.children)
        ? obj.children.map((c, i) => normalizeTree(c, colorIdx || i, false))
        : [],
    };
  }

  function renderMindMap() {
    if (!activePath) return;
    document.getElementById("mindmapTitle").textContent = activePath;
    mmRoot = parseMindMapTree(activeContent, activePath);
    mmScale = 0.88;
    mmPanX = 28;
    mmPanY = 28;
    drawMindMap();
  }

  function layoutTree(node, depth = 0, parentPath = "", colorIdx = 0) {
    const xStep = 230;
    const yStep = 56;
    const nodeObj = {
      data: node,
      depth,
      x: depth * xStep,
      y: 0,
      color: branchPalette[colorIdx % branchPalette.length],
      fullPath: parentPath ? `${parentPath} › ${node.label}` : node.label,
      children: [],
    };

    if (!node.expanded || !node.children.length) {
      nodeObj.subtreeH = yStep;
      return nodeObj;
    }

    let totalH = 0;
    node.children.forEach((child, idx) => {
      const cIdx = depth === 0 ? idx : colorIdx;
      const laid = layoutTree(child, depth + 1, nodeObj.fullPath, cIdx);
      nodeObj.children.push(laid);
      totalH += laid.subtreeH;
    });
    nodeObj.subtreeH = Math.max(yStep, totalH);
    return nodeObj;
  }

  function assignY(nodeObj, startY) {
    if (!nodeObj.children.length) {
      nodeObj.y = startY + nodeObj.subtreeH / 2;
      return;
    }
    let cursor = startY;
    nodeObj.children.forEach(c => {
      assignY(c, cursor);
      cursor += c.subtreeH;
    });
    const first = nodeObj.children[0].y;
    const last = nodeObj.children[nodeObj.children.length - 1].y;
    nodeObj.y = (first + last) / 2;
  }

  function drawMindMap() {
    const nodesEl = document.getElementById("mindmapNodes");
    const edgesEl = document.getElementById("mindmapEdges");
    if (!mmRoot) return;
    nodesEl.innerHTML = "";
    edgesEl.innerHTML = "";

    const laid = layoutTree(mmRoot, 0, "", 0);
    assignY(laid, 0);

    const flatNodes = [];
    const flatEdges = [];
    function collect(n) {
      flatNodes.push(n);
      n.children.forEach(c => {
        flatEdges.push({ from: n, to: c });
        collect(c);
      });
    }
    collect(laid);

    const maxX = Math.max(...flatNodes.map(n => n.x)) + 280;
    const maxY = Math.max(...flatNodes.map(n => n.y)) + 120;
    edgesEl.setAttribute("width", maxX);
    edgesEl.setAttribute("height", maxY);

    edgesEl.innerHTML = flatEdges.map(e => {
      const x1 = e.from.x + (e.from.depth === 0 ? 150 : 120);
      const y1 = e.from.y + 18;
      const x2 = e.to.x;
      const y2 = e.to.y + 18;
      const mx = (x1 + x2) / 2;
      return `<path d="M ${x1} ${y1} C ${mx} ${y1}, ${mx} ${y2}, ${x2} ${y2}" fill="none" stroke="${e.to.color}" stroke-width="2.2" opacity="0.72" />`;
    }).join("");

    flatNodes.forEach(n => {
      const el = document.createElement("div");
      el.className = "mm-node" + (n.depth === 0 ? " root" : "");
      el.style.left = `${n.x}px`;
      el.style.top = `${n.y}px`;
      if (n.depth > 0) el.style.borderColor = n.color;
      const label = n.data.label.length > 26 ? n.data.label.slice(0, 25) + "…" : n.data.label;
      el.innerHTML = `<span>${escapeHtml(label)}</span>`;

      if (n.data.children.length > 0) {
        const toggle = document.createElement("span");
        toggle.className = "mm-toggle";
        toggle.textContent = n.data.expanded ? "−" : "+";
        toggle.onclick = ev => {
          ev.stopPropagation();
          n.data.expanded = !n.data.expanded;
          drawMindMap();
        };
        el.appendChild(toggle);
      }

      el.onclick = () => {
        document.getElementById("drawerTitle").textContent = n.data.label;
        document.getElementById("drawerPath").textContent = n.fullPath;
        document.getElementById("drawerNote").textContent =
          n.data.children.length > 0
            ? `${n.data.children.length} subtopic(s). Tap the + / − button on the node to expand or collapse.`
            : "Leaf study concept in your notes.";
        document.getElementById("nodeDetailDrawer").classList.remove("hidden");
      };
      nodesEl.appendChild(el);
    });

    applyMmTransform();
  }

  function applyMmTransform() {
    document.getElementById("mindmapStage").style.transform =
      `translate(${mmPanX}px, ${mmPanY}px) scale(${mmScale})`;
  }

  function setExpandedRecursive(node, val) {
    node.expanded = val;
    node.children.forEach(c => setExpandedRecursive(c, val));
  }

  document.getElementById("mmZoomIn").onclick = () => { mmScale = Math.min(2, mmScale + 0.15); applyMmTransform(); };
  document.getElementById("mmZoomOut").onclick = () => { mmScale = Math.max(0.35, mmScale - 0.15); applyMmTransform(); };
  document.getElementById("mmZoomReset").onclick = () => { mmScale = 0.88; mmPanX = 28; mmPanY = 28; applyMmTransform(); };
  document.getElementById("mmExpandAll").onclick = () => { if (mmRoot) { setExpandedRecursive(mmRoot, true); drawMindMap(); } };
  document.getElementById("drawerClose").onclick = () => document.getElementById("nodeDetailDrawer").classList.add("hidden");

  const viewport = document.getElementById("mindmapViewport");
  viewport.addEventListener("pointerdown", e => {
    if (e.target.closest(".mm-node")) return;
    isPanning = true;
    panStartX = e.clientX - mmPanX;
    panStartY = e.clientY - mmPanY;
  });
  viewport.addEventListener("pointermove", e => {
    if (!isPanning) return;
    mmPanX = e.clientX - panStartX;
    mmPanY = e.clientY - panStartY;
    applyMmTransform();
  });
  window.addEventListener("pointerup", () => { isPanning = false; });

  // Initial boot
  refreshFiles();
})();
