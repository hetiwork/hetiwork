// Markdown 渲染（标题/加粗/行内代码/代码块[复制]/列表/表格/引用/分隔线），先转义 HTML 保证安全。
// 聊天消息来源于本机模型输出，不引入第三方渲染依赖。

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function renderInline(escaped: string): string {
  return escaped
    .replace(/`([^`]+)`/g, '<code class="md-code">$1</code>')
    .replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>")
    .replace(/\[([^\]]+)\]\((https?:\/\/[^)\s]+)\)/g, '<a href="$2" target="_blank" rel="noopener">$1</a>');
}

function renderCodeBlock(lang: string, code: string[]): string {
  const langTag = lang ? `<span class="md-code-lang">${lang}</span>` : '<span class="md-code-lang">code</span>';
  return (
    `<div class="md-codeblock">${langTag}<button class="md-copy-btn" type="button">复制</button>` +
    `<pre class="md-pre"><code>${code.join("\n")}</code></pre></div>`
  );
}

function splitTableRow(line: string): string[] {
  return line
    .replace(/^\s*\|/, "")
    .replace(/\|\s*$/, "")
    .split("|")
    .map((c) => c.trim());
}

function isTableSeparator(line: string): boolean {
  return /^\s*\|?\s*:?-{2,}[-\s|:]*$/.test(line) && line.includes("-");
}

function renderTableRow(cells: string[], tag: "th" | "td"): string {
  const row = cells.map((c) => `<${tag}>${renderInline(c)}</${tag}>`).join("");
  return `<tr>${row}</tr>`;
}

export function renderMarkdown(source: string): string {
  const lines = escapeHtml(source).split("\n");
  const out: string[] = [];
  let inCode = false;
  let codeLang = "";
  let codeBuf: string[] = [];
  let listTag: "ul" | "ol" | null = null;

  const closeList = () => {
    if (listTag) {
      out.push(`</${listTag}>`);
      listTag = null;
    }
  };

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    if (line.trim().startsWith("```")) {
      if (inCode) {
        out.push(renderCodeBlock(codeLang, codeBuf));
        codeBuf = [];
        inCode = false;
      } else {
        closeList();
        inCode = true;
        codeLang = line.trim().slice(3).trim();
      }
      continue;
    }
    if (inCode) {
      codeBuf.push(line);
      continue;
    }
    const trimmed = line.trim();
    if (!trimmed) {
      closeList();
      continue;
    }
    // 表格：表头 + 分隔行 + 数据行
    if (trimmed.startsWith("|") && i + 1 < lines.length && isTableSeparator(lines[i + 1])) {
      closeList();
      const head = splitTableRow(trimmed);
      const rows: string[] = [];
      let j = i + 2;
      while (j < lines.length && lines[j].trim().startsWith("|")) {
        rows.push(renderTableRow(splitTableRow(lines[j].trim()), "td"));
        j++;
      }
      out.push(
        `<div class="md-table-wrap"><table class="md-table"><thead>${renderTableRow(head, "th")}</thead><tbody>${rows.join("")}</tbody></table></div>`
      );
      i = j - 1;
      continue;
    }
    const heading = /^(#{1,4})\s+(.*)$/.exec(trimmed);
    if (heading) {
      closeList();
      const level = Math.min(heading[1].length + 2, 6);
      out.push(`<h${level} class="md-h">${renderInline(heading[2])}</h${level}>`);
      continue;
    }
    if (/^(-{3,}|\*{3,})$/.test(trimmed)) {
      closeList();
      out.push('<hr class="md-hr" />');
      continue;
    }
    const blockquote = /^&gt;\s?(.*)$/.exec(trimmed);
    if (blockquote) {
      closeList();
      out.push(`<blockquote class="md-quote">${renderInline(blockquote[1])}</blockquote>`);
      continue;
    }
    const orderedItem = /^\d+[.)]\s+(.*)$/.exec(trimmed);
    if (orderedItem) {
      if (listTag !== "ol") {
        closeList();
        out.push('<ol class="md-ol">');
        listTag = "ol";
      }
      out.push(`<li>${renderInline(orderedItem[1])}</li>`);
      continue;
    }
    const listItem = /^[-*]\s+(.*)$/.exec(trimmed);
    if (listItem) {
      if (listTag !== "ul") {
        closeList();
        out.push('<ul class="md-ul">');
        listTag = "ul";
      }
      out.push(`<li>${renderInline(listItem[1])}</li>`);
      continue;
    }
    closeList();
    out.push(`<p class="md-p">${renderInline(trimmed)}</p>`);
  }
  if (inCode && codeBuf.length) {
    out.push(renderCodeBlock(codeLang, codeBuf));
  }
  closeList();
  return out.join("");
}
