<script setup lang="ts">
import { onMounted, ref } from "vue";
import * as api from "../api";
import AppLogo from "./AppLogo.vue";

const emit = defineEmits<{ (e: "close"): void }>();
const version = ref("2.0.0");

onMounted(async () => {
  try {
    version.value = await api.getAppVersion();
  } catch {
    // 保持默认版本号
  }
});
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
        <p>AI 编程助手 · 移动端任务接续处理端</p>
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
</style>
