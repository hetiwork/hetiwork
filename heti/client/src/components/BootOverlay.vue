<script setup lang="ts">
import { ref } from "vue";
import { useAppStore } from "../stores/app";

const store = useAppStore();

const retrying = ref(false);

async function retry() {
  retrying.value = true;
  try {
    await store.connect();
  } catch {
    // 错误信息由 boot 状态展示
  }
  retrying.value = false;
}

const stepText: Record<string, string> = {
  sidecar: "启动本地 AI 引擎…",
  opencode: "连接 OpenCode…",
  gateway: "连接网关…",
  capabilities: "启动能力服务…",
  sync: "同步任务列表…",
  done: "就绪",
};
</script>

<template>
  <div v-if="!store.bootReady" class="boot-overlay">
    <div class="boot-card">
      <div class="boot-spinner"></div>
      <div class="boot-step">
        {{ (store.boot && stepText[store.boot.step]) || store.boot?.message || "正在连接服务…" }}
      </div>
      <div v-if="store.boot && !store.boot.ok" class="boot-error">
        {{ store.boot.message }}
        <button class="boot-retry" :disabled="retrying" @click="retry">
          {{ retrying ? "正在重试…" : "重试连接" }}
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.boot-overlay {
  position: fixed;
  inset: 0;
  background: var(--bg);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 150;
}
.boot-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
}
.boot-spinner {
  width: 36px;
  height: 36px;
  border: 3px solid var(--border);
  border-top-color: var(--brand);
  border-radius: 50%;
  animation: spin 0.9s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
.boot-step {
  font-size: 14px;
  color: var(--text);
}
.boot-error {
  font-size: 12px;
  color: var(--danger);
  max-width: 420px;
  text-align: center;
  line-height: 1.6;
}
.boot-retry {
  margin-top: 10px;
  padding: 6px 18px;
  border: 1px solid var(--border);
  border-radius: 6px;
  background: var(--card);
  color: var(--text);
  font-size: 12px;
  cursor: pointer;
}
.boot-retry:disabled {
  opacity: 0.6;
  cursor: default;
}
</style>
