<script setup lang="ts">
import type { Artifact } from "../types";

defineProps<{ artifacts: Artifact[] }>();
const emit = defineEmits<{ (e: "preview", artifact: Artifact): void }>();

function kindLabel(kind: string): string {
  const map: Record<string, string> = {
    file: "文件",
    code: "代码",
    report: "报告",
    image: "图片",
    office: "文档",
    dataset: "数据集",
  };
  return map[kind] ?? "交付物";
}
</script>

<template>
  <div class="artifact-drawer">
    <div class="drawer-title">交付物（{{ artifacts.length }}）</div>
    <div v-if="artifacts.length" class="drawer-list">
      <button
        v-for="a in artifacts"
        :key="a.id"
        class="artifact-item"
        :title="a.summary || a.name"
        @click="emit('preview', a)"
      >
        <span class="artifact-kind" :class="a.kind">{{ kindLabel(a.kind) }}</span>
        <span class="artifact-name">{{ a.name }}</span>
        <span class="artifact-open">预览</span>
      </button>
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
  gap: 8px;
  background: var(--card);
  border: 1px solid var(--border);
  border-radius: 8px;
  padding: 6px 10px;
  flex-shrink: 0;
  max-width: 260px;
}
.artifact-item:hover {
  border-color: var(--brand);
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
