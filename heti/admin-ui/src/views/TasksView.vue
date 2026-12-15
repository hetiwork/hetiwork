<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">任务管理</h1>
        <p class="page-desc">查看任务执行情况，支持详情查看与下发停止指令</p>
      </div>
    </div>

    <div class="page-card">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input
            v-model="filters.keyword"
            placeholder="搜索标题 / 智能体客户端 / 用户"
            clearable
            style="width: 260px"
            :prefix-icon="Search"
            @clear="handleSearch"
            @keyup.enter="handleSearch"
          />
          <el-select v-model="filters.status" placeholder="任务状态" clearable style="width: 150px" @change="handleSearch">
            <el-option label="排队中" value="pending" />
            <el-option label="运行中" value="running" />
            <el-option label="等待审批" value="waiting" />
            <el-option label="已完成" value="completed" />
            <el-option label="失败" value="failed" />
            <el-option label="已取消" value="cancelled" />
            <el-option label="已停止" value="stopped" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="Refresh" @click="resetFilters">重置</el-button>
        </div>
        <div class="toolbar-right">
          <span class="muted">共 {{ total }} 条</span>
        </div>
      </div>

      <div v-loading="loading" class="entity-grid entity-grid-wide">
        <div v-for="row in rows" :key="row.id" class="entity-card task-card" @click="openDetail(row)">
          <div class="entity-head">
            <div class="task-title-link">{{ row.title || '未命名任务' }}</div>
            <StatusTag :status="row.status" />
          </div>
          <div class="entity-tags">
            <el-tag v-if="row.model" size="small" effect="plain" type="info">{{ row.model }}</el-tag>
            <el-tag v-if="row.source" size="small" effect="plain" type="info">{{ row.source === 'desktop' ? '桌面端' : '小程序' }}</el-tag>
            <el-tag v-for="(t, i) in (row as any).artifactTags || []" :key="i" size="small" effect="plain" type="success">{{ t }}</el-tag>
          </div>
          <div class="entity-fields">
            <div class="entity-field">
              <span class="k">智能体客户端</span>
              <span class="v">{{ row.deviceName || row.deviceId || '-' }}</span>
            </div>
            <div class="entity-field">
              <span class="k">归属用户</span>
              <span class="v">{{ row.userPhone || '-' }}</span>
            </div>
            <div class="entity-field">
              <span class="k">创建时间</span>
              <span class="v">{{ formatDateTime(row.createdAt) }}</span>
            </div>
            <div class="entity-field">
              <span class="k">更新时间</span>
              <span class="v">{{ formatDateTime(row.updatedAt) }}</span>
            </div>
          </div>
          <div class="entity-actions" @click.stop>
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            <el-button
              v-if="canStop(row.status)"
              link
              type="danger"
              :loading="!!row._stopping"
              @click.stop="stopTask(row)"
            >停止</el-button>
          </div>
        </div>
      </div>

      <el-empty v-if="!loading && rows.length === 0" description="暂无任务数据" />

      <div class="pagination-wrap">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next, jumper"
          background
          @current-change="load"
          @size-change="handleSizeChange"
        />
      </div>
    </div>

    <el-drawer v-model="detailVisible" size="720px" :with-header="true" destroy-on-close>
      <template #header>
        <div class="drawer-header">
          <div class="drawer-title">{{ detail?.title || '任务详情' }}</div>
          <StatusTag v-if="detail?.status" :status="detail.status" />
        </div>
      </template>

      <div v-loading="detailLoading" class="drawer-body">
        <template v-if="detail">
          <el-descriptions :column="2" border size="small" class="detail-desc">
            <el-descriptions-item label="任务 ID">
              <span class="mono">{{ detail.id }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="状态">
              <StatusTag :status="detail.status" />
            </el-descriptions-item>
            <el-descriptions-item label="智能体客户端">{{ detail.deviceName || detail.deviceId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="模型">{{ detail.model || '-' }}</el-descriptions-item>
            <el-descriptions-item label="创建时间">{{ formatDateTime(detail.createdAt) }}</el-descriptions-item>
            <el-descriptions-item label="更新时间">{{ formatDateTime(detail.updatedAt) }}</el-descriptions-item>
            <el-descriptions-item label="提示词" :span="2">
              <div class="prompt-block">{{ detail.prompt || '-' }}</div>
            </el-descriptions-item>
          </el-descriptions>

          <div class="section">
            <div class="section-title">消息流</div>
            <div v-if="messages.length === 0" class="empty-block">暂无消息</div>
            <div v-else class="message-list">
              <div v-for="(m, idx) in messages" :key="m.id || idx" class="message-item" :class="m.role">
                <div class="message-meta">
                  <span class="message-role">{{ roleLabel(m.role) }}</span>
                  <span class="message-time">{{ formatDateTime(m.createdAt) }}</span>
                </div>
                <div class="message-content">{{ m.content || '' }}</div>
              </div>
            </div>
          </div>

          <div class="section">
            <div class="section-title">交付物</div>
            <div v-if="artifacts.length === 0" class="empty-block">暂无交付物</div>
            <div v-else class="artifact-list">
              <div v-for="(a, idx) in artifacts" :key="a.id || idx" class="artifact-item">
                <div class="artifact-main">
                  <el-icon class="artifact-icon"><Document /></el-icon>
                  <div class="artifact-info">
                    <div class="artifact-name">{{ a.name || '未命名文件' }}</div>
                    <div class="artifact-meta">
                      <span v-if="a.type">{{ a.type }}</span>
                      <span v-if="a.createdAt">{{ formatDateTime(a.createdAt) }}</span>
                    </div>
                  </div>
                </div>
                <el-tag v-if="a.type" size="small" effect="plain">{{ a.type }}</el-tag>
                <el-button link type="primary" :icon="Download" :loading="downloadingIndex === idx" @click="downloadArtifact(idx, a.name)">下载</el-button>
                <a v-if="a.url" class="artifact-link" :href="a.url" target="_blank" rel="noopener">查看</a>
              </div>
            </div>
          </div>

          <div class="section">
            <div class="section-title">状态时间线</div>
            <div v-if="timeline.length === 0" class="empty-block">暂无时间线记录</div>
            <el-timeline v-else>
              <el-timeline-item
                v-for="(ev, idx) in timeline"
                :key="ev.id || idx"
                :timestamp="formatDateTime(ev.createdAt)"
                :type="timelineType(ev)"
                placement="top"
              >
                <div class="timeline-title">{{ eventLabel(ev) }}</div>
                <div v-if="ev.message" class="timeline-msg">{{ ev.message }}</div>
              </el-timeline-item>
            </el-timeline>
          </div>
        </template>
        <el-empty v-else-if="!detailLoading" description="未找到任务详情" />
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, onMounted, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Download, Search, Refresh, Document } from '@element-plus/icons-vue'
import { tasksApi } from '@/api'
import type { TaskDetail, TaskItem, TaskMessage, TaskArtifact, TaskEvent } from '@/api/types'
import { formatDateTime } from '@/utils/format'
import StatusTag from '@/components/StatusTag.vue'

type Row = TaskItem & { _stopping?: boolean }

const loading = ref(false)
const rows = ref<Row[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)

const filters = reactive({
  keyword: '',
  status: '',
})

function canStop(status: string) {
  const s = String(status || '').trim().toLowerCase().replace(/[\s_-]/g, '')
  return ['running', 'pending', 'waiting', 'waitingapproval'].includes(s)
}

async function load() {
  loading.value = true
  try {
    const res = await tasksApi.list({
      page: page.value,
      size: size.value,
      keyword: filters.keyword.trim() || undefined,
      status: filters.status || undefined,
    })
    rows.value = res.items as Row[]
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function handleSearch() { page.value = 1; load() }
function resetFilters() { filters.keyword = ''; filters.status = ''; handleSearch() }
function handleSizeChange() { page.value = 1; load() }

const downloadingIndex = ref<number | null>(null)

async function downloadArtifact(index: number, fallbackName?: string) {
  if (!detail.value) return
  downloadingIndex.value = index
  try {
    const res = await tasksApi.downloadArtifact(detail.value.id, index)
    const blob = new Blob([res.data])
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    const artifact = (detail.value.artifacts || [])[index]
    a.download = artifact?.name || fallbackName || `artifact-${index}`
    document.body.appendChild(a)
    a.click()
    a.remove()
    setTimeout(() => URL.revokeObjectURL(url), 2000)
    ElMessage.success('交付物已开始下载')
  } finally {
    downloadingIndex.value = null
  }
}

async function stopTask(row: Row) {
  await ElMessageBox.confirm(`确认对任务「${row.title || row.id}」下发停止指令？`, '停止任务', {
    type: 'warning',
    confirmButtonText: '停止',
    cancelButtonText: '取消',
  })
  row._stopping = true
  try {
    await tasksApi.stop(row.id)
    ElMessage.success('停止指令已下发')
    load()
    if (detailVisible.value && detail.value?.id === row.id) {
      openDetail(row)
    }
  } finally {
    row._stopping = false
  }
}

// detail drawer
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<TaskDetail | null>(null)

const messages = computed<TaskMessage[]>(() => detail.value?.messages || [])
const artifacts = computed<TaskArtifact[]>(() => detail.value?.artifacts || [])
const timeline = computed<TaskEvent[]>(() => {
  const d = detail.value
  if (!d) return []
  const list = (d.events && d.events.length > 0 ? d.events : (d.timeline || [])) as TaskEvent[]
  return [...list].sort((a, b) => {
    const ta = a.createdAt ? new Date(a.createdAt).getTime() : 0
    const tb = b.createdAt ? new Date(b.createdAt).getTime() : 0
    return ta - tb
  })
})

function roleLabel(role: string) {
  const map: Record<string, string> = {
    user: '用户',
    assistant: '助手',
    system: '系统',
    tool: '工具',
  }
  return map[role] || role || '消息'
}

function eventLabel(ev: TaskEvent): string {
  const statusMap: Record<string, string> = {
    pending: '任务排队', running: '开始执行', completed: '执行完成',
    failed: '执行失败', cancelled: '已取消', stopped: '已停止', waiting: '等待审批',
  }
  if (ev.status && statusMap[ev.status]) return statusMap[ev.status]
  if (ev.type) {
    const typeMap: Record<string, string> = {
      created: '任务创建', started: '开始执行', message: '新消息',
      artifact: '产出交付物', completed: '执行完成', failed: '执行失败', stopped: '已停止',
    }
    return typeMap[ev.type] || ev.type
  }
  return '事件'
}

function timelineType(ev: TaskEvent): '' | 'primary' | 'success' | 'warning' | 'danger' | 'info' {
  const s = ev.status || ev.type
  if (s === 'completed' || s === 'success') return 'success'
  if (s === 'failed') return 'danger'
  if (s === 'running') return 'primary'
  if (s === 'waiting') return 'warning'
  return 'info'
}

async function openDetail(row: TaskItem) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = await tasksApi.get(row.id)
  } catch {
    // fallback: show basic row info
    detail.value = { ...row } as TaskDetail
  } finally {
    detailLoading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.page-header { margin-bottom: 8px; }
.task-title-link { color: var(--text-primary); font-weight: 500; cursor: pointer; }
.task-title-link:hover { color: var(--brand-primary); }
.drawer-header { display: flex; align-items: center; gap: 12px; padding-right: 20px; }
.drawer-title { font-size: 16px; font-weight: 600; color: var(--text-primary); flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.drawer-body { padding: 0 4px 20px; }
.detail-desc { margin-bottom: 20px; }
.prompt-block { white-space: pre-wrap; word-break: break-word; line-height: 1.7; color: #333; }
.section { margin-top: 24px; }
.section-title { font-size: 14px; font-weight: 600; color: var(--text-primary); margin-bottom: 12px; padding-left: 10px; border-left: 3px solid var(--brand-primary); }
.message-list { display: flex; flex-direction: column; gap: 10px; max-height: 360px; overflow: auto; padding-right: 4px; }
.message-item { border: 1px solid var(--border-default); border-radius: 10px; padding: 12px 14px; background: #fafafa; }
.message-item.user { background: #f2fbf6; border-color: #d7efe2; }
.message-item.assistant { background: #fff; }
.message-meta { display: flex; justify-content: space-between; gap: 12px; margin-bottom: 6px; font-size: 12px; color: var(--text-secondary); }
.message-role { font-weight: 600; color: #555; }
.message-content { white-space: pre-wrap; word-break: break-word; font-size: 13px; line-height: 1.7; color: #333; }
.artifact-list { display: flex; flex-direction: column; gap: 10px; }
.artifact-item { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 12px 14px; border: 1px solid var(--border-default); border-radius: 10px; background: #fafafa; }
.artifact-main { display: flex; align-items: center; gap: 10px; min-width: 0; }
.artifact-icon { font-size: 20px; color: var(--brand-primary); flex-shrink: 0; }
.artifact-name { font-size: 13px; font-weight: 500; color: var(--text-primary); word-break: break-all; }
.artifact-meta { font-size: 12px; color: var(--text-secondary); display: flex; gap: 10px; margin-top: 2px; }
.artifact-link { font-size: 13px; color: var(--brand-primary); flex-shrink: 0; }
.timeline-title { font-size: 13px; color: var(--text-primary); font-weight: 500; }
.timeline-msg { font-size: 12px; color: var(--text-secondary); margin-top: 4px; white-space: pre-wrap; }

.task-card { cursor: pointer; }
.task-card .task-title-link { font-size: 14px; }
</style>
