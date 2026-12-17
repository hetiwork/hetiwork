<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from "vue";
import { listen, type UnlistenFn } from "@tauri-apps/api/event";
import * as api from "../api";
import { useAppStore } from "../stores/app";
import AppLogo from "./AppLogo.vue";

const emit = defineEmits<{ (e: "close"): void }>();
const store = useAppStore();
const version = ref("2.0.0");
const update = ref<api.AppUpdateInfo | null>(null);
const checking = ref(false);
const upgrading = ref(false);
const percent = ref(0);
let unlisten: UnlistenFn | null = null;

onMounted(async () => {
  try {
    version.value = await api.getAppVersion();
  } catch {
    // 保持默认版本号
  }
  checking.value = true;
  try {
    update.value = await api.checkAppUpdate();
  } catch {
    update.value = null;
  } finally {
    checking.value = false;
  }
  unlisten = await listen<{ percent: number }>("update:progress", (e) => {
    percent.value = e.payload?.percent ?? 0;
  });
});

onBeforeUnmount(() => {
  unlisten?.();
});

async function upgrade() {
  const info = update.value;
  if (!info?.downloadUrl || upgrading.value) return;
  upgrading.value = true;
  percent.value = 0;
  try {
    const path = await api.installAppUpdate(info.downloadUrl);
    store.showToast(`安装包已下载并打开：${path}`);
  } catch (e) {
    store.showToast(`升级失败：${String(e)}`);
  } finally {
    upgrading.value = false;
  }
}
</script>

<template>
  <div class="heti-dialog-mask" @click.self="emit('close')">
    <div class="heti-dialog about-dialog">
      <div class="about-hero">
        <AppLogo :size="72" />
        <div class="about-name">核体 HeTi</div>
        <div class="about-version">桌面客户端 v{{ version }}</div>
      </div>
      <div class="about-body">
        <p>智能体工作台 · 移动端任务接续处理</p>
        <div class="version-info">
          <div class="version-row">
            <span class="version-k">当前版本</span>
            <span class="version-v">v{{ version }}</span>
          </div>
          <div class="version-row">
            <span class="version-k">最新版本</span>
            <span class="version-v" v-if="update && update.latestVersion">v{{ update.latestVersion }}</span>
            <span class="version-v muted" v-else>{{ checking ? "检查中…" : "暂无可用版本" }}</span>
          </div>
          <div v-if="update && update.notes" class="version-notes">{{ update.notes }}</div>
          <button
            v-if="update && update.hasUpdate"
            class="upgrade-btn"
            :disabled="upgrading"
            @click="upgrade"
          >
            {{ upgrading ? `正在下载… ${percent}%` : "升级到最新版本" }}
          </button>
        </div>
        <p class="about-licenses">
          内置 OpenCode（MIT License）能力引擎；
          界面与集成层为核体客户端二次开发。
        </p>
      </div>
      <div class="heti-dialog-footer">
        <button class="btn btn-primary" @click="emit('close')">确定</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.about-dialog {
  width: 380px;
}
.about-hero {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 30px 20px 14px;
  gap: 8px;
}
.about-version {
  font-size: 12px;
  color: var(--text-sub);
}
.about-name {
  font-size: 17px;
  font-weight: 600;
  margin-top: 6px;
}
.about-body {
  padding: 6px 24px 12px;
  text-align: center;
  font-size: 13px;
  color: var(--text-sub);
  line-height: 1.8;
}
.about-licenses {
  font-size: 12px;
}

.version-info {
  margin: 10px 0 12px;
  padding: 10px 12px;
  background: var(--sidebar);
  border-radius: 8px;
  text-align: left;
}
.version-row {
  display: flex;
  justify-content: space-between;
  font-size: 13px;
  line-height: 1.9;
}
.version-k { color: var(--text-sub); }
.version-v { color: var(--text); font-weight: 600; }
.version-v.muted { color: var(--text-sub); font-weight: 400; }
.version-notes {
  margin-top: 6px;
  font-size: 12px;
  color: var(--text-sub);
  white-space: pre-wrap;
  line-height: 1.6;
}
.upgrade-btn {
  margin-top: 10px;
  width: 100%;
  height: 34px;
  border: none;
  border-radius: 8px;
  background: var(--brand);
  color: #fff;
  font-size: 13px;
  cursor: pointer;
}
.upgrade-btn:disabled { opacity: 0.6; }
</style>
