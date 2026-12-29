// 全局应用状态：设置 / 会话 / 任务 / 聊天 / 事件监听
import { defineStore } from "pinia";
import { listen, type UnlistenFn } from "@tauri-apps/api/event";
import * as api from "../api";
import type {
  AttachmentPayload,
  AuthSession,
  BootProgress,
  ChatMessage,
  ModelPreset,
  PermissionRequest,
  Settings,
  TaskMeta,
} from "../types";

interface ChatDeltaPayload {
  taskId: string;
  messageId: string;
  partId: string;
  field: string;
  delta: string;
}

// chat/tasks 刷新节流状态（模块级）：流式输出时合并高频事件，避免每个 token 全量重拉
const CHAT_REFRESH_DELAY = 300;
let chatRefreshTimer: number | null = null;
let chatRefreshInFlight = false;
let chatRefreshPending = false;
let chatRefreshSeq = 0;
let tasksRefreshTimer: number | null = null;

interface AppState {
  settings: Settings | null;
  session: AuthSession | null;
  tasks: TaskMeta[];
  currentTaskId: string | null;
  messages: ChatMessage[];
  // 正在发送中的任务 id 集合：按任务隔离，A 任务执行中不影响 B 任务发送
  sendingTasks: Record<string, boolean>;
  permission: PermissionRequest | null;
  gatewayOnline: boolean;
  boot: BootProgress | null;
  bootReady: boolean;
  toast: string | null;
}

export const useAppStore = defineStore("app", {
  state: (): AppState => ({
    settings: null,
    session: null,
    tasks: [],
    currentTaskId: null,
    messages: [],
    sendingTasks: {},
    permission: null,
    gatewayOnline: false,
    boot: null,
    bootReady: false,
    toast: null,
  }),

  getters: {
    currentTask(state): TaskMeta | null {
      return state.tasks.find((t) => t.id === state.currentTaskId) ?? null;
    },
    availablePresets(state): ModelPreset[] {
      return (state.settings?.modelPresets ?? []).filter((p) => p.enabled);
    },
  },

  actions: {
    async init() {
      this.settings = await api.getSettings();
      this.applyTheme();
      this.session = await api.restoreSession();
      this.registerListeners();
      if (this.session) {
        await this.connect();
      }
    },

    applyTheme() {
      const theme = this.settings?.theme || "system";
      const dark =
        theme === "dark" ||
        (theme === "system" &&
          window.matchMedia("(prefers-color-scheme: dark)").matches);
      document.documentElement.dataset.theme = dark ? "dark" : "light";
    },

    async setTheme(theme: string) {
      await api.setTheme(theme);
      if (this.settings) this.settings.theme = theme;
      this.applyTheme();
    },

    registerListeners() {
      const bindings: Array<[string, (e: { payload: unknown }) => void]> = [
        [
          "boot:progress",
          (e) => {
            this.boot = e.payload as BootProgress;
            if (this.boot.step === "done" && this.boot.ok) {
              this.bootReady = true;
            }
          },
        ],
        [
          "gateway:status",
          (e) => {
            const p = e.payload as { online: boolean };
            this.gatewayOnline = p.online;
          },
        ],
        [
          "tasks:changed",
          () => {
            this.scheduleTasksRefresh();
          },
        ],
        [
          "chat:changed",
          (e) => {
            const p = e.payload as { taskId: string };
            if (p.taskId === this.currentTaskId) {
              this.scheduleChatRefresh();
            }
          },
        ],
        [
          "chat:delta",
          (e) => {
            this.applyChatDelta(e.payload as ChatDeltaPayload);
          },
        ],
        [
          "engine:reconnected",
          () => {
            this.scheduleTasksRefresh();
            if (this.currentTaskId) this.scheduleChatRefresh();
          },
        ],
        [
          "permission:asked",
          (e) => {
            this.permission = e.payload as PermissionRequest;
          },
        ],
        [
          "notify",
          (e) => {
            const p = e.payload as { message: string };
            this.showToast(p.message);
          },
        ],
      ];
      for (const [event, handler] of bindings) {
        listen(event, handler).then((un: UnlistenFn) => {
          window.addEventListener("beforeunload", () => un());
        });
      }
    },

    scheduleTasksRefresh() {
      if (tasksRefreshTimer !== null) return;
      tasksRefreshTimer = window.setTimeout(() => {
        tasksRefreshTimer = null;
        void api.listTasks().then((tasks) => {
          this.tasks = tasks;
        }).catch(() => {});
      }, CHAT_REFRESH_DELAY);
    },

    scheduleChatRefresh() {
      if (!this.currentTaskId) return;
      chatRefreshPending = true;
      if (chatRefreshInFlight || chatRefreshTimer !== null) return;
      chatRefreshTimer = window.setTimeout(() => {
        chatRefreshTimer = null;
        void this.flushChatRefresh();
      }, CHAT_REFRESH_DELAY);
    },

    async flushChatRefresh() {
      const taskId = this.currentTaskId;
      if (!taskId || chatRefreshInFlight) return;
      chatRefreshPending = false;
      chatRefreshInFlight = true;
      const seq = ++chatRefreshSeq;
      try {
        const messages = await api.getMessages(taskId);
        // 丢弃过期响应：期间切换了任务或有更新的请求
        if (seq === chatRefreshSeq && this.currentTaskId === taskId) {
          this.messages = messages;
        }
      } catch {
        // 单次拉取失败不阻塞后续刷新
      } finally {
        chatRefreshInFlight = false;
        if (chatRefreshPending && this.currentTaskId) {
          this.scheduleChatRefresh();
        }
      }
    },

    // 流式增量直接 patch 到本地消息，避免每个 token 都走一次完整 IPC + 全量重渲染
    applyChatDelta(p: ChatDeltaPayload) {
      if (p.taskId !== this.currentTaskId) return;
      const message = this.messages.find((m) => m.id === p.messageId);
      if (!message) {
        this.scheduleChatRefresh();
        return;
      }
      const part = message.parts.find((x) => String(x.id ?? "") === p.partId);
      if (!part || p.field !== "text" || (part.text !== undefined && typeof part.text !== "string")) {
        this.scheduleChatRefresh();
        return;
      }
      part.text = String(part.text ?? "") + p.delta;
    },

    showToast(message: string) {
      this.toast = message;
      window.setTimeout(() => {
        if (this.toast === message) this.toast = null;
      }, 2600);
    },

    async connect() {
      this.bootReady = false;
      this.boot = null;
      await api.connectAll();
      // connectAll 期间会同步服务器集成配置（模型预设/数据库/API），重新加载保证界面与服务器一致
      this.settings = await api.getSettings();
      this.tasks = await api.listTasks();
      // 循环任务由 Rust 定时器按设定时间点触发，启动时不执行
    },

    async loginWithCode(phone: string, code: string) {
      this.session = await api.loginWithCode(phone, code);
      await this.connect();
    },

    async loginWithPassword(phone: string, password: string) {
      this.session = await api.loginWithPassword(phone, password);
      await this.connect();
    },

    async loginWithSession(session: AuthSession) {
      this.session = session;
      await this.connect();
    },

    async logout() {
      await api.logout();
      this.session = null;
      this.tasks = [];
      this.messages = [];
      this.currentTaskId = null;
      this.bootReady = false;
      this.gatewayOnline = false;
    },

    async refreshTasks() {
      this.tasks = await api.listTasks();
    },

    // 重新加载登录：管理后台改了用户资料（姓名等）/模型配置/数据库配置后，等同于重新登录一次
    async reloadLogin() {
      this.session = await api.refreshLogin();
      // 与 connect() 一致：同步服务器集成配置后重新加载设置，保证界面与后台一致
      this.settings = await api.getSettings();
      this.applyTheme();
      this.tasks = await api.listTasks();
      if (this.currentTaskId) {
        this.messages = await api.getMessages(this.currentTaskId);
      }
    },

    async selectTask(taskId: string | null) {
      this.currentTaskId = taskId;
      this.messages = taskId ? await api.getMessages(taskId) : [];
    },

    async createTask(title: string, prompt: string, presetId: string | null, recurrence: string | null) {
      const task = await api.createTask(title, prompt, presetId, recurrence);
      this.tasks = await api.listTasks();
      await this.selectTask(task.id);
      return task;
    },

    async deleteMessage(taskId: string, messageId: string) {
      await api.deleteMessage(taskId, messageId);
      if (this.currentTaskId === taskId) {
        this.messages = this.messages.filter((m) => m.id !== messageId);
      }
    },

    // 发送中状态按任务记录：只影响该任务自己的按钮，切换任务不会被别的任务拖住
    isSendingTask(taskId: string | null): boolean {
      return !!taskId && !!this.sendingTasks[taskId];
    },

    setSendingTask(taskId: string, value: boolean) {
      if (value) {
        this.sendingTasks = { ...this.sendingTasks, [taskId]: true };
      } else {
        const next = { ...this.sendingTasks };
        delete next[taskId];
        this.sendingTasks = next;
      }
    },

    async sendMessage(
      taskId: string,
      text: string,
      presetId: string | null,
      attachments: AttachmentPayload[] | null
    ) {
      // 同一任务仍防重复提交；不同任务互不阻塞
      if (!taskId || this.isSendingTask(taskId)) return;
      this.setSendingTask(taskId, true);
      try {
        await api.sendMessage(taskId, text, presetId, attachments);
      } finally {
        this.setSendingTask(taskId, false);
      }
    },

    async renameTask(taskId: string, title: string) {
      await api.renameTask(taskId, title);
      this.tasks = await api.listTasks();
    },

    async deleteTask(taskId: string) {
      await api.deleteTask(taskId);
      this.tasks = await api.listTasks();
    },

    async stopTask(taskId: string) {
      await api.stopTask(taskId);
    },

    async uploadAttachment(taskId: string, filePath: string) {
      await api.uploadAttachment(taskId, filePath);
    },

    async replyPermission(allow: boolean) {
      if (!this.permission) return;
      await api.replyPermission(this.permission.id, allow);
      this.permission = null;
    },

    async setGatewayUrl(url: string) {
      await api.setGatewayUrl(url);
      if (this.settings) this.settings.gatewayUrl = url;
    },

    async setScreenshotShortcut(shortcut: string) {
      await api.setScreenshotShortcut(shortcut);
      if (this.settings) this.settings.screenshotShortcut = shortcut;
    },
  },
});
