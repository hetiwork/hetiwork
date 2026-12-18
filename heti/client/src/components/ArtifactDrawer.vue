<script setup lang="ts">
import type { Artifact } from "../types";
import FileIcon from "./FileIcon.vue";

defineProps<{ artifacts: Artifact[] }>();
const emit = defineEmits<{
  (e: "preview", artifact: Artifact): void;
  (e: "delete", artifact: Artifact): void;
}>();

</script>

<template>
  <div class="artifact-drawer">
    <div class="drawer-title">交付物（{{ artifacts.length }}）</div>
    <div v-if="artifacts.length" class="drawer-list">
      <div v-for="a in artifacts" :key="a.id" class="artifact-item" :title="a.summary || a.name">
        <button class="artifact-main" @click="emit('preview', a)">
          <FileIcon :name="a.name" :kind="a.kind" :size="20" />
          <span class="artifact-name">{{ a.name }}</span>
          <span class="artifact-open">预览 / 下载</span>
        </button>
        <button class="artifact-del" title="删除交付物" @click.stop="emit('delete', a)">×</button>
      </div>
    </div>
    <div v-else class="drawer-empty">暂无交付物，智能体执行后生成的内容会显示在这里</div>
  </div>
</template>

<style scoped>
.artifact-drawer {
  border-bottom: 1px solid var(--border);
  background: var(--sidebar);
  padding: 8px 16px 10px;
}
.drawer-title {
  font-size: 12px;
  color: var(--text-sub);
  margin-bottom: 6px;
}
.drawer-list {
  display: flex;
  gap: 8px;
  overflow-x: auto;
  padding-bottom: 2px;
}
.artifact-item {
  display: flex;
  align-items: center;
  background: var(--card);
  border: 1px solid var(--border);
  border-radius: 8px;
  padding: 6px 6px 6px 10px;
  flex-shrink: 0;
  max-width: 280px;
}
.artifact-item:hover {
  border-color: var(--brand);
}
.artifact-main {
  display: flex;
  align-items: center;
  gap: 8px;
  border: none;
  background: transparent;
  padding: 0;
  min-width: 0;
  cursor: pointer;
  color: inherit;
}
.artifact-del {
  border: none;
  background: transparent;
  color: var(--text-sub);
  font-size: 16px;
  line-height: 1;
  padding: 2px 6px;
  margin-left: 6px;
  border-radius: 6px;
  cursor: pointer;
}
.artifact-del:hover {
  color: #e5484d;
  background: rgba(229, 72, 77, 0.08);
}
.artifact-kind {
  font-size: 11px;
  padding: 2px 6px;
  border-radius: 4px;
  background: var(--brand-soft);
  color: var(--brand);
  flex-shrink: 0;
}
.artifact-kind.image {
  background: rgba(91, 143, 249, 0.12);
  color: var(--user-avatar);
}
.artifact-kind.office,
.artifact-kind.report,
.artifact-kind.dataset {
  background: rgba(255, 159, 10, 0.12);
  color: var(--warning);
}
.artifact-name {
  font-size: 13px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.artifact-open {
  font-size: 11px;
  color: var(--text-sub);
  flex-shrink: 0;
}
.artifact-item:hover .artifact-open {
  color: var(--brand);
}
.drawer-empty {
  font-size: 12px;
  color: var(--text-sub);
  text-align: center;
  padding: 10px 0 8px;
}
</style>
