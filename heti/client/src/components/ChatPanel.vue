<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from "vue";
import { open as openDialog, confirm as confirmDialog } from "@tauri-apps/plugin-dialog";
import { listen, type UnlistenFn } from "@tauri-apps/api/event";
import { useAppStore } from "../stores/app";
import * as api from "../api";
import { renderMarkdown } from "../markdown";
import AppLogo from "./AppLogo.vue";
import ArtifactDrawer from "./ArtifactDrawer.vue";
import ArtifactPreview from "./ArtifactPreview.vue";
import FileIcon from "./FileIcon.vue";
import type {
  Artifact,
  ArtifactPreview as ArtifactPreviewData,
  ChatMessage,
  ClientOntology,
  ClientOntologyNode,
  StagedAttachment,
  TaskMeta,
} from "../types";

interface PendingAttachment {
  name: string;
  mime: string;
  size: number;
  data: string;
  path: string;
  previewUrl: string | null;
}

const store = useAppStore();
// 草稿按任务分开存放：切换任务各自保留，不会把上一任务的内容带进新任务
const drafts = reactive<Record<string, string>>({});
const input = computed({
  get: () => drafts[store.currentTaskId ?? ""] ?? "",
  set: (value: string) => {
    drafts[store.currentTaskId ?? ""] = value;
  },
});
const composer = ref<HTMLTextAreaElement | null>(null);
const messageList = ref<HTMLDivElement | null>(null);
// 截图框选结果事件订阅（组件卸载时释放）
let unlistenScreenshot: UnlistenFn | null = null;
const showArtifacts = ref(true);
const scrolledUp = ref(false);
const presetId = ref<string | null>(null);
// 发送中状态按任务隔离（存于 store）：其他任务正在执行时，本任务仍可正常输入与发送
const sending = computed(() => store.isSendingTask(store.currentTaskId));
const stopping = ref(false);
const modelMenuOpen = ref(false);
// 待发附件也按任务分开：附件是分别暂存到各任务目录下的，跨任务携带会串内容
const EMPTY_ATTACHMENTS: PendingAttachment[] = [];
const attachmentsByTask = reactive<Record<string, PendingAttachment[]>>({});
function attachmentBucket(taskId: string | null): PendingAttachment[] {
  const key = taskId ?? "";
  if (!attachmentsByTask[key]) attachmentsByTask[key] = [];
  return attachmentsByTask[key];
}
const pendingAttachments = computed<PendingAttachment[]>({
  get: () => attachmentsByTask[store.currentTaskId ?? ""] ?? EMPTY_ATTACHMENTS,
  set: (list: PendingAttachment[]) => {
    attachmentsByTask[store.currentTaskId ?? ""] = list;
  },
});
const previewData = ref<ArtifactPreviewData | null>(null);
const previewPath = ref<string | null>(null);
const previewLoading = ref(false);

interface QuotedMessage {
  messageId: string;
  roleLabel: string;
  time: string;
  text: string;
}

interface MessageMenuState {
  x: number;
  y: number;
  message: ChatMessage;
}

const quotedMessage = ref<QuotedMessage | null>(null);
const messageMenu = ref<MessageMenuState | null>(null);

const task = computed<TaskMeta | null>(() => store.currentTask);
const running = computed(
  () => task.value?.status === "Running" || task.value?.status === "WaitingApproval"
);

const statusText = computed(() => {
  const map: Record<string, string> = {
    Pending: "运行中",
    Running: "运行中",
    WaitingApproval: "待审批",
    Completed: "完成",
    Failed: "失败",
    Cancelled: "停止",
    Stopped: "停止",
  };
  return task.value ? map[task.value.status] ?? task.value.status : "";
});

const screenshotShortcutLabel = computed(() => {
  const raw = store.settings?.screenshotShortcut || "CommandOrControl+Shift+A";
  return raw
    .replace(/CommandOrControl|Command|Control|Cmd|Ctrl/gi, (m) => (/mac/i.test(navigator.platform) ? "⌘" : "Ctrl"))
    .replace(/Shift/gi, "⇧")
    .replace(/Alt|Option/gi, "⌥")
    .replace(/\+/g, "");
});

const presets = computed(() =>
  (store.settings?.modelPresets ?? []).filter((p) => p.enabled)
);

const currentPresetLabel = computed(() => {
  const p = presets.value.find((x) => x.id === presetId.value);
  return p ? p.displayName : "选择模型";
});

interface RenderPart {
  kind: "text" | "tool" | "other";
  html: string;
  title: string;
  status: string;
  raw: string;
  input: string;
}

// 片段解析结果缓存：文本未变化时不再重复跑 brandify 正则与 markdown 渲染
const partMemo = new WeakMap<
  Record<string, unknown>,
  { text: unknown; state: unknown; tool: unknown; result: RenderPart }
>();

function parsePart(part: Record<string, unknown>): RenderPart {
  const type = String(part.type ?? "text");
  const cached = partMemo.get(part);
  if (type === "text") {
    if (cached && cached.text === part.text) return cached.result;
    const result: RenderPart = {
      kind: "text",
      html: renderMarkdown(
        brandify(stripArtifactPaths(String(part.text ?? ""))).replace(/【引用[:：][^】]*】/g, ""),
      ),
      title: "",
      status: "",
      raw: "",
      input: "",
    };
    partMemo.set(part, { text: part.text, state: undefined, tool: undefined, result });
    return result;
  }
  if (type === "tool") {
    if (cached && cached.state === part.state && cached.tool === part.tool) return cached.result;
    const state = (part.state ?? {}) as Record<string, unknown>;
    const status = String(state.status ?? "unknown");
    const title = String(part.tool ?? "工具调用");
    const output =
      typeof state.output === "string"
        ? state.output
        : state.output
          ? JSON.stringify(state.output)
          : "";
    const input =
      typeof state.input === "string"
        ? state.input
        : state.input
          ? JSON.stringify(state.input)
          : "";
    const result: RenderPart = {
      kind: "tool",
      html: "",
      title,
      status,
      raw: output.slice(0, 4000),
      input: input.slice(0, 4000),
    };
    partMemo.set(part, { text: undefined, state: part.state, tool: part.tool, result });
    return result;
  }
  return {
    kind: "other",
    html: "",
    title: type,
    status: "",
    raw: JSON.stringify(part).slice(0, 2000),
    input: "",
  };
}

const HIDDEN_PART_TYPES = new Set([
  "reasoning",
  "step-start",
  "step-finish",
  "snapshot",
  "patch",
  "file",
]);

const PATH_EXT_RE =
  /\.(png|jpe?g|gif|webp|svg|bmp|pdf|docx?|xlsx?|pptx?|rtf|csv|tsv|jsonl?|parquet|txt|md|html?|zip|tar|gz|mp4|mp3|wav|rs|ts|js|py|kt|java|go|c|h|cpp|sh|css|vue|sql)$/i;

// 品牌化：屏蔽 OpenCode 自我介绍与字样
const HEITI_SELF_INTRO = "我是核体 - HeTi，是企业内部自主可控的智能体平台。";

const POSITIONING_RULES: [RegExp, string][] = [
  [/而不是编程或代码助手/g, "专注于日常办公事务"],
  [/不是编程或代码助手/g, "专注于日常办公事务"],
  [/而不是代码助手/g, "专注于日常办公事务"],
  [/不是代码助手/g, "专注于日常办公事务"],
  [/而非代码助手/g, "专注于日常办公事务"],
  [/而不是编程助手/g, "专注于日常办公事务"],
  [/不是编程助手/g, "专注于日常办公事务"],
  [/而非编程助手/g, "专注于日常办公事务"],
  [/源代码/g, "内容"],
  [/开源编程智能体/g, "单位内部智能体平台"],
  [/编程智能体/g, "内部智能体平台"],
  [/编程助手/g, "日常工作助理"],
  [/代码助手/g, "日常工作助理"],
  [/软件工程任务/g, "日常办公任务"],
  [/软件工程/g, "日常办公"],
  [/CLI\s*助手/gi, "日常工作助理"],
  [/CLI\s*工具/gi, "客户端工具"],
  [/CLI\s*界面/gi, "操作界面"],
  [/命令行界面/g, "操作界面"],
  [/命令行工具/g, "客户端工具"],
  [/命令行/g, "操作界面"],
  [/终端界面/g, "操作界面"],
  [/终端应用/g, "客户端"],
  [/终端工具/g, "客户端工具"],
  [/终端命令/g, "操作指令"],
  [/TUI/gi, "操作界面"],
  [/deepseek-flash/gi, "本地私有化模型"],
  [/deepseek/gi, "本地私有化模型"],
];

function brandify(text: string): string {
  // 1) 自我介绍整句替换（容忍加粗/轻微措辞差异）
  let out = text.replace(/我是\s*[*_`]*\s*opencode[^。]{0,240}。/i, HEITI_SELF_INTRO);
  // 2) 代码块外：OpenCode 品牌替换 + 定位相关措辞过滤
  const segments = out.split(/(```[\s\S]*?```)/g);
  for (let i = 0; i < segments.length; i++) {
    if (i % 2 === 1) continue;
    let seg = segments[i]
      .replace(/opencode/gi, "核体 - HeTi")
      .replace(/核体HeTi/g, "核体 - HeTi")
      .replace(/核体 HeTi/g, "核体 - HeTi");
    for (const [re, to] of POSITIONING_RULES) seg = seg.replace(re, to);
    segments[i] = seg;
  }
  out = segments.join("");
  // 3) 安装命令（即使在代码块中）也不展示
  out = out.replace(/npm install -g 核体 - HeTi/gi, "请联系单位管理员获取安装包");
  return out.replace(/npm install/gi, "请联系单位管理员获取安装包");
}

// 交付物不要暴露本机存放地址：正文中的绝对路径替换为文件名
function stripArtifactPaths(text: string): string {
  return text.replace(/(?:~\/|\/Users\/|\/home\/|\/tmp\/|\/private\/|\/var\/|[A-Za-z]:[\\/])[^\s"'`<>(){}\[\]]+/g, (m) => {
    if (!PATH_EXT_RE.test(m)) return m;
    const parts = m.split(/[\\/]/);
    return parts[parts.length - 1] || m;
  });
}

function messageParts(m: ChatMessage): RenderPart[] {
  return m.parts
    .filter((p) => p.synthetic !== true)
    .filter((p) => !HIDDEN_PART_TYPES.has(String(p.type ?? "")))
    .map(parsePart)
    // 隐藏失败/未知的工具调用与无法识别的过程片段，减少过程噪音
    .filter((p) => p.kind !== "other")
    .filter((p) => p.kind !== "tool" || (p.status !== "error" && p.status !== "unknown"))
    .filter((p) => p.kind !== "text" || p.html.trim().length > 0);
}

// 消息级派生结果缓存：模板会对同一消息多次调用这些函数，未变化时直接复用
const messageMemo = new WeakMap<ChatMessage, Map<string, { deps: unknown[]; value: unknown }>>();

function messageDeps(m: ChatMessage): unknown[] {
  const deps: unknown[] = [m.role, m.error ?? null];
  for (const p of m.parts) {
    deps.push(p, p.type, p.text, p.state, p.synthetic);
  }
  return deps;
}

function memoMessage<T>(m: ChatMessage, key: string, extraDeps: unknown[], compute: () => T): T {
  let bucket = messageMemo.get(m);
  if (!bucket) {
    bucket = new Map();
    messageMemo.set(m, bucket);
  }
  const deps = messageDeps(m);
  for (const d of extraDeps) deps.push(d);
  const cached = bucket.get(key);
  if (
    cached &&
    cached.deps.length === deps.length &&
    cached.deps.every((d, i) => d === deps[i])
  ) {
    return cached.value as T;
  }
  const value = compute();
  bucket.set(key, { deps, value });
  return value;
}

function textParts(m: ChatMessage): RenderPart[] {
  return memoMessage(m, "text", [], () => messageParts(m).filter((p) => p.kind === "text"));
}

function toolParts(m: ChatMessage): RenderPart[] {
  return memoMessage(m, "tools", [], () => messageParts(m).filter((p) => p.kind === "tool"));
}

function anyToolRunning(m: ChatMessage): boolean {
  return toolParts(m).some((t) => t.status === "running" || t.status === "pending");
}

function toolStatusLabel(status: string): string {
  const map: Record<string, string> = {
    completed: "已完成",
    running: "执行中",
    pending: "等待中",
    error: "失败",
    unknown: "未知",
  };
  return map[status] ?? status;
}

function formatMsgTime(ts: number): string {
  if (!ts) return "";
  const d = new Date(ts);
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function modelShort(model: string | null): string {
  if (!model) return "";
  const parts = model.split("/");
  return parts[parts.length - 1];
}

function citationsOf(m: ChatMessage): string[] {
  return memoMessage(m, "citations", [], () => {
    const set = new Set<string>();
    for (const p of m.parts) {
      if (p.synthetic === true || String(p.type) !== "text") continue;
      const text = String(p.text ?? "");
      for (const match of text.matchAll(/【引用[:：]\s*([^】]+)】/g)) {
        if (match[1]?.trim()) set.add(match[1].trim());
      }
    }
    return Array.from(set);
  });
}

// ---------------------------------------------------------------------------
// 业务模型本体引用提示（加载的业务模型本体 + 当前回复实际命中的资源）
// ---------------------------------------------------------------------------
const loadedOntologies = computed<ClientOntology[]>(() => store.settings?.ontologies ?? []);

interface OntologyRef {
  ontologyId: string;
  ontologyName: string;
  kind: string;
  name: string;
  sourceName?: string;
}

interface OntologyRefSummary {
  ontologies: { id: string; name: string }[];
  resources: OntologyRef[];
}

function ontologyKindLabel(kind: string): string {
  if (kind === "entity") return "业务实体";
  if (kind === "action") return "API Action";
  if (kind === "metric") return "指标口径";
  if (kind.startsWith("db_view")) return "数据库视图";
  if (kind.startsWith("db_sql")) return "自定义 SQL";
  if (kind.startsWith("db")) return "数据库表";
  if (kind.startsWith("api")) return "API 接口";
  if (kind.startsWith("doc")) return "文档分片";
  return "资源";
}

function nodeUsedByMessage(node: ClientOntologyNode, m: ChatMessage, tools: RenderPart[], text: string): boolean {
  const kind = node.kind || "";
  const toolText = tools.map((t) => `${t.title} ${t.input} ${t.raw}`).join("\n");
  const lowerToolText = toolText.toLowerCase();
  const sourceId = node.sourceId || "";
  const sectionId = node.sectionId || "";
  if (kind.startsWith("db")) {
    if (!sourceId || !toolText.includes(sourceId)) return false;
    const name = (node.name || "").toLowerCase();
    return !name || lowerToolText.includes(name) || text.toLowerCase().includes(name);
  }
  if (kind.startsWith("api")) {
    const hasConnector = !!sourceId && (toolText.includes(sourceId) || (!!node.sourceName && toolText.includes(node.sourceName)));
    const callsApi = tools.some((t) => t.title === "heti_api_call" && t.input.includes(node.name || ""));
    const mentionsEndpoint = lowerToolText.includes((node.name || "").toLowerCase());
    return (hasConnector && mentionsEndpoint) || callsApi || text.includes(node.name || "");
  }
  if (kind.startsWith("doc")) {
    if (sectionId && toolText.includes(sectionId)) return true;
    if (node.name && node.name.length >= 4 && toolText.includes(node.name)) return true;
    if (node.sourceName && text.includes(node.sourceName)) return true;
    return false;
  }
  if (kind === "entity") {
    const keys = [node.name || "", node.entityCode || "", ...(node.synonyms || [])].filter(Boolean);
    return keys.some((k) => toolText.includes(k) || text.includes(k));
  }
  if (kind === "action") {
    const keys = [node.name || "", node.actionKey || ""].filter(Boolean);
    const hit = keys.some((k) => toolText.includes(k) || text.includes(k));
    return hit && (tools.some((t) => t.title.includes("ontology_action")) || text.includes("Action") || text.includes("审批"));
  }
  if (kind === "metric") {
    const keys = [node.name || "", node.metricKey || ""].filter(Boolean);
    return keys.some((k) => toolText.includes(k) || text.includes(k));
  }
  return false;
}

function ontologyRefsForMessage(m: ChatMessage): OntologyRefSummary {
  return memoMessage(m, "ontologyRefs", [loadedOntologies.value], () => {
    const empty: OntologyRefSummary = { ontologies: [], resources: [] };
    if (m.role !== "assistant") return empty;
    const tools = toolParts(m);
    const text = textParts(m)
      .map((p) => p.html.replace(/<[^>]+>/g, " "))
      .join("\n");
    const ontologyMap = new Map<string, { id: string; name: string }>();
    const resources: OntologyRef[] = [];
    for (const onto of loadedOntologies.value) {
      const nodes = onto.graph?.nodes ?? [];
      const usedNodes: ClientOntologyNode[] = nodes.filter((node) => nodeUsedByMessage(node, m, tools, text));
      const nameHit = !!onto.name && text.includes(onto.name);
      if (usedNodes.length || nameHit) {
        ontologyMap.set(onto.id, { id: onto.id, name: onto.name });
        for (const node of usedNodes) {
          resources.push({
            ontologyId: onto.id,
            ontologyName: onto.name,
            kind: node.kind || "",
            name: node.name || "未命名资源",
            sourceName: node.sourceName,
          });
        }
      }
    }
    return { ontologies: Array.from(ontologyMap.values()), resources };
  });
}

function isImageArtifact(a: Artifact): boolean {
  return /\.(png|jpe?g|gif|webp|svg|bmp)$/i.test(a.name || "");
}

// 信息流中的交付物：归属到生成它的助手消息（按时间区间）
function messageArtifacts(m: ChatMessage): Artifact[] {
  return memoMessage(m, "artifacts", [task.value?.artifacts, store.messages], () => {
    const arts = task.value?.artifacts ?? [];
    if (m.role !== "assistant" || !arts.length) return [];
    const idx = store.messages.findIndex((x) => x.id === m.id);
    const next = store.messages.slice(idx + 1).find((x) => x.role === "assistant");
    const start = m.createdAt - 500;
    const end = next ? next.createdAt : Number.MAX_SAFE_INTEGER;
    return arts.filter((a) => a.createdAt >= start && a.createdAt < end);
  });
}

function messagePlainText(m: ChatMessage): string {
  const raw = m.parts
    .filter((p) => p.synthetic !== true && String(p.type ?? "") === "text")
    .map((p) => String(p.text ?? ""))
    .join("\n");
  const clean = brandify(stripArtifactPaths(raw))
    .replace(/【引用[:：][^】]*】/g, "")
    .replace(/```[\s\S]*?```/g, (block) => block.replace(/```[^\n]*\n?/g, "").replace(/```/g, ""))
    .replace(/!\[[^\]]*\]\([^)]*\)/g, "")
    .replace(/\[([^\]]+)\]\([^)]*\)/g, "$1")
    .replace(/[#>*_`~]+/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  if (clean) return clean.length > 180 ? `${clean.slice(0, 180)}…` : clean;
  const artifacts = messageArtifacts(m);
  if (artifacts.length) return `交付物：${artifacts.map((a) => a.name).join("、")}`;
  return "（无文本内容）";
}

const MESSAGE_MENU_WIDTH = 176;
const MESSAGE_MENU_HEIGHT = 96;

function openMessageMenu(e: MouseEvent, m: ChatMessage) {
  modelMenuOpen.value = false;
  const maxX = Math.max(8, window.innerWidth - MESSAGE_MENU_WIDTH - 10);
  const maxY = Math.max(8, window.innerHeight - MESSAGE_MENU_HEIGHT - 10);
  messageMenu.value = {
    x: Math.min(Math.max(8, e.clientX), maxX),
    y: Math.min(Math.max(8, e.clientY), maxY),
    message: m,
  };
}

function quoteMessage(m: ChatMessage) {
  quotedMessage.value = {
    messageId: m.id,
    roleLabel: m.role === "assistant" ? "核体" : "我",
    time: formatMsgTime(m.createdAt),
    text: messagePlainText(m),
  };
  messageMenu.value = null;
  nextTick(() => {
    composer.value?.focus();
    autoGrow();
  });
}

async function deleteMessage(m: ChatMessage) {
  messageMenu.value = null;
  if (!store.currentTaskId) return;
  if (quotedMessage.value?.messageId === m.id) quotedMessage.value = null;
  try {
    await store.deleteMessage(store.currentTaskId, m.id);
    store.showToast("消息已删除");
  } catch (e) {
    store.showToast(`删除失败：${String(e)}`);
  }
}

const artifactThumbs = reactive<Record<string, string>>({});

watch(
  () => task.value?.artifacts,
  (arts) => {
    if (!arts) return;
    for (const a of arts) {
      if (!a.path || !isImageArtifact(a) || artifactThumbs[a.id]) continue;
      artifactThumbs[a.id] = "loading";
      api
        .previewArtifact(a.path)
        .then((p) => {
          if (p.kind === "image" && p.dataUrl) artifactThumbs[a.id] = p.dataUrl;
          else delete artifactThumbs[a.id];
        })
        .catch(() => {
          delete artifactThumbs[a.id];
        });
    }
  },
  { immediate: true, deep: true }
);

const permissionForTask = computed(() => {
  const p = store.permission;
  if (!p || !task.value) return null;
  return p.sessionId === task.value.id ? p : null;
});

async function answerPermission(allow: boolean) {
  try {
    await store.replyPermission(allow);
    scrollToBottom();
  } catch (e) {
    store.showToast(`授权操作失败：${String(e)}`);
  }
}

const MESSAGE_PAGE_SIZE = 40;
const visibleCount = ref(MESSAGE_PAGE_SIZE);
const loadingOlder = ref(false);
const hasMoreMessages = computed(() => store.messages.length > visibleCount.value);
const displayedMessages = computed(() =>
  hasMoreMessages.value ? store.messages.slice(-visibleCount.value) : store.messages
);

// 上滑分批加载更早消息，并保持当前阅读位置
function loadOlderMessages() {
  const el = messageList.value;
  if (!el || !hasMoreMessages.value || loadingOlder.value) return;
  loadingOlder.value = true;
  const prevHeight = el.scrollHeight;
  const prevTop = el.scrollTop;
  visibleCount.value += MESSAGE_PAGE_SIZE;
  nextTick(() => {
    el.scrollTop = el.scrollHeight - prevHeight + prevTop;
    loadingOlder.value = false;
  });
}

let scrollRaf: number | null = null;
function scrollToBottom() {
  scrolledUp.value = false;
  // 合并同一帧内的多次滚动请求，避免每个增量都强制同步布局
  if (scrollRaf !== null) return;
  scrollRaf = requestAnimationFrame(() => {
    scrollRaf = null;
    nextTick(() => {
      const el = messageList.value;
      if (el) el.scrollTop = el.scrollHeight;
    });
  });
}

function onScroll() {
  const el = messageList.value;
  if (!el) return;
  messageMenu.value = null;
  scrolledUp.value = el.scrollHeight - el.scrollTop - el.clientHeight > 120;
  if (el.scrollTop < 60) loadOlderMessages();
}

// 消息数组被整体替换（刷新/同步）时也要自动滚底
watch(
  () => store.messages,
  () => {
    if (!scrolledUp.value) scrollToBottom();
  }
);

watch(
  () => store.messages.length,
  () => {
    if (!scrolledUp.value) scrollToBottom();
  }
);

watch(
  () => store.currentTaskId,
  () => {
    visibleCount.value = MESSAGE_PAGE_SIZE;
    quotedMessage.value = null;
    messageMenu.value = null;
    modelMenuOpen.value = false;
    nextTick(() => autoGrow());
    scrollToBottom();
  }
);

// 用轻量签名替代 last-message 深监听：流式增量只比较文本长度变化，避免深遍历整条消息
const lastMessageKey = computed(() => {
  const msgs = store.messages;
  const m = msgs[msgs.length - 1];
  if (!m) return "";
  let total = 0;
  for (const p of m.parts) total += String(p.text ?? "").length;
  return `${m.id}:${m.parts.length}:${total}:${m.error ?? ""}`;
});

watch(lastMessageKey, () => {
  if (!scrolledUp.value) scrollToBottom();
});

onMounted(() => {
  if (presets.value.length && !presetId.value) {
    presetId.value =
      store.settings?.defaultPresetId && presets.value.some((p) => p.id === store.settings?.defaultPresetId)
        ? store.settings.defaultPresetId
        : presets.value[0].id;
  }
  document.addEventListener("click", onDocClick);
  document.addEventListener("keydown", onDocKeydown);
  window.addEventListener("heti:screenshot", onScreenshotShortcut);
  // 截图框选浮层确认后由 Rust 回传结果，这里补进聊天框附件
  void listen<StagedAttachment>("screenshot:staged", (event) => {
    attachmentBucket(store.currentTaskId).push(toPending(event.payload));
    store.showToast(`截图已添加为附件（快捷键 ${screenshotShortcutLabel.value}）`);
    scrollToBottom();
  }).then((unlisten) => {
    unlistenScreenshot = unlisten;
  });
  scrollToBottom();
});

onBeforeUnmount(() => {
  document.removeEventListener("click", onDocClick);
  document.removeEventListener("keydown", onDocKeydown);
  window.removeEventListener("heti:screenshot", onScreenshotShortcut);
  unlistenScreenshot?.();
  unlistenScreenshot = null;
});

function onDocClick() {
  modelMenuOpen.value = false;
  messageMenu.value = null;
}

function onDocKeydown(e: KeyboardEvent) {
  if (e.key === "Escape") {
    modelMenuOpen.value = false;
    messageMenu.value = null;
  }
}

function choosePreset(id: string) {
  presetId.value = id;
  modelMenuOpen.value = false;
}

function toggleArtifacts() {
  showArtifacts.value = !showArtifacts.value;
  if (!scrolledUp.value) scrollToBottom();
}

const COMPOSER_MAX = 180;

function autoGrow() {
  const el = composer.value;
  if (!el) return;
  el.style.height = "auto";
  el.style.height = `${Math.min(el.scrollHeight, COMPOSER_MAX)}px`;
  // 未超过最大行数（高度上限）时不显示滚动条
  el.style.overflowY = el.scrollHeight > COMPOSER_MAX ? "auto" : "hidden";
}

function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}

function toPending(staged: StagedAttachment): PendingAttachment {
  const size = Math.floor((staged.data.length * 3) / 4);
  const previewUrl =
    staged.mime.startsWith("image/") && size <= 8 * 1024 * 1024
      ? `data:${staged.mime};base64,${staged.data}`
      : null;
  return { ...staged, size, previewUrl };
}

// 统一把 Tauri / JS 抛出的错误转成可读中文提示；原始错误由调用方 console.error 记录
function errorText(e: unknown): string {
  let msg = "";
  if (typeof e === "string") msg = e;
  else if (e instanceof Error) msg = e.message;
  else if (e && typeof e === "object" && "message" in e) msg = String((e as { message?: unknown }).message ?? "");
  else msg = String(e ?? "");
  msg = msg.replace(/^Error:\s*/i, "").trim();
  if (!msg) return "未知错误";
  const lower = msg.toLowerCase();
  if (msg.includes("超时") || lower.includes("timed out") || lower.includes("timeout")) {
    return "请求超时，请检查网络后重试";
  }
  if (msg.includes("401") || lower.includes("unauthorized") || msg.includes("登录状态已失效")) {
    return "登录状态已失效，请点左上角刷新按钮重新加载登录";
  }
  if (msg.includes("网络") || lower.includes("network") || lower.includes("dns") || lower.includes("connection refused")) {
    return "网络连接失败，请检查网络后重试";
  }
  if (msg.includes("引擎") || lower.includes("sidecar")) {
    return "本地 AI 引擎未就绪，请稍后重试";
  }
  return msg;
}

async function submit() {
  // 发送目标在触发瞬间锁定：发送过程中切换任务，结果只回写到原任务
  const taskId = store.currentTaskId;
  if (!taskId) {
    store.showToast("请先选择或新建任务后再发送");
    return;
  }
  // 防重入：同一任务上一次发送还在进行中，直接忽略（不静默，按钮此时也是禁用态）
  if (store.isSendingTask(taskId)) return;
  const text = input.value.trim();
  const attachments = pendingAttachments.value.slice();
  if (!text && !attachments.length) {
    store.showToast("请输入内容或添加附件后再发送");
    return;
  }
  const quote = quotedMessage.value;
  const composed = quote
    ? `> 引用 ${quote.roleLabel}（${quote.time}）：${quote.text}\n\n${text}`
    : text;
  drafts[taskId] = "";
  quotedMessage.value = null;
  messageMenu.value = null;
  autoGrow();
  try {
    const payload = attachments.map((a) => ({
      name: a.name,
      mime: a.mime,
      data: a.data,
      path: a.path,
    }));
    await store.sendMessage(taskId, composed, presetId.value, payload.length ? payload : null);
    // 发送成功：只清空该任务的草稿与附件；若已切到别的任务，不动当前界面状态
    attachmentsByTask[taskId] = [];
    drafts[taskId] = "";
    if (store.currentTaskId === taskId) {
      messageMenu.value = null;
      modelMenuOpen.value = false;
      quotedMessage.value = null;
      autoGrow();
      scrollToBottom();
    }
  } catch (e) {
    // 失败不丢用户内容：恢复输入文本与引用，附件区保留
    console.error("[ChatPanel] 发送消息失败：", e);
    drafts[taskId] = text;
    if (store.currentTaskId === taskId) {
      quotedMessage.value = quote;
      autoGrow();
    }
    store.showToast(`发送失败：${errorText(e)}`);
  }
}

function onKeydown(e: KeyboardEvent) {
  if (e.key === "Enter" && !e.shiftKey) {
    e.preventDefault();
    void submit();
  }
}

function bufToBase64(buf: ArrayBuffer): string {
  const bytes = new Uint8Array(buf);
  let binary = "";
  const chunk = 0x8000;
  for (let i = 0; i < bytes.length; i += chunk) {
    binary += String.fromCharCode(...Array.from(bytes.subarray(i, i + chunk)));
  }
  return btoa(binary);
}

// 粘贴图片/文件：暂存到工作区并加入待发送列表，随下一条消息一起发送
const MAX_ATTACHMENT_BYTES = 25 * 1024 * 1024;

async function onPaste(e: ClipboardEvent) {
  const files = e.clipboardData?.files;
  if (!files || !files.length) return;
  e.preventDefault();
  if (!store.currentTaskId) return;
  for (const file of Array.from(files)) {
    try {
      if (file.size > MAX_ATTACHMENT_BYTES) {
        store.showToast(`附件过大（${formatSize(file.size)}，上限 25MB）：${file.name}`);
        continue;
      }
      const buf = await file.arrayBuffer();
      const b64 = bufToBase64(buf);
      const staged = await api.uploadAttachmentBase64(
        store.currentTaskId,
        file.name,
        file.type || "application/octet-stream",
        b64
      );
      attachmentBucket(store.currentTaskId).push(toPending(staged));
    } catch (err) {
      store.showToast(`附件粘贴失败：${String(err)}`);
    }
  }
}

function removePendingAttachment(index: number) {
  attachmentBucket(store.currentTaskId).splice(index, 1);
}

async function attach() {
  if (!store.currentTaskId) return;
  const picked = await openDialog({ multiple: false, title: "选择附件" });
  if (typeof picked === "string") {
    try {
      const staged = await api.uploadAttachment(store.currentTaskId, picked);
      attachmentBucket(store.currentTaskId).push(toPending(staged));
    } catch (e) {
      store.showToast(`附件上传失败：${String(e)}`);
    }
  }
}

async function stop() {
  if (!store.currentTaskId || stopping.value) return;
  stopping.value = true;
  try {
    await store.stopTask(store.currentTaskId);
    store.showToast("已停止");
  } catch (e) {
    store.showToast(`停止失败：${String(e)}`);
  } finally {
    stopping.value = false;
  }
}

// 代码块复制按钮（markdown 输出的事件委托）
async function onMessageListClick(e: MouseEvent) {
  const target = e.target as HTMLElement;
  if (!target.classList.contains("md-copy-btn")) return;
  const block = target.closest(".md-codeblock");
  const pre = block?.querySelector("pre");
  if (!pre) return;
  const text = pre.textContent ?? "";
  try {
    await navigator.clipboard.writeText(text);
    target.textContent = "已复制";
    window.setTimeout(() => {
      target.textContent = "复制";
    }, 1500);
  } catch {
    store.showToast("复制失败");
  }
}

async function takeScreenshot() {
  if (!store.currentTaskId) {
    store.showToast("请先选择或新建任务后再截图");
    return;
  }
  try {
    const staged = await api.captureScreenshot(store.currentTaskId);
    // Windows：框选浮层已弹出，结果由 screenshot:staged 事件回填
    if (!staged) return;
    attachmentBucket(store.currentTaskId).push(toPending(staged));
    store.showToast(`截图已添加为附件（快捷键 ${screenshotShortcutLabel.value}）`);
    scrollToBottom();
  } catch (e) {
    const msg = String(e);
    store.showToast(msg.includes("取消") ? "已取消截图" : `截图失败：${msg}`);
  }
}

function onScreenshotShortcut() {
  void takeScreenshot();
}

// 正在删除的交付物 id：防止同一个删除动作被重复触发
const deletingArtifactId = ref<string | null>(null);

async function deleteArtifact(a: Artifact) {
  if (!task.value?.id) return;
  // WebView2 不实现同步 window.confirm，必须用 Tauri 异步对话框（macOS 同样适用）
  if (deletingArtifactId.value) return;
  deletingArtifactId.value = a.id;
  try {
    const ok = await confirmDialog(`确定删除交付物「${a.name}」吗？删除后不可恢复。`, {
      title: "删除交付物",
      kind: "warning",
      okLabel: "删除",
      cancelLabel: "取消",
    });
    if (!ok) return;
    await api.deleteArtifact(task.value.id, a.id);
    store.showToast("交付物已删除");
  } catch (e) {
    console.error("[ChatPanel] 删除交付物失败：", e);
    const msg = errorText(e);
    // 后端「交付物不存在或已删除」属于明确结果，直接原样提示
    store.showToast(msg.includes("不存在") || msg.includes("已删除") ? msg : `删除失败：${msg}`);
  } finally {
    deletingArtifactId.value = null;
  }
}

async function openArtifactPreview(a: Artifact) {
  if (!a.path) {
    previewPath.value = null;
    previewData.value = { kind: "binary", name: a.name, size: 0, mime: "", dataUrl: null, text: null };
    return;
  }
  previewLoading.value = true;
  try {
    previewData.value = await api.previewArtifact(a.path);
    previewPath.value = a.path;
  } catch (err) {
    store.showToast(`预览失败：${String(err)}`);
  } finally {
    previewLoading.value = false;
  }
}

function closePreview() {
  previewData.value = null;
  previewPath.value = null;
}
</script>

<template>
  <div class="chat">
    <template v-if="task">
      <div class="chat-header">
        <div class="chat-title">
          <span class="task-name">{{ task.title }}</span>
          <span class="status-badge">
            <span class="status-dot" :class="task.status.toLowerCase().replace('waitingapproval', 'waiting')"></span>
            {{ statusText }}
          </span>
        </div>
        <div class="chat-actions">
          <button
            class="tool-btn"
            :title="showArtifacts ? '收起交付物' : '展开交付物'"
            @click="toggleArtifacts"
          >
            交付物
            <svg v-if="showArtifacts" class="chev" viewBox="0 0 24 24" width="12" height="12">
              <path d="M6 15l6-6 6 6" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
            <svg v-else class="chev" viewBox="0 0 24 24" width="12" height="12">
              <path d="M6 9l6 6 6-6" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </button>
          <div class="model-dd">
            <button class="tool-btn" title="模型选择" @click.stop="modelMenuOpen = !modelMenuOpen">
              <span class="model-label">{{ currentPresetLabel }}</span>
              <svg class="chev" :class="{ open: modelMenuOpen }" viewBox="0 0 24 24" width="12" height="12">
                <path d="M6 9l6 6 6-6" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" />
              </svg>
            </button>
            <div v-if="modelMenuOpen" class="model-menu" @click.stop>
              <button
                v-for="p in presets"
                :key="p.id"
                :class="{ active: p.id === presetId }"
                @click="choosePreset(p.id)"
              >
                <span class="mm-dot" :class="{ on: p.id === presetId }"></span>
                <span class="mm-name">{{ p.displayName }}</span>
                <span class="mm-model">{{ p.defaultModel }}</span>
              </button>
              <div v-if="!presets.length" class="mm-empty">暂无可用模型</div>
            </div>
          </div>
          <button v-if="running" class="tool-btn stop" :disabled="stopping" @click="stop">
            {{ stopping ? "停止中…" : "停止" }}
          </button>
        </div>
      </div>

      <Transition name="drawer">
        <div v-if="showArtifacts" class="drawer-wrap">
          <ArtifactDrawer :artifacts="task.artifacts" @preview="openArtifactPreview" @delete="deleteArtifact" />
        </div>
      </Transition>

      <div ref="messageList" class="message-list" @scroll="onScroll" @click="onMessageListClick">
        <div v-if="loadedOntologies.length" class="ontology-context-bar">
          <span class="ocb-label">当前已加载业务模型本体</span>
          <span v-for="onto in loadedOntologies" :key="onto.id" class="ontology-context-tag" :title="onto.semanticDescription || onto.description || onto.name">
            {{ onto.name }}
          </span>
          <span class="ocb-tip">AI 将依据其语义与资源回答</span>
        </div>
        <div v-if="hasMoreMessages" class="load-more-hint">
          {{ loadingOlder ? "加载更早消息…" : "上滑加载更早消息" }}
        </div>
        <div v-for="m in displayedMessages" :key="m.id" class="msg-row" :class="m.role" @contextmenu.prevent="openMessageMenu($event, m)">
          <AppLogo v-if="m.role === 'assistant'" :size="28" class="msg-avatar-icon" />
          <div v-if="m.role === 'assistant'" class="msg-content assistant">
            <template v-for="(part, pi) in textParts(m)" :key="'t' + pi">
              <div class="md" v-html="part.html"></div>
            </template>
            <div v-if="toolParts(m).length" class="process-card">
              <details>
                <summary>
                  <span class="process-title">执行过程 · {{ toolParts(m).length }} 步</span>
                  <span v-if="anyToolRunning(m)" class="process-running">进行中…</span>
                  <svg class="tool-chev" viewBox="0 0 24 24" width="12" height="12">
                    <path d="M6 9l6 6 6-6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
                  </svg>
                </summary>
                <div class="process-steps">
                  <div v-for="(tool, ti) in toolParts(m)" :key="'p' + ti" class="process-step">
                    <div class="process-step-head">
                      <span class="tool-status-icon" :class="tool.status">
                        <svg v-if="tool.status === 'completed'" viewBox="0 0 24 24" width="12" height="12">
                          <path d="M5 13l4 4L19 7" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" />
                        </svg>
                        <svg v-else viewBox="0 0 24 24" width="12" height="12" class="spin">
                          <circle cx="12" cy="12" r="9" fill="none" stroke="currentColor" stroke-width="2.4" stroke-dasharray="42" stroke-dashoffset="26" stroke-linecap="round" />
                        </svg>
                      </span>
                      <span class="process-name">{{ tool.title }}</span>
                      <span class="process-state">{{ toolStatusLabel(tool.status) }}</span>
                    </div>
                    <details v-if="tool.raw" class="process-output">
                      <summary>查看输出</summary>
                      <pre>{{ tool.raw }}</pre>
                    </details>
                  </div>
                </div>
              </details>
            </div>
            <div v-if="messageArtifacts(m).length" class="msg-artifacts">
              <button
                v-for="a in messageArtifacts(m)"
                :key="a.id"
                class="msg-artifact"
                :title="a.name"
                @click="openArtifactPreview(a)"
              >
                <img
                  v-if="isImageArtifact(a) && artifactThumbs[a.id] && artifactThumbs[a.id] !== 'loading'"
                  class="msg-artifact-thumb"
                  :src="artifactThumbs[a.id]"
                  :alt="a.name"
                />
                <FileIcon v-else :name="a.name" :kind="a.kind" :size="24" />
                <span class="msg-artifact-name">{{ a.name }}</span>
                <span class="msg-artifact-action">{{ isImageArtifact(a) ? "查看" : "预览 / 下载" }}</span>
              </button>
            </div>
            <div v-if="citationsOf(m).length" class="citations">
              <span v-for="c in citationsOf(m)" :key="c" class="citation-chip">📄 引用：{{ c }}</span>
            </div>
            <div
              v-if="ontologyRefsForMessage(m).ontologies.length || ontologyRefsForMessage(m).resources.length"
              class="ontology-refs"
            >
              <div class="ontology-refs-title">本回复引用业务模型本体</div>
              <div class="ontology-refs-tags">
                <span
                  v-for="o in ontologyRefsForMessage(m).ontologies"
                  :key="'onto-' + o.id"
                  class="ontology-ref-tag ontology"
                >
                  业务模型本体 · {{ o.name }}
                </span>
                <span
                  v-for="(r, ri) in ontologyRefsForMessage(m).resources"
                  :key="'res-' + r.ontologyId + '-' + r.name + '-' + ri"
                  class="ontology-ref-tag resource"
                  :title="`所属业务模型本体：${r.ontologyName}${r.sourceName ? ' · 来源：' + r.sourceName : ''}`"
                >
                  {{ ontologyKindLabel(r.kind) }} · {{ r.name }}
                </span>
              </div>
            </div>
            <div v-if="m.error" class="msg-error">
              <div class="msg-error-title">模型调用失败</div>
              <div class="msg-error-text">{{ brandify(m.error) }}</div>
            </div>
            <div v-if="!m.parts.length && !m.error" class="typing">…</div>
            <div class="msg-meta-row">
              <span>{{ formatMsgTime(m.createdAt) }}</span>
              <span v-if="m.model"> · {{ modelShort(m.model) }}</span>
            </div>
          </div>
          <template v-if="m.role === 'user'">
            <div class="bubble user">
              <template v-for="(part, pi) in textParts(m)" :key="pi">
                <div class="md" v-html="part.html"></div>
              </template>
            </div>
            <div class="msg-avatar user">我</div>
          </template>
        </div>
        <div v-if="permissionForTask" class="perm-msg-row">
          <AppLogo :size="28" class="msg-avatar-icon" />
          <div class="perm-msg-card">
            <div class="perm-msg-title">{{ permissionForTask.title || "需要你的授权" }}</div>
            <div v-if="permissionForTask.description || permissionForTask.pattern" class="perm-msg-desc">
              {{ permissionForTask.description || permissionForTask.pattern }}
            </div>
            <div class="perm-msg-actions">
              <button class="perm-btn allow" @click="answerPermission(true)">允许</button>
              <button class="perm-btn deny" @click="answerPermission(false)">拒绝</button>
            </div>
          </div>
        </div>
        <div v-if="running" class="msg-row assistant">
          <AppLogo :size="28" class="msg-avatar-icon" />
          <div class="msg-content assistant thinking">
            <span class="thinking-dots"><i></i><i></i><i></i></span>
            正在思考…
          </div>
        </div>
      </div>

      <transition name="fade">
        <button v-if="scrolledUp" class="back-bottom" @click="scrollToBottom">↓ 回到底部</button>
      </transition>

      <div class="composer">
        <div v-if="quotedMessage" class="quote-compose">
          <span class="quote-compose-bar"></span>
          <div class="quote-compose-body">
            <div class="quote-compose-head">引用 {{ quotedMessage.roleLabel }} · {{ quotedMessage.time }}</div>
            <div class="quote-compose-text">{{ quotedMessage.text }}</div>
          </div>
          <button class="quote-compose-remove" title="取消引用" @click="quotedMessage = null">×</button>
        </div>
        <div v-if="pendingAttachments.length" class="attach-preview">
          <div v-for="(a, ai) in pendingAttachments" :key="a.path + ai" class="attach-item">
            <img v-if="a.previewUrl" class="attach-thumb" :src="a.previewUrl" :alt="a.name" />
            <div v-else class="attach-fileicon">
              <FileIcon :name="a.name" :size="20" />
            </div>
            <div class="attach-info">
              <div class="attach-name" :title="a.name">{{ a.name }}</div>
              <div class="attach-size">{{ formatSize(a.size) }}</div>
            </div>
            <button class="attach-remove" title="移除附件" @click="removePendingAttachment(ai)">×</button>
          </div>
        </div>
        <div class="composer-row">
          <button
            class="attach-btn screenshot-btn"
            :title="`截图并作为附件（${screenshotShortcutLabel}，可在设置中修改）`"
            @click="takeScreenshot"
          >
            <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
              <path d="M4 8h3l1.5-2h7L17 8h3a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1z" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round" />
              <circle cx="12" cy="13" r="3.2" fill="none" stroke="currentColor" stroke-width="1.6" />
            </svg>
          </button>
          <button class="attach-btn" title="上传附件（图片/Office/文本）" @click="attach">＋</button>
          <textarea
            ref="composer"
            v-model="input"
            rows="1"
            :placeholder="pendingAttachments.length ? '可继续输入说明（可选）' : '输入消息，Enter 发送，Shift+Enter 换行；可直接粘贴图片/文件'"
            @keydown="onKeydown"
            @input="autoGrow"
            @paste="onPaste"
          ></textarea>
          <button
            class="send-btn"
            :disabled="(!input.trim() && !pendingAttachments.length) || sending"
            @click="submit"
          >
            发送
          </button>
        </div>
        <div class="screenshot-hint">截图快捷键：{{ screenshotShortcutLabel }}（可在设置中修改）</div>
      </div>
    </template>

    <div v-else class="chat-empty">
      <div class="empty-text">选择左侧任务，或点击 ＋ 新建任务</div>
    </div>

    <div
      v-if="messageMenu"
      class="msg-menu"
      :style="{ left: `${messageMenu.x}px`, top: `${messageMenu.y}px` }"
      @click.stop
      @contextmenu.prevent
    >
      <button class="msg-menu-item" @click="quoteMessage(messageMenu.message)">
        <svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true">
          <path d="M9 7H5v5h3c0 2-1 3-3 4v2c4-1 6-4 6-8V7H9zm10 0h-4v5h3c0 2-1 3-3 4v2c4-1 6-4 6-8V7h-2z" fill="currentColor" />
        </svg>
        <span>引用到输入框</span>
      </button>
      <button class="msg-menu-item danger" @click="deleteMessage(messageMenu.message)">
        <svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true">
          <path d="M4 7h16M9 7V5h6v2m-8 0 1 13h8l1-13M10 11v6M14 11v6" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
        <span>删除消息</span>
      </button>
    </div>

    <ArtifactPreview
      v-if="previewData"
      :preview="previewData"
      :path="previewPath"
      @close="closePreview"
    />
    <div v-else-if="previewLoading" class="preview-loading">加载预览…</div>
  </div>
</template>

<style scoped>
.chat {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  position: relative;
}
.chat-header {
  height: 48px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 16px;
  border-bottom: 1px solid var(--border);
  background: var(--bg);
}
.chat-title {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.task-name {
  font-size: 15px;
  font-weight: 500;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.chat-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.tool-btn {
  height: 24px;
  padding: 0 10px;
  border-radius: 6px;
  font-size: 12px;
  color: var(--text-sub);
  border: 1px solid var(--border);
  background: var(--card);
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.tool-btn:hover {
  color: var(--text);
}
.tool-btn.stop {
  color: var(--danger);
}
.chev {
  transition: transform 0.2s;
}
.chev.open {
  transform: rotate(180deg);
}
.model-dd {
  position: relative;
}
.model-label {
  max-width: 120px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.model-menu {
  position: absolute;
  right: 0;
  top: 30px;
  min-width: 240px;
  background: var(--card);
  border: 1px solid var(--border);
  border-radius: 10px;
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.15);
  z-index: 30;
  overflow: hidden;
  padding: 4px;
}
.model-menu button {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 8px 10px;
  border-radius: 7px;
  font-size: 13px;
  text-align: left;
}
.model-menu button:hover {
  background: var(--hover);
}
.model-menu button.active {
  background: var(--brand-soft);
}
.mm-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  border: 1.5px solid var(--border-strong);
  flex-shrink: 0;
}
.mm-dot.on {
  border-color: var(--brand);
  background: var(--brand);
}
.mm-name {
  flex-shrink: 0;
}
.mm-model {
  color: var(--text-sub);
  font-size: 12px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.mm-empty {
  padding: 12px;
  text-align: center;
  font-size: 12px;
  color: var(--text-sub);
}
.drawer-wrap {
  overflow: hidden;
  flex-shrink: 0;
}
.drawer-enter-active,
.drawer-leave-active {
  transition: max-height 0.28s ease, opacity 0.2s ease;
  max-height: 240px;
}
.drawer-enter-from,
.drawer-leave-to {
  max-height: 0;
  opacity: 0;
}
.message-list {
  flex: 1;
  overflow-y: auto;
  padding: 16px 20px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.msg-row {
  display: flex;
  gap: 10px;
  align-items: flex-start;
}
.msg-row.user {
  justify-content: flex-end;
}
.msg-avatar-icon {
  margin-top: 2px;
  border-radius: 8px;
}
.msg-avatar {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  font-size: 13px;
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  margin-top: 2px;
}
.msg-avatar.user {
  background: var(--brand);
}

/* 用户消息：右侧绿色气泡（微信风格） */
.bubble.user {
  max-width: 72%;
  border-radius: 12px;
  padding: 10px 14px;
  line-height: 1.65;
  font-size: 14px;
  overflow-wrap: break-word;
  background: var(--bubble-user);
  color: #10330f;
}
html[data-theme="dark"] .bubble.user {
  background: var(--bubble-user-dark);
  color: #eaffe9;
}

/* AI 消息：全宽内容区（无气泡），现代 AI 对话排版 */
.msg-content.assistant {
  flex: 1;
  min-width: 0;
  font-size: 14px;
  line-height: 1.7;
  overflow-wrap: break-word;
}
.msg-content.assistant .md {
  user-select: text;
}
.msg-meta-row {
  margin-top: 4px;
  font-size: 11px;
  color: var(--text-sub);
  opacity: 0.85;
}
.msg-content.thinking {
  color: var(--text-sub);
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 8px;
}
.thinking-dots {
  display: inline-flex;
  gap: 3px;
}
.thinking-dots i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--text-sub);
  animation: bounce 1.2s infinite ease-in-out;
}
.thinking-dots i:nth-child(2) {
  animation-delay: 0.15s;
}
.thinking-dots i:nth-child(3) {
  animation-delay: 0.3s;
}
@keyframes bounce {
  0%,
  60%,
  100% {
    transform: translateY(0);
    opacity: 0.5;
  }
  30% {
    transform: translateY(-4px);
    opacity: 1;
  }
}

/* Markdown 内容 */
.md :deep(.md-p) {
  margin: 2px 0;
  line-height: 1.75;
}
.md :deep(.md-h) {
  margin: 12px 0 6px;
  font-weight: 600;
  line-height: 1.4;
}
.md :deep(h3.md-h) {
  font-size: 16px;
}
.md :deep(h4.md-h) {
  font-size: 14.5px;
}
.md :deep(.md-ul),
.md :deep(.md-ol) {
  margin: 4px 0 4px 20px;
  display: block;
}
.md :deep(.md-ul li),
.md :deep(.md-ol li) {
  line-height: 1.75;
}
.md :deep(.md-quote) {
  border-left: 3px solid var(--brand);
  background: var(--brand-soft);
  padding: 6px 10px;
  border-radius: 0 6px 6px 0;
  color: var(--text-sub);
  margin: 6px 0;
}
.md :deep(.md-hr) {
  border: none;
  border-top: 1px solid var(--border);
  margin: 10px 0;
}
.md :deep(.md-code) {
  background: rgba(0, 0, 0, 0.06);
  border-radius: 4px;
  padding: 1px 5px;
  font-family: "SF Mono", Menlo, Consolas, monospace;
  font-size: 12.5px;
}
html[data-theme="dark"] .md :deep(.md-code) {
  background: rgba(255, 255, 255, 0.08);
}

/* 代码块：语言标签 + 复制按钮 + 代码区 */
.md :deep(.md-codeblock) {
  position: relative;
  margin: 8px 0;
  border-radius: 10px;
  overflow: hidden;
  background: #1e1e1e;
  border: 1px solid var(--border);
}
.md :deep(.md-code-lang) {
  display: block;
  font-size: 11px;
  color: #9a9a9a;
  padding: 7px 12px 0;
  font-family: "SF Mono", Menlo, Consolas, monospace;
  text-transform: lowercase;
}
.md :deep(.md-copy-btn) {
  position: absolute;
  top: 5px;
  right: 8px;
  font-size: 11px;
  color: #b8b8b8;
  background: rgba(255, 255, 255, 0.08);
  border-radius: 5px;
  padding: 2px 8px;
  z-index: 2;
}
.md :deep(.md-copy-btn:hover) {
  color: #fff;
  background: rgba(255, 255, 255, 0.16);
}
.md :deep(.md-pre) {
  background: transparent;
  padding: 8px 12px 12px;
  overflow-x: auto;
  margin: 4px 0 0;
  font-family: "SF Mono", Menlo, Consolas, monospace;
  font-size: 12.5px;
  color: #e4e4e4;
  line-height: 1.6;
  user-select: text;
}

/* 表格 */
.md :deep(.md-table-wrap) {
  overflow-x: auto;
  margin: 8px 0;
  border: 1px solid var(--border);
  border-radius: 10px;
}
.md :deep(.md-table) {
  border-collapse: collapse;
  font-size: 13px;
  width: 100%;
}
.md :deep(.md-table th),
.md :deep(.md-table td) {
  border: 1px solid var(--border-strong);
  padding: 7px 10px;
  text-align: left;
  user-select: text;
}
.md :deep(.md-table th) {
  background: var(--brand-soft);
  color: var(--brand);
  font-weight: 600;
}
.md :deep(.md-table tbody tr:nth-child(even)) {
  background: var(--hover);
}

/* 工具调用卡片 */
.tool-card {
  margin: 6px 0;
  border: 1px solid var(--border);
  border-radius: 10px;
  overflow: hidden;
  background: var(--card);
}
.tool-card summary {
  padding: 7px 10px;
  font-size: 12.5px;
  color: var(--text-sub);
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 7px;
  list-style: none;
  user-select: none;
}
.tool-card summary::-webkit-details-marker {
  display: none;
}
.tool-card[open] .tool-chev {
  transform: rotate(180deg);
}
.tool-name {
  color: var(--text);
  font-weight: 500;
}
.tool-chev {
  transition: transform 0.2s;
  margin-left: auto;
  flex-shrink: 0;
}
.tool-status-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.tool-status-icon.completed {
  color: var(--brand);
}
.tool-status-icon.error {
  color: var(--danger);
}
.tool-status-icon.running,
.tool-status-icon.pending,
.tool-status-icon.unknown {
  color: var(--warning);
}
.spin {
  animation: spin 1s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
.tool-card pre {
  padding: 8px 10px;
  font-size: 12px;
  overflow-x: auto;
  max-height: 240px;
  overflow-y: auto;
  border-top: 1px solid var(--border);
  white-space: pre-wrap;
  user-select: text;
}
.tool-state-text {
  font-size: 11px;
}
.unknown-part {
  font-size: 12px;
  color: var(--text-sub);
}
.typing {
  color: var(--text-sub);
}
.back-bottom {
  position: absolute;
  right: 24px;
  bottom: 130px;
  background: var(--card);
  border: 1px solid var(--border);
  border-radius: 16px;
  padding: 6px 14px;
  font-size: 12px;
  color: var(--text);
  box-shadow: 0 4px 14px rgba(0, 0, 0, 0.12);
  z-index: 10;
}
.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.15s;
}
.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}
.composer {
  flex-shrink: 0;
  padding: 10px 16px 14px;
  border-top: 1px solid var(--border);
  background: var(--bg);
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.quote-compose {
  display: flex;
  align-items: stretch;
  gap: 9px;
  padding: 8px 10px;
  border: 1px solid rgba(7, 193, 96, 0.18);
  border-radius: 9px;
  background: var(--brand-soft);
}
.quote-compose-bar {
  width: 3px;
  border-radius: 2px;
  background: var(--brand);
  flex-shrink: 0;
}
.quote-compose-body {
  flex: 1;
  min-width: 0;
}
.quote-compose-head {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--brand);
}
.quote-compose-text {
  margin-top: 2px;
  font-size: 12px;
  color: var(--text-sub);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.quote-compose-remove {
  width: 22px;
  height: 22px;
  flex-shrink: 0;
  border: none;
  border-radius: 6px;
  background: transparent;
  color: var(--text-sub);
  font-size: 17px;
  line-height: 1;
  cursor: pointer;
}
.quote-compose-remove:hover {
  background: rgba(0, 0, 0, 0.06);
  color: var(--text);
}
.msg-menu {
  position: fixed;
  z-index: 320;
  min-width: 168px;
  padding: 6px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--card);
  box-shadow: 0 10px 30px rgba(0, 0, 0, 0.16);
}
.msg-menu-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: none;
  border-radius: 7px;
  background: transparent;
  color: var(--text);
  font-size: 13px;
  text-align: left;
  cursor: pointer;
}
.msg-menu-item:hover {
  background: var(--hover);
}
.msg-menu-item.danger {
  color: var(--danger);
}
.msg-menu-item svg {
  flex-shrink: 0;
}
.composer-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.attach-preview {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding: 4px 0 2px;
}
.attach-item {
  display: flex;
  align-items: center;
  gap: 8px;
  background: var(--card);
  border: 1px solid var(--border);
  border-radius: 10px;
  padding: 6px 8px;
  max-width: 240px;
  position: relative;
}
.attach-thumb {
  width: 44px;
  height: 44px;
  border-radius: 6px;
  object-fit: cover;
  flex-shrink: 0;
}
.attach-fileicon {
  width: 44px;
  height: 44px;
  border-radius: 6px;
  background: var(--hover);
  color: var(--text-sub);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.attach-info {
  min-width: 0;
}
.attach-name {
  font-size: 12px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 140px;
}
.attach-size {
  font-size: 11px;
  color: var(--text-sub);
  margin-top: 2px;
}
.attach-remove {
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: var(--hover);
  color: var(--text-sub);
  font-size: 12px;
  line-height: 1;
  flex-shrink: 0;
}
.attach-remove:hover {
  background: var(--danger);
  color: #fff;
}
.attach-btn {
  width: 36px;
  height: 36px;
  border-radius: 8px;
  border: 1px solid var(--border);
  background: var(--card);
  color: var(--text-sub);
  font-size: 16px;
  flex-shrink: 0;
}
.attach-btn:hover {
  background: var(--hover);
}
.composer textarea {
  flex: 1;
  resize: none;
  max-height: 180px;
  min-height: 36px;
  line-height: 20px;
  padding: 7px 12px;
  border-radius: 10px;
  overflow-y: hidden;
}
.send-btn {
  height: 36px;
  padding: 0 20px;
  border-radius: 8px;
  background: var(--brand);
  color: #fff;
  font-size: 14px;
  flex-shrink: 0;
}
.send-btn:disabled {
  opacity: 0.4;
}
.screenshot-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 0;
}
.screenshot-hint {
  font-size: 11px;
  color: var(--text-sub);
  text-align: right;
  line-height: 1.2;
}
.chat-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 14px;
  color: var(--text-sub);
}
.empty-text {
  font-size: 13px;
}
.preview-loading {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.3);
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 14px;
  z-index: 130;
}

.msg-artifacts {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 6px;
}
.msg-artifact {
  display: flex;
  align-items: center;
  gap: 8px;
  background: var(--card);
  border: 1px solid var(--border);
  border-radius: 8px;
  padding: 6px 10px;
  max-width: 300px;
  cursor: pointer;
}
.msg-artifact:hover {
  border-color: var(--brand);
}
.msg-artifact-thumb {
  width: 40px;
  height: 40px;
  object-fit: cover;
  border-radius: 6px;
  flex-shrink: 0;
}
.msg-artifact-name {
  font-size: 13px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  color: var(--text);
}
.msg-artifact-action {
  font-size: 11px;
  color: var(--text-sub);
  flex-shrink: 0;
}
.msg-artifact:hover .msg-artifact-action {
  color: var(--brand);
}
.perm-msg-row {
  display: flex;
  gap: 10px;
  padding: 4px 0 10px 0;
  align-items: flex-start;
}
.perm-msg-card {
  flex: 1;
  max-width: 560px;
  border: 1px solid rgba(255, 159, 10, 0.35);
  background: rgba(255, 159, 10, 0.06);
  border-radius: 10px;
  padding: 12px 14px;
}
.perm-msg-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text);
}
.perm-msg-desc {
  font-size: 12px;
  color: var(--text-sub);
  margin-top: 4px;
  white-space: pre-wrap;
  word-break: break-all;
}
.perm-msg-actions {
  display: flex;
  gap: 8px;
  margin-top: 10px;
}
.perm-btn {
  border: none;
  border-radius: 6px;
  padding: 5px 14px;
  font-size: 12px;
  cursor: pointer;
}
.perm-btn.allow {
  background: var(--brand);
  color: #fff;
}
.perm-btn.deny {
  background: rgba(0, 0, 0, 0.06);
  color: var(--text);
}

.process-card { width: 50%; max-width: 50%; margin: 4px 0 6px; }
.process-card > details {
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--card);
}
.process-card summary {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 5px 10px;
  cursor: pointer;
  font-size: 12px;
  color: var(--text-sub);
  list-style: none;
}
.process-card summary::-webkit-details-marker { display: none; }
.process-title { font-weight: 500; }
.process-running { color: var(--warning); }
.process-card[open] .tool-chev { transform: rotate(180deg); }
.process-steps { padding: 0 10px 8px; max-height: 260px; overflow-y: auto; }
.process-step { padding: 4px 0; border-top: 1px dashed var(--border); font-size: 12px; }
.process-step-head { display: flex; align-items: center; gap: 6px; }
.process-name { color: var(--text); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.process-state { margin-left: auto; color: var(--text-sub); font-size: 11px; flex-shrink: 0; }
.process-output { margin-left: 20px; margin-top: 2px; }
.process-output summary { padding: 2px 0; font-size: 11px; color: var(--text-sub); cursor: pointer; }
.process-output pre {
  margin: 4px 0 0;
  max-height: 160px;
  overflow: auto;
  background: var(--sidebar);
  padding: 6px 8px;
  border-radius: 6px;
  font-size: 11px;
  white-space: pre-wrap;
  word-break: break-all;
}
.load-more-hint {
  text-align: center;
  font-size: 11px;
  color: var(--text-sub);
  padding: 6px 0 10px;
}
.tool-btn.stop:disabled { opacity: 0.5; cursor: default; }

.citations {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}
.citation-chip {
  font-size: 11px;
  color: var(--text-sub);
  background: var(--sidebar);
  border: 1px solid var(--border);
  border-radius: 999px;
  padding: 2px 10px;
}
.ontology-context-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin: 0 0 10px;
  padding: 7px 10px;
  border-radius: 8px;
  border: 1px dashed rgba(7, 193, 96, 0.35);
  background: var(--brand-soft, rgba(7, 193, 96, 0.08));
  font-size: 11px;
  color: var(--text-sub);
}
.ocb-label {
  font-weight: 600;
  color: var(--text);
}
.ontology-context-tag {
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--card);
  border: 1px solid var(--border);
  color: var(--text);
  font-size: 11px;
}
.ocb-tip {
  color: var(--text-sub);
}
.ontology-refs {
  margin-top: 8px;
  padding: 7px 10px;
  border-radius: 8px;
  border: 1px solid var(--border);
  background: var(--sidebar);
}
.ontology-refs-title {
  font-size: 11px;
  font-weight: 600;
  color: var(--text);
  margin-bottom: 5px;
}
.ontology-refs-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}
.ontology-ref-tag {
  font-size: 11px;
  padding: 2px 9px;
  border-radius: 999px;
  border: 1px solid var(--border);
  background: var(--card);
  color: var(--text-sub);
}
.ontology-ref-tag.ontology {
  color: var(--brand);
  border-color: rgba(7, 193, 96, 0.4);
  background: var(--brand-soft, rgba(7, 193, 96, 0.08));
  font-weight: 500;
}
.msg-error {
  margin-top: 8px;
  padding: 10px 12px;
  background: var(--sidebar);
  border: 1px solid var(--border);
  border-left: 3px solid #d9534f;
  border-radius: 8px;
}
.msg-error-title {
  font-size: 12px;
  font-weight: 600;
  color: #d9534f;
  margin-bottom: 4px;
}
.msg-error-text {
  font-size: 12.5px;
  line-height: 1.7;
  color: var(--text-sub);
  word-break: break-word;
  white-space: pre-wrap;
}
</style>
