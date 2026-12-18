<template>
  <div class="page page-fill">
    <div class="page-header">
      <div>
        <h1 class="page-title">用户审计</h1>
        <p class="page-desc">按时间范围汇总用户使用智能体客户端、任务指令、上传文件、外部 API、数据库 SQL、交付物查看/下载与大模型 Token 消耗</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="reloadAll">刷新</el-button>
    </div>

    <div class="page-card filter-card">
      <div class="audit-filters">
        <el-date-picker
          v-model="range"
          type="datetimerange"
          size="small"
          range-separator="至"
          start-placeholder="开始时间"
          end-placeholder="结束时间"
          :shortcuts="shortcuts"
          :clearable="false"
          style="width: 340px"
          @change="handleSearch"
        />
        <el-select v-model="filters.userId" size="small" placeholder="全部用户" clearable filterable style="width: 150px" @change="handleSearch">
          <el-option v-for="u in meta.users" :key="u.id" :label="u.name + '（' + u.phone + '）'" :value="u.id" />
        </el-select>
        <el-select v-model="filters.deviceId" size="small" placeholder="全部智能体客户端" clearable filterable style="width: 160px" @change="handleSearch">
          <el-option v-for="d in meta.devices" :key="d.deviceId" :label="d.name" :value="d.deviceId" />
        </el-select>
        <el-select v-model="filters.category" size="small" placeholder="全部事件类别" clearable style="width: 140px" @change="handleSearch">
          <el-option v-for="c in meta.categories" :key="c.value" :label="c.label" :value="c.value" />
        </el-select>
        <el-input
          v-model="filters.keyword"
          size="small"
          clearable
          placeholder="搜索用户 / 客户端 / 任务 / 指令 / SQL / 模型"
          style="width: 240px"
          :prefix-icon="Search"
          @clear="handleSearch"
          @keyup.enter="handleSearch"
        />
        <el-button size="small" type="primary" :icon="Search" @click="handleSearch">查询</el-button>
        <el-button size="small" :icon="Refresh" @click="resetFilters">重置</el-button>
      </div>
    </div>

    <div class="audit-stats" v-loading="overviewLoading">
      <div v-for="s in statCards" :key="s.key" class="audit-stat">
        <div class="audit-stat-label">{{ s.label }}</div>
        <div class="audit-stat-value">{{ s.value }}</div>
        <div class="audit-stat-sub">{{ s.sub }}</div>
      </div>
    </div>

    <div class="page-card list-fill">
      <el-tabs v-model="activeTab" @tab-change="onTabChange">
        <el-tab-pane label="审计明细" name="detail">
          <div class="audit-pane">
            <div class="audit-pane-head list-head">
              <span class="muted">共 {{ detailTotal }} 条</span>
              <el-pagination
                v-model:current-page="detailPage"
                v-model:page-size="detailSize"
                :total="detailTotal"
                :page-sizes="[10, 20, 50]"
                layout="total, sizes, prev, pager, next"
                background
                size="small"
                @current-change="loadDetails"
                @size-change="handleDetailSizeChange"
              />
            </div>
            <div v-loading="detailLoading" class="list-scroll">
            <div v-if="detailRows.length === 0" class="audit-empty">当前时间范围与筛选条件下暂无审计事件</div>
            <div v-else class="audit-list detail">
              <div class="audit-list-head">
                <span>时间</span><span>类别</span><span>用户</span><span>动作</span><span>对象</span><span>详情</span><span>状态</span>
              </div>
              <div v-for="ev in detailRows" :key="ev.id" class="audit-list-row">
                <span class="col-time">{{ formatDateTime(ev.createdAt) }}</span>
                <span><span class="audit-cat" :class="'cat-' + ev.category">{{ catLabel(ev.category) }}</span></span>
                <span class="col-ellipsis" :title="(ev.userName || ev.phone || '系统') + (ev.deviceName ? ' · ' + ev.deviceName : '')">
                  {{ ev.userName || ev.phone || '系统' }}
                  <span class="audit-sub">{{ ev.deviceName || ev.deviceId || '未关联客户端' }}</span>
                </span>
                <span class="col-ellipsis">{{ ev.action }}</span>
                <span class="col-ellipsis" :class="{ mono: ev.category === 'db' }" :title="ev.target || ev.taskTitle || '-'">{{ ev.target || ev.taskTitle || '-' }}</span>
                <span class="col-ellipsis" :class="{ mono: ev.category === 'db' }" :title="ev.detail || ''">{{ ev.detail || '-' }}</span>
                <span>
                  <span v-if="ev.status === 'failed'" class="entity-tag fail">失败</span>
                  <span v-else class="muted">成功</span>
                </span>
              </div>
            </div>
            </div>
          </div>
        </el-tab-pane>

        <el-tab-pane label="按用户统计" name="users">
          <div class="audit-pane">
          <div class="user-filter-row audit-pane-head">
            <el-input
              v-model="userKeyword"
              size="small"
              clearable
              placeholder="搜索用户姓名 / 手机号 / 组织"
              style="width: 240px"
              :prefix-icon="Search"
              @clear="handleUserSearch"
              @keyup.enter="handleUserSearch"
            />
            <el-button size="small" type="primary" :icon="Search" @click="handleUserSearch">查询</el-button>
            <el-pagination
              v-model:current-page="userPage"
              v-model:page-size="userSize"
              :total="userTotal"
              :page-sizes="[8, 12, 24]"
              layout="total, sizes, prev, pager, next"
              background
              size="small"
              @current-change="loadUsers"
              @size-change="handleUserSizeChange"
            />
          </div>
          <div v-loading="usersLoading" class="list-scroll">
            <div v-if="userStats.length === 0" class="audit-empty">暂无用户统计数据</div>
            <div v-else class="entity-grid user-audit-grid">
              <div v-for="u in userStats" :key="u.userId" class="entity-card user-audit-card">
                <div class="entity-head">
                  <div>
                    <div class="entity-title">{{ u.name || '未设置姓名' }}</div>
                    <div class="entity-sub">{{ u.phone }}<span v-if="u.orgName"> · {{ u.orgName }}</span></div>
                  </div>
                  <el-button link type="primary" size="small" @click="openUserDetail(u)">审计详情</el-button>
                </div>
                <div class="user-metrics">
                  <div class="metric"><b>{{ u.devices }}</b><span>智能体客户端</span></div>
                  <div class="metric"><b>{{ u.tasks }}</b><span>执行任务</span></div>
                  <div class="metric"><b>{{ u.instructions }}</b><span>指令</span></div>
                  <div class="metric"><b>{{ u.fileUploads }}</b><span>上传文件</span></div>
                  <div class="metric"><b>{{ u.apiCalls }}</b><span>外部 API</span></div>
                  <div class="metric"><b>{{ u.dbQueries }}</b><span>数据库 SQL</span></div>
                  <div class="metric"><b>{{ u.artifacts }}</b><span>交付物</span></div>
                  <div class="metric"><b>{{ u.views }}/{{ u.downloads }}</b><span>查看/下载</span></div>
                  <div class="metric"><b>{{ u.llmCalls }}</b><span>模型调用</span></div>
                  <div class="metric token"><b>{{ formatNum(u.totalTokens) }}</b><span>Token 消耗</span></div>
                </div>
                <div class="audit-meta">
                  <span v-for="m in u.models" :key="m" class="entity-tag mono">{{ m }}</span>
                  <span class="entity-tag">最近活跃：{{ formatDateTime(u.lastActiveAt) }}</span>
                </div>
              </div>
            </div>
          </div>
          </div>
        </el-tab-pane>
        <el-tab-pane label="数据库操作" name="dbaudit">
          <div class="audit-pane">
            <div class="audit-pane-head list-head">
              <span class="muted">共 {{ dbAuditTotal }} 条数据库操作记录</span>
              <el-pagination
                v-model:current-page="dbAuditPage"
                v-model:page-size="dbAuditSize"
                :total="dbAuditTotal"
                :page-sizes="[10, 20, 50]"
                layout="total, sizes, prev, pager, next"
                background
                size="small"
                @current-change="loadDbAudits"
                @size-change="handleDbAuditSizeChange"
              />
            </div>
            <div v-loading="dbAuditLoading" class="list-scroll">
              <div v-if="dbAuditRows.length === 0" class="audit-empty">暂无数据库操作记录</div>
              <div v-else class="audit-list db-list">
                <div class="audit-list-head">
                  <span>时间</span><span>连接</span><span>操作</span><span>操作人</span><span>SQL 摘要</span><span>结果</span><span>状态</span>
                </div>
                <div v-for="row in dbAuditRows" :key="row.id" class="audit-list-row">
                  <span class="col-time">{{ formatDateTime(row.createdAt) }}</span>
                  <span class="col-ellipsis" :title="row.connectionName || row.templateName || '-'">{{ row.connectionName || row.templateName || '-' }}</span>
                  <span class="col-ellipsis">{{ row.action || 'SQL 操作' }}</span>
                  <span class="col-ellipsis" :title="row.userPhone || row.operator || '系统'">
                    {{ row.userPhone || row.operator || '系统' }}
                    <span class="audit-sub">{{ row.deviceId || '-' }}</span>
                  </span>
                  <span class="col-ellipsis mono" :title="row.sqlDigest || row.sqlSummary || '-'">{{ row.sqlDigest || row.sqlSummary || '-' }}</span>
                  <span class="audit-sub-inline">
                    <span v-if="row.rowCount != null">{{ row.rowCount }} 行</span>
                    <span v-if="row.durationMs != null"> · {{ row.durationMs }} ms</span>
                  </span>
                  <span>
                    <span v-if="row.status && row.status !== 'success'" class="entity-tag fail">{{ row.status }}</span>
                    <span v-else class="muted">成功</span>
                  </span>
                </div>
              </div>
              </div>
          </div>
        </el-tab-pane>
      </el-tabs>
    </div>

    <el-drawer v-model="detailVisible" size="760px" :with-header="true" destroy-on-close>
      <template #header>
        <div class="drawer-header">
          <div class="drawer-title">{{ userDetail?.user?.name || '用户审计详情' }}</div>
          <span class="muted" v-if="userDetail">{{ userDetail.user?.phone }} · {{ userDetail.user?.orgName || '未分配组织' }}</span>
        </div>
      </template>
      <div v-loading="userDetailLoading" class="drawer-body">
        <template v-if="userDetail">
          <div class="detail-summary">
            <div v-for="s in detailSummaryCards" :key="s.label" class="detail-sum-cell">
              <b>{{ s.value }}</b><span>{{ s.label }}</span>
            </div>
          </div>
          <div class="section">
            <div class="section-title">使用的智能体客户端（{{ userDetail.devices?.length || 0 }}）</div>
            <div class="device-list">
              <div v-for="d in userDetail.devices" :key="d.deviceId" class="device-item">
                <div>
                  <div class="device-name">{{ d.name }} <span class="muted mono">{{ d.deviceId }}</span></div>
                  <div class="device-sub">{{ d.platform }} · v{{ d.appVersion }} · {{ d.status === 'online' ? '在线' : '离线' }} · 最后在线 {{ formatDateTime(d.lastSeen) }}</div>
                </div>
                <div class="device-count">执行任务 {{ d.tasks }} 个</div>
              </div>
            </div>
          </div>
          <div class="section">
            <div class="section-title">任务审计明细（{{ userDetail.tasks?.length || 0 }}）</div>
            <div v-if="(userDetail.tasks || []).length === 0" class="audit-empty">该时间范围内暂无任务记录</div>
            <div v-for="t in userDetail.tasks" :key="t.id" class="task-audit-card">
              <div class="task-audit-head">
                <div class="task-audit-title">{{ t.title }}</div>
                <StatusTag :status="t.status" />
              </div>
              <div class="task-audit-meta">
                <span>{{ formatDateTime(t.createdAt) }}</span>
                <span>智能体客户端：{{ t.deviceName || t.deviceId || '-' }}</span>
                <span>模型：{{ t.model || '-' }}</span>
                <span class="token">Token：{{ formatNum(t.totalTokens) }}</span>
              </div>
              <div v-if="(t.instructions || []).length" class="audit-line">
                <span class="line-label">任务指令</span>
                <div v-for="(x, i) in t.instructions" :key="i" class="line-item">{{ x.detail || x.target }}</div>
              </div>
              <div v-if="(t.files || []).length" class="audit-line">
                <span class="line-label">上传文件</span>
                <div v-for="(x, i) in t.files" :key="i" class="line-item">{{ x.target }} <span class="muted">{{ x.detail }}</span></div>
              </div>
              <div v-if="(t.apiCalls || []).length" class="audit-line">
                <span class="line-label">外部 API</span>
                <div v-for="(x, i) in t.apiCalls" :key="i" class="line-item">{{ x.target }} <span class="muted">{{ x.detail }}</span></div>
              </div>
              <div v-if="(t.dbCalls || []).length" class="audit-line">
                <span class="line-label">数据库 / SQL</span>
                <div v-for="(x, i) in t.dbCalls" :key="i" class="line-item">
                  <div>{{ x.target }} <span class="muted">{{ x.durationMs }} ms</span></div>
                  <div class="sql-line mono">{{ x.detail }}</div>
                </div>
              </div>
              <div v-if="(t.artifacts || []).length" class="audit-line">
                <span class="line-label">交付物</span>
                <div v-for="(x, i) in t.artifacts" :key="i" class="line-item">{{ x.target }} <span class="muted">{{ x.detail }}</span></div>
              </div>
              <div v-if="(t.views || []).length || (t.downloads || []).length" class="audit-line">
                <span class="line-label">查看 / 下载</span>
                <div v-for="(x, i) in t.views" :key="'v' + i" class="line-item">在线查看：{{ x.target }} <span class="muted">{{ formatDateTime(x.createdAt) }}</span></div>
                <div v-for="(x, i) in t.downloads" :key="'d' + i" class="line-item">下载：{{ x.target }} <span class="muted">{{ formatDateTime(x.createdAt) }}</span></div>
              </div>
              <div v-if="(t.llmCalls || []).length" class="audit-line">
                <span class="line-label">大模型调用</span>
                <div v-for="(x, i) in t.llmCalls" :key="i" class="line-item">
                  {{ x.model }} · 输入 {{ formatNum(x.promptTokens) }} / 输出 {{ formatNum(x.completionTokens) }} / 合计 {{ formatNum(x.totalTokens) }} Token
                  <span class="muted">{{ x.durationMs }} ms</span>
                </div>
              </div>
            </div>
          </div>
        </template>
        <el-empty v-else-if="!userDetailLoading" description="暂无用户审计详情" />
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import { auditApi, dbTemplatesApi } from '@/api'
import type { AuditEventItem, AuditMeta, AuditOverview, AuditUserStat, DbAudit } from '@/api/types'
import { formatDateTime } from '@/utils/format'
import StatusTag from '@/components/StatusTag.vue'

const loading = ref(false)
const meta = reactive<AuditMeta>({ users: [], devices: [], categories: [] })
const now = Date.now()
const range = ref<[Date, Date]>([new Date(now - 7 * 24 * 3600 * 1000), new Date(now)])
const filters = reactive({ userId: '', deviceId: '', category: '', keyword: '' })
const activeTab = ref('detail')

const shortcuts = [
  { text: '最近 24 小时', value: () => [new Date(Date.now() - 24 * 3600 * 1000), new Date()] },
  { text: '最近 7 天', value: () => [new Date(Date.now() - 7 * 24 * 3600 * 1000), new Date()] },
  { text: '最近 30 天', value: () => [new Date(Date.now() - 30 * 24 * 3600 * 1000), new Date()] },
]

function rangeParams() {
  const r = range.value || [new Date(now - 7 * 24 * 3600 * 1000), new Date()]
  return { from: r[0].getTime(), to: r[1].getTime() }
}
function formatNum(n?: number) {
  return Number(n || 0).toLocaleString('zh-CN')
}
const catMap: Record<string, string> = {
  client: '智能体客户端', task: '任务', instruction: '任务指令', file: '上传文件', api: '外部 API',
  db: '数据库 SQL', artifact: '交付物', view: '在线查看', download: '下载', llm: '大模型',
}
function catLabel(c: string) { return catMap[c] || c }

// 总览
const overview = ref<AuditOverview | null>(null)
const overviewLoading = ref(false)
async function loadOverview() {
  overviewLoading.value = true
  try { overview.value = await auditApi.overview(rangeParams()) } finally { overviewLoading.value = false }
}
const statCards = computed(() => {
  const o = overview.value
  const v = (n?: number) => (o ? formatNum(n) : '-')
  return [
    { key: 'events', label: '审计事件', value: v(o?.totalEvents), sub: '时间范围内全部行为' },
    { key: 'users', label: '活跃用户', value: v(o?.users), sub: `${v(o?.devices)} 个智能体客户端` },
    { key: 'tasks', label: '涉及任务', value: v(o?.tasks), sub: `${v(o?.instructions)} 条任务指令` },
    { key: 'llm', label: '大模型调用', value: v(o?.llmCalls), sub: `Token ${v(o?.totalTokens)}` },
    { key: 'api', label: '外部 API 调用', value: v(o?.apiCalls), sub: `${v(o?.fileUploads)} 个上传文件` },
    { key: 'db', label: '数据库查询', value: v(o?.dbQueries), sub: '含 SQL 指令审计' },
    { key: 'artifact', label: '交付物', value: v(o?.artifacts), sub: `${v(o?.views)} 次查看 · ${v(o?.downloads)} 次下载` },
  ]
})

// 明细
const detailRows = ref<AuditEventItem[]>([])
const detailTotal = ref(0)
const detailPage = ref(1)
const detailSize = ref(20)
const detailLoading = ref(false)
async function loadDetails() {
  detailLoading.value = true
  try {
    const res = await auditApi.details({ ...rangeParams(), ...filters, page: detailPage.value, size: detailSize.value })
    detailRows.value = res.items; detailTotal.value = res.total
  } finally { detailLoading.value = false }
}
function handleDetailSizeChange() { detailPage.value = 1; loadDetails() }

// 按用户统计
const userStats = ref<AuditUserStat[]>([])
const userTotal = ref(0)
const userPage = ref(1)
const userSize = ref(12)
const userKeyword = ref('')
const usersLoading = ref(false)
async function loadUsers() {
  usersLoading.value = true
  try {
    const res = await auditApi.users({ ...rangeParams(), keyword: userKeyword.value.trim(), page: userPage.value, size: userSize.value })
    userStats.value = res.items; userTotal.value = res.total
  } finally { usersLoading.value = false }
}
function handleUserSearch() { userPage.value = 1; loadUsers() }
function handleUserSizeChange() { userPage.value = 1; loadUsers() }

// 数据库操作审计（由数据库集成模块迁入）
const dbAuditRows = ref<DbAudit[]>([])
const dbAuditTotal = ref(0)
const dbAuditPage = ref(1)
const dbAuditSize = ref(20)
const dbAuditLoading = ref(false)
async function loadDbAudits() {
  dbAuditLoading.value = true
  try {
    const res = await dbTemplatesApi.audits({ page: dbAuditPage.value, size: dbAuditSize.value })
    dbAuditRows.value = res.items
    dbAuditTotal.value = res.total
  } finally { dbAuditLoading.value = false }
}
function handleDbAuditSizeChange() { dbAuditPage.value = 1; loadDbAudits() }

function onTabChange(name: string | number) {
  if (name === 'users' && userStats.value.length === 0) loadUsers()
  if (name === 'detail' && detailRows.value.length === 0) loadDetails()
  if (name === 'dbaudit') loadDbAudits()
}

// 用户详情
const detailVisible = ref(false)
const userDetail = ref<any>(null)
const userDetailLoading = ref(false)
const detailSummaryCards = computed(() => {
  const s = userDetail.value?.summary
  if (!s) return []
  return [
    { label: '事件', value: formatNum(s.events) },
    { label: '任务', value: formatNum(s.tasks) },
    { label: '客户端', value: formatNum(s.devices) },
    { label: '指令', value: formatNum(s.instructions) },
    { label: '上传文件', value: formatNum(s.fileUploads) },
    { label: '外部 API', value: formatNum(s.apiCalls) },
    { label: '数据库 SQL', value: formatNum(s.dbQueries) },
    { label: '交付物', value: formatNum(s.artifacts) },
    { label: '查看/下载', value: `${s.views}/${s.downloads}` },
    { label: 'Token 消耗', value: formatNum(s.totalTokens) },
  ]
})
async function openUserDetail(u: AuditUserStat) {
  detailVisible.value = true
  userDetailLoading.value = true
  userDetail.value = null
  try { userDetail.value = await auditApi.userDetail(u.userId, rangeParams()) } finally { userDetailLoading.value = false }
}

async function handleSearch() {
  detailPage.value = 1
  userPage.value = 1
  if (activeTab.value === 'dbaudit') {
    await Promise.all([loadOverview(), loadDbAudits()])
    return
  }
  await Promise.all([loadOverview(), activeTab.value === 'users' ? loadUsers() : loadDetails()])
  if (activeTab.value === 'users') loadDetails()
}
function resetFilters() {
  filters.userId = ''; filters.deviceId = ''; filters.category = ''; filters.keyword = ''
  range.value = [new Date(Date.now() - 7 * 24 * 3600 * 1000), new Date()]
  userKeyword.value = ''
  detailPage.value = 1; userPage.value = 1
  handleSearch()
}
async function reloadAll() {
  loading.value = true
  try {
    await Promise.all([loadOverview(), loadDetails(), loadUsers()])
  } finally { loading.value = false }
}
onMounted(async () => {
  try { meta.users = []; meta.devices = []; meta.categories = []
    const m = await auditApi.meta(); meta.users = m.users; meta.devices = m.devices; meta.categories = m.categories
  } catch { ElMessage.warning('审计筛选项加载失败') }
  await Promise.all([loadOverview(), loadDetails(), loadUsers()])
})
</script>

<style scoped>
.page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 8px;
}
.audit-filters { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.audit-stats { display: grid; grid-template-columns: repeat(auto-fill, minmax(170px, 1fr)); gap: 8px; margin: 8px 0; }
.audit-stat { background: #fff; border: 1px solid var(--border-default); border-radius: var(--radius-md); padding: 10px 12px; animation: heti-card-in 0.18s ease both; }
.audit-stat-label { font-size: 11px; color: #888; }
.audit-stat-value { font-size: 20px; font-weight: 700; color: #191919; line-height: 1.3; }
.audit-stat-sub { font-size: 10px; color: #999; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.audit-grid { margin-top: 2px; }
.audit-card { gap: 5px !important; }
.audit-head-left { display: flex; align-items: center; gap: 6px; min-width: 0; }
.audit-cat { font-size: 10px; padding: 1px 6px; border-radius: 4px; background: rgba(7,193,96,0.1); color: #059b4d; white-space: nowrap; }
.cat-db { background: rgba(47,125,246,0.1); color: #2f7df6; }
.cat-api { background: rgba(255,159,10,0.14); color: #d78400; }
.cat-llm { background: rgba(142,91,232,0.12); color: #7a45d6; }
.cat-artifact, .cat-download, .cat-view { background: rgba(7,193,96,0.12); color: #059b4d; }
.cat-task, .cat-instruction { background: rgba(87,107,149,0.12); color: #576b95; }
.cat-file { background: rgba(0,168,112,0.1); color: #00865a; }
.audit-action { font-size: 13px; font-weight: 600; color: #191919; white-space: nowrap; }
.audit-time { font-size: 10px; color: #999; white-space: nowrap; }
.audit-target { font-size: 12px; color: #333; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.audit-detail { font-size: 11px; color: #666; line-height: 1.5; display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; word-break: break-all; }
.audit-meta { display: flex; flex-wrap: wrap; gap: 4px; }
.entity-tag { font-size: 10px; color: #666; background: #f5f6f7; border: 1px solid #eceef0; border-radius: 4px; padding: 1px 5px; max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.entity-tag.token, .token { color: #059b4d; }
.entity-tag.fail { color: #d93f3f; background: rgba(250,81,81,0.08); }
.audit-empty { padding: 30px 0; text-align: center; color: #999; font-size: 12px; }
.user-filter-row { display: flex; align-items: center; gap: 8px; margin-bottom: 8px; flex-wrap: wrap; }
.user-filter-row .el-pagination { margin-left: auto; }
.user-audit-grid { grid-template-columns: repeat(auto-fill, minmax(330px, 1fr)) !important; margin-top: 0; }
.user-audit-card { padding: 10px 12px !important; gap: 6px !important; }
.user-metrics { display: grid; grid-template-columns: repeat(5, 1fr); gap: 4px; }
.metric { background: #f7f8f8; border-radius: 6px; padding: 4px 3px; text-align: center; }
.metric b { display: block; font-size: 13px; color: #191919; line-height: 1.25; white-space: nowrap; }
.metric span { display: block; font-size: 9px; color: #888; white-space: nowrap; }
.metric.token b { color: #059b4d; }
.detail-summary { display: grid; grid-template-columns: repeat(5, 1fr); gap: 6px; margin-bottom: 10px; }
.detail-sum-cell { background: #f7f8f8; border-radius: 8px; padding: 7px 6px; text-align: center; }
.detail-sum-cell b { display: block; font-size: 14px; color: #191919; }
.detail-sum-cell span { font-size: 10px; color: #888; }
.device-list { display: flex; flex-direction: column; gap: 6px; }
.device-item { display: flex; justify-content: space-between; align-items: center; gap: 10px; background: #f7f8f8; border-radius: 8px; padding: 8px 10px; font-size: 12px; }
.device-name { font-weight: 600; color: #191919; }
.device-sub { font-size: 10px; color: #888; }
.device-count { font-size: 11px; color: #059b4d; white-space: nowrap; }
.task-audit-card { border: 1px solid #ececec; border-radius: 10px; padding: 10px 12px; margin-bottom: 8px; background: #fff; }
.task-audit-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.task-audit-title { font-size: 13px; font-weight: 600; color: #191919; }
.task-audit-meta { display: flex; flex-wrap: wrap; gap: 4px 12px; font-size: 11px; color: #888; margin: 4px 0 6px; }
.audit-line { display: flex; gap: 8px; font-size: 11px; padding: 4px 0; border-top: 1px dashed #eee; }
.line-label { flex: 0 0 74px; color: #888; white-space: nowrap; }
.line-item { color: #333; word-break: break-all; line-height: 1.6; margin-bottom: 2px; }
.sql-line { font-size: 10px; color: #555; background: #f6f7f8; border-radius: 4px; padding: 3px 5px; margin-top: 2px; }
.mono { font-family: var(--font-mono); }

.audit-list {
  border: 1px solid var(--border-default);
  border-radius: 8px;
  overflow: hidden;
  min-width: 0;
}
.audit-list-head,
.audit-list-row {
  display: grid;
  gap: 8px;
  padding: 7px 10px;
  align-items: start;
  font-size: 12px;
  min-width: 0;
}
.audit-list-head {
  background: #f7f8f8;
  color: var(--text-secondary);
  position: sticky;
  top: 0;
  z-index: 1;
}
.audit-list-row { border-top: 1px solid var(--border-default); }
.audit-list.detail .audit-list-head,
.audit-list.detail .audit-list-row {
  grid-template-columns: 126px 92px minmax(120px, 160px) 110px minmax(0, 1.1fr) minmax(0, 1.5fr) 56px;
}
.audit-list.db-list .audit-list-head,
.audit-list.db-list .audit-list-row {
  grid-template-columns: 126px minmax(110px, 150px) 84px minmax(110px, 140px) minmax(0, 1.8fr) 96px 56px;
}
.col-time { white-space: nowrap; color: var(--text-secondary); }
.col-ellipsis { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; min-width: 0; }
.audit-sub { display: block; color: var(--text-secondary); font-size: 11px; margin-top: 2px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.audit-sub-inline { color: var(--text-secondary); font-size: 11px; white-space: nowrap; }
</style>
