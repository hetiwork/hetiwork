<template>
  <el-tag :type="tagType" :effect="effect" size="small" round>
    {{ label }}
  </el-tag>
</template>

<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(defineProps<{
  status: string
  effect?: 'light' | 'dark' | 'plain'
}>(), { effect: 'light' })

const map: Record<string, { label: string; type: 'success' | 'warning' | 'info' | 'danger' | 'primary' }> = {
  running: { label: '运行中', type: 'success' },
  WaitingApproval: { label: '等待审批', type: 'warning' },
  Running: { label: '运行中', type: 'success' },
  Pending: { label: '排队中', type: 'primary' },
  Completed: { label: '已完成', type: 'info' },
  Failed: { label: '失败', type: 'danger' },
  Cancelled: { label: '已取消', type: 'info' },
  pending: { label: '排队中', type: 'primary' },
  waiting: { label: '等待审批', type: 'warning' },
  completed: { label: '已完成', type: 'info' },
  failed: { label: '失败', type: 'danger' },
  cancelled: { label: '已取消', type: 'info' },
  stopped: { label: '已停止', type: 'info' },
  active: { label: '启用', type: 'success' },
  disabled: { label: '停用', type: 'info' },
  online: { label: '在线', type: 'success' },
  offline: { label: '离线', type: 'info' },
  success: { label: '成功', type: 'success' },
}

const normalizeStatus = (s: string) => String(s || '').trim().toLowerCase().replace(/[\s_-]/g, '')

const aliases: Record<string, string> = {
  waitingapproval: 'waiting', waitingforapproval: 'waiting', approval: 'waiting',
  active: 'active', disabled: 'disabled',
}

const info = computed(() => {
  const raw = String(props.status || '')
  const key = aliases[normalizeStatus(raw)] || normalizeStatus(raw)
  return map[key] || map[raw.toLowerCase()] || { label: raw || '-', type: 'info' as const }
})
const label = computed(() => info.value.label)
const tagType = computed(() => info.value.type)
</script>
