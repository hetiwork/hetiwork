<script setup lang="ts">
import { ref } from "vue";
import { save as saveDialog } from "@tauri-apps/plugin-dialog";
import { openPath } from "@tauri-apps/plugin-opener";
import { useAppStore } from "../stores/app";
import type { ArtifactPreview } from "../types";

const props = defineProps<{ preview: ArtifactPreview; path: string | null }>();
const emit = defineEmits<{ (e: "close"): void }>();

const store = useAppStore();
const zoomed = ref(false);

function formatSize(size: number): string {
  if (size < 1024) return `${size} B`;
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`;
  return `${(size / 1024 / 1024).toFixed(1)} MB`;
}

async function download() {
  if (!props.path) {
    store.showToast("该交付物为网关侧文件，暂不支持下载");
    return;
  }
  try {
    const dest = await saveDialog({
      title: "下载交付物",
      defaultPath: props.preview.name,
    });
    if (typeof dest === "string" && dest) {
      const { copyArtifact } = await import("../api");
      await copyArtifact(props.path, dest);
      store.showToast("已下载");
    }
  } catch (e) {
    store.showToast(`下载失败：${String(e)}`);
  }
}

async function openFile() {
  if (!props.path) {
    store.showToast("该交付物为网关侧文件，请在网关端查看");
    return;
  }
  try {
    await openPath(props.path);
  } catch (e) {
    store.showToast(`打开失败：${String(e)}`);
  }
}
</script>

<template>
  <div class="preview-mask" @click.self="emit('close')">
    <div class="preview-card">
      <div class="preview-header">
        <div class="preview-title" :title="preview.name">{{ preview.name }}</div>
        <div class="preview-info">{{ formatSize(preview.size) }} · {{ preview.mime }}</div>
        <button class="preview-close" title="关闭" @click="emit('close')">×</button>
      </div>
      <div class="preview-body">
        <img
          v-if="preview.kind === 'image' && preview.dataUrl"
          class="preview-img"
          :class="{ zoomed }"
          :src="preview.dataUrl"
          :alt="preview.name"
          @click="zoomed = !zoomed"
        />
        <pre v-else-if="preview.kind === 'text' && preview.text" class="preview-text">{{ preview.text }}</pre>
        <div v-else class="preview-binary">
          <svg class="preview-binary-icon" viewBox="0 0 24 24" width="44" height="44">
            <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z" fill="none" stroke="currentColor" stroke-width="1.5" />
            <path d="M14 2v6h6" fill="none" stroke="currentColor" stroke-width="1.5" />
          </svg>
          <div class="preview-binary-title">该类型暂不支持在线预览</div>
          <div class="preview-binary-desc">可下载到本地后使用系统应用打开</div>
        </div>
      </div>
      <div class="preview-footer">
        <button class="btn btn-plain" @click="openFile">系统打开</button>
        <button class="btn btn-primary" @click="download">下载</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.preview-mask {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.5);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 120;
}
.preview-card {
  width: min(720px, 86vw);
  max-height: 84vh;
  background: var(--card);
  border-radius: 14px;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.3);
}
.preview-header {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 14px 16px;
  border-bottom: 1px solid var(--border);
  flex-shrink: 0;
}
.preview-title {
  font-size: 14px;
  font-weight: 500;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 40%;
}
.preview-info {
  flex: 1;
  font-size: 12px;
  color: var(--text-sub);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.preview-close {
  width: 28px;
  height: 28px;
  border-radius: 8px;
  font-size: 18px;
  color: var(--text-sub);
  line-height: 1;
}
.preview-close:hover {
  background: var(--hover);
  color: var(--text);
}
.preview-body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 16px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.preview-img {
  max-width: 100%;
  max-height: 100%;
  border-radius: 8px;
  object-fit: contain;
}
.preview-text {
  width: 100%;
  align-self: stretch;
  background: rgba(0, 0, 0, 0.04);
  border-radius: 8px;
  padding: 12px;
  font-family: "SF Mono", Menlo, Consolas, monospace;
  font-size: 12.5px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
  user-select: text;
}
html[data-theme="dark"] .preview-text {
  background: rgba(255, 255, 255, 0.06);
}
.preview-binary {
  text-align: center;
  color: var(--text-sub);
  padding: 30px 0;
}
.preview-binary-icon {
  color: var(--text-sub);
  margin-bottom: 10px;
}
.preview-binary-title {
  font-size: 14px;
  color: var(--text);
  margin-bottom: 4px;
}
.preview-binary-desc {
  font-size: 12px;
}
.preview-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  padding: 12px 16px;
  border-top: 1px solid var(--border);
  flex-shrink: 0;
}

.preview-img {
  cursor: zoom-in;
  transition: transform 0.18s ease;
}
.preview-img.zoomed {
  cursor: zoom-out;
  transform: scale(1.6);
}
</style>
