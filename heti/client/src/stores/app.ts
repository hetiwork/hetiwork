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
          async () => {
            this.tasks = await api.listTasks();
          },
        ],
        [
          "chat:changed",
          async (e) => {
            const p = e.payload as { taskId: string };
            if (p.taskId === this.currentTaskId) {
              this.messages = await api.getMessages(p.taskId);
            }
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
