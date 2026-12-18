<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { save as saveDialog } from "@tauri-apps/plugin-dialog";
import { openPath } from "@tauri-apps/plugin-opener";
import { convertFileSrc } from "@tauri-apps/api/core";
import { useAppStore } from "../stores/app";
import { renderMarkdown } from "../markdown";
import type { ArtifactPreview } from "../types";

const props = defineProps<{ preview: ArtifactPreview; path: string | null }>();
const emit = defineEmits<{ (e: "close"): void }>();

const store = useAppStore();
const zoomed = ref(false);
const loading = ref(false);
const error = ref("");
const pdfContainer = ref<HTMLDivElement | null>(null);
const docxContainer = ref<HTMLDivElement | null>(null);
const sheets = ref<string[]>([]);
const activeSheet = ref("");
const sheetHtml = ref("");
let workbook: Record<string, unknown> | null = null;
let pdfDoc: { destroy: () => Promise<void> } | null = null;

const ext = computed(() => {
  const name = props.preview.name || "";
  const idx = name.lastIndexOf(".");
  return idx >= 0 ? name.slice(idx + 1).toLowerCase() : "";
});
const isMarkdown = computed(() => ext.value === "md" || ext.value === "markdown");
const assetUrl = computed(() => (props.path ? convertFileSrc(props.path) : ""));

const CODE_LANG: Record<string, string> = {
  js: "javascript", mjs: "javascript", cjs: "javascript", ts: "typescript",
  py: "python", rb: "ruby", rs: "rust", kt: "kotlin", java: "java", go: "go",
  c: "c", h: "c", cpp: "cpp", hpp: "cpp", cs: "csharp", php: "php",
  sh: "bash", zsh: "bash", bat: "bat", ps1: "powershell",
  html: "html", htm: "html", css: "css", scss: "scss", less: "less",
  vue: "vue", jsx: "jsx", tsx: "tsx", sql: "sql", json: "json", jsonl: "json",
  xml: "xml", yml: "yaml", yaml: "yaml", toml: "toml", ini: "ini", conf: "ini",
  csv: "csv", tsv: "csv", log: "text", txt: "text",
};

function wrapCode(text: string): string {
  const lang = CODE_LANG[ext.value] || ext.value || "text";
  return "```" + lang + "\n" + text + "\n```";
}

const previewHtml = computed(() => {
  const text = props.preview.text || "";
  if (props.preview.kind !== "text" || !text) return "";
  return isMarkdown.value ? renderMarkdown(text) : renderMarkdown(wrapCode(text));
});

const showImage = computed(() => props.preview.kind === "image" && !!props.preview.dataUrl);
const showText = computed(() => props.preview.kind === "text" && !!props.preview.text);
const showVideo = computed(() => props.preview.kind === "video");
const showAudio = computed(() => props.preview.kind === "audio");
const showPdf = computed(() => props.preview.kind === "pdf");
const showDocx = computed(() => props.preview.kind === "docx");
const showXlsx = computed(() => props.preview.kind === "xlsx");
const showBinary = computed(
  () =>
    !loading.value &&
    !error.value &&
    !showImage.value &&
    !showText.value &&
    !showVideo.value &&
    !showAudio.value &&
    !showPdf.value &&
    !showDocx.value &&
    !showXlsx.value,
);

function formatSize(size: number): string {
  if (size < 1024) return `${size} B`;
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`;
  return `${(size / 1024 / 1024).toFixed(1)} MB`;
}

function base64ToBytes(dataUrl: string): ArrayBuffer {
  const base64 = dataUrl.includes(",") ? dataUrl.slice(dataUrl.indexOf(",") + 1) : dataUrl;
  const binary = atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes.buffer;
}

async function fetchBytes(): Promise<ArrayBuffer> {
  if (props.preview.dataUrl && props.preview.dataUrl.startsWith("data:")) {
    return base64ToBytes(props.preview.dataUrl);
  }
  if (!props.path) throw new Error("缺少文件路径");
  const resp = await fetch(convertFileSrc(props.path));
  if (!resp.ok) throw new Error(`读取文件失败（HTTP ${resp.status}）`);
  return resp.arrayBuffer();
}

async function renderPdf() {
  if (!pdfContainer.value) return;
  loading.value = true;
  try {
    const pdfjs = await import("pdfjs-dist");
    const workerUrl = (await import("pdfjs-dist/build/pdf.worker.min.mjs?url")).default;
    pdfjs.GlobalWorkerOptions.workerSrc = workerUrl;
    const data = await fetchBytes();
    const doc = await pdfjs.getDocument({ data }).promise;
    pdfDoc = doc;
    pdfContainer.value.innerHTML = "";
    for (let i = 1; i <= doc.numPages; i++) {
      const page = await doc.getPage(i);
      const viewport = page.getViewport({ scale: 1.5 });
      const canvas = document.createElement("canvas");
      canvas.width = viewport.width;
      canvas.height = viewport.height;
      canvas.className = "pdf-page";
      pdfContainer.value.appendChild(canvas);
      const ctx = canvas.getContext("2d");
      if (!ctx) throw new Error("无法创建 PDF 画布");
      await page.render({ canvasContext: ctx, viewport }).promise;
    }
  } catch (e) {
    error.value = `PDF 预览失败：${String(e)}`;
  } finally {
    loading.value = false;
  }
}

async function renderDocxFile() {
  if (!docxContainer.value) return;
  loading.value = true;
  try {
    const { renderAsync } = await import("docx-preview");
    const data = await fetchBytes();
    docxContainer.value.innerHTML = "";
    await renderAsync(data, docxContainer.value, docxContainer.value, {
      className: "docx",
      inWrapper: true,
      breakPages: true,
      ignoreLastRenderedPageBreak: true,
      renderHeaders: true,
      renderFooters: true,
      useBase64URL: true,
    });
  } catch (e) {
    error.value = `Word 预览失败：${String(e)}`;
  } finally {
    loading.value = false;
  }
}

async function renderXlsx() {
  loading.value = true;
  try {
    const XLSX = await import("xlsx");
    const data = await fetchBytes();
    workbook = XLSX.read(data, { type: "array" }) as unknown as Record<string, unknown>;
    const names = (workbook.SheetNames as string[]) || [];
    sheets.value = names;
    if (names.length) {
      selectSheet(names[0]);
    } else {
      error.value = "工作簿没有可预览的工作表";
    }
  } catch (e) {
    error.value = `Excel 预览失败：${String(e)}`;
  } finally {
    loading.value = false;
  }
}

async function selectSheet(name: string) {
  activeSheet.value = name;
  if (!workbook) return;
  try {
    const XLSX = await import("xlsx");
    const ws = (workbook.Sheets as Record<string, unknown>)[name];
    sheetHtml.value = XLSX.utils.sheet_to_html(ws as never, { editable: false });
  } catch (e) {
    error.value = `工作表渲染失败：${String(e)}`;
  }
}

function resetHeavy() {
  error.value = "";
  loading.value = false;
  pdfDoc?.destroy().catch(() => {});
  pdfDoc = null;
  if (pdfContainer.value) pdfContainer.value.innerHTML = "";
  if (docxContainer.value) docxContainer.value.innerHTML = "";
  sheets.value = [];
  activeSheet.value = "";
  sheetHtml.value = "";
  workbook = null;
}

function initPreview() {
  resetHeavy();
  if (props.preview.kind === "pdf") {
    nextTick(() => renderPdf());
  } else if (props.preview.kind === "docx") {
    nextTick(() => renderDocxFile());
  } else if (props.preview.kind === "xlsx") {
    nextTick(() => renderXlsx());
  }
}

onMounted(initPreview);
watch(() => [props.preview.kind, props.path], initPreview);
onBeforeUnmount(() => {
  pdfDoc?.destroy().catch(() => {});
});

async function download() {
  if (!props.path) {
    store.showToast("该交付物为网关侧文件，暂不支持下载");
    return;
  }
  try {
    const dest = await saveDialog({
      title: "下载交付物",
      defaultPath: props.preview.name,
    });
    if (typeof dest === "string" && dest) {
      const { copyArtifact } = await import("../api");
      await copyArtifact(props.path, dest);
      store.showToast("已下载");
    }
  } catch (e) {
    store.showToast(`下载失败：${String(e)}`);
  }
}

async function openFile() {
  if (!props.path) {
    store.showToast("该交付物为网关侧文件，请在网关端查看");
    return;
  }
  try {
    await openPath(props.path);
  } catch (e) {
    store.showToast(`打开失败：${String(e)}`);
  }
}
</script>

<template>
  <div class="preview-mask" @click.self="emit('close')">
    <div class="preview-card">
      <div class="preview-header">
        <div class="preview-title" :title="preview.name">{{ preview.name }}</div>
        <div class="preview-info">{{ formatSize(preview.size) }} · {{ preview.mime }}</div>
        <button class="preview-close" title="关闭" @click="emit('close')">×</button>
      </div>
      <div class="preview-body" :class="{ centered: showImage || showBinary }">
        <div v-if="loading" class="preview-loading-tip">正在加载预览…</div>
        <img
          v-if="showImage"
          class="preview-img"
          :class="{ zoomed }"
          :src="preview.dataUrl || ''"
          :alt="preview.name"
          @click="zoomed = !zoomed"
        />
        <div v-else-if="showText" class="preview-doc md" v-html="previewHtml"></div>
        <video v-else-if="showVideo" class="preview-media" :src="preview.dataUrl || assetUrl" controls playsinline />
        <audio v-else-if="showAudio" class="preview-audio" :src="preview.dataUrl || assetUrl" controls />
        <div v-else-if="showPdf" ref="pdfContainer" class="preview-pdf"></div>
        <div v-else-if="showDocx" ref="docxContainer" class="preview-docx"></div>
        <div v-else-if="showXlsx" class="preview-xlsx">
          <div class="sheet-tabs">
            <button
              v-for="s in sheets"
              :key="s"
              class="sheet-tab"
              :class="{ active: s === activeSheet }"
              @click="selectSheet(s)"
            >{{ s }}</button>
          </div>
          <div class="sheet-scroll" v-html="sheetHtml"></div>
        </div>
        <div v-else-if="error" class="preview-binary">
          <div class="preview-binary-title">预览失败</div>
          <div class="preview-binary-desc">{{ error }}</div>
          <div class="preview-binary-desc">可点击「系统打开」使用本机应用查看</div>
        </div>
        <div v-else-if="showBinary" class="preview-binary">
          <svg class="preview-binary-icon" viewBox="0 0 24 24" width="44" height="44">
            <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z" fill="none" stroke="currentColor" stroke-width="1.5" />
            <path d="M14 2v6h6" fill="none" stroke="currentColor" stroke-width="1.5" />
          </svg>
          <div class="preview-binary-title">该类型暂不支持在线预览</div>
          <div class="preview-binary-desc">可下载到本地后使用系统应用打开</div>
        </div>
      </div>
      <div class="preview-footer">
        <button class="btn btn-plain" @click="openFile">系统打开</button>
        <button class="btn btn-primary" @click="download">下载</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.preview-mask {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.5);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 120;
}
.preview-card {
  width: min(980px, 94vw);
  max-height: 88vh;
  background: var(--card);
  border-radius: 14px;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.3);
}
.preview-header {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 14px 16px;
  border-bottom: 1px solid var(--border);
  flex-shrink: 0;
}
.preview-title {
  font-size: 14px;
  font-weight: 500;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 46%;
}
.preview-info {
  flex: 1;
  font-size: 12px;
  color: var(--text-sub);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.preview-close {
  width: 28px;
  height: 28px;
  border-radius: 8px;
  font-size: 18px;
  color: var(--text-sub);
  line-height: 1;
}
.preview-close:hover {
  background: var(--hover);
  color: var(--text);
}
.preview-body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 16px;
}
.preview-body.centered {
  display: flex;
  align-items: center;
  justify-content: center;
}
.preview-loading-tip {
  text-align: center;
  color: var(--text-sub);
  font-size: 12px;
  padding: 8px;
}
.preview-doc {
  font-size: 13px;
  line-height: 1.75;
  word-break: break-word;
}
.preview-doc :deep(table) {
  border-collapse: collapse;
  width: 100%;
  margin: 8px 0;
}
.preview-doc :deep(td), .preview-doc :deep(th) {
  border: 1px solid var(--border);
  padding: 4px 8px;
  font-size: 12px;
}
.preview-doc :deep(.md-code) {
  background: rgba(0, 0, 0, 0.06);
  padding: 1px 5px;
  border-radius: 4px;
  font-family: "SF Mono", Menlo, Consolas, monospace;
  font-size: 12px;
}
.preview-doc :deep(.md-codeblock) {
  position: relative;
  margin: 8px 0;
  border: 1px solid var(--border);
  border-radius: 8px;
  overflow: hidden;
  background: var(--sidebar);
}
.preview-doc :deep(.md-code-lang) {
  display: inline-block;
  padding: 3px 9px;
  font-size: 11px;
  color: var(--text-sub);
}
.preview-doc :deep(.md-copy-btn) {
  position: absolute;
  right: 8px;
  top: 4px;
  border: none;
  background: transparent;
  color: var(--text-sub);
  font-size: 11px;
  cursor: pointer;
}
.preview-doc :deep(.md-pre) {
  margin: 0;
  padding: 8px 12px 10px;
  overflow: auto;
  font-family: "SF Mono", Menlo, Consolas, monospace;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre;
}
.preview-media {
  max-width: 100%;
  max-height: 72vh;
  border-radius: 8px;
  background: #000;
}
.preview-audio {
  width: min(520px, 100%);
}
.preview-pdf {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
}
.preview-pdf :deep(.pdf-page) {
  max-width: 100%;
  height: auto;
  background: #fff;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.12);
}
.preview-docx {
  background: #fff;
  border-radius: 6px;
  padding: 8px;
  color: #111;
}
.preview-xlsx {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-height: 100%;
}
.sheet-tabs {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}
.sheet-tab {
  border: 1px solid var(--border);
  background: var(--card);
  border-radius: 6px;
  padding: 3px 10px;
  font-size: 12px;
  cursor: pointer;
  color: var(--text-sub);
}
.sheet-tab.active {
  border-color: var(--brand);
  color: var(--brand);
  background: var(--brand-soft);
}
.sheet-scroll {
  overflow: auto;
  border: 1px solid var(--border);
  border-radius: 8px;
}
.sheet-scroll :deep(table) {
  border-collapse: collapse;
  width: 100%;
}
.sheet-scroll :deep(td), .sheet-scroll :deep(th) {
  border: 1px solid var(--border);
  padding: 4px 8px;
  font-size: 12px;
  white-space: nowrap;
}
.sheet-scroll :deep(th) {
  background: var(--sidebar);
  font-weight: 600;
}
.preview-img {
  max-width: 100%;
  max-height: 100%;
  border-radius: 8px;
  object-fit: contain;
  cursor: zoom-in;
  transition: transform 0.18s ease;
}
.preview-img.zoomed {
  cursor: zoom-out;
  transform: scale(1.6);
}
.preview-binary {
  text-align: center;
  color: var(--text-sub);
  padding: 30px 0;
}
.preview-binary-icon {
  color: var(--text-sub);
  margin-bottom: 10px;
}
.preview-binary-title {
  font-size: 14px;
  color: var(--text);
  margin-bottom: 4px;
}
.preview-binary-desc {
  font-size: 12px;
}
.preview-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  padding: 12px 16px;
  border-top: 1px solid var(--border);
  flex-shrink: 0;
}
</style>
