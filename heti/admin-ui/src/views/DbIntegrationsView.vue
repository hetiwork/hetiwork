<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">数据库集成</h1>
        <p class="page-desc">管理数据库连接模板（只读优先），并查看数据库操作审计记录</p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新增模板</el-button>
    </div>

    <div class="page-card">
      <div class="card-header">
        <div>
          <div class="card-title-plain">数据库连接模板</div>
          <div class="card-sub">模板仅保存连接元信息，密码不在列表中回显</div>
        </div>
        <el-button :icon="Refresh" @click="loadTemplates" :loading="loading">刷新</el-button>
      </div>

      <div v-loading="loading" class="entity-grid">
        <div v-for="row in rows" :key="row.id" class="entity-card">
          <div class="entity-head">
            <div>
              <div class="entity-title">{{ row.name || '未命名模板' }}</div>
              <div class="entity-sub mono">{{ formatConn(row) }}</div>
            </div>
            <el-tag size="small" effect="plain">{{ dbTypeLabel(row.dbType) }}</el-tag>
          </div>
          <div class="entity-tags">
            <el-tag :type="row.readOnly ? 'success' : 'warning'" size="small" effect="light">
              {{ row.readOnly ? '只读' : '可写' }}
            </el-tag>
            <el-tag :type="row.enabled ? 'success' : 'info'" size="small" effect="light">
              {{ row.enabled ? '启用' : '停用' }}
            </el-tag>
          </div>
          <div class="entity-fields">
            <div class="entity-field">
              <span class="k">用户名</span>
              <span class="v">{{ row.username || '-' }}</span>
            </div>
            <div class="entity-field">
              <span class="k">备注</span>
              <span class="v">{{ row.note || '-' }}</span>
            </div>
            <div class="entity-field full">
              <span class="k">连接信息</span>
              <span class="v mono muted wrap">{{ formatConn(row) }}</span>
            </div>
          </div>
          <div class="entity-actions">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" @click="confirmDelete(row)">删除</el-button>
          </div>
        </div>
      </div>

      <el-empty v-if="!loading && rows.length === 0" description="暂无数据库模板" />
    </div>

    <div class="page-card audit-card">
      <div class="card-header">
        <div>
          <div class="card-title-plain">数据库操作审计</div>
          <div class="card-sub">记录通过平台发起的数据库操作行为</div>
        </div>
        <div class="header-actions">
          <span class="muted">共 {{ auditTotal }} 条</span>
          <el-button :icon="Refresh" @click="loadAudits" :loading="auditLoading">刷新</el-button>
        </div>
      </div>

      <div v-loading="auditLoading" class="entity-grid entity-grid-wide">
        <div v-for="row in auditRows" :key="row.id" class="entity-card">
          <div class="entity-head">
            <div>
              <div class="entity-title">{{ row.templateName || row.templateId || '数据库操作' }}</div>
              <div class="entity-sub">{{ formatDateTime(row.createdAt) }}</div>
            </div>
            <StatusTag v-if="row.result" :status="row.result" />
            <span v-else class="muted">-</span>
          </div>
          <div class="entity-tags">
            <el-tag size="small" effect="plain" type="info">{{ row.action || '-' }}</el-tag>
            <el-tag size="small" effect="plain" type="info">操作人：{{ row.operator || '-' }}</el-tag>
          </div>
          <div class="entity-field full">
            <span class="k">SQL 摘要</span>
            <span class="v mono muted wrap">{{ row.sqlSummary || '-' }}</span>
          </div>
        </div>
      </div>

      <el-empty v-if="!auditLoading && auditRows.length === 0" description="暂无审计记录" />

      <div class="pagination-wrap">
        <el-pagination
          v-model:current-page="auditPage"
          v-model:page-size="auditSize"
          :total="auditTotal"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next, jumper"
          background
          @current-change="loadAudits"
          @size-change="handleAuditSizeChange"
        />
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑数据库模板' : '新增数据库模板'" width="620px" :close-on-click-modal="false">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="例如：生产只读库" maxlength="60" show-word-limit />
        </el-form-item>
        <el-form-item label="数据库类型" prop="dbType">
          <el-select v-model="form.dbType" style="width: 100%">
            <el-option label="PostgreSQL" value="postgresql" />
            <el-option label="MySQL" value="mysql" />
            <el-option label="SQL Server" value="sqlserver" />
            <el-option label="Oracle" value="oracle" />
            <el-option label="SQLite" value="sqlite" />
          </el-select>
        </el-form-item>
        <el-row :gutter="12">
          <el-col :span="14">
            <el-form-item label="主机" prop="host">
              <el-input v-model="form.host" placeholder="127.0.0.1" :disabled="form.dbType === 'sqlite'" />
            </el-form-item>
          </el-col>
          <el-col :span="10">
            <el-form-item label="端口" prop="port">
              <el-input-number v-model="form.port" :min="1" :max="65535" :controls="false" style="width: 100%" :disabled="form.dbType === 'sqlite'" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="数据库名" prop="databaseName">
          <el-input v-model="form.databaseName" :placeholder="form.dbType === 'sqlite' ? '文件路径 / 数据库名' : '数据库名称'" />
        </el-form-item>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="用户名" prop="username">
              <el-input v-model="form.username" placeholder="用户名" :disabled="form.dbType === 'sqlite'" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="密码" prop="password">
              <el-input v-model="form.password" type="password" show-password :placeholder="editingId ? '留空表示不修改' : '请输入密码'" :disabled="form.dbType === 'sqlite'" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="只读模式">
          <el-switch v-model="form.readOnly" active-text="只读（推荐）" inactive-text="可写" />
          <div class="field-hint warn" v-if="!form.readOnly">关闭只读将允许写入操作，请确认风险与权限控制。</div>
        </el-form-item>
        <el-form-item label="启用状态">
          <el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.note" type="textarea" :rows="2" maxlength="200" show-word-limit placeholder="用途说明（可选）" />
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
import { reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { dbTemplatesApi } from '@/api'
import type { DbAudit, DbTemplate } from '@/api/types'
import { formatDateTime } from '@/utils/format'
import StatusTag from '@/components/StatusTag.vue'

const loading = ref(false)
const saving = ref(false)
const rows = ref<DbTemplate[]>([])

function dbTypeLabel(v: string) {
  const map: Record<string, string> = {
    postgresql: 'PostgreSQL',
    mysql: 'MySQL',
    sqlserver: 'SQL Server',
    oracle: 'Oracle',
    sqlite: 'SQLite',
  }
  return map[v] || v || '-'
}

function formatConn(row: DbTemplate) {
  if (row.dbType === 'sqlite') return row.databaseName || '-'
  const host = row.host || '-'
  const port = row.port ? `:${row.port}` : ''
  const db = row.databaseName ? `/${row.databaseName}` : ''
  return `${host}${port}${db}`
}

async function loadTemplates() {
  loading.value = true
  try {
    rows.value = await dbTemplatesApi.list()
  } finally {
    loading.value = false
  }
}

// audits
const auditLoading = ref(false)
const auditRows = ref<DbAudit[]>([])
const auditTotal = ref(0)
const auditPage = ref(1)
const auditSize = ref(20)

async function loadAudits() {
  auditLoading.value = true
  try {
    const res = await dbTemplatesApi.audits({ page: auditPage.value, size: auditSize.value })
    auditRows.value = res.items
    auditTotal.value = res.total
  } finally {
    auditLoading.value = false
  }
}

function handleAuditSizeChange() {
  auditPage.value = 1
  loadAudits()
}

// dialog
const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const formRef = ref<FormInstance>()
const form = reactive<DbTemplate>({
  name: '',
  dbType: 'postgresql',
  host: '',
  port: 5432,
  databaseName: '',
  username: '',
  password: '',
  readOnly: true,
  enabled: true,
  note: '',
})

const defaultPort: Record<string, number> = {
  postgresql: 5432,
  mysql: 3306,
  sqlserver: 1433,
  oracle: 1521,
  sqlite: 0,
}

const rules: FormRules = {
  name: [{ required: true, message: '请输入名称', trigger: 'blur' }],
  dbType: [{ required: true, message: '请选择数据库类型', trigger: 'change' }],
  host: [
    {
      validator: (_r, v, cb) => {
        if (form.dbType === 'sqlite') return cb()
        if (!String(v || '').trim()) return cb(new Error('请输入主机地址'))
        cb()
      },
      trigger: 'blur',
    },
  ],
  port: [
    {
      validator: (_r, v, cb) => {
        if (form.dbType === 'sqlite') return cb()
        if (!v || Number(v) < 1) return cb(new Error('请输入端口'))
        cb()
      },
      trigger: 'blur',
    },
  ],
  databaseName: [{ required: true, message: '请输入数据库名', trigger: 'blur' }],
  username: [
    {
      validator: (_r, v, cb) => {
        if (form.dbType === 'sqlite') return cb()
        if (!String(v || '').trim()) return cb(new Error('请输入用户名'))
        cb()
      },
      trigger: 'blur',
    },
  ],
}

function onDbTypeChange() {
  const p = defaultPort[form.dbType]
  if (p !== undefined) form.port = p
}

function openCreate() {
  editingId.value = null
  form.name = ''
  form.dbType = 'postgresql'
  form.host = ''
  form.port = 5432
  form.databaseName = ''
  form.username = ''
  form.password = ''
  form.readOnly = true
  form.enabled = true
  form.note = ''
  dialogVisible.value = true
}

function openEdit(row: DbTemplate) {
  editingId.value = row.id || null
  form.name = row.name
  form.dbType = row.dbType
  form.host = row.host || ''
  form.port = row.port || defaultPort[row.dbType] || 5432
  form.databaseName = row.databaseName || ''
  form.username = row.username || ''
  form.password = '' // never echo password
  form.readOnly = row.readOnly !== false
  form.enabled = row.enabled !== false
  form.note = row.note || ''
  dialogVisible.value = true
}

async function save() {
  if (!formRef.value) return
  await formRef.value.validate()
  saving.value = true
  try {
    const payload: DbTemplate = {
      name: form.name.trim(),
      dbType: form.dbType,
      host: form.dbType === 'sqlite' ? '' : form.host.trim(),
      port: form.dbType === 'sqlite' ? 0 : Number(form.port),
      databaseName: form.databaseName.trim(),
      username: form.dbType === 'sqlite' ? '' : form.username.trim(),
      readOnly: form.readOnly,
      enabled: form.enabled,
      note: form.note?.trim() || '',
    }
    // only send password when user typed one
    if (form.password && form.password.trim()) {
      payload.password = form.password
    }
    if (editingId.value) {
      await dbTemplatesApi.update(editingId.value, payload)
      ElMessage.success('已更新')
    } else {
      await dbTemplatesApi.create(payload)
      ElMessage.success('已创建')
    }
    dialogVisible.value = false
    loadTemplates()
  } finally {
    saving.value = false
  }
}

async function confirmDelete(row: DbTemplate) {
  await ElMessageBox.confirm(`确认删除数据库模板「${row.name}」？`, '删除确认', {
    type: 'warning',
    confirmButtonText: '删除',
    cancelButtonText: '取消',
  })
  if (!row.id) return
  await dbTemplatesApi.remove(row.id)
  ElMessage.success('已删除')
  loadTemplates()
}

onMounted(() => {
  loadTemplates()
  loadAudits()
})
</script>

<style scoped>
.page-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; }
.card-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; flex-wrap: wrap; }
.card-title-plain { font-size: 15px; font-weight: 600; color: var(--text-primary); }
.card-sub { font-size: 12px; color: var(--text-secondary); margin-top: 4px; }
.header-actions { display: flex; align-items: center; gap: 12px; }
.audit-card { margin-top: 16px; }
.field-hint { font-size: 12px; color: var(--text-secondary); line-height: 1.6; margin-top: 4px; }
.field-hint.warn { color: #d97706; }
</style>
