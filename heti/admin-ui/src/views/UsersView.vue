<template>
  <div class="page page-fill">
    <div class="page-header">
      <div>
        <h1 class="page-title">用户管理</h1>
        <p class="page-desc">查看与管理移动端注册用户，支持编辑姓名、调整所属组织与启停账号</p>
      </div>
    </div>

    <div class="page-card list-fill">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input
            v-model="filters.keyword"
            placeholder="搜索手机号 / 姓名"
            clearable
            style="width: 240px"
            :prefix-icon="Search"
            @clear="handleSearch"
            @keyup.enter="handleSearch"
          />
          <el-select v-model="filters.status" placeholder="状态" clearable style="width: 140px" @change="handleSearch">
            <el-option label="启用" value="active" />
            <el-option label="停用" value="disabled" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="Refresh" @click="resetFilters">重置</el-button>
        </div>
        <div class="toolbar-right">
          <el-pagination
            v-model:current-page="page"
            v-model:page-size="size"
            :total="total"
            :page-sizes="[10, 20, 50]"
            layout="total, sizes, prev, pager, next"
            background
            size="small"
            @current-change="load"
            @size-change="handleSizeChange"
          />
        </div>
      </div>

      <div class="list-scroll">
      <div v-loading="loading" class="entity-grid">
        <div v-for="row in rows" :key="row.id" class="entity-card">
          <div class="entity-head">
            <div>
              <div class="entity-title">{{ row.name || row.nickname || '未设置姓名' }}</div>
              <div class="entity-sub mono">{{ row.phone || '-' }}</div>
            </div>
            <StatusTag :status="row.status || 'active'" />
          </div>
          <div class="entity-tags">
            <el-tag size="small" effect="plain" type="info">智能体客户端 {{ row.deviceCount ?? 0 }}</el-tag>
            <el-tag size="small" effect="plain" type="info">任务 {{ row.taskCount ?? 0 }}</el-tag>
            <el-tag size="small" effect="plain" :type="row.orgName ? 'success' : 'info'">{{ row.orgName || '未分配组织' }}</el-tag>
          </div>
          <div class="entity-fields">
            <div class="entity-field">
              <span class="k">最近登录</span>
              <span class="v">{{ formatDateTime(row.lastLoginAt) }}</span>
            </div>
            <div class="entity-field">
              <span class="k">注册时间</span>
              <span class="v">{{ formatDateTime(row.createdAt) }}</span>
            </div>
          </div>
          <div class="entity-actions">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button
              link
              :type="row.status === 'disabled' ? 'success' : 'warning'"
              :loading="row._toggling"
              @click="toggleStatus(row)"
            >
              {{ row.status === 'disabled' ? '启用' : '停用' }}
            </el-button>
          </div>
        </div>
      </div>

      <el-empty v-if="!loading && rows.length === 0" description="暂无用户数据" />
      </div>

    </div>

    <el-dialog v-model="editVisible" title="编辑用户" width="460px" :close-on-click-modal="false">
      <el-form ref="editFormRef" :model="editForm" :rules="editRules" label-width="80px">
        <el-form-item label="手机号">
          <el-input :model-value="editForm.phone" disabled />
        </el-form-item>
        <el-form-item label="姓名" prop="nickname">
          <el-input v-model="editForm.nickname" maxlength="30" show-word-limit placeholder="请输入姓名" />
        </el-form-item>
        <el-form-item label="所属组织" prop="orgId">
          <el-select v-model="editForm.orgId" clearable placeholder="未分配组织" style="width: 100%">
            <el-option v-for="o in orgOptions" :key="o.id" :label="o.label" :value="o.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-radio-group v-model="editForm.status">
            <el-radio value="active">启用</el-radio>
            <el-radio value="disabled">停用</el-radio>
          </el-radio-group>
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
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Search, Refresh } from '@element-plus/icons-vue'
import { usersApi, orgsApi } from '@/api'
import type { OrgNode } from '@/api/types'
import type { UserItem } from '@/api/types'
import { formatDateTime } from '@/utils/format'
import StatusTag from '@/components/StatusTag.vue'

type Row = UserItem & { _toggling?: boolean }

const loading = ref(false)
const saving = ref(false)
const rows = ref<Row[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)

const filters = reactive({
  keyword: '',
  status: '' as '' | 'active' | 'disabled',
})

async function load() {
  loading.value = true
  try {
    const res = await usersApi.list({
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

// edit
const orgOptions = ref<{ id: string; label: string; name: string }[]>([])
function flattenOrgs(nodes: OrgNode[], depth = 0): { id: string; label: string; name: string }[] {
  const out: { id: string; label: string; name: string }[] = []
  nodes.forEach((n) => {
    out.push({ id: n.id, label: '　'.repeat(depth) + n.name, name: n.name })
    if (n.children?.length) out.push(...flattenOrgs(n.children, depth + 1))
  })
  return out
}
async function loadOrgs() {
  try { orgOptions.value = flattenOrgs(await orgsApi.tree()) } catch { orgOptions.value = [] }
}

const editVisible = ref(false)
const editFormRef = ref<FormInstance>()
const editForm = reactive({
  id: '',
  orgId: '',
  phone: '',
  nickname: '',
  status: 'active' as 'active' | 'disabled',
})
const editRules: FormRules = {
  nickname: [{ required: true, message: '请输入姓名', trigger: 'blur' }],
  status: [{ required: true, message: '请选择状态', trigger: 'change' }],
}

function openEdit(row: UserItem) {
  editForm.id = row.id
  editForm.phone = row.phone || ''
  editForm.nickname = row.name || row.nickname || ''
  editForm.orgId = row.orgId || ''
  editForm.status = (row.status as 'active' | 'disabled') || 'active'
  editVisible.value = true
}

async function saveEdit() {
  if (!editFormRef.value) return
  await editFormRef.value.validate()
  saving.value = true
  try {
    await usersApi.update(editForm.id, { name: editForm.nickname.trim(), status: editForm.status, orgId: editForm.orgId || '' })
    ElMessage.success('保存成功')
    editVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function toggleStatus(row: Row) {
  const next = row.status === 'disabled' ? 'active' : 'disabled'
  const label = next === 'disabled' ? '停用' : '启用'
  try {
    row._toggling = true
    await usersApi.update(row.id, { status: next, nickname: row.nickname })
    ElMessage.success(`已${label}`)
    load()
  } finally {
    row._toggling = false
  }
}

onMounted(() => { load(); loadOrgs() })
</script>

<style scoped>
.page-header {
  margin-bottom: 8px;
}
</style>
