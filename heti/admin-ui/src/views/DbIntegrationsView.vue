<template>


    <el-dialog v-model="semanticVisible" title="数据库语义目录" width="760px" :close-on-click-modal="false">
      <div class="field-hint">
        为表/视图、字段、主外键关系补充语义描述，客户端 AI 会优先依据该目录选表与写查询；可在 customSql 数组中维护自定义 SQL 资源，例如
        {"tables":[...],"customSql":[{"name":"客户欠款汇总","sql":"SELECT ...","description":"说明","fields":[{"name":"customer_name","type":"varchar","description":"客户名称"}]}]}。
        可先“自动生成草稿”（支持 PostgreSQL / MySQL），再人工补充描述；已保存数据库密码时，模型本体资源中心会自动遍历真实表与视图。
      </div>
      <div class="semantic-actions">
        <span class="muted">{{ semanticRow?.name }} · {{ semanticRow ? formatConn(semanticRow) : '' }}</span>
        <el-button size="small" :loading="semanticLoading" @click="generateSemantic">自动生成草稿</el-button>
      </div>
      <el-input v-model="semanticText" type="textarea" :rows="16" class="mono-input" placeholder='{"tables":[{"name":"customer","description":"客户主数据","fields":[...],"relations":[...]}]}' />
      <template #footer>
        <el-button @click="semanticVisible = false">取消</el-button>
        <el-button type="primary" :loading="semanticSaving" @click="saveSemantic">保存语义目录</el-button>
      </template>
    </el-dialog>
  <div class="page page-fill">
    <div class="page-header">
      <div>
        <h1 class="page-title">数据库集成资源</h1>
        <p class="page-desc">管理数据库连接模板（只读优先）与语义目录；模型本体资源中心会自动遍历已保存密码的数据库表/视图</p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新增模板</el-button>
    </div>

    <div class="page-card list-fill">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input
            v-model="keyword"
            placeholder="搜索名称 / 主机 / 数据库"
            clearable
            style="width: 240px"
            :prefix-icon="Search"
          />
          <el-select
            v-model="orgFilter"
            clearable
            filterable
            placeholder="按所属组织筛选"
            style="width: 200px"
            @change="loadTemplates"
          >
            <el-option label="公共资源" value="none" />
            <el-option v-for="o in orgOptions" :key="o.id" :label="o.label" :value="o.id" />
          </el-select>
        </div>
        <div class="toolbar-right">
          <el-button :icon="Refresh" @click="loadTemplates" :loading="loading">刷新</el-button>
        </div>
      </div>

      <div class="list-scroll">
      <div v-loading="loading" class="entity-grid">
        <div v-for="row in filteredRows" :key="row.id" class="entity-card">
          <div class="entity-head">
            <div>
              <div class="entity-title">{{ row.name || '未命名模板' }}</div>
              <div class="entity-sub mono">{{ formatConn(row) }}</div>
            </div>
            <el-tag size="small" effect="plain">{{ dbTypeLabel(row.dbType) }}</el-tag>
          </div>
          <div class="entity-tags">
            <el-tag size="small" effect="plain" :type="row.orgId ? 'success' : 'info'">所属组织：{{ orgDisplayName(row.orgName) }}</el-tag>
            <el-tag :type="row.readOnly ? 'success' : 'warning'" size="small" effect="light">
              {{ row.readOnly ? '只读' : '可写' }}
            </el-tag>
            <el-tag :type="row.enabled ? 'success' : 'info'" size="small" effect="light">
              {{ row.enabled ? '启用' : '停用' }}
            </el-tag>
            <el-tag :type="row.hasPassword ? 'success' : 'info'" size="small" effect="light">
              {{ row.hasPassword ? '已保存密码' : '未保存密码' }}
            </el-tag>
            <el-tag :type="row.semanticJson ? 'success' : 'info'" size="small" effect="light">
              {{ row.semanticJson ? '已配置语义目录' : '未配置语义' }}
            </el-tag>
          </div>
          <div class="entity-fields">
            <div class="entity-field">
              <span class="k">用户名</span>
              <span class="v">{{ row.username || '-' }}</span>
            </div>
            <div class="entity-field">
              <span class="k">用途</span>
              <span class="v">{{ row.description || row.note || '-' }}</span>
            </div>
            <div class="entity-field full">
              <span class="k">连接信息</span>
              <span class="v mono muted wrap">{{ formatConn(row) }}</span>
            </div>
          </div>
          <div class="entity-actions">
            <el-button link type="success" :icon="View" @click="openPreview(row)">在线预览</el-button>
            <template v-if="canMaintain(row)">
              <el-button link type="success" :icon="Promotion" @click="openPush(row)">推送模板</el-button>
              <el-button link type="warning" @click="openSemantic(row)">语义目录</el-button>
              <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
              <el-button link type="danger" @click="confirmDelete(row)">删除</el-button>
            </template>
            <el-tooltip v-else content="公共资源与非管辖组织资源仅可查看（维护需超级管理员或对应组织管理员）" placement="top">
              <span class="muted readonly-hint">只读</span>
            </el-tooltip>
          </div>
        </div>
      </div>

      <el-empty v-if="!loading && filteredRows.length === 0" description="暂无数据库模板" />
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
        <el-form-item label="所属组织" prop="orgId">
          <el-tree-select
            v-model="form.orgId"
            :data="orgTree"
            :props="ORG_TREE_PROPS"
            node-key="id"
            check-strictly
            clearable
            placeholder="不选择表示公共资源（客户端全站可用）"
            style="width: 100%"
          />
          <div class="field-hint">
            {{ auth.isSuper ? '公共资源全站可用；选择组织后仅该组织及其下级组织的用户可使用该模板' : '普通管理员必须选择自己管辖的组织节点，公共资源仅超级管理员可维护' }}
          </div>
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
          <div class="field-hint warn" v-if="!form.readOnly">关闭只读将允许写入操作，请确认风险与权限控制。

</div>
        </el-form-item>
        <el-form-item label="启用状态">
          <el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>
        <el-form-item label="用途说明">
          <el-input v-model="form.description" maxlength="200" placeholder="例如：客户主数据（只读），用于查询客户与合同信息" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.note" type="textarea" :rows="2" maxlength="200" show-word-limit placeholder="补充说明（可选）" />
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
import { Plus, Refresh, Promotion, View, Search } from '@element-plus/icons-vue'
import { dbTemplatesApi, orgsApi } from '@/api'
import type { DbTemplate, OrgNode } from '@/api/types'
import { formatDateTime } from '@/utils/format'
import { ORG_TREE_PROPS, flattenOrgOptions, orgDisplayName, orgScopeSet } from '@/utils/org'
import { useAuthStore } from '@/stores/auth'
import StatusTag from '@/components/StatusTag.vue'

const auth = useAuthStore()

const loading = ref(false)
const saving = ref(false)
const rows = ref<DbTemplate[]>([])
const keyword = ref('')
/** 所属组织筛选：'none' 表示仅公共资源 */
const orgFilter = ref<string>('')
const orgTree = ref<OrgNode[]>([])
const orgOptions = computed(() => flattenOrgOptions(orgTree.value))
/** 当前管理员可管辖的组织集合（含全部下级） */
const scopeOrgIds = computed(() => orgScopeSet(orgTree.value, auth.orgIds))

/** 是否可维护该资源：超管不限；普通管理员仅限自己管辖组织下的资源（公共资源仅超管可维护） */
function canMaintain(row: DbTemplate): boolean {
  if (auth.isSuper) return true
  return !!row.orgId && scopeOrgIds.value.has(row.orgId)
}

async function loadOrgs() {
  try {
    orgTree.value = await orgsApi.tree()
  } catch {
    orgTree.value = []
  }
}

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

const filteredRows = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  if (!k) return rows.value
  return rows.value.filter((r) =>
    [r.name, r.host, r.databaseName, r.description, r.note, r.dbType]
      .some((x) => String(x || '').toLowerCase().includes(k)),
  )
})

async function loadTemplates() {
  loading.value = true
  try {
    rows.value = await dbTemplatesApi.list({ orgId: orgFilter.value || undefined })
  } finally {
    loading.value = false
  }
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
  description: '',
  semanticJson: '',
  orgId: null,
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
  form.description = ''
  form.semanticJson = ''
  form.orgId = null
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
  form.description = row.description || ''
  form.semanticJson = row.semanticJson || ''
  form.orgId = row.orgId || null
  dialogVisible.value = true
}

async function save() {
  if (!formRef.value) return
  await formRef.value.validate()
  if (!auth.isSuper && !form.orgId) {
    ElMessage.warning('请选择所属组织（公共资源仅超级管理员可维护）')
    return
  }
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
      description: form.description?.trim() || '',
      orgId: form.orgId || '',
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
  loadOrgs()
  loadTemplates()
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

// 语义目录（表/字段描述与主外键关系）
const semanticVisible = ref(false)
const semanticSaving = ref(false)
const semanticLoading = ref(false)
const semanticRow = ref<DbTemplate | null>(null)
const semanticText = ref('')

function prettyJson(raw: string | undefined): string {
  if (!raw) return ''
  try { return JSON.stringify(JSON.parse(raw), null, 2) } catch { return raw }
}

function openSemantic(row: DbTemplate) {
  semanticRow.value = row
  semanticText.value = prettyJson(row.semanticJson)
  semanticVisible.value = true
}

async function generateSemantic() {
  if (!semanticRow.value?.id) return
  semanticLoading.value = true
  try {
    const res = await dbTemplatesApi.semanticDraft(semanticRow.value.id)
    semanticText.value = prettyJson(res.semanticJson)
    ElMessage.success('草稿已生成，请补充表/字段描述后保存')
  } catch (e) {
    ElMessage.error(`生成失败：${String(e)}`)
  } finally {
    semanticLoading.value = false
  }
}

async function saveSemantic() {
  if (!semanticRow.value?.id) return
  if (semanticText.value.trim()) {
    try {
      JSON.parse(semanticText.value)
    } catch {
      ElMessage.error('语义目录必须是合法 JSON')
      return
    }
  }
  semanticSaving.value = true
  try {
    await dbTemplatesApi.update(semanticRow.value.id, { semanticJson: semanticText.value } as Partial<DbTemplate>)
    ElMessage.success('语义目录已保存')
    semanticVisible.value = false
    loadTemplates()
  } finally {
    semanticSaving.value = false
  }
}
</script>

<style scoped>
.readonly-hint { font-size: 12px; }
.page-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; }
.card-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; flex-wrap: wrap; }
.card-title-plain { font-size: 15px; font-weight: 600; color: var(--text-primary); }
.card-sub { font-size: 12px; color: var(--text-secondary); margin-top: 4px; }
.header-actions { display: flex; align-items: center; gap: 12px; }
.field-hint { font-size: 12px; color: var(--text-secondary); line-height: 1.6; margin-top: 4px; }
.field-hint.warn { color: #d97706; }

.push-target { font-size: 13px; color: #333; font-weight: 500; word-break: break-all; }

.preview-actions { display: flex; align-items: center; gap: 8px; margin: 2px 0 8px 96px; }
.preview-meta { font-size: 12px; color: #888; }
.preview-error { margin: 4px 0; padding: 8px 10px; border-radius: 6px; background: rgba(250,81,81,0.08); color: #d93f3f; font-size: 12px; }
.preview-tables { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; margin-top: 4px; }
.preview-tables .table-tag { cursor: pointer; }

.semantic-actions { display: flex; align-items: center; justify-content: space-between; margin: 8px 0; gap: 10px; }
</style>
