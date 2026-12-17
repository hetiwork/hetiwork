<template>
  <div class="page page-fill">
    <div class="page-header">
      <div>
        <h1 class="page-title">数据库集成</h1>
        <p class="page-desc">管理数据库连接模板（只读优先），并查看数据库操作审计记录</p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新增模板</el-button>
    </div>

    <div class="page-card list-fill">
      <div class="card-header">
        <div>
          <div class="card-title-plain">数据库连接模板</div>
          <div class="card-sub">模板仅保存连接元信息，密码不在列表中回显</div>
        </div>
        <el-button :icon="Refresh" @click="loadTemplates" :loading="loading">刷新</el-button>
      </div>

      <div class="list-scroll">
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
            <el-tag :type="row.hasPassword ? 'success' : 'info'" size="small" effect="light">
              {{ row.hasPassword ? '已保存密码' : '未保存密码' }}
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
            <el-button link type="success" :icon="View" @click="openPreview(row)">在线预览</el-button>
            <el-button link type="success" :icon="Promotion" @click="openPush(row)">推送模板</el-button>
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" @click="confirmDelete(row)">删除</el-button>
          </div>
        </div>
      </div>

      <el-empty v-if="!loading && rows.length === 0" description="暂无数据库模板" />
      </div>
    </div>

    <div class="page-card audit-card list-fill">
      <div class="card-header">
        <div>
          <div class="card-title-plain">数据库操作审计</div>
          <div class="card-sub">记录通过平台发起的数据库操作行为</div>
        </div>
        <div class="header-actions">
          <el-pagination
            v-model:current-page="auditPage"
            v-model:page-size="auditSize"
            :total="auditTotal"
            :page-sizes="[10, 20, 50]"
            layout="total, sizes, prev, pager, next"
            background
            size="small"
            @current-change="loadAudits"
            @size-change="handleAuditSizeChange"
          />
          <el-button :icon="Refresh" @click="loadAudits" :loading="auditLoading">刷新</el-button>
        </div>
      </div>

      <div class="list-scroll">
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
              <el-input v-model="form.password" type="password" show-password :placeholder="editingId ? '留空表示不修改' : '请输入数据库访问密码'" :disabled="form.dbType === 'sqlite'" />
              <div class="field-hint">密码加密保存并同步给客户端使用；管理后台列表不回显明文。</div>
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

    <el-dialog v-model="pushVisible" title="推送数据库连接模板" width="520px" :close-on-click-modal="false">
      <el-form label-width="96px" size="small">
        <el-form-item label="模板">
          <span class="push-target">{{ pushRow?.name }} · {{ pushRow ? formatConn(pushRow) : '' }}</span>
        </el-form-item>
        <el-form-item label="目标用户">
          <el-input
            v-model="pushPhones"
            type="textarea"
            :rows="3"
            placeholder="填写手机号，多个用逗号分隔；留空表示推送给全部启用用户"
          />
          <div class="field-hint">仅推送连接模板元信息（不含密码），用户需在客户端手动填入密码。</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pushVisible = false">取消</el-button>
        <el-button type="primary" :loading="pushing" :icon="Promotion" @click="runPush">确认推送</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="previewVisible" title="数据库模板在线预览" width="760px" :close-on-click-modal="false">
      <el-form label-width="96px" size="small">
        <el-form-item label="连接模板">
          <span class="push-target">{{ previewRow?.name }} · {{ previewRow ? formatConn(previewRow) : '' }}</span>
        </el-form-item>
        <el-form-item label="数据库密码">
          <el-input v-model="previewPassword" type="password" show-password placeholder="留空使用已保存密码；临时输入仅本次使用，不保存" />
        </el-form-item>
        <el-form-item label="只读 SQL">
          <el-input v-model="previewSql" type="textarea" :rows="2" class="mono-input" placeholder="留空点击“读取表列表”；或输入 SELECT ... LIMIT 50" />
        </el-form-item>
      </el-form>
      <div class="preview-actions">
        <el-button size="small" :loading="previewLoading" @click="runPreview('')">读取表列表</el-button>
        <el-button size="small" type="primary" :loading="previewLoading" @click="runPreview(previewSql)">执行只读查询</el-button>
        <span v-if="previewResult?.success" class="preview-meta">耗时 {{ previewResult.elapsedMs }} ms{{ previewResult.message ? ' · ' + previewResult.message : '' }}</span>
      </div>
      <div v-if="previewResult && !previewResult.success" class="preview-error">{{ previewResult.error || '预览失败' }}</div>
      <div v-if="previewResult?.tables?.length" class="preview-tables">
        <span class="muted">表（点击填入查询）：</span>
        <el-tag
          v-for="t in previewResult.tables"
          :key="t.schema + '.' + t.name"
          size="small"
          class="table-tag"
          @click="previewSql = 'SELECT * FROM ' + t.schema + '.' + t.name + ' LIMIT 50'"
        >{{ t.schema }}.{{ t.name }}</el-tag>
      </div>
      <el-table v-if="previewResult?.columns?.length" :data="previewRows" size="small" border max-height="260" style="width: 100%; margin-top: 8px">
        <el-table-column v-for="c in previewResult.columns" :key="c" :prop="c" :label="c" min-width="120" show-overflow-tooltip />
      </el-table>
      <div v-if="previewResult?.columns?.length" class="preview-meta">返回 {{ previewResult.rowCount }} 行（最多预览 100 行）</div>
      <template #footer>
        <el-button @click="previewVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Refresh, Promotion, View } from '@element-plus/icons-vue'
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

const pushVisible = ref(false)
const pushing = ref(false)
const pushRow = ref<DbTemplate | null>(null)
const pushPhones = ref('')

function openPush(row: DbTemplate) {
  pushRow.value = row
  pushPhones.value = ''
  pushVisible.value = true
}

async function runPush() {
  if (!pushRow.value?.id) return
  pushing.value = true
  try {
    const res = await dbTemplatesApi.push(pushRow.value.id, pushPhones.value.trim())
    ElMessage.success(res?.message || '推送成功')
    pushVisible.value = false
  } finally {
    pushing.value = false
  }
}

const previewVisible = ref(false)
const previewLoading = ref(false)
const previewRow = ref<DbTemplate | null>(null)
const previewPassword = ref('')
const previewSql = ref('')
const previewResult = ref<{
  success: boolean
  columns?: string[]
  rows?: (string | null)[][]
  tables?: { schema: string; name: string }[]
  rowCount?: number
  elapsedMs?: number
  message?: string
  error?: string
} | null>(null)

const previewRows = computed<Record<string, string | null>[]>(() => {
  const cols = previewResult.value?.columns || []
  const rows = previewResult.value?.rows || []
  return rows.map((r) => {
    const o: Record<string, string | null> = {}
    cols.forEach((c, i) => { o[c] = r[i] })
    return o
  })
})

function openPreview(row: DbTemplate) {
  previewRow.value = row
  previewPassword.value = ''
  previewSql.value = ''
  previewResult.value = null
  previewVisible.value = true
}

async function runPreview(sql: string) {
  if (!previewRow.value?.id) return
  previewLoading.value = true
  try {
    previewResult.value = await dbTemplatesApi.preview(previewRow.value.id, previewPassword.value, sql.trim())
    if (previewResult.value?.success) ElMessage.success('查询成功')
  } catch {
    previewResult.value = { success: false, error: '预览请求失败' }
  } finally {
    previewLoading.value = false
  }
}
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

.push-target { font-size: 13px; color: #333; font-weight: 500; word-break: break-all; }

.preview-actions { display: flex; align-items: center; gap: 8px; margin: 2px 0 8px 96px; }
.preview-meta { font-size: 12px; color: #888; }
.preview-error { margin: 4px 0; padding: 8px 10px; border-radius: 6px; background: rgba(250,81,81,0.08); color: #d93f3f; font-size: 12px; }
.preview-tables { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; margin-top: 4px; }
.preview-tables .table-tag { cursor: pointer; }
</style>
