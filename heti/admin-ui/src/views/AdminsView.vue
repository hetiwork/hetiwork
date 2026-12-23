<template>
  <div class="page page-fill">
    <div class="page-header">
      <div>
        <h1 class="page-title">管理员管理</h1>
        <p class="page-desc">管理后台账号：创建、编辑、启用/停用、分配可管理的组织节点（含下级）与可操作的功能模块；超级管理员不受组织与模块限制</p>
      </div>
      <el-button v-if="canWrite" type="primary" :icon="Plus" @click="openCreate">新建管理员</el-button>
    </div>

    <div class="page-card list-fill">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input
            v-model="filters.keyword"
            placeholder="搜索用户名 / 姓名"
            clearable
            style="width: 220px"
            :prefix-icon="Search"
            @clear="handleSearch"
            @keyup.enter="handleSearch"
          />
          <el-select v-model="filters.status" placeholder="状态" clearable style="width: 130px" @change="handleSearch">
            <el-option label="启用" value="active" />
            <el-option label="停用" value="disabled" />
          </el-select>
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="Refresh" @click="resetFilters">重置</el-button>
        </div>
        <div class="toolbar-right">
          <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        </div>
      </div>

      <div class="list-scroll">
        <el-table v-loading="loading" :data="rows" size="small" border style="width: 100%">
          <el-table-column label="用户名" min-width="160">
            <template #default="{ row }">
              <div class="admin-user">
                <span class="admin-name mono">{{ row.username }}</span>
                <el-tag v-if="row.isSuper" size="small" type="success" effect="light">超级管理员</el-tag>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="name" label="姓名" min-width="120" show-overflow-tooltip />
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <StatusTag :status="row.status || 'active'" />
            </template>
          </el-table-column>
          <el-table-column label="所属组织" min-width="220">
            <template #default="{ row }">
              <template v-if="row.isSuper">
                <el-tag size="small" effect="plain" type="success">全部组织</el-tag>
              </template>
              <template v-else-if="row.orgNames && row.orgNames.length">
                <el-tag v-for="n in row.orgNames" :key="n" size="small" effect="plain" class="org-tag">{{ n }}</el-tag>
              </template>
              <span v-else class="muted">未分配</span>
            </template>
          </el-table-column>
          <el-table-column label="可操作模块" min-width="260">
            <template #default="{ row }">
              <template v-if="row.isSuper">
                <span class="muted">全部模块</span>
              </template>
              <template v-else-if="row.modules && row.modules.length">
                <el-tag v-for="m in row.modules" :key="m" size="small" effect="plain" type="info" class="module-tag">
                  {{ moduleLabel(m) }}
                </el-tag>
              </template>
              <span v-else class="muted">仅概览页</span>
            </template>
          </el-table-column>
          <el-table-column label="创建时间" width="150">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column v-if="canWrite" label="操作" width="200" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
              <el-button
                link
                :type="row.status === 'disabled' ? 'success' : 'warning'"
                :disabled="row.id === currentId"
                @click="toggleStatus(row)"
              >
                {{ row.status === 'disabled' ? '启用' : '禁用' }}
              </el-button>
              <el-button link type="danger" :disabled="row.isSuper || row.id === currentId" @click="remove(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="table-footer">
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
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑管理员' : '新建管理员'" width="640px" :close-on-click-modal="false">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px">
        <el-form-item label="用户名" prop="username">
          <el-input v-model="form.username" :disabled="!!editingId" placeholder="登录账号，创建后不可修改" maxlength="40" />
        </el-form-item>
        <el-form-item label="密码" prop="password">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            :placeholder="editingId ? '留空表示不修改密码' : '至少 8 位'"
            autocomplete="new-password"
          />
        </el-form-item>
        <el-form-item label="姓名" prop="name">
          <el-input v-model="form.name" placeholder="管理员姓名" maxlength="40" show-word-limit />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-radio-group v-model="form.status">
            <el-radio value="active">启用</el-radio>
            <el-radio value="disabled">禁用</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="组织范围">
          <div class="tree-box">
            <el-tree
              ref="orgTreeRef"
              :data="orgTree"
              node-key="id"
              show-checkbox
              default-expand-all
              :check-strictly="false"
              :props="{ label: 'name', children: 'children' }"
              empty-text="暂无组织"
            />
          </div>
          <div class="field-hint">勾选组织节点后，该管理员可管理所选节点及其全部下级组织的用户与资源；不勾选则无组织范围。</div>
        </el-form-item>
        <el-form-item label="模块权限">
          <el-checkbox-group v-model="form.modules" class="module-group">
            <el-checkbox v-for="m in moduleOptions" :key="m.key" :value="m.key">{{ m.label }}</el-checkbox>
          </el-checkbox-group>
          <div class="field-hint">不勾选任何模块时，该管理员登录后仅可访问平台概览与个人信息。</div>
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
import { computed, reactive, ref, onMounted, nextTick } from 'vue'
import { ElMessage, ElMessageBox, ElTree, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Search, Refresh } from '@element-plus/icons-vue'
import { adminsApi, orgsApi } from '@/api'
import type { AdminItem, AdminModule, OrgNode } from '@/api/types'
import { formatDateTime } from '@/utils/format'
import { useAuthStore } from '@/stores/auth'
import StatusTag from '@/components/StatusTag.vue'

const auth = useAuthStore()
/** 增删改仅超管可执行；非超管只读 */
const canWrite = computed(() => auth.isSuper)
const currentId = computed(() => auth.user?.id || '')

const loading = ref(false)
const saving = ref(false)
const rows = ref<AdminItem[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)

const filters = reactive({
  keyword: '',
  status: '' as '' | 'active' | 'disabled',
})

const moduleOptions = ref<AdminModule[]>([])
const orgTree = ref<OrgNode[]>([])

const moduleMap = computed(() => {
  const map: Record<string, string> = {}
  moduleOptions.value.forEach((m) => { map[m.key] = m.label })
  return map
})

function moduleLabel(key: string): string {
  return moduleMap.value[key] || key
}

async function load() {
  loading.value = true
  try {
    const res = await adminsApi.list({
      page: page.value,
      size: size.value,
      keyword: filters.keyword.trim() || undefined,
      status: filters.status || undefined,
    })
    rows.value = res.items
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

async function loadMeta() {
  try {
    moduleOptions.value = await adminsApi.modules()
  } catch {
    moduleOptions.value = []
  }
  try {
    orgTree.value = await orgsApi.tree()
  } catch {
    orgTree.value = []
  }
}

// 新建 / 编辑
const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const formRef = ref<FormInstance>()
const orgTreeRef = ref<InstanceType<typeof ElTree>>()

const form = reactive({
  username: '',
  password: '',
  name: '',
  status: 'active' as 'active' | 'disabled',
  modules: [] as string[],
})

const rules: FormRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  name: [{ required: true, message: '请输入姓名', trigger: 'blur' }],
  password: [
    {
      validator: (_r, v, cb) => {
        const text = String(v || '')
        if (!editingId.value && !text) return cb(new Error('请输入密码'))
        if (text && text.length < 8) return cb(new Error('密码至少 8 位'))
        cb()
      },
      trigger: 'blur',
    },
  ],
  status: [{ required: true, message: '请选择状态', trigger: 'change' }],
}

function setCheckedOrgs(ids: string[]) {
  nextTick(() => {
    orgTreeRef.value?.setCheckedKeys(ids, false)
  })
}

function openCreate() {
  editingId.value = null
  form.username = ''
  form.password = ''
  form.name = ''
  form.status = 'active'
  form.modules = []
  dialogVisible.value = true
  setCheckedOrgs([])
}

function openEdit(row: AdminItem) {
  editingId.value = row.id
  form.username = row.username
  form.password = ''
  form.name = row.name || ''
  form.status = (row.status as 'active' | 'disabled') || 'active'
  form.modules = [...(row.modules || [])]
  dialogVisible.value = true
  setCheckedOrgs([...(row.orgIds || [])])
}

async function save() {
  if (!formRef.value) return
  await formRef.value.validate()
  const orgIds = (orgTreeRef.value?.getCheckedKeys(false) || []).map((k) => String(k))
  saving.value = true
  try {
    if (editingId.value) {
      const payload: {
        name: string
        status: 'active' | 'disabled'
        orgIds: string[]
        modules: string[]
        password?: string
      } = {
        name: form.name.trim(),
        status: form.status,
        orgIds,
        modules: form.modules,
      }
      if (form.password.trim()) payload.password = form.password.trim()
      await adminsApi.update(editingId.value, payload)
      ElMessage.success('已更新')
    } else {
      await adminsApi.create({
        username: form.username.trim(),
        password: form.password.trim(),
        name: form.name.trim(),
        status: form.status,
        orgIds,
        modules: form.modules,
      })
      ElMessage.success('已创建')
    }
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function toggleStatus(row: AdminItem) {
  const next = row.status === 'disabled' ? 'active' : 'disabled'
  if (next === 'disabled' && row.id === currentId.value) {
    ElMessage.warning('不能禁用当前登录账号')
    return
  }
  await adminsApi.update(row.id, { status: next })
  ElMessage.success(next === 'disabled' ? '已禁用' : '已启用')
  load()
}

async function remove(row: AdminItem) {
  if (row.isSuper) {
    ElMessage.warning('超级管理员不可删除')
    return
  }
  await ElMessageBox.confirm(`确认删除管理员「${row.name || row.username}」？删除后该账号将无法登录后台。`, '删除确认', {
    type: 'warning',
    confirmButtonText: '删除',
    cancelButtonText: '取消',
  })
  await adminsApi.remove(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(() => {
  loadMeta()
  load()
})
</script>

<style scoped>
.admin-user { display: flex; align-items: center; gap: 6px; }
.admin-name { font-weight: 600; }
.org-tag, .module-tag { margin: 2px 4px 2px 0; }
.tree-box {
  width: 100%;
  max-height: 220px;
  overflow: auto;
  border: 1px solid var(--border-default);
  border-radius: 8px;
  padding: 6px 8px;
  background: var(--bg-card);
}
.module-group { display: flex; flex-wrap: wrap; gap: 4px 12px; }
.table-footer { display: flex; justify-content: flex-end; padding-top: 10px; }
</style>
