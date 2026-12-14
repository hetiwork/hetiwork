<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">API 集成</h1>
        <p class="page-desc">管理外部 API 连接器，供智能体调用外部系统能力</p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新增连接器</el-button>
    </div>

    <div class="page-card">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input v-model="keyword" placeholder="搜索名称 / 地址" clearable style="width: 260px" :prefix-icon="Search" />
        </div>
        <div class="toolbar-right">
          <el-button :icon="Refresh" @click="load" :loading="loading">刷新</el-button>
        </div>
      </div>

      <div v-loading="loading" class="entity-grid">
        <div v-for="row in filteredRows" :key="row.id" class="entity-card">
          <div class="entity-head">
            <div>
              <div class="entity-title">{{ row.name || '未命名连接器' }}</div>
              <div class="entity-sub mono">{{ row.baseUrl || '-' }}</div>
            </div>
            <el-tag :type="row.enabled ? 'success' : 'info'" size="small" effect="light">
              {{ row.enabled ? '启用' : '停用' }}
            </el-tag>
          </div>
          <div class="entity-tags">
            <el-tag size="small" effect="plain" type="info">认证方式：{{ authTypeLabel(row.authType) }}</el-tag>
            <el-tag size="small" effect="plain" type="info">端点 {{ endpointCount(row.endpoints) }} 个</el-tag>
          </div>
          <div class="entity-fields">
            <div class="entity-field full">
              <span class="k">Base URL</span>
              <span class="v mono muted wrap">{{ row.baseUrl || '-' }}</span>
            </div>
          </div>
          <div class="entity-actions">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" @click="confirmDelete(row)">删除</el-button>
          </div>
        </div>
      </div>

      <el-empty v-if="!loading && filteredRows.length === 0" description="暂无 API 连接器" />
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑 API 连接器' : '新增 API 连接器'" width="640px" :close-on-click-modal="false">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="例如：内部工单系统" maxlength="60" show-word-limit />
        </el-form-item>
        <el-form-item label="Base URL" prop="baseUrl">
          <el-input v-model="form.baseUrl" placeholder="https://api.example.com" />
        </el-form-item>
        <el-form-item label="认证方式" prop="authType">
          <el-select v-model="form.authType" style="width: 100%">
            <el-option label="无认证 (none)" value="none" />
            <el-option label="Bearer Token" value="bearer" />
            <el-option label="API Key" value="apiKey" />
            <el-option label="Basic Auth" value="basic" />
            <el-option label="OAuth2" value="oauth2" />
          </el-select>
        </el-form-item>
        <el-form-item label="认证配置" prop="authConfig">
          <el-input
            v-model="form.authConfig"
            type="textarea"
            :rows="3"
            :placeholder="authConfigPlaceholder"
          />
          <div class="field-hint">
            按认证方式填写 JSON 或文本配置。读取时后端会脱敏显示；留空表示不修改已有配置。
          </div>
        </el-form-item>
        <el-form-item label="Endpoints" prop="endpoints">
          <el-input
            v-model="form.endpoints"
            type="textarea"
            :rows="6"
            placeholder='JSON 数组，例如：["GET /users", "POST /orders"]'
            class="mono-input"
          />
          <div class="field-hint">使用 JSON 字符串数组格式，便于后端按契约存储。</div>
        </el-form-item>
        <el-form-item label="启用状态">
          <el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { apiConnectorsApi } from '@/api'
import type { ApiConnector } from '@/api/types'

const loading = ref(false)
const saving = ref(false)
const rows = ref<ApiConnector[]>([])
const keyword = ref('')

const filteredRows = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  if (!k) return rows.value
  return rows.value.filter((r) =>
    [r.name, r.baseUrl, r.authType].some((x) => String(x || '').toLowerCase().includes(k)),
  )
})

function authTypeLabel(v: string) {
  const map: Record<string, string> = { none: '无认证', bearer: 'Bearer', apiKey: 'API Key', basic: 'Basic', oauth2: 'OAuth2' }
  return map[v] || v || '-'
}

function endpointCount(endpoints: string | undefined): number {
  if (!endpoints) return 0
  try {
    const parsed = JSON.parse(endpoints)
    return Array.isArray(parsed) ? parsed.length : 0
  } catch {
    return endpoints.trim() ? 1 : 0
  }
}

async function load() {
  loading.value = true
  try {
    rows.value = await apiConnectorsApi.list()
  } finally {
    loading.value = false
  }
}

const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const formRef = ref<FormInstance>()
const form = reactive<ApiConnector>({
  name: '',
  baseUrl: '',
  authType: 'none',
  authConfig: '',
  endpoints: '[]',
  enabled: true,
})

const authConfigPlaceholder = computed(() => {
  switch (form.authType) {
    case 'bearer': return '例如：{"token":"your-token"} 或直接填写 token（留空不修改）'
    case 'apiKey': return '例如：{"header":"X-API-Key","value":"xxx"}'
    case 'basic': return '例如：{"username":"u","password":"p"}'
    case 'oauth2': return '例如：{"tokenUrl":"...","clientId":"...","clientSecret":"..."}'
    default: return 'none 模式无需填写'
  }
})

function isMasked(v: string | undefined) {
  return !!v && v.includes('*')
}

function validateEndpoints(_r: any, v: string, cb: (err?: Error) => void) {
  const raw = (v || '').trim()
  if (!raw) return cb() // allow empty
  try {
    const parsed = JSON.parse(raw)
    if (!Array.isArray(parsed)) return cb(new Error('endpoints 必须是 JSON 数组'))
    const bad = parsed.find((x) => typeof x !== 'string')
    if (bad !== undefined) return cb(new Error('endpoints 数组元素必须是字符串'))
    cb()
  } catch {
    cb(new Error('endpoints 不是合法的 JSON'))
  }
}

const rules: FormRules = {
  name: [{ required: true, message: '请输入名称', trigger: 'blur' }],
  baseUrl: [
    { required: true, message: '请输入 Base URL', trigger: 'blur' },
    {
      validator: (_r, v, cb) => {
        try { new URL(v); cb() } catch { cb(new Error('请输入合法的 URL')) }
      },
      trigger: 'blur',
    },
  ],
  authType: [{ required: true, message: '请选择认证方式', trigger: 'change' }],
  endpoints: [{ validator: validateEndpoints, trigger: 'blur' }],
}

function normalizeEndpoints(raw: string | undefined): string {
  const t = (raw || '').trim()
  if (!t) return '[]'
  try {
    const parsed = JSON.parse(t)
    if (Array.isArray(parsed)) return JSON.stringify(parsed, null, 2)
  } catch { /* ignore */ }
  return t
}

function openCreate() {
  editingId.value = null
  form.name = ''
  form.baseUrl = ''
  form.authType = 'none'
  form.authConfig = ''
  form.endpoints = '[]'
  form.enabled = true
  dialogVisible.value = true
}

function openEdit(row: ApiConnector) {
  editingId.value = row.id || null
  form.name = row.name
  form.baseUrl = row.baseUrl || ''
  form.authType = row.authType || 'none'
  form.authConfig = row.authConfig || ''
  form.endpoints = normalizeEndpoints(row.endpoints)
  form.enabled = row.enabled !== false
  dialogVisible.value = true
}

async function save() {
  if (!formRef.value) return
  await formRef.value.validate()
  // normalize endpoints to compact JSON
  let endpoints = (form.endpoints || '').trim() || '[]'
  try { endpoints = JSON.stringify(JSON.parse(endpoints)) } catch { /* keep as-is; validator should catch */ }

  saving.value = true
  try {
    const payload: ApiConnector = {
      name: form.name.trim(),
      baseUrl: form.baseUrl.trim(),
      authType: form.authType,
      endpoints,
      enabled: form.enabled,
    }
    if (form.authConfig && !isMasked(form.authConfig)) {
      payload.authConfig = form.authConfig
    }
    if (editingId.value) {
      await apiConnectorsApi.update(editingId.value, payload)
      ElMessage.success('已更新')
    } else {
      if (form.authConfig) payload.authConfig = form.authConfig
      await apiConnectorsApi.create(payload)
      ElMessage.success('已创建')
    }
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function confirmDelete(row: ApiConnector) {
  await ElMessageBox.confirm(`确认删除 API 连接器「${row.name}」？`, '删除确认', {
    type: 'warning',
    confirmButtonText: '删除',
    cancelButtonText: '取消',
  })
  if (!row.id) return
  await apiConnectorsApi.remove(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>

<style scoped>
.page-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; }
.field-hint { font-size: 12px; color: var(--text-secondary); line-height: 1.6; margin-top: 4px; }
.mono-input :deep(textarea) { font-family: var(--font-mono); font-size: 12px; line-height: 1.6; }
</style>
