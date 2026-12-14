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
  const backBtn = document.getElementById("backBtn");
  if (backBtn) {
    backBtn.onclick = () => {
      if (bridge && typeof bridge.exitStudyHub === "function") {
        bridge.exitStudyHub();
      }
    };
  }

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

  // === Offline LaTeX Math & Chemistry Renderer ===
  const LATEX_SYMBOLS = {
    alpha: "α", beta: "β", gamma: "γ", delta: "δ", epsilon: "ε", varepsilon: "ε",
    zeta: "ζ", eta: "η", theta: "θ", iota: "ι", kappa: "κ", lambda: "λ",
    mu: "μ", nu: "ν", xi: "ξ", pi: "π", rho: "ρ", sigma: "σ", tau: "τ",
    upsilon: "υ", phi: "φ", varphi: "φ", chi: "χ", psi: "ψ", omega: "ω",
    Gamma: "Γ", Delta: "Δ", Theta: "Θ", Lambda: "Λ", Xi: "Ξ", Pi: "Π",
    Sigma: "Σ", Phi: "Φ", Psi: "Ψ", Omega: "Ω",
    to: "→", rightarrow: "→", leftarrow: "←", leftrightarrow: "↔",
    Rightarrow: "⇒", Leftarrow: "⇐", Leftrightarrow: "⇔",
    rightleftharpoons: "⇌", longrightarrow: "⟶", mapsto: "↦",
    uparrow: "↑", downarrow: "↓",
    pm: "±", mp: "∓", times: "×", cdot: "·", div: "÷", ast: "∗",
    neq: "≠", ne: "≠", leq: "≤", le: "≤", geq: "≥", ge: "≥",
    approx: "≈", equiv: "≡", sim: "∼", propto: "∝", infty: "∞",
    sum: "∑", prod: "∏", int: "∫", iint: "∬", oint: "∮",
    partial: "∂", nabla: "∇", forall: "∀", exists: "∃",
    in: "∈", notin: "∉", subset: "⊂", subseteq: "⊆", cup: "∪", cap: "∩",
    degree: "°", circ: "∘", therefore: "∴", because: "∵",
    dots: "…", cdots: "⋯", ldots: "…", prime: "′",
    quad: " ", qquad: "  ",
  };

  function readBracedArg(str, startIdx) {
    if (startIdx >= str.length) return { content: "", end: startIdx };
    if (str[startIdx] !== "{") {
      if (str[startIdx] === "\\") {
        const m = str.slice(startIdx).match(/^\\[A-Za-z]+/);
        if (m) return { content: m[0], end: startIdx + m[0].length };
      }
      return { content: str[startIdx], end: startIdx + 1 };
    }
    let depth = 0;
    for (let i = startIdx; i < str.length; i++) {
      if (str[i] === "{") depth++;
      else if (str[i] === "}") {
        depth--;
        if (depth === 0) return { content: str.slice(startIdx + 1, i), end: i + 1 };
      }
    }
    return { content: str.slice(startIdx + 1), end: str.length };
  }

  function renderChemFormula(raw) {
    let s = escapeHtml(raw.trim());
    s = s.replace(/->/g, " → ").replace(/<=>/g, " ⇌ ").replace(/<-/g, " ← ");
    s = s.replace(/\^([0-9]*[+-]|[+-])/g, "<sup>$1</sup>");
    s = s.replace(/([A-Za-z\)\]])(\d+)/g, "$1<sub>$2</sub>");
    return `<span class="math-chem">${s}</span>`;
  }

  function renderLatexInner(tex) {
    let i = 0;
    let out = "";
    const src = String(tex || "");

    while (i < src.length) {
      const ch = src[i];

      if (ch === "\\") {
        // Escaped spacing / punctuation
        const next = src[i + 1];
        if (next === "," || next === ";" || next === " " || next === ":") {
          out += next === "," ? " " : " ";
          i += 2;
          continue;
        }
        if (next === "{" || next === "}" || next === "%" || next === "$") {
          out += escapeHtml(next);
          i += 2;
          continue;
        }
        if (next === "\\") {
          out += "<br />";
          i += 2;
          continue;
        }

        const cmdMatch = src.slice(i + 1).match(/^[A-Za-z]+/);
        if (!cmdMatch) {
          out += escapeHtml(ch);
          i++;
          continue;
        }
        const cmd = cmdMatch[0];
        i += 1 + cmd.length;

        if (cmd === "frac" || cmd === "dfrac" || cmd === "tfrac") {
          while (src[i] === " ") i++;
          const num = readBracedArg(src, i);
          i = num.end;
          while (src[i] === " ") i++;
          const den = readBracedArg(src, i);
          i = den.end;
          out += `<span class="math-frac"><span class="math-num">${renderLatexInner(num.content)}</span><span class="math-den">${renderLatexInner(den.content)}</span></span>`;
        } else if (cmd === "sqrt") {
          while (src[i] === " ") i++;
          let rootIdx = "";
          if (src[i] === "[") {
            const closeBracket = src.indexOf("]", i);
            if (closeBracket > i) {
              rootIdx = `<span class="math-root-idx">${renderLatexInner(src.slice(i + 1, closeBracket))}</span>`;
              i = closeBracket + 1;
            }
          }
          const arg = readBracedArg(src, i);
          i = arg.end;
          out += `<span class="math-sqrt">${rootIdx}<span class="math-rad-sym">√</span><span class="math-radicand">${renderLatexInner(arg.content)}</span></span>`;
        } else if (cmd === "text" || cmd === "mathrm" || cmd === "operatorname") {
          while (src[i] === " ") i++;
          const arg = readBracedArg(src, i);
          i = arg.end;
          out += `<span class="math-text">${escapeHtml(arg.content)}</span>`;
        } else if (cmd === "mathbf" || cmd === "textbf" || cmd === "boldsymbol") {
          while (src[i] === " ") i++;
          const arg = readBracedArg(src, i);
          i = arg.end;
          out += `<strong>${renderLatexInner(arg.content)}</strong>`;
        } else if (cmd === "mathit" || cmd === "textit") {
          while (src[i] === " ") i++;
          const arg = readBracedArg(src, i);
          i = arg.end;
          out += `<em>${renderLatexInner(arg.content)}</em>`;
        } else if (cmd === "ce") {
          while (src[i] === " ") i++;
          const arg = readBracedArg(src, i);
          i = arg.end;
          out += renderChemFormula(arg.content);
        } else if (cmd === "left" || cmd === "right") {
          continue;
        } else if (LATEX_SYMBOLS[cmd]) {
          out += `<span class="math-op">${LATEX_SYMBOLS[cmd]}</span>`;
        } else {
          out += escapeHtml(cmd);
        }
        continue;
      }

      if (ch === "^") {
        const arg = readBracedArg(src, i + 1);
        i = arg.end;
        out += `<sup>${renderLatexInner(arg.content)}</sup>`;
        continue;
      }
      if (ch === "_") {
        const arg = readBracedArg(src, i + 1);
        i = arg.end;
        out += `<sub>${renderLatexInner(arg.content)}</sub>`;
        continue;
      }
      if (ch === "{" || ch === "}") {
        i++;
        continue;
      }
      if (ch === "+" || ch === "=" || ch === "<" || ch === ">") {
        out += `<span class="math-op">${escapeHtml(ch)}</span>`;
        i++;
        continue;
      }
      out += escapeHtml(ch);
      i++;
    }
    return out;
  }

  function renderLatexExpr(tex, isDisplay = false) {
    const rendered = renderLatexInner(tex.trim());
    return isDisplay
      ? `<div class="math-display">${rendered}</div>`
      : `<span class="math-inline">${rendered}</span>`;
  }

  function formatInline(raw) {
    // Stash inline code & inline LaTeX before Markdown formatting
    const placeholders = [];
    const stash = html => {
      const token = `\u0000P${placeholders.length}\u0000`;
      placeholders.push(html);
      return token;
    };

    let s = String(raw || "");
    s = s.replace(/`([^`]+)`/g, (_, c) => stash(`<code>${escapeHtml(c)}</code>`));
    s = s.replace(/\$\$([\s\S]+?)\$\$/g, (_, tex) => stash(renderLatexExpr(tex, false)));
    s = s.replace(/\\\(([\s\S]+?)\\\)/g, (_, tex) => stash(renderLatexExpr(tex, false)));
    s = s.replace(/\$([^\n$]+?)\$/g, (m, tex) => {
      if (/^\s|\s$/.test(tex)) return m;
      return stash(renderLatexExpr(tex, false));
    });

    s = escapeHtml(s);
    s = s.replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>");
    s = s.replace(/\*([^*]+)\*/g, "<em>$1</em>");
    s = s.replace(/~~([^~]+)~~/g, "<del>$1</del>");
    s = s.replace(/\[([^\]]+)\]\(([^)]+)\)/g, (_, label, url) =>
      `<a href="${safeUrl(url)}" target="_blank" rel="noopener">${label}</a>`
    );

    return s.replace(/\u0000P(\d+)\u0000/g, (_, idx) => placeholders[Number(idx)] || "");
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

      // Display LaTeX block: $$ ... $$ or \[ ... \]
      const trimmedLine = line.trim();
      if (trimmedLine.startsWith("$$") || trimmedLine.startsWith("\\[")) {
        const closeDelim = trimmedLine.startsWith("$$") ? "$$" : "\\]";
        const single = trimmedLine.length > 4 && trimmedLine.endsWith(closeDelim);
        if (single) {
          out.push(renderLatexExpr(trimmedLine.slice(2, -2), true));
          i++;
          continue;
        }
        const texLines = [trimmedLine.slice(2)];
        i++;
        while (i < lines.length && !lines[i].trim().includes(closeDelim)) {
          texLines.push(lines[i]);
          i++;
        }
        if (i < lines.length) {
          texLines.push(lines[i].trim().replace(closeDelim, ""));
          i++;
        }
        out.push(renderLatexExpr(texLines.join("\n"), true));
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
              hints: Array.isArray(item.hints) ? item.hints.map(String).filter(Boolean) : (item.hint ? [String(item.hint)] : []),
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
          hints: [],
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

      const hintMatch = line.match(/^(?:[-*]\s*)?(?:\*\*)?Hint(?:\s*\d+)?(?:\*\*)?\s*:\s*(.+)/i);
      if (hintMatch) {
        current.hints.push(hintMatch[1].trim());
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
    document.getElementById("quizQuestionText").innerHTML = formatInline(q.question);

    const expBox = document.getElementById("quizExplanation");
    expBox.classList.add("hidden");
    expBox.innerHTML = "";

    // Progressive multi-step hints: click once -> Hint 1, twice -> Hint 2, etc.
    const hintsWrap = document.getElementById("quizHintsWrap");
    const hintsList = document.getElementById("quizHintsList");
    const hintBtn = document.getElementById("revealHintBtn");
    const hints = Array.isArray(q.hints) ? q.hints : [];
    let revealedCount = 0;
    hintsList.innerHTML = "";
    if (hints.length > 0) {
      hintsWrap.classList.remove("hidden");
      hintBtn.disabled = false;
      hintBtn.textContent = `💡 Show Hint (0/${hints.length})`;
      hintBtn.onclick = () => {
        if (revealedCount >= hints.length) return;
        const card = document.createElement("div");
        card.className = "hint-card";
        card.innerHTML = `<strong>Hint ${revealedCount + 1}:</strong> ${formatInline(hints[revealedCount])}`;
        hintsList.appendChild(card);
        revealedCount++;
        if (revealedCount >= hints.length) {
          hintBtn.textContent = `💡 All Hints Shown (${hints.length}/${hints.length})`;
          hintBtn.disabled = true;
        } else {
          hintBtn.textContent = `💡 Next Hint (${revealedCount}/${hints.length})`;
        }
      };
    } else {
      hintsWrap.classList.add("hidden");
      hintBtn.onclick = null;
    }

    const nextBtn = document.getElementById("nextQuestionBtn");
    nextBtn.disabled = true;
    nextBtn.textContent = quizIndex === quizQuestions.length - 1 ? "Finish Quiz" : "Next Question →";

    const stack = document.getElementById("quizOptions");
    stack.innerHTML = "";
    q.options.forEach((optText, idx) => {
      const btn = document.createElement("button");
      btn.className = "opt-btn";
      btn.innerHTML = `<span class="opt-letter">${String.fromCharCode(65 + idx)}</span><span>${formatInline(optText)}</span>`;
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
      exp.innerHTML = formatInline(q.explanation);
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

  // === Mind-Map Note Link Helpers ([[file.md#Heading]], [[file.md:10-25]], [note](file.md)) ===
  function extractNodeLink(rawLabel) {
    let text = String(rawLabel || "");
    let link = null;

    const wiki = text.match(/\[\[([^\]]+)\]\]/);
    if (wiki) {
      link = wiki[1].trim();
      text = text.replace(wiki[0], "").trim();
    } else {
      const mdLink = text.match(/\[[^\]]*\]\(([^)#:\s]+\.(?:md|markdown|html|htm|txt)(?:[#|:][^)]*)?)\)/i);
      if (mdLink) {
        link = mdLink[1].trim();
        text = text.replace(mdLink[0], "").trim();
      }
    }
    let cleanText = text.replace(/[*_`]/g, "").trim() || rawLabel;
    // Gentle self-correction for unmatched brackets/parentheses on mind-map items
    [["(", ")"], ["[", "]"], ["{", "}"]].forEach(([o, c]) => {
      const oc = (cleanText.split(o).length - 1);
      const cc = (cleanText.split(c).length - 1);
      if (oc > cc) cleanText += c.repeat(oc - cc);
    });
    return { label: cleanText, link };
  }

  function parseLinkTarget(linkStr) {
    const raw = String(linkStr || "").trim();
    if (!raw) return null;
    if (raw.includes("#")) {
      const [file, section] = raw.split("#", 2);
      return { file: file.trim(), section: (section || "").trim(), startLine: null, endLine: null, raw };
    }
    const lineMatch = raw.match(/^(.+?):(\d+)(?:-(\d+))?$/);
    if (lineMatch) {
      return {
        file: lineMatch[1].trim(),
        section: "",
        startLine: parseInt(lineMatch[2], 10),
        endLine: lineMatch[3] ? parseInt(lineMatch[3], 10) : parseInt(lineMatch[2], 10),
        raw,
      };
    }
    return { file: raw, section: "", startLine: null, endLine: null, raw };
  }

  function resolveLinkedExcerpt(linkStr) {
    const target = parseLinkTarget(linkStr);
    if (!target) return { ok: false, error: "Invalid link." };
    const full = readWorkspaceFile(target.file);
    if (!full) return { ok: false, target, error: `File not found: ${target.file}` };

    const lines = full.replace(/\r\n/g, "\n").split("\n");
    if (target.startLine != null) {
      const s = Math.max(1, target.startLine);
      const e = Math.min(lines.length, Math.max(s, target.endLine || s));
      return { ok: true, target, markdown: lines.slice(s - 1, e).join("\n"), rangeLabel: `Lines ${s}–${e}` };
    }
    if (target.section) {
      const needle = target.section.toLowerCase();
      let startIdx = -1;
      let headingLevel = 0;
      for (let i = 0; i < lines.length; i++) {
        const m = lines[i].match(/^(#{1,4})\s+(.+)/);
        if (m && m[2].replace(/[*_`]/g, "").trim().toLowerCase().includes(needle)) {
          startIdx = i;
          headingLevel = m[1].length;
          break;
        }
      }
      if (startIdx < 0) return { ok: false, target, error: `Section "#${target.section}" not found in ${target.file}` };
      let endIdx = lines.length;
      for (let i = startIdx + 1; i < lines.length; i++) {
        const m = lines[i].match(/^(#{1,4})\s+/);
        if (m && m[1].length <= headingLevel) {
          endIdx = i;
          break;
        }
      }
      return { ok: true, target, markdown: lines.slice(startIdx, endIdx).join("\n"), rangeLabel: `Section: #${target.section}` };
    }
    return { ok: true, target, markdown: lines.slice(0, 80).join("\n"), rangeLabel: "Full Note Preview" };
  }

  function extractHeadings(content) {
    const out = [];
    for (const line of String(content || "").replace(/\r\n/g, "\n").split("\n")) {
      const m = line.match(/^#{1,4}\s+(.+)/);
      if (m) out.push(m[1].replace(/[*_`]/g, "").trim());
    }
    return out;
  }

  function persistNodeLink(nodeData, newLinkRef) {
    if (!bridge || !activePath) return false;
    const rawContent = readWorkspaceFile(activePath);
    if (!rawContent) return false;
    const lines = rawContent.replace(/\r\n/g, "\n").split("\n");
    const targetIdx = lines.findIndex(line => {
      if (nodeData.sourceLine != null && lines[nodeData.sourceLine] === line) return true;
      return line.toLowerCase().includes(nodeData.label.toLowerCase());
    });
    if (targetIdx < 0) return false;
    const cleaned = lines[targetIdx].replace(/\s*\[\[[^\]]+\]\]/g, "");
    lines[targetIdx] = newLinkRef ? `${cleaned} [[${newLinkRef}]]` : cleaned;
    const updated = lines.join("\n");
    try {
      const res = JSON.parse(bridge.saveFile(activePath, updated));
      if (res.ok) {
        activeContent = updated;
        nodeData.link = newLinkRef || null;
        return true;
      }
    } catch {}
    return false;
  }

  let activeDrawerNode = null;

  function openNodeDrawer(nodeObj) {
    activeDrawerNode = nodeObj;
    const drawer = document.getElementById("nodeDetailDrawer");
    const badge = document.getElementById("drawerLinkBadge");
    const preview = document.getElementById("drawerNotePreview");
    const note = document.getElementById("drawerNote");
    const openBtn = document.getElementById("drawerOpenFileBtn");
    const unlinkBtn = document.getElementById("drawerUnlinkBtn");
    const picker = document.getElementById("linkPicker");

    picker.classList.add("hidden");
    document.getElementById("drawerTitle").textContent = nodeObj.data.label;
    document.getElementById("drawerPath").textContent = nodeObj.fullPath;

    if (nodeObj.data.link) {
      const resolved = resolveLinkedExcerpt(nodeObj.data.link);
      badge.textContent = `📎 ${nodeObj.data.link}`;
      badge.classList.remove("hidden");
      openBtn.classList.remove("hidden");
      unlinkBtn.classList.remove("hidden");
      if (resolved.ok) {
        preview.innerHTML = renderMarkdown(resolved.markdown);
        preview.classList.remove("hidden");
        note.textContent = resolved.rangeLabel;
        openBtn.onclick = () => {
          drawer.classList.add("hidden");
          window.openStudyFile(resolved.target.file);
        };
      } else {
        preview.classList.add("hidden");
        note.textContent = resolved.error;
        openBtn.classList.add("hidden");
      }
    } else {
      badge.classList.add("hidden");
      preview.classList.add("hidden");
      openBtn.classList.add("hidden");
      unlinkBtn.classList.add("hidden");
      note.textContent = "No linked note yet. Link any .md file, section, or line range to this item.";
    }

    drawer.classList.remove("hidden");
  }

  function populateLinkPicker() {
    const fileSel = document.getElementById("linkFileSelect");
    const secSel = document.getElementById("linkSectionSelect");
    fileSel.innerHTML = "";
    const noteFiles = files.filter(f => ["md", "markdown", "txt", "html", "htm"].includes(f.ext));
    noteFiles.forEach(f => {
      const opt = document.createElement("option");
      opt.value = f.path;
      opt.textContent = f.name;
      fileSel.appendChild(opt);
    });

    function fillSections() {
      secSel.innerHTML = `<option value="">Whole file</option>`;
      const headings = extractHeadings(readWorkspaceFile(fileSel.value));
      headings.forEach(h => {
        const opt = document.createElement("option");
        opt.value = h;
        opt.textContent = `# ${h}`;
        secSel.appendChild(opt);
      });
    }
    fileSel.onchange = fillSections;

    const existing = activeDrawerNode?.data?.link ? parseLinkTarget(activeDrawerNode.data.link) : null;
    if (existing && noteFiles.some(f => f.path === existing.file)) {
      fileSel.value = existing.file;
    }
    fillSections();
    if (existing?.section) secSel.value = existing.section;
    document.getElementById("linkStartLine").value = existing?.startLine || "";
    document.getElementById("linkEndLine").value = existing?.endLine || "";
  }

  document.getElementById("drawerLinkBtn").onclick = () => {
    populateLinkPicker();
    document.getElementById("linkPicker").classList.remove("hidden");
  };
  document.getElementById("cancelLinkBtn").onclick = () => {
    document.getElementById("linkPicker").classList.add("hidden");
  };
  document.getElementById("saveLinkBtn").onclick = () => {
    if (!activeDrawerNode) return;
    const file = document.getElementById("linkFileSelect").value;
    const section = document.getElementById("linkSectionSelect").value.trim();
    const sLine = document.getElementById("linkStartLine").value.trim();
    const eLine = document.getElementById("linkEndLine").value.trim();
    if (!file) return;
    let ref = file;
    if (sLine) {
      ref = eLine ? `${file}:${sLine}-${eLine}` : `${file}:${sLine}`;
    } else if (section) {
      ref = `${file}#${section}`;
    }
    if (persistNodeLink(activeDrawerNode.data, ref)) {
      drawMindMap(false);
      openNodeDrawer(activeDrawerNode);
    }
  };
  document.getElementById("drawerUnlinkBtn").onclick = () => {
    if (!activeDrawerNode) return;
    if (persistNodeLink(activeDrawerNode.data, null)) {
      drawMindMap(false);
      openNodeDrawer(activeDrawerNode);
    }
  };

  // === INTERACTIVE MIND-MAP VIEWER (Condensed, Expand-on-Click, Pinch/Zoom/Pan) ===
  function parseMindMapTree(content, fallbackTitle) {
    const trimmed = String(content || "").trim();
    if (trimmed.startsWith("{")) {
      try {
        const obj = JSON.parse(trimmed);
        return normalizeTree(obj, 0, true);
      } catch {}
    }

    const lines = trimmed.replace(/\r\n/g, "\n").split("\n");
    const root = { label: fallbackTitle.replace(/\.[^.]+$/, ""), link: null, children: [], expanded: true, colorIdx: 0, path: "", sourceLine: null };
    const stack = [{ depth: 0, node: root }];

    for (let idx = 0; idx < lines.length; idx++) {
      const raw = lines[idx];
      if (!raw.trim() || raw.trim().startsWith("```")) continue;

      const h = raw.match(/^(#{1,4})\s+(.+)/);
      if (h) {
        const depth = h[1].length;
        const parsed = extractNodeLink(h[2]);
        if (depth === 1 && root.children.length === 0) {
          root.label = parsed.label;
          root.link = parsed.link;
          root.sourceLine = idx;
          continue;
        }
        const node = { label: parsed.label, link: parsed.link, children: [], expanded: false, colorIdx: root.children.length, path: parsed.label, sourceLine: idx };
        while (stack.length > 1 && stack[stack.length - 1].depth >= depth) stack.pop();
        stack[stack.length - 1].node.children.push(node);
        stack.push({ depth, node });
        continue;
      }

      const q = raw.match(/^(Q\d+[.:)]\s*.+)/i);
      if (q) {
        const depth = 2;
        const parsed = extractNodeLink(q[1]);
        const node = { label: parsed.label, link: parsed.link, children: [], expanded: false, colorIdx: root.children.length, path: parsed.label, sourceLine: idx };
        while (stack.length > 1 && stack[stack.length - 1].depth >= depth) stack.pop();
        stack[stack.length - 1].node.children.push(node);
        stack.push({ depth, node });
        continue;
      }

      const b = raw.match(/^(\s*)[-*]\s+(.+)/);
      if (b) {
        const indentLevel = Math.floor(b[1].length / 2);
        const depth = 4 + indentLevel;
        const parsed = extractNodeLink(b[2]);
        const node = { label: parsed.label, link: parsed.link, children: [], expanded: false, colorIdx: stack[1] ? stack[1].node.colorIdx : 0, path: parsed.label, sourceLine: idx };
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
      link: obj.link || obj.note || null,
      expanded,
      colorIdx,
      sourceLine: null,
      children: Array.isArray(obj.children)
        ? obj.children.map((c, i) => normalizeTree(c, colorIdx || i, false))
        : [],
    };
  }

  function renderMindMap() {
    if (!activePath) return;
    document.getElementById("mindmapTitle").textContent = activePath;
    mmRoot = parseMindMapTree(activeContent, activePath);
    drawMindMap(true);
  }

  function buildVisibleTree(node, depth = 0, parentPath = "", colorIdx = 0) {
    const nodeObj = {
      data: node,
      depth,
      x: 0,
      y: 0,
      w: 140,
      h: 32,
      color: branchPalette[colorIdx % branchPalette.length],
      fullPath: parentPath ? `${parentPath} › ${node.label}` : node.label,
      children: [],
    };

    if (!node.expanded || !node.children.length) {
      nodeObj.subtreeH = 48;
      return nodeObj;
    }

    let totalH = 0;
    node.children.forEach((child, idx) => {
      const cIdx = depth === 0 ? idx : colorIdx;
      const childObj = buildVisibleTree(child, depth + 1, nodeObj.fullPath, cIdx);
      nodeObj.children.push(childObj);
      totalH += childObj.subtreeH;
    });
    nodeObj.subtreeH = Math.max(48, totalH);
    return nodeObj;
  }

  function assignY(nodeObj, startY) {
    if (!nodeObj.children.length) {
      nodeObj.y = startY + nodeObj.subtreeH / 2 - nodeObj.h / 2;
      return;
    }
    let cursor = startY;
    nodeObj.children.forEach(c => {
      assignY(c, cursor);
      cursor += c.subtreeH;
    });
    const firstCenter = nodeObj.children[0].y + nodeObj.children[0].h / 2;
    const lastCenter = nodeObj.children[nodeObj.children.length - 1].y + nodeObj.children[nodeObj.children.length - 1].h / 2;
    nodeObj.y = (firstCenter + lastCenter) / 2 - nodeObj.h / 2;
  }

  function assignXByMeasuredWidth(nodeObj, startX, gapX) {
    nodeObj.x = startX;
    const nextX = startX + nodeObj.w + gapX;
    nodeObj.children.forEach(c => assignXByMeasuredWidth(c, nextX, gapX));
  }

  let lastMmBounds = { width: 400, height: 300 };

  function drawMindMap(autoFit = false) {
    const nodesEl = document.getElementById("mindmapNodes");
    const edgesEl = document.getElementById("mindmapEdges");
    if (!mmRoot) return;
    nodesEl.innerHTML = "";
    edgesEl.innerHTML = "";

    const laid = buildVisibleTree(mmRoot, 0, "", 0);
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

    // Phase 1: create DOM nodes — short text uses compact pill, long text wraps cleanly in a card (zero truncation)
    flatNodes.forEach(n => {
      const fullText = String(n.data.label || "");
      const isLong = fullText.length > 26;
      const el = document.createElement("div");
      el.className = "mm-node" + (n.depth === 0 ? " root" : "") + (isLong ? " multiline" : "");
      el.style.left = "0px";
      el.style.top = "0px";
      if (isLong) {
        el.style.width = n.depth === 0 ? "210px" : "235px";
      }
      if (n.depth > 0) el.style.borderColor = n.color;

      const labelSpan = document.createElement("span");
      labelSpan.className = "mm-label";
      labelSpan.textContent = fullText;
      el.appendChild(labelSpan);

      if (n.data.link) {
        const linkBadge = document.createElement("span");
        linkBadge.className = "mm-link-badge";
        linkBadge.textContent = "📎";
        linkBadge.title = `Open linked note: ${n.data.link}`;
        linkBadge.onclick = ev => {
          ev.stopPropagation();
          openNodeDrawer(n);
        };
        el.appendChild(linkBadge);
      }

      if (n.data.children.length > 0) {
        const badge = document.createElement("span");
        badge.className = "mm-toggle";
        badge.textContent = n.data.expanded ? "−" : `+${n.data.children.length}`;
        el.appendChild(badge);
      }

      let pressTimer = null;
      let longPressed = false;
      let downX = 0;
      let downY = 0;

      function cancelPress() {
        if (pressTimer) {
          clearTimeout(pressTimer);
          pressTimer = null;
        }
        el.classList.remove("pressing");
      }

      el.addEventListener("pointerdown", ev => {
        if (ev.button && ev.button !== 0) return;
        longPressed = false;
        downX = ev.clientX;
        downY = ev.clientY;
        el.classList.add("pressing");
        pressTimer = setTimeout(() => {
          pressTimer = null;
          longPressed = true;
          el.classList.remove("pressing");
          if (navigator.vibrate) navigator.vibrate(25);
          openNodeDrawer(n);
        }, 420);
      });

      el.addEventListener("pointermove", ev => {
        if (pressTimer && Math.hypot(ev.clientX - downX, ev.clientY - downY) > 10) {
          cancelPress();
        }
      });

      el.addEventListener("pointerup", cancelPress);
      el.addEventListener("pointercancel", cancelPress);
      el.addEventListener("pointerleave", cancelPress);

      el.addEventListener("contextmenu", ev => {
        ev.preventDefault();
        ev.stopPropagation();
        cancelPress();
        longPressed = true;
        openNodeDrawer(n);
      });

      el.onclick = ev => {
        ev.stopPropagation();
        if (longPressed) {
          longPressed = false;
          return;
        }
        if (n.data.children.length > 0) {
          n.data.expanded = !n.data.expanded;
          drawMindMap(false);
        } else {
          openNodeDrawer(n);
        }
      };

      nodesEl.appendChild(el);
      n.el = el;
    });

    // Phase 2: measure real pill/card dimensions and compute height-aware non-overlapping layout
    flatNodes.forEach(n => {
      n.w = Math.ceil(n.el.offsetWidth || 120);
      n.h = Math.ceil(n.el.offsetHeight || 32);
    });

    function recomputeSubtreeHeights(nodeObj) {
      const ownSlot = nodeObj.h + 16;
      if (!nodeObj.children.length) {
        nodeObj.subtreeH = Math.max(44, ownSlot);
        return nodeObj.subtreeH;
      }
      const childrenSum = nodeObj.children.reduce((acc, c) => acc + recomputeSubtreeHeights(c), 0);
      nodeObj.subtreeH = Math.max(ownSlot, childrenSum);
      return nodeObj.subtreeH;
    }

    recomputeSubtreeHeights(laid);
    assignXByMeasuredWidth(laid, 0, 48);
    assignY(laid, 0);

    flatNodes.forEach(n => {
      n.el.style.left = `${n.x}px`;
      n.el.style.top = `${n.y}px`;
    });

    // Phase 3: draw crisp Bezier curves from exact right-center edge to left-center edge
    const maxX = Math.max(...flatNodes.map(n => n.x + n.w)) + 24;
    const maxY = Math.max(...flatNodes.map(n => n.y + n.h)) + 24;
    lastMmBounds = { width: maxX, height: maxY };
    edgesEl.setAttribute("width", maxX);
    edgesEl.setAttribute("height", maxY);

    edgesEl.innerHTML = flatEdges.map(e => {
      const x1 = e.from.x + e.from.w;
      const y1 = e.from.y + e.from.h / 2;
      const x2 = e.to.x;
      const y2 = e.to.y + e.to.h / 2;
      const ctrl = Math.max(24, (x2 - x1) * 0.52);
      return `<path d="M ${x1} ${y1} C ${x1 + ctrl} ${y1}, ${x2 - ctrl} ${y2}, ${x2} ${y2}" fill="none" stroke="${e.to.color}" stroke-width="1.9" stroke-linecap="round" opacity="0.72" />`;
    }).join("");

    if (autoFit) {
      fitMindMapToViewport();
    } else {
      applyMmTransform();
    }
  }

  function fitMindMapToViewport() {
    const vp = document.getElementById("mindmapViewport");
    const vw = vp.clientWidth || 360;
    const vh = vp.clientHeight || 480;
    const pad = 28;
    const sx = (vw - pad * 2) / Math.max(1, lastMmBounds.width);
    const sy = (vh - pad * 2) / Math.max(1, lastMmBounds.height);
    mmScale = Math.max(0.35, Math.min(1.05, Math.min(sx, sy)));
    mmPanX = Math.max(12, (vw - lastMmBounds.width * mmScale) / 2);
    mmPanY = Math.max(18, (vh - lastMmBounds.height * mmScale) / 2);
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

  function zoomAt(factor, centerX, centerY) {
    const nextScale = Math.max(0.28, Math.min(2.6, mmScale * factor));
    const ratio = nextScale / mmScale;
    mmPanX = centerX - (centerX - mmPanX) * ratio;
    mmPanY = centerY - (centerY - mmPanY) * ratio;
    mmScale = nextScale;
    applyMmTransform();
  }

  const viewport = document.getElementById("mindmapViewport");

  document.getElementById("mmZoomIn").onclick = () => {
    zoomAt(1.25, viewport.clientWidth / 2, viewport.clientHeight / 2);
  };
  document.getElementById("mmZoomOut").onclick = () => {
    zoomAt(0.8, viewport.clientWidth / 2, viewport.clientHeight / 2);
  };
  document.getElementById("mmZoomReset").onclick = () => fitMindMapToViewport();
  document.getElementById("mmExpandAll").onclick = () => {
    if (!mmRoot) return;
    const anyCollapsed = mmRoot.children.some(c => !c.expanded);
    if (anyCollapsed) {
      setExpandedRecursive(mmRoot, true);
      document.getElementById("mmExpandAll").textContent = "Collapse";
    } else {
      setExpandedRecursive(mmRoot, false);
      mmRoot.expanded = true;
      document.getElementById("mmExpandAll").textContent = "Expand";
    }
    drawMindMap(true);
  };
  document.getElementById("drawerClose").onclick = () => document.getElementById("nodeDetailDrawer").classList.add("hidden");

  // Multi-touch pinch-to-zoom + 1-finger pan/slide + mouse wheel zoom
  const activePointers = new Map();
  let lastPinchDist = null;
  let lastPinchMid = null;

  viewport.addEventListener("pointerdown", e => {
    if (e.target.closest(".mm-node")) return;
    activePointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
    if (activePointers.size === 1) {
      isPanning = true;
      panStartX = e.clientX - mmPanX;
      panStartY = e.clientY - mmPanY;
      lastPinchDist = null;
    } else if (activePointers.size === 2) {
      isPanning = false;
      const pts = Array.from(activePointers.values());
      lastPinchDist = Math.hypot(pts[1].x - pts[0].x, pts[1].y - pts[0].y);
      lastPinchMid = { x: (pts[0].x + pts[1].x) / 2, y: (pts[0].y + pts[1].y) / 2 };
    }
  });

  viewport.addEventListener("pointermove", e => {
    if (!activePointers.has(e.pointerId)) return;
    activePointers.set(e.pointerId, { x: e.clientX, y: e.clientY });

    if (activePointers.size === 2) {
      const pts = Array.from(activePointers.values());
      const dist = Math.hypot(pts[1].x - pts[0].x, pts[1].y - pts[0].y);
      const rect = viewport.getBoundingClientRect();
      const midX = (pts[0].x + pts[1].x) / 2 - rect.left;
      const midY = (pts[0].y + pts[1].y) / 2 - rect.top;
      if (lastPinchDist && dist > 10) {
        zoomAt(dist / lastPinchDist, midX, midY);
      }
      if (lastPinchMid) {
        mmPanX += ((pts[0].x + pts[1].x) / 2) - lastPinchMid.x;
        mmPanY += ((pts[0].y + pts[1].y) / 2) - lastPinchMid.y;
        applyMmTransform();
      }
      lastPinchDist = dist;
      lastPinchMid = { x: (pts[0].x + pts[1].x) / 2, y: (pts[0].y + pts[1].y) / 2 };
    } else if (activePointers.size === 1 && isPanning) {
      mmPanX = e.clientX - panStartX;
      mmPanY = e.clientY - panStartY;
      applyMmTransform();
    }
  });

  function clearPointer(e) {
    activePointers.delete(e.pointerId);
    if (activePointers.size < 2) {
      lastPinchDist = null;
      lastPinchMid = null;
    }
    if (activePointers.size === 0) isPanning = false;
  }
  viewport.addEventListener("pointerup", clearPointer);
  viewport.addEventListener("pointercancel", clearPointer);
  viewport.addEventListener("pointerleave", clearPointer);

  viewport.addEventListener("wheel", e => {
    e.preventDefault();
    const rect = viewport.getBoundingClientRect();
    const factor = e.deltaY < 0 ? 1.12 : 0.89;
    zoomAt(factor, e.clientX - rect.left, e.clientY - rect.top);
  }, { passive: false });

  window.openStudyFile = (path) => {
    if (!path) return;
    files = listWorkspaceFiles();
    if (files.some(f => f.path === path)) {
      currentMode = "reader";
      document.querySelectorAll(".mode-tab").forEach(t => t.classList.toggle("active", t.dataset.mode === "reader"));
      document.querySelectorAll(".mode-panel").forEach(p => p.classList.toggle("active", p.id === "mode-reader"));
      selectFile(path);
    }
  };

  // Initial boot
  refreshFiles();
})();
