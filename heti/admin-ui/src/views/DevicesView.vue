<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">智能体客户端</h1>
        <p class="page-desc">管理已注册的桌面智能体客户端，支持改名、启停与删除</p>
      </div>
    </div>

    <div class="page-card">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input
            v-model="filters.keyword"
            placeholder="搜索智能体客户端名称 / 用户"
            clearable
            style="width: 240px"
            :prefix-icon="Search"
            @clear="handleSearch"
            @keyup.enter="handleSearch"
          />
          <el-select v-model="filters.status" placeholder="在线状态" clearable style="width: 140px" @change="handleSearch">
            <el-option label="在线" value="online" />
            <el-option label="离线" value="offline" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="Refresh" @click="resetFilters">重置</el-button>
        </div>
        <div class="toolbar-right">
          <span class="muted">共 {{ total }} 条</span>
        </div>
      </div>

      <div v-loading="loading" class="entity-grid">
        <div v-for="row in rows" :key="row.id" class="entity-card">
          <div class="entity-head">
            <div>
              <div class="entity-title">{{ row.name || '未命名智能体客户端' }}</div>
              <div class="entity-sub mono">{{ row.deviceId || row.id }}</div>
            </div>
            <span class="online-badge" :class="isOnline(row) ? 'online' : 'offline'">
              <span class="status-dot" :class="isOnline(row) ? 'online' : 'offline'"></span>
              {{ isOnline(row) ? '在线' : '离线' }}
            </span>
          </div>
          <div class="entity-tags">
            <el-tag size="small" effect="plain" type="info">{{ platformLabel(row.platform) }}</el-tag>
            <el-tag size="small" effect="plain" type="info">v{{ row.appVersion || '-' }}</el-tag>
            <el-tag :type="row.enabled !== false ? 'success' : 'info'" size="small" effect="light">
              {{ row.enabled !== false ? '已启用' : '已停用' }}
            </el-tag>
          </div>
          <div class="entity-fields">
            <div class="entity-field">
              <span class="k">所属用户</span>
              <span class="v">{{ row.userNickname || row.userPhone || '-' }}</span>
            </div>
            <div class="entity-field">
              <span class="k">最后在线</span>
              <span class="v">{{ formatDateTime(row.lastOnlineAt) }}</span>
            </div>
            <div class="entity-field">
              <span class="k">注册时间</span>
              <span class="v">{{ formatDateTime(row.createdAt) }}</span>
            </div>
            <div class="entity-field">
              <span class="k">客户端 ID</span>
              <span class="v mono">{{ row.id || '-' }}</span>
            </div>
          </div>
          <div class="entity-actions">
            <div class="left">
              <span class="muted">启用</span>
              <el-switch
                :model-value="row.enabled !== false"
                :loading="!!row._toggling"
                @change="(val: boolean) => toggleEnabled(row, val)"
              />
            </div>
            <el-button link type="primary" @click="openEdit(row)">改名</el-button>
            <el-button link type="danger" @click="confirmDelete(row)">删除</el-button>
          </div>
        </div>
      </div>

      <el-empty v-if="!loading && rows.length === 0" description="暂无智能体客户端数据" />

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

    <el-dialog v-model="editVisible" title="修改客户端名称" width="440px" :close-on-click-modal="false">
      <el-form ref="editFormRef" :model="editForm" :rules="editRules" label-width="80px">
        <el-form-item label="客户端名称" prop="name">
          <el-input v-model="editForm.name" maxlength="50" show-word-limit placeholder="请输入智能体客户端名称" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Search, Refresh } from '@element-plus/icons-vue'
import { devicesApi } from '@/api'
import type { DeviceItem } from '@/api/types'
import { formatDateTime } from '@/utils/format'

type Row = DeviceItem & { _toggling?: boolean }

const loading = ref(false)
const saving = ref(false)
const rows = ref<Row[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)

const filters = reactive({
  keyword: '',
  status: '' as '' | 'online' | 'offline',
})

function isOnline(row: DeviceItem): boolean {
  if (typeof row.online === 'boolean') return row.online
  return row.status === 'online'
}

function platformLabel(p?: string): string {
  const map: Record<string, string> = {
    windows: 'Windows',
    macos: 'macOS',
    linux: 'Linux',
    kylin: '银河麒麟',
    android: 'Android',
    ios: 'iOS',
  }
  if (!p) return '-'
  return map[p.toLowerCase()] || p
}

async function load() {
  loading.value = true
  try {
    const res = await devicesApi.list({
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

function handleSearch() {
  page.value = 1
  load()
}

function resetFilters() {
  filters.keyword = ''
  filters.status = ''
  handleSearch()
}

function handleSizeChange() {
  page.value = 1
  load()
}

const editVisible = ref(false)
const editFormRef = ref<FormInstance>()
const editForm = reactive({ id: '', name: '' })
const editRules: FormRules = {
  name: [{ required: true, message: '请输入客户端名称', trigger: 'blur' }],
}

function openEdit(row: DeviceItem) {
  editForm.id = row.id
  editForm.name = row.name || ''
  editVisible.value = true
}

async function saveEdit() {
  if (!editFormRef.value) return
  await editFormRef.value.validate()
  saving.value = true
  try {
    await devicesApi.update(editForm.id, { name: editForm.name.trim() })
    ElMessage.success('名称已更新')
    editVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function toggleEnabled(row: Row, val: boolean) {
  const prev = row.enabled
  row._toggling = true
  row.enabled = val
  try {
    await devicesApi.update(row.id, { enabled: val })
    ElMessage.success(val ? '已启用' : '已停用')
  } catch {
    row.enabled = prev
  } finally {
    row._toggling = false
  }
}

async function confirmDelete(row: DeviceItem) {
  await ElMessageBox.confirm(
    `确认删除智能体客户端「${row.name || row.id}」？删除后该客户端需要重新注册。`,
    '删除智能体客户端',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消', confirmButtonClass: 'el-button--danger' },
  )
  await devicesApi.remove(row.id)
  ElMessage.success('已删除')
  if (rows.value.length === 1 && page.value > 1) page.value -= 1
  load()
}

onMounted(load)
</script>

<style scoped>
.page-header { margin-bottom: 8px; }
.name-cell { display: flex; flex-direction: column; gap: 2px; }
.name-main { font-weight: 500; color: var(--text-primary); }
.name-id { color: #aaa; font-size: 11px; }

.online-badge {
  display: inline-flex;
  align-items: center;
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 999px;
  white-space: nowrap;
}
.online-badge.online {
  color: #059b4d;
  background: rgba(7, 193, 96, 0.1);
}
.online-badge.offline {
  color: #888;
  background: rgba(0, 0, 0, 0.05);
}
</style>
