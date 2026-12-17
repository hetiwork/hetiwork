<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { open as openDialog } from "@tauri-apps/plugin-dialog";
import { useAppStore } from "../stores/app";
import * as api from "../api";
import { renderMarkdown } from "../markdown";
import AppLogo from "./AppLogo.vue";
import ArtifactDrawer from "./ArtifactDrawer.vue";
import ArtifactPreview from "./ArtifactPreview.vue";
import type {
  Artifact,
  ArtifactPreview as ArtifactPreviewData,
  ChatMessage,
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
const input = ref("");
const composer = ref<HTMLTextAreaElement | null>(null);
const messageList = ref<HTMLDivElement | null>(null);
const showArtifacts = ref(true);
const scrolledUp = ref(false);
const presetId = ref<string | null>(null);
const sending = ref(false);
const modelMenuOpen = ref(false);
const pendingAttachments = ref<PendingAttachment[]>([]);
const previewData = ref<ArtifactPreviewData | null>(null);
const previewPath = ref<string | null>(null);
const previewLoading = ref(false);

const task = computed<TaskMeta | null>(() => store.currentTask);
const running = computed(
  () => task.value?.status === "Running" || task.value?.status === "WaitingApproval"
);

const statusText = computed(() => {
  const map: Record<string, string> = {
    Pending: "等待中",
    Running: "运行中",
    WaitingApproval: "待审批",
    Completed: "已完成",
    Failed: "失败",
    Cancelled: "已取消",
  };
  return task.value ? map[task.value.status] ?? task.value.status : "";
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
}

function parsePart(part: Record<string, unknown>): RenderPart {
  const type = String(part.type ?? "text");
  if (type === "text") {
    return {
      kind: "text",
      html: renderMarkdown(String(part.text ?? "")),
      title: "",
      status: "",
      raw: "",
    };
  }
  if (type === "tool") {
    const state = (part.state ?? {}) as Record<string, unknown>;
    const status = String(state.status ?? "unknown");
    const title = String(part.tool ?? "工具调用");
    const output =
      typeof state.output === "string"
        ? state.output
        : state.output
          ? JSON.stringify(state.output)
          : "";
    return { kind: "tool", html: "", title, status, raw: output.slice(0, 4000) };
  }
  return {
    kind: "other",
    html: "",
    title: type,
    status: "",
    raw: JSON.stringify(part).slice(0, 2000),
  };
}

function messageParts(m: ChatMessage): RenderPart[] {
  return m.parts.map(parsePart);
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

function scrollToBottom() {
  nextTick(() => {
    const el = messageList.value;
    if (el) el.scrollTop = el.scrollHeight;
    scrolledUp.value = false;
  });
}

function onScroll() {
  const el = messageList.value;
  if (!el) return;
  scrolledUp.value = el.scrollHeight - el.scrollTop - el.clientHeight > 120;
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
  () => scrollToBottom()
);

watch(
  () => store.messages[store.messages.length - 1],
  () => {
    if (!scrolledUp.value) scrollToBottom();
  },
  { deep: true }
);

onMounted(() => {
  if (presets.value.length && !presetId.value) {
    presetId.value =
      store.settings?.defaultPresetId && presets.value.some((p) => p.id === store.settings?.defaultPresetId)
        ? store.settings.defaultPresetId
        : presets.value[0].id;
  }
  document.addEventListener("click", onDocClick);
  scrollToBottom();
});

onBeforeUnmount(() => {
  document.removeEventListener("click", onDocClick);
});

function onDocClick() {
  modelMenuOpen.value = false;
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

async function submit() {
  const text = input.value.trim();
  const attachments = pendingAttachments.value;
  if ((!text && !attachments.length) || !store.currentTaskId || sending.value) return;
  input.value = "";
  autoGrow();
  sending.value = true;
  try {
    const payload = attachments.map((a) => ({
      name: a.name,
      mime: a.mime,
      data: a.data,
      path: a.path,
    }));
    await store.sendMessage(text, presetId.value, payload.length ? payload : null);
    pendingAttachments.value = [];
    scrollToBottom();
  } catch (e) {
    store.showToast(`发送失败：${String(e)}`);
  } finally {
    sending.value = false;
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
      pendingAttachments.value.push(toPending(staged));
    } catch (err) {
      store.showToast(`附件粘贴失败：${String(err)}`);
    }
  }
}

function removePendingAttachment(index: number) {
  pendingAttachments.value.splice(index, 1);
}

async function attach() {
  if (!store.currentTaskId) return;
  const picked = await openDialog({ multiple: false, title: "选择附件" });
  if (typeof picked === "string") {
    try {
      const staged = await api.uploadAttachment(store.currentTaskId, picked);
      pendingAttachments.value.push(toPending(staged));
    } catch (e) {
      store.showToast(`附件上传失败：${String(e)}`);
    }
  }
}

async function stop() {
  if (store.currentTaskId) await store.stopTask(store.currentTaskId);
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
          <button v-if="running" class="tool-btn stop" @click="stop">停止</button>
        </div>
      </div>

      <Transition name="drawer">
        <div v-if="showArtifacts" class="drawer-wrap">
          <ArtifactDrawer :artifacts="task.artifacts" @preview="openArtifactPreview" />
        </div>
      </Transition>

      <div ref="messageList" class="message-list" @scroll="onScroll" @click="onMessageListClick">
        <div v-for="m in store.messages" :key="m.id" class="msg-row" :class="m.role">
          <AppLogo v-if="m.role === 'assistant'" :size="28" class="msg-avatar-icon" />
          <div v-if="m.role === 'assistant'" class="msg-content assistant">
            <template v-for="(part, pi) in messageParts(m)" :key="pi">
              <div v-if="part.kind === 'text'" class="md" v-html="part.html"></div>
              <details v-else-if="part.kind === 'tool'" class="tool-card">
                <summary>
                  <span class="tool-status-icon" :class="part.status">
                    <svg v-if="part.status === 'completed'" viewBox="0 0 24 24" width="14" height="14">
                      <path d="M5 13l4 4L19 7" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" />
                    </svg>
                    <svg v-else-if="part.status === 'error'" viewBox="0 0 24 24" width="14" height="14">
                      <path d="M6 6l12 12M18 6L6 18" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" />
                    </svg>
                    <svg v-else viewBox="0 0 24 24" width="14" height="14" class="spin">
                      <circle cx="12" cy="12" r="9" fill="none" stroke="currentColor" stroke-width="2.4" stroke-dasharray="42" stroke-dashoffset="26" stroke-linecap="round" />
                    </svg>
                  </span>
                  <span class="tool-name">{{ part.title }}</span>
                  <span class="tool-state-text">{{ toolStatusLabel(part.status) }}</span>
                  <svg class="tool-chev" viewBox="0 0 24 24" width="12" height="12">
                    <path d="M6 9l6 6 6-6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
                  </svg>
                </summary>
                <pre v-if="part.raw">{{ part.raw }}</pre>
              </details>
              <div v-else class="unknown-part">[{{ part.title }}]</div>
            </template>
            <div v-if="!m.parts.length" class="typing">…</div>
            <div class="msg-meta-row">
              <span>{{ formatMsgTime(m.createdAt) }}</span>
              <span v-if="m.model"> · {{ modelShort(m.model) }}</span>
            </div>
          </div>
          <template v-if="m.role === 'user'">
            <div class="bubble user">
              <template v-for="(part, pi) in messageParts(m)" :key="pi">
                <div v-if="part.kind === 'text'" class="md" v-html="part.html"></div>
              </template>
            </div>
            <div class="msg-avatar user">我</div>
          </template>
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
        <div v-if="pendingAttachments.length" class="attach-preview">
          <div v-for="(a, ai) in pendingAttachments" :key="a.path + ai" class="attach-item">
            <img v-if="a.previewUrl" class="attach-thumb" :src="a.previewUrl" :alt="a.name" />
            <div v-else class="attach-fileicon">
              <svg viewBox="0 0 24 24" width="18" height="18">
                <path
                  d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.6"
                  stroke-linejoin="round"
                />
                <path d="M14 2v6h6" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round" />
              </svg>
            </div>
            <div class="attach-info">
              <div class="attach-name" :title="a.name">{{ a.name }}</div>
              <div class="attach-size">{{ formatSize(a.size) }}</div>
            </div>
            <button class="attach-remove" title="移除附件" @click="removePendingAttachment(ai)">×</button>
          </div>
        </div>
        <div class="composer-row">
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
      </div>
    </template>

    <div v-else class="chat-empty">
      <AppLogo :size="64" />
      <div class="empty-text">选择左侧任务，或点击 ＋ 新建任务</div>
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
  background: var(--user-avatar);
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
}
.md :deep(.md-h) {
  margin: 10px 0 6px;
  font-weight: 600;
}
.md :deep(.md-ul),
.md :deep(.md-ol) {
  margin: 4px 0 4px 20px;
  display: block;
}
.md :deep(.md-quote) {
  border-left: 3px solid var(--border-strong);
  padding-left: 10px;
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
}
.md :deep(.md-table) {
  border-collapse: collapse;
  font-size: 13px;
  width: 100%;
}
.md :deep(.md-table th),
.md :deep(.md-table td) {
  border: 1px solid var(--border-strong);
  padding: 6px 10px;
  text-align: left;
  user-select: text;
}
.md :deep(.md-table th) {
  background: var(--hover);
  font-weight: 600;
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
.composer-row {
  display: flex;
  align-items: flex-end;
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
  width: 34px;
  height: 34px;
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
  height: 34px;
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
</style>
