<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { useAppStore } from "../stores/app";
import AppLogo from "./AppLogo.vue";
import * as api from "../api";
import type { TaskMeta } from "../types";

const props = defineProps<{ collapsed: boolean }>();
const emit = defineEmits<{
  (e: "toggle"): void;
  (e: "about"): void;
  (e: "settings"): void;
}>();

const store = useAppStore();

const PAGE_SIZE = 40;
const PIN_KEY = "heti.pinnedTasks";

const keyword = ref("");
const visibleCount = ref(PAGE_SIZE);
const menuOpenId = ref<string | null>(null);
const userMenuOpen = ref(false);
const renameId = ref<string | null>(null);
const renameTitle = ref("");
const passwordDialogOpen = ref(false);
const oldPassword = ref("");
const newPassword = ref("");
const confirmPassword = ref("");
const passwordSaving = ref(false);
const passwordError = ref("");
const showCreate = ref(false);
const createTitle = ref("");
const createPrompt = ref("");
const createPresetId = ref<string>("");
const recurrenceMode = ref<"none" | "daily" | "weekly">("none");
const recurrenceTime = ref("09:00");
const weeklyDays = ref<Set<number>>(new Set());
const refreshing = ref(false);
const reloading = ref(false);
const taskListEl = ref<HTMLDivElement | null>(null);
let refreshTimer: number | undefined;

const pinnedIds = ref<Set<string>>(new Set());

const displayName = computed(
  () => store.session?.user.nickname || store.session?.user.phone || "核体用户"
);

// 客户端编号：与管理后台设备列表的 deviceId 一致，用于区分同一账号登录的不同客户端
const deviceCode = computed(() => store.settings?.deviceId || "");
// 单行头部空间有限：只显示短码（DEV- 后 6 位），完整值放在 title 悬停提示中
const deviceShort = computed(() => {
  const full = deviceCode.value.trim();
  if (!full) return "";
  const tail = full.replace(/^DEV-/i, "");
  return `DEV-${(tail.length > 6 ? tail.slice(-6) : tail).toUpperCase()}`;
});

// 重新加载登录（等同重新登录一次），用于同步管理后台已修改的用户资料与配置
async function reloadLogin() {
  if (reloading.value) return;
  reloading.value = true;
  userMenuOpen.value = false;
  try {
    await store.reloadLogin();
    store.showToast("已重新加载登录信息");
  } catch (e) {
    const message = String(e ?? "");
    if (message.includes("失效") || message.includes("401")) {
      await store.logout();
      store.showToast("登录状态已失效，请重新登录");
    } else {
      store.showToast(`重新加载失败：${message}`);
    }
  } finally {
    reloading.value = false;
  }
}

function openPasswordDialog() {
  userMenuOpen.value = false;
  oldPassword.value = "";
  newPassword.value = "";
  confirmPassword.value = "";
  passwordError.value = "";
  passwordDialogOpen.value = true;
}

async function submitPasswordChange() {
  passwordError.value = "";
  if (!oldPassword.value) {
    passwordError.value = "请输入原密码";
    return;
  }
  if (newPassword.value.length < 6) {
    passwordError.value = "新密码至少 6 位";
    return;
  }
  if (newPassword.value !== confirmPassword.value) {
    passwordError.value = "两次输入的新密码不一致";
    return;
  }
  passwordSaving.value = true;
  try {
    await api.changePassword(oldPassword.value, newPassword.value);
    passwordDialogOpen.value = false;
    store.showToast("密码修改成功");
  } catch (e) {
    passwordError.value = String(e ?? "密码修改失败");
  } finally {
    passwordSaving.value = false;
  }
}

function loadPinned() {
  try {
    const raw = window.localStorage.getItem(PIN_KEY);
    pinnedIds.value = new Set(raw ? (JSON.parse(raw) as string[]) : []);
  } catch {
    pinnedIds.value = new Set();
  }
}

function savePinned() {
  try {
    window.localStorage.setItem(PIN_KEY, JSON.stringify([...pinnedIds.value]));
  } catch {
    // 忽略持久化失败
  }
}

function togglePin(id: string) {
  menuOpenId.value = null;
  if (pinnedIds.value.has(id)) {
    pinnedIds.value.delete(id);
  } else {
    pinnedIds.value.add(id);
  }
  savePinned();
}

// 排序：置顶 > 待审批（需要处理的通知）> 运行中 > 等待中 > 失败 > 已完成 > 已取消，组内按执行时间倒序
const STATUS_ORDER: Record<string, number> = {
  WaitingApproval: 0,
  Running: 1,
  Pending: 2,
  Failed: 3,
  Completed: 4,
  Cancelled: 5,
};

function rank(task: TaskMeta): number {
  if (pinnedIds.value.has(task.id)) return -1;
  return STATUS_ORDER[task.status] ?? 3;
}

const sorted = computed(() => {
  const kw = keyword.value.trim().toLowerCase();
  const list = [...store.tasks].sort(
    (a, b) => rank(a) - rank(b) || b.updatedAt - a.updatedAt
  );
  if (!kw) return list;
  return list.filter(
    (t) =>
      t.title.toLowerCase().includes(kw) ||
      t.artifacts.some((a) => a.name.toLowerCase().includes(kw))
  );
});

const filtered = computed(() => sorted.value.slice(0, visibleCount.value));

const railTasks = computed(() =>
  [...store.tasks].sort((a, b) => rank(a) - rank(b) || b.updatedAt - a.updatedAt)
);
const hasMore = computed(() => visibleCount.value < sorted.value.length);

watch(keyword, () => {
  visibleCount.value = PAGE_SIZE;
});

function onListScroll() {
  const el = taskListEl.value;
  if (!el) return;
  if (hasMore.value && el.scrollTop + el.clientHeight >= el.scrollHeight - 40) {
    visibleCount.value += PAGE_SIZE;
  }
}

function onListWheel(e: WheelEvent) {
  const el = taskListEl.value;
  if (!el || refreshing.value) return;
  if (el.scrollTop <= 0 && e.deltaY < 0) {
    void refreshList();
  }
}

async function refreshList() {
  refreshing.value = true;
  visibleCount.value = PAGE_SIZE;
  try {
    await store.refreshTasks();
  } finally {
    refreshTimer = window.setTimeout(() => {
      refreshing.value = false;
    }, 500);
  }
}

// 与小程序端 relativeTime 表述保持一致
function formatTime(ts: number): string {
  if (!ts) return "";
  const d = new Date(ts);
  if (Number.isNaN(d.getTime())) return "";
  const now = new Date();
  const pad = (n: number) => String(n).padStart(2, "0");
  const hhmm = `${pad(d.getHours())}:${pad(d.getMinutes())}`;
  const diff = Date.now() - d.getTime();
  if (diff >= 0) {
    const sec = Math.floor(diff / 1000);
    if (sec < 60) return "刚刚";
    const min = Math.floor(sec / 60);
    if (min < 60) return `${min}分钟前`;
    const hr = Math.floor(min / 60);
    if (hr < 24) return `${hr}小时前`;
    const day = Math.floor(hr / 24);
    if (day < 7) return `${day}天前`;
  }
  if (d.toDateString() === now.toDateString()) return hhmm;
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  if (d.toDateString() === yesterday.toDateString()) return `昨天 ${hhmm}`;
  if (d.getFullYear() === now.getFullYear()) {
    return `${d.getMonth() + 1}-${d.getDate()} ${hhmm}`;
  }
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${hhmm}`;
}

function statusText(status: string): string {
  const map: Record<string, string> = {
    Pending: "运行中",
    Running: "运行中",
    WaitingApproval: "待审批",
    Completed: "完成",
    Failed: "失败",
    Cancelled: "停止",
    Stopped: "停止",
  };
  return map[status] ?? status;
}

function statusClass(status: string): string {
  return status.toLowerCase().replace("waitingapproval", "waiting");
}

const STATUS_GLYPH: Record<string, string> = {
  Running: "▶",
  Pending: "…",
  WaitingApproval: "!",
  Completed: "✓",
  Failed: "×",
  Cancelled: "■",
  Stopped: "■",
};

function statusGlyph(status: string): string {
  return STATUS_GLYPH[status] ?? "•";
}

function artifactSummary(task: { artifacts: { kind: string }[] }): string {
  if (!task.artifacts.length) return "";
  const kinds: Record<string, string> = {
    file: "个文件",
    code: "段代码",
    report: "份报告",
    image: "张图片",
    office: "份文档",
    dataset: "个数据集",
  };
  const counts: Record<string, number> = {};
  for (const a of task.artifacts) counts[a.kind] = (counts[a.kind] ?? 0) + 1;
  return (
    Object.entries(counts)
      .map(([k, n]) => `${n} ${kinds[k] ?? "个交付物"}`)
      .join("、") || `${task.artifacts.length} 个交付物`
  );
}

function onDocClick() {
  userMenuOpen.value = false;
  menuOpenId.value = null;
}

onMounted(() => {
  loadPinned();
  document.addEventListener("click", onDocClick);
});

onBeforeUnmount(() => {
  document.removeEventListener("click", onDocClick);
  if (refreshTimer) window.clearTimeout(refreshTimer);
});

function openMenu(id: string) {
  menuOpenId.value = menuOpenId.value === id ? null : id;
}

function startRename(id: string, title: string) {
  menuOpenId.value = null;
  renameId.value = id;
  renameTitle.value = title;
}

async function confirmRename() {
  if (renameId.value && renameTitle.value.trim()) {
    await store.renameTask(renameId.value, renameTitle.value.trim());
  }
  renameId.value = null;
}

async function removeTask(id: string) {
  menuOpenId.value = null;
  await store.deleteTask(id);
  if (store.currentTaskId === id) await store.selectTask(null);
}

function toggleWeekday(day: number) {
  if (weeklyDays.value.has(day)) {
    weeklyDays.value.delete(day);
  } else {
    weeklyDays.value.add(day);
  }
}

const WEEKDAY_LABELS: Record<number, string> = {
  1: "一",
  2: "二",
  3: "三",
  4: "四",
  5: "五",
  6: "六",
  7: "日",
};

const availablePresets = computed(() => store.availablePresets);

function modelShort(model: string | null): string {
  if (!model) return "";
  const parts = model.split("/");
  return parts[parts.length - 1];
}

const isRecurring = computed(
  () =>
    recurrenceMode.value === "daily" ||
    (recurrenceMode.value === "weekly" && weeklyDays.value.size > 0)
);

async function createTask() {
  const prompt = createPrompt.value.trim();
  if (!prompt) return;
  const title = createTitle.value.trim() || prompt.slice(0, 30);
  let recurrence = "none";
  if (isRecurring.value) {
    const time = /^\d{2}:\d{2}$/.test(recurrenceTime.value) ? recurrenceTime.value : "09:00";
    if (recurrenceMode.value === "daily") {
      recurrence = `daily@${time}`;
    } else {
      const days = [...weeklyDays.value].sort((a, b) => a - b).join(",");
      recurrence = `weekly:${days}@${time}`;
    }
  }
  showCreate.value = false;
  await store.createTask(title, prompt, createPresetId.value || null, recurrence);
  createTitle.value = "";
  createPrompt.value = "";
  createPresetId.value = "";
  recurrenceMode.value = "none";
  recurrenceTime.value = "09:00";
  weeklyDays.value = new Set();
}
</script>

<template>
  <div class="sidebar" :class="{ collapsed: props.collapsed }">
    <!-- 折叠态：窄条（Logo / 新建 / 展开） -->
    <div v-if="props.collapsed" class="rail">
      <div class="rail-logo">
        <AppLogo :size="34" />
        <span class="rail-dot" :class="store.gatewayOnline ? 'on' : 'off'"></span>
      </div>
      <button class="new-btn" title="新建任务" @click="showCreate = true">＋</button>
      <button class="rail-expand" title="展开侧栏" @click="emit('toggle')">»</button>
      <div v-if="sorted.length" class="rail-tasks">
        <button
          v-for="task in railTasks"
          :key="task.id"
          class="rail-task"
          :class="[statusClass(task.status), { active: task.id === store.currentTaskId }]"
          :title="`${task.title}（${statusText(task.status)}）`"
          :aria-label="`${task.title}（${statusText(task.status)}）`"
          @click="store.selectTask(task.id)"
        >
          <span class="rail-task-glyph">{{ statusGlyph(task.status) }}</span>
        </button>
      </div>
    </div>

    <template v-else>
      <!-- 头部单行：Logo + 用户名 + 客户端编号 + 在线圆点 + 刷新 + …菜单 + 折叠按钮 -->
      <div class="side-header">
        <AppLogo :size="34" />
        <div class="side-user">
          <span class="side-name" :title="displayName">{{ displayName }}</span>
          <span
            v-if="deviceCode"
            class="side-device"
            :title="`客户端编号：${deviceCode}（与管理后台设备编号一致）`"
            >{{ deviceShort }}</span
          >
        </div>
        <span
          class="side-status-dot"
          :class="store.gatewayOnline ? 'on' : 'off'"
          :title="store.gatewayOnline ? '在线' : '离线'"
        ></span>
        <button
          class="icon-btn reload-btn"
          :class="{ spinning: reloading }"
          title="重新加载登录（同步后台已修改的用户资料与配置）"
          :disabled="reloading"
          @click.stop="reloadLogin"
        >
          <svg viewBox="0 0 24 24" width="15" height="15" aria-hidden="true">
            <path
              d="M17.65 6.35A7.96 7.96 0 0 0 12 4a8 8 0 1 0 7.73 10h-2.08A6 6 0 1 1 12 7c1.66 0 3.14.69 4.22 1.78L13 12h7V5l-2.35 1.35z"
              fill="currentColor"
            />
          </svg>
        </button>
        <button class="icon-btn" title="更多" @click.stop="userMenuOpen = !userMenuOpen">⋯</button>
        <button class="icon-btn" title="折叠侧栏" @click="emit('toggle')">«</button>
        <div v-if="userMenuOpen" class="user-menu" @click.stop>
          <button @click="openPasswordDialog">修改密码</button>
          <button @click="userMenuOpen = false; emit('about')">关于核体 - HeTi</button>
          <button @click="userMenuOpen = false; emit('settings')">系统设置</button>
          <button class="danger" @click="userMenuOpen = false; store.logout()">退出登录</button>
        </div>
      </div>

      <div class="sidebar-top">
        <input v-model="keyword" class="search" placeholder="搜索" />
        <button class="new-btn" title="新建任务" @click="showCreate = true">＋</button>
      </div>

      <div v-if="refreshing" class="refresh-tip">
        <span class="refresh-spinner"></span>正在刷新…
      </div>

      <div ref="taskListEl" class="task-list" @scroll="onListScroll" @wheel.passive="onListWheel">
        <div
          v-for="task in filtered"
          :key="task.id"
          class="task-item"
          :class="{ active: task.id === store.currentTaskId, pinned: pinnedIds.has(task.id) }"
          @click="store.selectTask(task.id)"
          @contextmenu.prevent="openMenu(task.id)"
        >
          <div class="task-avatar" :class="statusClass(task.status)">
            {{ statusText(task.status).slice(0, 1) }}
          </div>
          <div class="task-main">
            <div class="task-line1">
              <span class="task-title">{{ task.title }}</span>
              <span class="task-time">{{ formatTime(task.updatedAt) }}</span>
            </div>
            <div class="task-meta">
              <span class="status-badge">
                <span class="status-dot" :class="statusClass(task.status)"></span>
                {{ statusText(task.status) }}
              </span>
              <span v-if="task.model" class="task-model">{{ modelShort(task.model) }}</span>
              <span v-if="artifactSummary(task)" class="task-artifacts">{{ artifactSummary(task) }}</span>
              <svg v-if="pinnedIds.has(task.id)" class="pin-icon" viewBox="0 0 24 24" width="12" height="12">
                <path d="M16 12V4h1V2H7v2h1v8l-2 2v2h5v4h2v-4h5v-2l-2-2z" fill="currentColor" />
              </svg>
            </div>
          </div>
          <button class="task-menu-btn" @click.stop="openMenu(task.id)">⋯</button>
          <div v-if="menuOpenId === task.id" class="task-menu" @click.stop>
            <button @click="togglePin(task.id)">
              {{ pinnedIds.has(task.id) ? "取消置顶" : "置顶" }}
            </button>
            <button @click="startRename(task.id, task.title)">重命名</button>
            <button class="danger" @click="removeTask(task.id)">删除</button>
          </div>
        </div>
        <div v-if="hasMore" class="list-more">继续滚动加载更多…</div>
        <div v-if="!filtered.length" class="task-empty">暂无任务<br />点击 ＋ 新建</div>
      </div>
    </template>

    <div v-if="passwordDialogOpen" class="heti-dialog-mask" @click.self="!passwordSaving && (passwordDialogOpen = false)">
      <div class="heti-dialog">
        <div class="heti-dialog-title">修改密码</div>
        <div class="heti-dialog-body create-form">
          <div class="field-label">原密码</div>
          <input v-model="oldPassword" type="password" autocomplete="current-password" placeholder="请输入原密码" />
          <div class="field-label">新密码（至少 6 位）</div>
          <input v-model="newPassword" type="password" autocomplete="new-password" placeholder="请输入新密码" />
          <div class="field-label">确认新密码</div>
          <input
            v-model="confirmPassword"
            type="password"
            autocomplete="new-password"
            placeholder="请再次输入新密码"
            @keyup.enter="submitPasswordChange"
          />
          <div v-if="passwordError" class="form-error">{{ passwordError }}</div>
        </div>
        <div class="heti-dialog-footer">
          <button class="btn btn-plain" :disabled="passwordSaving" @click="passwordDialogOpen = false">取消</button>
          <button class="btn btn-primary" :disabled="passwordSaving" @click="submitPasswordChange">
            {{ passwordSaving ? "保存中…" : "确认修改" }}
          </button>
        </div>
      </div>
    </div>

    <div v-if="renameId" class="heti-dialog-mask" @click.self="renameId = null">
      <div class="heti-dialog">
        <div class="heti-dialog-title">重命名任务</div>
        <div class="heti-dialog-body">
          <input v-model="renameTitle" style="width: 100%" @keyup.enter="confirmRename" />
        </div>
        <div class="heti-dialog-footer">
          <button class="btn btn-plain" @click="renameId = null">取消</button>
          <button class="btn btn-primary" @click="confirmRename">确定</button>
        </div>
      </div>
    </div>

    <div v-if="showCreate" class="heti-dialog-mask" @click.self="showCreate = false">
      <div class="heti-dialog">
        <div class="heti-dialog-title">新建任务</div>
        <div class="heti-dialog-body create-form">
          <div class="field-label">任务描述 <span class="req">*</span></div>
          <textarea
            v-model="createPrompt"
            rows="4"
            placeholder="请描述你希望智能体完成的任务，例如：帮我整理本周会议纪要并输出行动项"
          ></textarea>
          <div class="field-label">任务标题（可选）</div>
          <input v-model="createTitle" placeholder="不填将根据描述自动生成" />
          <div class="field-label">选择模型</div>
          <select v-model="createPresetId" class="create-select">
            <option value="">默认模型（推荐）</option>
            <option v-for="p in availablePresets" :key="p.id" :value="p.id">
              {{ p.displayName }} · {{ p.defaultModel }}
            </option>
          </select>
          <div class="field-label">循环设置</div>
          <div class="seg-row">
            <button class="seg-btn" :class="{ active: recurrenceMode === 'none' }" @click="recurrenceMode = 'none'">不重复</button>
            <button class="seg-btn" :class="{ active: recurrenceMode === 'daily' }" @click="recurrenceMode = 'daily'">每天</button>
            <button class="seg-btn" :class="{ active: recurrenceMode === 'weekly' }" @click="recurrenceMode = 'weekly'">每周</button>
          </div>
          <template v-if="recurrenceMode !== 'none'">
            <div class="time-row">
              <span class="time-label">执行时间</span>
              <input v-model="recurrenceTime" type="time" class="time-input" />
            </div>
            <div v-if="recurrenceMode === 'weekly'" class="weekday-row">
              <button
                v-for="d in [1, 2, 3, 4, 5, 6, 7]"
                :key="d"
                class="weekday-btn"
                :class="{ active: weeklyDays.has(d) }"
                @click="toggleWeekday(d)"
              >
                {{ WEEKDAY_LABELS[d] }}
              </button>
            </div>
            <div v-if="recurrenceMode === 'daily'" class="recurrence-hint">
              任务将在每天 {{ recurrenceTime }} 自动执行（需保持客户端在线）
            </div>
            <div v-if="recurrenceMode === 'weekly'" class="recurrence-hint">
              任务将在所选星期几的 {{ recurrenceTime }} 自动执行（需保持客户端在线）
            </div>
          </template>
        </div>
        <div class="heti-dialog-footer">
          <button class="btn btn-plain" @click="showCreate = false">取消</button>
          <button class="btn btn-primary" :disabled="!createPrompt.trim()" @click="createTask">
            {{ isRecurring ? "创建循环任务" : "创建并发送" }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.sidebar {
  width: 300px;
  flex-shrink: 0;
  background: var(--sidebar);
  border-right: 1px solid var(--border);
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.sidebar.collapsed {
  width: 56px;
}

/* 头部：单行（Logo + 用户名 + 客户端编号 + 在线圆点 + 刷新 + ⋯ + 折叠） */
.side-header {
  display: flex;
  align-items: center;
  gap: 6px;
  height: 58px;
  padding: 0 12px;
  position: relative;
  flex-shrink: 0;
}
/* 用户名与客户端编号同一行：用户名优先截断，编号不压缩 */
.side-user {
  display: flex;
  align-items: center;
  gap: 5px;
  flex: 1;
  min-width: 0;
}
.side-name {
  min-width: 0;
  font-size: 13px;
  font-weight: 500;
  line-height: 18px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
/* 客户端编号短码：与管理后台设备编号一致，用于区分同账号登录的不同客户端 */
.side-device {
  flex-shrink: 0;
  box-sizing: border-box;
  padding: 0 4px;
  border: 1px solid var(--border);
  border-radius: 4px;
  background: var(--card);
  color: var(--text-sub);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 10px;
  line-height: 14px;
  letter-spacing: 0.2px;
  white-space: nowrap;
  cursor: default;
}
/* 在线状态：仅保留小圆点，说明放在 title 提示里 */
.side-status-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex-shrink: 0;
  background: var(--text-sub);
  opacity: 0.7;
}
.side-status-dot.on {
  background: var(--brand);
  opacity: 1;
}
.icon-btn {
  width: 28px;
  height: 28px;
  border-radius: 7px;
  color: var(--text-sub);
  font-size: 14px;
  flex-shrink: 0;
}
.icon-btn:hover {
  background: var(--hover);
  color: var(--text);
}
/* 刷新按钮：重新加载登录信息（同步后台已修改的用户资料与配置） */
.reload-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0;
  line-height: 1;
}
.reload-btn:hover {
  color: var(--brand);
}
.reload-btn:disabled {
  opacity: 0.6;
  cursor: default;
}
.reload-btn.spinning svg {
  animation: spin 0.9s linear infinite;
}
.user-menu {
  position: absolute;
  right: 12px;
  top: 52px;
  background: var(--card);
  border: 1px solid var(--border);
  border-radius: 10px;
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.15);
  z-index: 30;
  overflow: hidden;
  min-width: 150px;
}
.user-menu button {
  display: block;
  width: 100%;
  padding: 9px 14px;
  font-size: 13px;
  text-align: left;
}
.user-menu button:hover {
  background: var(--hover);
}
.user-menu button.danger {
  color: var(--danger);
}

.sidebar-top {
  display: flex;
  gap: 8px;
  padding: 10px 12px 12px;
  align-items: center;
}
.search {
  flex: 1;
  padding: 7px 10px;
  border-radius: 8px;
  background: var(--card);
}
.new-btn {
  width: 34px;
  height: 34px;
  border-radius: 8px;
  background: var(--brand);
  color: #fff;
  font-size: 18px;
  flex-shrink: 0;
}
.new-btn:hover {
  opacity: 0.85;
}

.refresh-tip {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  font-size: 12px;
  color: var(--text-sub);
  padding: 2px 0 6px;
}
.refresh-spinner {
  width: 12px;
  height: 12px;
  border: 2px solid var(--border);
  border-top-color: var(--brand);
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

.task-list {
  flex: 1;
  overflow-y: auto;
  padding: 0 8px 8px;
}
.task-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px;
  border-radius: 10px;
  position: relative;
  cursor: pointer;
}
.task-item + .task-item {
  margin-top: 2px;
}
.task-item:hover {
  background: var(--hover);
}
.task-item.active {
  background: var(--brand-soft);
}
.task-item.pinned {
  background: var(--hover);
}
.task-avatar {
  width: 38px;
  height: 38px;
  border-radius: 8px;
  background: var(--border-strong);
  color: var(--text-sub);
  font-size: 14px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.task-avatar.completed {
  background: var(--brand-soft);
  color: var(--brand);
}
.task-avatar.running {
  background: var(--brand-soft);
  color: var(--brand);
}
.task-avatar.failed,
.task-avatar.cancelled {
  background: rgba(250, 81, 81, 0.12);
  color: var(--danger);
}
.task-avatar.waiting {
  background: rgba(255, 159, 10, 0.12);
  color: var(--warning);
}
.task-main {
  flex: 1;
  min-width: 0;
}
.task-line1 {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}
.task-title {
  font-size: 14px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.task-time {
  font-size: 11px;
  color: var(--text-sub);
  flex-shrink: 0;
}
.task-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 3px;
  font-size: 12px;
  color: var(--text-sub);
  white-space: nowrap;
  overflow: hidden;
}
.task-model {
  color: var(--text-sub);
  white-space: nowrap;
}
.task-artifacts {
  color: var(--text-sub);
}
.pin-icon {
  color: var(--warning);
  flex-shrink: 0;
}
.task-menu-btn {
  color: var(--text-sub);
  font-size: 14px;
  width: 26px;
  height: 26px;
  border-radius: 6px;
  flex-shrink: 0;
}
.task-menu-btn:hover {
  background: var(--hover);
}
.task-menu {
  position: absolute;
  right: 8px;
  top: 40px;
  background: var(--card);
  border: 1px solid var(--border);
  border-radius: 10px;
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.15);
  z-index: 20;
  overflow: hidden;
  min-width: 110px;
}
.task-menu button {
  display: block;
  width: 100%;
  padding: 9px 14px;
  font-size: 13px;
  text-align: left;
}
.task-menu button:hover {
  background: var(--hover);
}
.task-menu button.danger {
  color: var(--danger);
}
.list-more {
  text-align: center;
  font-size: 12px;
  color: var(--text-sub);
  padding: 10px 0 4px;
}
.task-empty {
  text-align: center;
  color: var(--text-sub);
  font-size: 13px;
  line-height: 2;
  margin-top: 60px;
}
.create-form {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.field-label {
  font-size: 13px;
  color: var(--text);
  font-weight: 500;
  margin-bottom: -4px;
}
.field-label .req {
  color: var(--danger);
}
.create-select {
  width: 100%;
  padding: 8px 10px;
  border-radius: 8px;
  background: var(--card);
}
.form-error {
  font-size: 12px;
  color: var(--danger);
  line-height: 1.5;
}
.seg-row {
  display: flex;
  gap: 4px;
  background: var(--hover);
  border-radius: 8px;
  padding: 3px;
}
.seg-btn {
  flex: 1;
  padding: 6px 0;
  border-radius: 6px;
  font-size: 13px;
  color: var(--text-sub);
}
.seg-btn.active {
  background: var(--card);
  color: var(--text);
  font-weight: 500;
}
.weekday-row {
  display: flex;
  gap: 6px;
}
.time-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.time-label {
  font-size: 13px;
  color: var(--text-sub);
  flex-shrink: 0;
}
.time-input {
  padding: 6px 10px;
  border-radius: 8px;
  background: var(--card);
  font-size: 13px;
}
.weekday-btn {
  flex: 1;
  padding: 6px 0;
  border: 1px solid var(--border);
  border-radius: 6px;
  font-size: 12px;
  color: var(--text-sub);
  background: var(--card);
}
.weekday-btn.active {
  border-color: var(--brand);
  color: var(--brand);
  background: var(--brand-soft);
}
.recurrence-hint {
  font-size: 12px;
  color: var(--text-sub);
  line-height: 1.5;
}

/* 折叠态窄条 */
.rail {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
}
.rail-logo {
  position: relative;
}
.rail-dot {
  position: absolute;
  right: -1px;
  bottom: -1px;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  border: 2px solid var(--sidebar);
  background: var(--text-sub);
}
.rail-dot.on {
  background: var(--brand);
}
.rail-expand {
  width: 34px;
  height: 34px;
  border-radius: 8px;
  color: var(--text-sub);
  font-size: 15px;
}
.rail-expand:hover {
  background: var(--hover);
  color: var(--text);
}
.rail-tasks {
  width: 100%;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overflow-x: hidden;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 4px 0 8px;
  scrollbar-width: thin;
}
.rail-tasks::-webkit-scrollbar {
  width: 4px;
}
.rail-tasks::-webkit-scrollbar-thumb {
  background: rgba(128, 128, 128, 0.35);
  border-radius: 4px;
}
.rail-task {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  border: 1px solid var(--border);
  background: var(--card);
  color: var(--text-sub);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  line-height: 1;
  flex-shrink: 0;
  padding: 0;
  transition: border-color 0.15s ease, color 0.15s ease, background-color 0.15s ease;
}
.rail-task:hover {
  background: var(--hover);
}
.rail-task.active {
  box-shadow: 0 0 0 2px var(--brand-soft);
}
.rail-task.running { color: #07c160; border-color: rgba(7, 193, 96, 0.5); }
.rail-task.waiting { color: #ff9f0a; border-color: rgba(255, 159, 10, 0.5); }
.rail-task.completed { color: #8e8e93; }
.rail-task.failed { color: #fa5151; border-color: rgba(250, 81, 81, 0.45); }
.rail-task.cancelled,
.rail-task.stopped { color: #b2b2b2; }
.rail-task.pending { color: #576b95; }
.rail-task-glyph { transform: translateY(-0.5px); }
</style>
