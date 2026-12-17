<script setup lang="ts">
import { onMounted, ref } from "vue";
import { useAppStore } from "../stores/app";
import TaskSidebar from "../components/TaskSidebar.vue";
import ChatPanel from "../components/ChatPanel.vue";
import SettingsDialog from "../components/SettingsDialog.vue";
import AboutDialog from "../components/AboutDialog.vue";
import BootOverlay from "../components/BootOverlay.vue";

const store = useAppStore();
const showSettings = ref(false);
const showAbout = ref(false);
const sidebarCollapsed = ref(false);

onMounted(() => {
  void store.refreshTasks();
});
</script>

<template>
  <div class="main-wrap">
    <div class="main-body">
      <TaskSidebar
        :collapsed="sidebarCollapsed"
        @toggle="sidebarCollapsed = !sidebarCollapsed"
        @about="showAbout = true"
        @settings="showSettings = true"
      />
      <ChatPanel />
    </div>

    <SettingsDialog v-if="showSettings" @close="showSettings = false" />
    <AboutDialog v-if="showAbout" @close="showAbout = false" />
    <BootOverlay v-if="!store.bootReady" />
  </div>
</template>

<style scoped>
.main-wrap {
  height: 100%;
  display: flex;
  flex-direction: column;
}
.main-body {
  flex: 1;
  display: flex;
  min-height: 0;
}
</style>
