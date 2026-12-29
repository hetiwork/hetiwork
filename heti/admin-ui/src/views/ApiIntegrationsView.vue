<template>
  <div class="page page-fill">
    <div class="page-header">
      <div>
        <h1 class="page-title">API 集成资源</h1>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新增连接器</el-button>
    </div>

    <div class="page-card list-fill">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input v-model="keyword" placeholder="搜索名称 / 地址" clearable style="width: 240px" :prefix-icon="Search" />
          <el-select
            v-model="orgFilter"
            clearable
            filterable
            placeholder="按所属组织筛选"
            style="width: 200px"
            @change="load"
          >
            <el-option label="公共资源" value="none" />
            <el-option v-for="o in orgOptions" :key="o.id" :label="o.label" :value="o.id" />
          </el-select>
        </div>
        <div class="toolbar-right">
          <el-button :icon="Refresh" @click="load" :loading="loading">刷新</el-button>
        </div>
      </div>

      <div class="list-scroll">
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
            <el-tag size="small" effect="plain" :type="row.orgId ? 'success' : 'info'">所属组织：{{ orgDisplayName(row.orgName) }}</el-tag>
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
            <el-button link type="success" :icon="Connection" @click="openTest(row)">在线测试</el-button>
            <template v-if="canMaintain(row)">
              <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
              <el-button link type="danger" @click="confirmDelete(row)">删除</el-button>
            </template>
            <el-tooltip v-else content="公共资源与非管辖组织资源仅可查看（维护需超级管理员或对应组织管理员）" placement="top">
              <span class="muted readonly-hint">只读</span>
            </el-tooltip>
          </div>
        </div>
      </div>

      <el-empty v-if="!loading && filteredRows.length === 0" description="暂无 API 连接器" />
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑 API 连接器' : '新增 API 连接器'" width="640px" :close-on-click-modal="false">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="例如：内部工单系统" maxlength="60" show-word-limit />
        </el-form-item>
        <el-form-item label="Base URL" prop="baseUrl">
          <el-input v-model="form.baseUrl" placeholder="https://api.example.com" />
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
            {{ auth.isSuper ? '公共资源全站可用；选择组织后仅该组织及其下级组织的用户可使用该连接器' : '普通管理员必须选择自己管辖的组织节点，公共资源仅超级管理员可维护' }}
          </div>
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
        <template v-if="form.authType === 'bearer'">
          <el-form-item label="Bearer Token">
            <el-input v-model="authFields.token" placeholder="请输入 Bearer Token（留空表示不修改已保存凭证）" />
          </el-form-item>
        </template>
        <template v-else-if="form.authType === 'apiKey'">
          <el-form-item label="Header 名称">
            <el-input v-model="authFields.header" placeholder="默认 X-API-Key，例如 Authorization / X-Token" />
          </el-form-item>
          <el-form-item label="API Key">
            <el-input v-model="authFields.apiKeyValue" placeholder="请输入 API Key（留空表示不修改）" show-password type="password" />
          </el-form-item>
        </template>
        <template v-else-if="form.authType === 'basic'">
          <el-form-item label="用户名">
            <el-input v-model="authFields.username" placeholder="Basic 认证用户名" />
          </el-form-item>
          <el-form-item label="密码">
            <el-input v-model="authFields.password" placeholder="Basic 认证密码（留空表示不修改）" type="password" show-password />
          </el-form-item>
        </template>
        <template v-else-if="form.authType === 'oauth2'">
          <el-form-item label="Access Token">
            <el-input v-model="authFields.token" placeholder="已获取的 OAuth2 Access Token（留空表示不修改）" />
          </el-form-item>
          <el-form-item label="Token URL">
            <el-input v-model="authFields.tokenUrl" placeholder="https://auth.example.com/oauth/token" />
          </el-form-item>
          <el-form-item label="Client ID">
            <el-input v-model="authFields.clientId" placeholder="OAuth2 Client ID" />
          </el-form-item>
          <el-form-item label="Client Secret">
            <el-input v-model="authFields.clientSecret" placeholder="OAuth2 Client Secret（留空表示不修改）" type="password" show-password />
          </el-form-item>
        </template>
        <el-form-item v-else label="认证配置">
          <span class="muted">无认证模式无需配置认证参数</span>
        </el-form-item>
        <div v-if="form.authType !== 'none'" class="field-hint auth-hint">
          不同认证方式对应不同参数；凭证加密保存并同步给客户端使用，读取时仅显示掩码，留空表示不修改已有凭证。
        </div>
        <el-form-item label="接口端点">
          <div class="endpoint-editor">
            <div v-for="(ep, idx) in endpointRows" :key="idx" class="endpoint-card">
              <div class="endpoint-head">
                <el-input v-model="ep.name" placeholder="端点名称（AI 识别用）" style="width: 200px" />
                <el-select v-model="ep.method" style="width: 110px">
                  <el-option v-for="m in ['GET','POST','PUT','DELETE','PATCH']" :key="m" :label="m" :value="m" />
                </el-select>
                <el-input v-model="ep.path" placeholder="/users/{id}" style="flex: 1" />
                <el-button link type="danger" @click="endpointRows.splice(idx, 1)">删除</el-button>
              </div>
              <el-input v-model="ep.description" placeholder="接口含义 / 何时使用（描述越具体，AI 路由越准）" />
              <el-collapse class="endpoint-advanced">
                <el-collapse-item title="高级：入参 / 返回 / 错误（JSON）">
                  <div class="adv-grid">
                    <div>
                      <div class="adv-label">入参 params（数组：name, in, type, required, description）</div>
                      <el-input v-model="ep.paramsText" type="textarea" :rows="4" class="mono-input" placeholder='[{"name":"customerId","in":"path","type":"string","required":true,"description":"客户 ID"}]' />
                    </div>
                    <div>
                      <div class="adv-label">返回 response（结构示例/说明）</div>
                      <el-input v-model="ep.responseText" type="textarea" :rows="4" class="mono-input" placeholder='{"code":0,"data":{"balance":"100.00"}}' />
                    </div>
                    <div>
                      <div class="adv-label">错误 errors（可选）</div>
                      <el-input v-model="ep.errorsText" type="textarea" :rows="3" class="mono-input" placeholder='[{"code":"404","meaning":"客户不存在"}]' />
                    </div>
                  </div>
                </el-collapse-item>
              </el-collapse>
            </div>
            <el-button size="small" @click="addEndpoint">添加端点</el-button>
            <div class="field-hint">参数 in 支持 path / query / header / body；返回示例帮助 AI 正确解析数据。</div>
          </div>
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

    <el-dialog v-model="testVisible" title="外部 API 在线测试" width="640px" :close-on-click-modal="false">
      <el-form label-width="90px" size="small">
        <el-form-item label="连接器">
          <span class="test-connector-name">{{ testForm.name }}</span>
        </el-form-item>
        <el-form-item v-if="testEndpoints.length" label="选择端点">
          <el-select v-model="testForm.endpointIndex" style="width: 100%" placeholder="选择要测试的端点" @change="onTestEndpointChange">
            <el-option
              v-for="ep in testEndpoints"
              :key="ep.index"
              :label="ep.method + ' ' + ep.path + (ep.name ? ' · ' + ep.name : '')"
              :value="ep.index"
            />
          </el-select>
          <div class="field-hint">选择已配置端点后自动带入请求方式与路径，也可继续手动修改后测试。</div>
        </el-form-item>
        <el-form-item label="请求方式">
          <el-select v-model="testForm.method" style="width: 130px">
            <el-option label="GET" value="GET" />
            <el-option label="POST" value="POST" />
            <el-option label="PUT" value="PUT" />
            <el-option label="DELETE" value="DELETE" />
          </el-select>
        </el-form-item>
        <el-form-item label="Base URL">
          <el-input v-model="testForm.baseUrl" placeholder="https://api.example.com" />
        </el-form-item>
        <el-form-item label="请求路径">
          <el-input v-model="testForm.path" placeholder="/healthz 或 /v1/models" />
        </el-form-item>
        <el-form-item label="认证方式">
          <el-select v-model="testForm.authType" style="width: 160px">
            <el-option label="无认证" value="none" />
            <el-option label="Bearer Token" value="bearer" />
            <el-option label="API Key" value="apiKey" />
            <el-option label="Basic Auth" value="basic" />
            <el-option label="OAuth2" value="oauth2" />
          </el-select>
        </el-form-item>
        <template v-if="testForm.authType === 'bearer'">
          <el-form-item label="Bearer Token"><el-input v-model="testAuthFields.token" placeholder="测试用 Bearer Token" /></el-form-item>
        </template>
        <template v-else-if="testForm.authType === 'apiKey'">
          <el-form-item label="Header 名称"><el-input v-model="testAuthFields.header" placeholder="默认 X-API-Key" /></el-form-item>
          <el-form-item label="API Key"><el-input v-model="testAuthFields.apiKeyValue" placeholder="测试用 API Key" show-password type="password" /></el-form-item>
        </template>
        <template v-else-if="testForm.authType === 'basic'">
          <el-form-item label="用户名"><el-input v-model="testAuthFields.username" placeholder="Basic 用户名" /></el-form-item>
          <el-form-item label="密码"><el-input v-model="testAuthFields.password" placeholder="Basic 密码" type="password" show-password /></el-form-item>
        </template>
        <template v-else-if="testForm.authType === 'oauth2'">
          <el-form-item label="Access Token"><el-input v-model="testAuthFields.token" placeholder="OAuth2 Access Token" /></el-form-item>
        </template>
        <div v-if="testForm.authType !== 'none'" class="field-hint">
          {{ testHasSavedAuth ? '已保存的认证信息会自动沿用；如需临时覆盖可在上方填写（留空即使用已保存配置）。' : '在线测试需填写真实认证参数（后台不回显已保存的密钥）。' }}
        </div>
        <el-form-item label="数据字段路径">
          <el-input v-model="testRootPath" placeholder="留空自动读取 data 或列表数组字段；可手动指定 data、data.items 等" />
          <div class="field-hint">默认优先读取返回 JSON 中的 data / 列表数组字段；若结构特殊可手动指定 JSON 路径或字段对应关系。</div>
        </el-form-item>
        <el-form-item v-if="testForm.method !== 'GET' && testForm.method !== 'DELETE'" label="请求体">
          <el-input v-model="testForm.body" type="textarea" :rows="3" placeholder='{"key":"value"}' class="mono-input" />
        </el-form-item>
      </el-form>
      <div v-if="testResult" class="test-result" :class="testResult.success ? 'ok' : 'fail'">
        <div class="test-line">
          {{ testResult.success ? '测试成功' : '测试失败' }} · HTTP {{ testResult.status || '-' }} · {{ testResult.elapsedMs }} ms
        </div>
        <div class="test-url mono">{{ testResult.url }}</div>
        <template v-if="testResult.dataPreview !== undefined && testResult.dataPreview !== null">
          <div class="test-url mono">
            数据路径：{{ testResult.rootPath || '（顶层）' }} · 类型：{{ testResult.dataKind || '-' }} · 字段 {{ (testResult.dataFields || []).length }} 个
            <span v-if="testResult.dataFields?.length">（{{ testResult.dataFields.map((f) => f.name).join(', ') }}）</span>
          </div>
          <pre class="test-body mono">{{ formatJsonPreview(testResult.dataPreview) }}</pre>
        </template>
        <pre v-else class="test-body mono">{{ testResult.error || testResult.dataError || testResult.bodyPreview || '(空响应)' }}</pre>
      </div>
      <template #footer>
        <el-button @click="testVisible = false">关闭</el-button>
        <el-button type="primary" :loading="testLoading" :icon="Connection" @click="runTest">开始测试</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Refresh, Search, Connection } from '@element-plus/icons-vue'
import { apiConnectorsApi, orgsApi } from '@/api'
import type { ApiConnector, OrgNode } from '@/api/types'
import { ORG_TREE_PROPS, flattenOrgOptions, orgDisplayName, orgScopeSet } from '@/utils/org'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()

const loading = ref(false)
const saving = ref(false)
const rows = ref<ApiConnector[]>([])
const keyword = ref('')
/** 所属组织筛选：'none' 表示仅公共资源 */
const orgFilter = ref<string>('')
const orgTree = ref<OrgNode[]>([])
const orgOptions = computed(() => flattenOrgOptions(orgTree.value))
/** 当前管理员可管辖的组织集合（含全部下级） */
const scopeOrgIds = computed(() => orgScopeSet(orgTree.value, auth.orgIds))

/** 是否可维护该资源：超管不限；普通管理员仅限自己管辖组织下的资源（公共资源仅超管可维护） */
function canMaintain(row: ApiConnector): boolean {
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
    rows.value = await apiConnectorsApi.list({ orgId: orgFilter.value || undefined })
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
  orgId: null,
})

interface AuthFieldsShape {
  token: string
  header: string
  apiKeyValue: string
  username: string
  password: string
  tokenUrl: string
  clientId: string
  clientSecret: string
}
const emptyAuthFields = (): AuthFieldsShape => ({
  token: '', header: 'X-API-Key', apiKeyValue: '', username: '', password: '',
  tokenUrl: '', clientId: '', clientSecret: '',
})
const authFields = reactive<AuthFieldsShape>(emptyAuthFields())
const testAuthFields = reactive<AuthFieldsShape>(emptyAuthFields())

function parseAuthFields(authType: string, raw: string | undefined): AuthFieldsShape {
  const f = emptyAuthFields()
  const text = (raw || '').trim()
  if (!text || text.includes('*')) return f
  try {
    if (text.startsWith('{')) {
      const o = JSON.parse(text)
      if (authType === 'apiKey') {
        f.header = o.header || o.name || 'X-API-Key'
        f.apiKeyValue = o.value || o.key || o.apiKey || ''
      } else if (authType === 'basic') {
        f.username = o.username || ''
        f.password = o.password || ''
      } else if (authType === 'oauth2') {
        f.token = o.token || o.accessToken || ''
        f.tokenUrl = o.tokenUrl || ''
        f.clientId = o.clientId || ''
        f.clientSecret = o.clientSecret || ''
      } else {
        f.token = o.token || o.value || ''
      }
    } else if (authType === 'apiKey') {
      f.apiKeyValue = text
    } else if (authType === 'basic') {
      const idx = text.indexOf(':')
      if (idx > 0) { f.username = text.slice(0, idx); f.password = text.slice(idx + 1) }
    } else if (authType === 'bearer' || authType === 'oauth2') {
      f.token = text
    }
  } catch { /* ignore */ }
  return f
}

function composeAuthConfig(authType: string, f: AuthFieldsShape): string {
  switch (authType) {
    case 'bearer': return f.token.trim() ? JSON.stringify({ token: f.token.trim() }) : ''
    case 'apiKey': return f.apiKeyValue.trim() ? JSON.stringify({ header: f.header.trim() || 'X-API-Key', value: f.apiKeyValue.trim() }) : ''
    case 'basic': return f.username.trim() || f.password ? JSON.stringify({ username: f.username.trim(), password: f.password }) : ''
    case 'oauth2': {
      const o: Record<string, string> = {}
      if (f.token.trim()) o.token = f.token.trim()
      if (f.tokenUrl.trim()) o.tokenUrl = f.tokenUrl.trim()
      if (f.clientId.trim()) o.clientId = f.clientId.trim()
      if (f.clientSecret.trim()) o.clientSecret = f.clientSecret.trim()
      return Object.keys(o).length ? JSON.stringify(o) : ''
    }
    default: return ''
  }
}

function resetAuthFields() { Object.assign(authFields, emptyAuthFields()) }
function resetTestAuthFields() { Object.assign(testAuthFields, emptyAuthFields()) }

function isMasked(v: string | undefined) {
  return !!v && v.includes('*')
}

interface EndpointForm {
  id: string
  name: string
  method: string
  path: string
  description: string
  paramsText: string
  responseText: string
  errorsText: string
}

const endpointRows = ref<EndpointForm[]>([])

function emptyEndpoint(): EndpointForm {
  return {
    id: `ep-${Date.now()}-${Math.floor(Math.random() * 1000)}`,
    name: '',
    method: 'GET',
    path: '/',
    description: '',
    paramsText: '',
    responseText: '',
    errorsText: '',
  }
}

function addEndpoint() {
  endpointRows.value.push(emptyEndpoint())
}

function prettyJson(raw: unknown): string {
  if (raw === undefined || raw === null || raw === '') return ''
  if (typeof raw === 'string') {
    const t = raw.trim()
    if (!t) return ''
    try { return JSON.stringify(JSON.parse(t), null, 2) } catch { return raw }
  }
  return JSON.stringify(raw, null, 2)
}

function parseEndpointsToForm(raw: string | undefined): EndpointForm[] {
  const t = (raw || '').trim()
  if (!t) return []
  let parsed: unknown
  try { parsed = JSON.parse(t) } catch { return [emptyEndpoint()] }
  if (!Array.isArray(parsed)) return []
  return parsed.map((item, idx) => {
    if (typeof item === 'string') {
      const parts = item.trim().split(/\s+(.*)/)
      const method = ['GET', 'POST', 'PUT', 'DELETE', 'PATCH'].includes(parts[0]?.toUpperCase()) ? parts[0].toUpperCase() : 'GET'
      const path = parts[1] || item
      return { id: `ep-${idx}`, name: '在线请求', method, path, description: item, paramsText: '', responseText: '', errorsText: '' }
    }
    const o = item as Record<string, unknown>
    return {
      id: String(o.id || `ep-${idx}`),
      name: String(o.name || ''),
      method: String(o.method || 'GET').toUpperCase(),
      path: String(o.path || '/'),
      description: String(o.description || ''),
      paramsText: prettyJson(o.params),
      responseText: prettyJson(o.response),
      errorsText: prettyJson(o.errors),
    }
  })
}

function buildEndpointsPayload(): unknown[] {
  return endpointRows.value
    .filter((ep) => ep.name.trim() || ep.path.trim())
    .map((ep) => {
      const item: Record<string, unknown> = {
        id: ep.id,
        name: ep.name.trim() || ep.path.trim(),
        method: ep.method,
        path: ep.path.trim() || '/',
        description: ep.description.trim(),
      }
      const parseOptional = (label: string, text: string): unknown => {
        const t = text.trim()
        if (!t) return undefined
        try {
          return JSON.parse(t)
        } catch {
          throw new Error(`${ep.name || ep.path} 的${label}不是合法 JSON`)
        }
      }
      const params = parseOptional('入参 params', ep.paramsText)
      const response = parseOptional('返回 response', ep.responseText)
      const errors = parseOptional('错误 errors', ep.errorsText)
      if (params !== undefined) item.params = params
      if (response !== undefined) item.response = response
      if (errors !== undefined) item.errors = errors
      return item
    })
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
}

function openCreate() {
  editingId.value = null
  form.name = ''
  form.baseUrl = ''
  form.authType = 'none'
  form.authConfig = ''
  form.endpoints = '[]'
  endpointRows.value = []
  form.enabled = true
  form.orgId = null
  resetAuthFields()
  dialogVisible.value = true
}

function openEdit(row: ApiConnector) {
  editingId.value = row.id || null
  form.name = row.name
  form.baseUrl = row.baseUrl || ''
  form.authType = row.authType || 'none'
  form.authConfig = row.authConfig || ''
  form.endpoints = row.endpoints || '[]'
  endpointRows.value = parseEndpointsToForm(row.endpoints)
  form.enabled = row.enabled !== false
  form.orgId = row.orgId || null
  Object.assign(authFields, parseAuthFields(form.authType, row.authConfig))
  dialogVisible.value = true
}

async function save() {
  if (!formRef.value) return
  await formRef.value.validate()
  if (!auth.isSuper && !form.orgId) {
    ElMessage.warning('请选择所属组织（公共资源仅超级管理员可维护）')
    return
  }
  let endpoints = '[]'
  try {
    endpoints = JSON.stringify(buildEndpointsPayload())
  } catch (e) {
    ElMessage.error(String(e instanceof Error ? e.message : e))
    return
  }

  saving.value = true
  try {
    const payload: ApiConnector = {
      name: form.name.trim(),
      baseUrl: form.baseUrl.trim(),
      authType: form.authType,
      endpoints,
      enabled: form.enabled,
      orgId: form.orgId || '',
    }
    const composed = composeAuthConfig(form.authType, authFields)
    if (composed) payload.authConfig = composed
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

onMounted(() => { loadOrgs(); load() })

const testVisible = ref(false)
const testLoading = ref(false)
const testForm = reactive({
  id: '',
  name: '',
  baseUrl: '',
  method: 'GET',
  path: '/',
  authType: 'none',
  authConfig: '',
  body: '',
  endpointIndex: -1,
})
const testRootPath = ref('')
const testHasSavedAuth = ref(false)
function formatJsonPreview(v: unknown): string {
  if (v === null || v === undefined) return ''
  if (typeof v === 'string') return v
  try { return JSON.stringify(v, null, 2) } catch { return String(v) }
}
interface TestEndpointOption {
  index: number
  name: string
  method: string
  path: string
  description: string
}
const testEndpoints = ref<TestEndpointOption[]>([])
function onTestEndpointChange(index: number) {
  const ep = testEndpoints.value.find((e) => e.index === index)
  if (!ep) return
  testForm.method = ep.method
  testForm.path = ep.path
  testResult.value = null
}
const testResult = ref<{
  success: boolean
  status?: number
  elapsedMs?: number
  bodyPreview?: string
  error?: string
  url?: string
  rootPath?: string
  dataKind?: string
  dataFields?: { name: string; type: string; sample: string }[]
  dataPreview?: unknown
  dataError?: string
} | null>(null)

function openTest(row: ApiConnector) {
  testForm.id = row.id || ''
  testForm.name = row.name || '未命名连接器'
  testForm.baseUrl = row.baseUrl || ''
  testForm.method = 'GET'
  testForm.path = '/'
  testForm.authType = row.authType || 'none'
  testForm.authConfig = ''
  resetTestAuthFields()
  testForm.body = ''
  testForm.endpointIndex = -1
  testRootPath.value = ''
  testHasSavedAuth.value = !!(row.hasAuthConfig || row.authMask)
  testEndpoints.value = []
  try {
    const parsed: unknown = JSON.parse(row.endpoints || '[]')
    if (Array.isArray(parsed)) {
      const opts: TestEndpointOption[] = []
      parsed.forEach((item: unknown, index: number) => {
        if (typeof item === 'string') {
          const text = item.trim()
          const m = text.match(/^(GET|POST|PUT|DELETE|PATCH)\s+(.+)$/i)
          opts.push({
            index,
            name: '',
            method: m ? m[1].toUpperCase() : 'GET',
            path: m ? m[2] : (text.startsWith('/') ? text : '/'),
            description: '',
          })
          return
        }
        if (item && typeof item === 'object') {
          const o = item as Record<string, unknown>
          opts.push({
            index,
            name: String(o.name || ''),
            method: String(o.method || 'GET').toUpperCase(),
            path: String(o.path || '/'),
            description: String(o.description || ''),
          })
        }
      })
      testEndpoints.value = opts
      if (opts.length > 0) {
        testForm.endpointIndex = opts[0].index
        testForm.method = opts[0].method
        testForm.path = opts[0].path
      }
    }
  } catch { /* ignore */ }
  testResult.value = null
  testVisible.value = true
}

async function runTest() {
  const baseUrl = testForm.baseUrl.trim()
  if (!baseUrl) {
    ElMessage.warning('请输入 Base URL')
    return
  }
  if (!/^https?:\/\//i.test(baseUrl)) {
    ElMessage.warning('Base URL 需以 http:// 或 https:// 开头')
    return
  }
  testLoading.value = true
  testResult.value = null
  try {
    const res = await apiConnectorsApi.test({
      connectorId: testForm.id || undefined,
      baseUrl,
      authType: testForm.authType,
      authConfig: composeAuthConfig(testForm.authType, testAuthFields),
      method: testForm.method,
      path: testForm.path || '/',
      body: testForm.body,
      rootPath: testRootPath.value.trim() || undefined,
    })
    testResult.value = res
    if (res.success) ElMessage.success('连接测试成功')
    else ElMessage.warning('接口已响应，但状态异常，请查看结果')
  } catch {
    testResult.value = {
      success: false, status: 0, elapsedMs: 0, bodyPreview: '', error: '测试请求失败', url: baseUrl,
    }
  } finally {
    testLoading.value = false
  }
}
</script>

<style scoped>
.page-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; }
.readonly-hint { font-size: 12px; }
.field-hint { font-size: 12px; color: var(--text-secondary); line-height: 1.6; margin-top: 4px; }
.mono-input :deep(textarea) { font-family: var(--font-mono); font-size: 12px; line-height: 1.6; }

.test-connector-name { font-size: 13px; color: #333; font-weight: 500; }
.test-result { margin-top: 4px; padding: 10px 12px; border-radius: 8px; border: 1px solid #e5e5e5; background: #fafafa; }
.test-result.ok { border-color: rgba(7,193,96,0.4); background: rgba(7,193,96,0.05); }
.test-result.fail { border-color: rgba(250,81,81,0.35); background: rgba(250,81,81,0.05); }
.test-line { font-size: 13px; font-weight: 600; margin-bottom: 4px; }
.test-result.ok .test-line { color: #059b4d; }
.test-result.fail .test-line { color: #d93f3f; }
.test-url { font-size: 11px; color: #888; word-break: break-all; margin-bottom: 6px; }
.test-body { margin: 0; max-height: 180px; overflow: auto; font-size: 12px; line-height: 1.55; background: #fff; border: 1px solid #eee; border-radius: 6px; padding: 8px; white-space: pre-wrap; word-break: break-all; }

.auth-hint { margin: -6px 0 10px 110px; }

.endpoint-editor { width: 100%; }
.endpoint-card {
  border: 1px dashed var(--border-default);
  border-radius: 8px;
  padding: 10px;
  margin-bottom: 10px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.endpoint-head { display: flex; align-items: center; gap: 8px; }
.endpoint-advanced { margin-top: 2px; }
.adv-grid { display: grid; grid-template-columns: 1fr; gap: 8px; }
.adv-label { font-size: 12px; color: var(--text-secondary); margin-bottom: 4px; }
</style>
