<script setup lang="ts">
import { ref } from "vue";
import { useAppStore } from "../stores/app";

const store = useAppStore();
const busy = ref(false);

async function reply(allow: boolean) {
  busy.value = true;
  try {
    await store.replyPermission(allow);
  } finally {
    busy.value = false;
  }
}

const typeLabel: Record<string, string> = {
  bash: "执行命令",
  edit: "修改文件",
  webfetch: "访问网络",
  glob: "查找文件",
  read: "读取文件",
};
</script>

<template>
  <div v-if="store.permission" class="heti-dialog-mask">
    <div class="heti-dialog permission-dialog">
      <div class="heti-dialog-title">
        {{ typeLabel[store.permission.type] ?? "操作授权" }}请求
      </div>
      <div class="heti-dialog-body">
        <p class="perm-title">{{ store.permission.title }}</p>
        <p v-if="store.permission.description" class="perm-desc">
          {{ store.permission.description }}
        </p>
        <code v-if="store.permission.pattern" class="perm-pattern">
          {{ store.permission.pattern }}
        </code>
        <p class="perm-hint">允许后 AI 将执行上述操作，请确认内容安全。</p>
      </div>
      <div class="heti-dialog-footer">
        <button class="btn btn-plain" :disabled="busy" @click="reply(false)">拒绝</button>
        <button class="btn btn-primary" :disabled="busy" @click="reply(true)">允许</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.permission-dialog {
  min-width: 400px;
  max-width: 480px;
}
.perm-title {
  font-size: 14px;
  line-height: 1.7;
  word-break: break-all;
  user-select: text;
}
.perm-desc {
  margin-top: 8px;
  font-size: 13px;
  color: var(--text-sub);
  line-height: 1.7;
  word-break: break-all;
  user-select: text;
}
.perm-pattern {
  display: block;
  margin-top: 10px;
  font-family: "SF Mono", Menlo, Consolas, monospace;
  font-size: 12px;
  background: var(--hover);
  border-radius: 8px;
  padding: 10px 12px;
  word-break: break-all;
  user-select: text;
}
.perm-hint {
  margin-top: 12px;
  font-size: 12px;
  color: var(--warning);
}
</style>
