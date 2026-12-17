<script setup lang="ts">
import { computed } from "vue";

const props = withDefaults(
  defineProps<{
    name: string;
    kind?: string;
    size?: number;
  }>(),
  { kind: "", size: 22 }
);

interface FileTypeCfg {
  short: string;
  color: string;
  bg: string;
}

function extOf(name: string): string {
  const i = name.lastIndexOf(".");
  return i >= 0 ? name.slice(i + 1).toLowerCase() : "";
}

const cfg = computed<FileTypeCfg>(() => {
  const ext = extOf(props.name);
  const map: Record<string, FileTypeCfg> = {
    pdf: { short: "PDF", color: "#FFFFFF", bg: "#FA5151" },
    doc: { short: "DOC", color: "#FFFFFF", bg: "#576B95" },
    docx: { short: "DOC", color: "#FFFFFF", bg: "#576B95" },
    rtf: { short: "DOC", color: "#FFFFFF", bg: "#576B95" },
    xls: { short: "XLS", color: "#FFFFFF", bg: "#07C160" },
    xlsx: { short: "XLS", color: "#FFFFFF", bg: "#07C160" },
    csv: { short: "CSV", color: "#FFFFFF", bg: "#07C160" },
    tsv: { short: "CSV", color: "#FFFFFF", bg: "#07C160" },
    ppt: { short: "PPT", color: "#FFFFFF", bg: "#FF9F0A" },
    pptx: { short: "PPT", color: "#FFFFFF", bg: "#FF9F0A" },
    png: { short: "IMG", color: "#FFFFFF", bg: "#5B8FF9" },
    jpg: { short: "IMG", color: "#FFFFFF", bg: "#5B8FF9" },
    jpeg: { short: "IMG", color: "#FFFFFF", bg: "#5B8FF9" },
    gif: { short: "IMG", color: "#FFFFFF", bg: "#5B8FF9" },
    webp: { short: "IMG", color: "#FFFFFF", bg: "#5B8FF9" },
    svg: { short: "IMG", color: "#FFFFFF", bg: "#5B8FF9" },
    bmp: { short: "IMG", color: "#FFFFFF", bg: "#5B8FF9" },
    zip: { short: "ZIP", color: "#FFFFFF", bg: "#8E8E93" },
    rar: { short: "ZIP", color: "#FFFFFF", bg: "#8E8E93" },
    gz: { short: "ZIP", color: "#FFFFFF", bg: "#8E8E93" },
    tar: { short: "ZIP", color: "#FFFFFF", bg: "#8E8E93" },
    "7z": { short: "ZIP", color: "#FFFFFF", bg: "#8E8E93" },
    md: { short: "MD", color: "#FFFFFF", bg: "#6A5ACD" },
    txt: { short: "TXT", color: "#FFFFFF", bg: "#8E8E93" },
    json: { short: "JSON", color: "#FFFFFF", bg: "#6A5ACD" },
    jsonl: { short: "JSON", color: "#FFFFFF", bg: "#6A5ACD" },
    html: { short: "HTML", color: "#FFFFFF", bg: "#FF6B35" },
    htm: { short: "HTML", color: "#FFFFFF", bg: "#FF6B35" },
    mp4: { short: "VID", color: "#FFFFFF", bg: "#DA70D6" },
    mov: { short: "VID", color: "#FFFFFF", bg: "#DA70D6" },
    mp3: { short: "AUD", color: "#FFFFFF", bg: "#DA70D6" },
    wav: { short: "AUD", color: "#FFFFFF", bg: "#DA70D6" },
    rs: { short: "CODE", color: "#FFFFFF", bg: "#6A5ACD" },
    ts: { short: "CODE", color: "#FFFFFF", bg: "#3178C6" },
    js: { short: "CODE", color: "#FFFFFF", bg: "#E8B400" },
    py: { short: "CODE", color: "#FFFFFF", bg: "#3776AB" },
    kt: { short: "CODE", color: "#FFFFFF", bg: "#7F52FF" },
    java: { short: "CODE", color: "#FFFFFF", bg: "#E76F00" },
    go: { short: "CODE", color: "#FFFFFF", bg: "#00ADD8" },
    c: { short: "CODE", color: "#FFFFFF", bg: "#5C6BC0" },
    cpp: { short: "CODE", color: "#FFFFFF", bg: "#5C6BC0" },
    h: { short: "CODE", color: "#FFFFFF", bg: "#5C6BC0" },
    sh: { short: "SH", color: "#FFFFFF", bg: "#4CAF50" },
    css: { short: "CSS", color: "#FFFFFF", bg: "#2965F1" },
    vue: { short: "VUE", color: "#FFFFFF", bg: "#41B883" },
    sql: { short: "SQL", color: "#FFFFFF", bg: "#FF9F0A" },
  };
  if (map[ext]) return map[ext];
  if (props.kind === "image") return { short: "IMG", color: "#FFFFFF", bg: "#5B8FF9" };
  if (props.kind === "office") return { short: "DOC", color: "#FFFFFF", bg: "#576B95" };
  if (props.kind === "code") return { short: "CODE", color: "#FFFFFF", bg: "#6A5ACD" };
  if (props.kind === "dataset") return { short: "DATA", color: "#FFFFFF", bg: "#07C160" };
  if (props.kind === "report") return { short: "DOC", color: "#FFFFFF", bg: "#576B95" };
  return { short: "FILE", color: "#FFFFFF", bg: "#8E8E93" };
});

const fontSize = computed(() => Math.max(6, Math.round(props.size * 0.3)));
</script>

<template>
  <span
    class="file-icon"
    :title="name"
    :style="{
      width: size + 'px',
      height: size + 'px',
      background: cfg.bg,
      fontSize: cfg.short.length > 3 ? fontSize - 1 + 'px' : fontSize + 'px',
    }"
  >
    {{ cfg.short }}
  </span>
</template>

<style scoped>
.file-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 22%;
  color: #fff;
  font-weight: 700;
  letter-spacing: -0.2px;
  flex-shrink: 0;
  user-select: none;
}
</style>
