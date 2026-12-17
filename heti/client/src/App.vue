<script setup lang="ts">
import { onMounted, ref } from "vue";
import { useAppStore } from "./stores/app";
import AppLogo from "./components/AppLogo.vue";
import LoginView from "./views/LoginView.vue";
import MainView from "./views/MainView.vue";
import PermissionDialog from "./components/PermissionDialog.vue";

const store = useAppStore();
const ready = ref(false);

onMounted(async () => {
  try {
    await store.init();
  } catch (e) {
    console.error("初始化失败", e);
  }
  ready.value = true;
});
</script>

<template>
  <div v-if="!ready" class="boot-splash">
    <div class="boot-text">正在启动…</div>
  </div>
  <LoginView v-else-if="!store.session" />
  <MainView v-else />
  <PermissionDialog v-if="store.session && store.permission && store.permission.sessionId !== store.currentTaskId" />
  <div v-if="store.toast" class="toast">{{ store.toast }}</div>
</template>

<style scoped>
.boot-splash {
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 16px;
}
.boot-text {
  color: var(--text-sub);
  font-size: 13px;
}
.toast {
  position: fixed;
  bottom: 40px;
  left: 50%;
  transform: translateX(-50%);
  background: rgba(0, 0, 0, 0.75);
  color: #fff;
  padding: 10px 20px;
  border-radius: 8px;
  font-size: 13px;
  z-index: 200;
}
</style>
