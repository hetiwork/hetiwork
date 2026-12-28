<template>
  <div class="page page-fill">
    <div class="page-header">
      <div>
        <h1 class="page-title">组织架构</h1>
        <p class="page-desc">维护组织树（新增 / 删除 / 修改）；点击左侧组织节点即可查看并管理该节点下的用户，支持包含下级组织</p>
      </div>
    </div>

    <el-row :gutter="10" class="org-row">
      <el-col :xs="24" :md="6" class="org-col">
        <div class="page-card">
          <div class="card-header">
            <div>
              <div class="card-title-plain">组织树</div>
              <div class="card-sub">点击组织节点查看该节点用户</div>
            </div>
            <div class="header-actions">
              <el-button size="small" type="primary" :icon="Plus" @click="openCreate(null)">新增根组织</el-button>
              <el-button size="small" :icon="Refresh" :loading="treeLoading" @click="reloadAll">刷新</el-button>
            </div>
          </div>
          <div class="tree-scroll">
            <el-tree
              :data="tree"
              node-key="id"
              default-expand-all
              :expand-on-click-node="false"
              highlight-current
              :current-node-key="selectedId || undefined"
              :props="{ children: 'children', label: 'name' }"
              @node-click="onSelect"
            >
              <template #default="{ data }">
                <div class="org-node">
                  <span class="org-name">{{ data.name }}</span>
                  <span class="org-count">{{ data.userCount ?? 0 }} 人</span>
                  <span class="org-count admin">管理员 {{ data.adminCount ?? 0 }}</span>
                  <span class="org-actions" @click.stop>
                    <el-dropdown trigger="click" placement="bottom-end" @command="onOrgCommand($event, data)">
                      <button type="button" class="org-more-btn" aria-label="更多操作">⋯</button>
                      <template #dropdown>
                        <el-dropdown-menu>
                          <el-dropdown-item command="add">新增子级</el-dropdown-item>
                          <el-dropdown-item command="edit">编辑</el-dropdown-item>
                          <el-dropdown-item command="delete" divided>
                            <span class="org-delete-text">删除</span>
                          </el-dropdown-item>
                        </el-dropdown-menu>
                      </template>
                    </el-dropdown>
                  </span>
                </div>
              </template>
            </el-tree>
            <el-empty v-if="!treeLoading && tree.length === 0" description="暂无组织" :image-size="60" />
          </div>
        </div>
      </el-col>

      <el-col :xs="24" :md="18" class="org-col">
        <div class="page-card">
          <div class="card-header member-header">
            <div>
              <div class="card-title-plain">{{ selectedNode ? selectedNode.name + ' · 用户' : '全部用户' }}</div>
              <div class="card-sub">
                <template v-if="selectedNode">
                  本节点直属 {{ selectedNode.userCount ?? 0 }} 人 · 管理该节点管理员 {{ selectedNode.adminCount ?? 0 }} 人 ·
                  {{ includeChildren ? '含下级组织' : '仅本节点' }}共 {{ total }} 人
                </template>
                <template v-else>当前账号可见范围内的全部用户，共 {{ total }} 人</template>
              </div>
            </div>
            <div class="member-filters">
              <el-switch
                v-model="includeChildren"
                active-text="包含下级组织"
                :disabled="!selectedId"
                @change="handleSearch"
              />
              <el-input
                v-model="filters.keyword"
                placeholder="姓名 / 手机号"
                clearable
                style="width: 180px"
                :prefix-icon="Search"
                @clear="handleSearch"
                @keyup.enter="handleSearch"
              />
              <el-select v-model="filters.status" placeholder="全部状态" clearable style="width: 120px" @change="handleSearch">
                <el-option label="启用" value="active" />
                <el-option label="停用" value="disabled" />
              </el-select>
              <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
              <el-button :icon="Refresh" @click="resetFilters">重置</el-button>
            </div>
          </div>

          <div class="member-toolbar">
            <span class="member-toolbar-tip">用户、组织成员与「组织架构」口径一致，可直接调整成员所属组织与账号状态</span>
            <div class="member-toolbar-right">
              <el-button size="small" type="primary" :icon="Plus" @click="openCreateUser">创建用户</el-button>
              <el-pagination
                v-model:current-page="page"
                v-model:page-size="pageSize"
                :total="total"
                :page-sizes="[10, 20, 50]"
                layout="total, sizes, prev, pager, next"
                background
                size="small"
                @current-change="loadUsers"
                @size-change="handleSizeChange"
              />
              <el-button size="small" :icon="Refresh" :loading="userLoading" @click="loadUsers">刷新</el-button>
            </div>
          </div>

          <div class="member-scroll">
            <el-table v-loading="userLoading" :data="rows" size="small" border style="width: 100%">
              <el-table-column label="用户" min-width="190">
                <template #default="{ row }">
                  <div class="member-user">
                    <span class="member-avatar">{{ avatarText(row) }}</span>
                    <div class="member-user-main">
                      <div class="member-name">{{ row.name || row.nickname || '未设置姓名' }}</div>
                      <div class="member-phone mono">{{ row.phone || '-' }}</div>
                    </div>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="昵称" min-width="110" show-overflow-tooltip>
                <template #default="{ row }">{{ row.nickname || '-' }}</template>
              </el-table-column>
              <el-table-column label="状态" width="96">
                <template #default="{ row }">
                  <StatusTag :status="row.status || 'active'" />
                </template>
              </el-table-column>
              <el-table-column label="客户端" width="88" align="center">
                <template #default="{ row }">{{ row.deviceCount ?? 0 }}</template>
              </el-table-column>
              <el-table-column label="任务" width="80" align="center">
                <template #default="{ row }">{{ row.taskCount ?? 0 }}</template>
              </el-table-column>
              <el-table-column label="所属组织" min-width="170">
                <template #default="{ row }">
                  <el-select
                    :model-value="row.orgId || ''"
                    size="small"
                    clearable
                    placeholder="未分配组织"
                    style="width: 100%"
                    @change="(val: string) => updateUserOrg(row, val)"
                  >
                    <el-option v-for="o in orgOptions" :key="o.id" :label="o.label" :value="o.id" />
                  </el-select>
                </template>
              </el-table-column>
              <el-table-column label="注册时间" width="150">
                <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
              </el-table-column>
              <el-table-column label="最后登录" width="150">
                <template #default="{ row }">{{ formatDateTime(row.lastLoginAt) }}</template>
              </el-table-column>
              <el-table-column label="操作" width="220" fixed="right">
                <template #default="{ row }">
                  <el-button link type="primary" @click="openEditUser(row)">编辑</el-button>
                  <el-button link type="primary" @click="openResetPassword(row)">重置密码</el-button>
                  <el-button
                    link
                    :type="row.status === 'disabled' ? 'success' : 'warning'"
                    @click="toggleUserStatus(row)"
                  >
                    {{ row.status === 'disabled' ? '启用' : '停用' }}
                  </el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-empty v-if="!userLoading && rows.length === 0" description="没有匹配的成员" :image-size="60" />
          </div>
        </div>
      </el-col>
    </el-row>

    <!-- 组织新增 / 编辑 -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="460px" :close-on-click-modal="false">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px" size="small">
        <el-form-item label="组织名称" prop="name">
          <el-input v-model="form.name" maxlength="40" show-word-limit placeholder="请输入组织名称" />
        </el-form-item>
        <el-form-item label="上级组织">
          <el-select v-model="form.parentId" clearable placeholder="无（作为根组织）" style="width: 100%">
            <el-option v-for="o in parentOptions" :key="o.id" :label="o.label" :value="o.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sortOrder" :min="0" :max="9999" controls-position="right" style="width: 140px" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button size="small" @click="dialogVisible = false">取消</el-button>
        <el-button size="small" type="primary" :loading="saving" @click="saveOrg">保存</el-button>
      </template>
    </el-dialog>

    <!-- 创建用户 -->
    <el-dialog v-model="userCreateVisible" title="创建用户" width="460px" :close-on-click-modal="false">
      <el-form ref="userCreateFormRef" :model="userCreateForm" :rules="userCreateRules" label-width="90px">
        <el-form-item label="手机号" prop="phone">
          <el-input v-model="userCreateForm.phone" maxlength="11" placeholder="请输入 11 位手机号" />
        </el-form-item>
        <el-form-item label="姓名" prop="name">
          <el-input v-model="userCreateForm.name" maxlength="30" show-word-limit placeholder="请输入姓名" />
        </el-form-item>
        <el-form-item label="初始密码" prop="password">
          <el-input v-model="userCreateForm.password" type="password" show-password placeholder="至少 6 位，用于账号密码登录" />
        </el-form-item>
        <el-form-item label="所属组织" prop="orgId">
          <el-select v-model="userCreateForm.orgId" clearable placeholder="未分配组织" style="width: 100%">
            <el-option v-for="o in orgOptions" :key="o.id" :label="o.label" :value="o.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-radio-group v-model="userCreateForm.status">
            <el-radio value="active">启用</el-radio>
            <el-radio value="disabled">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="userCreateVisible = false">取消</el-button>
        <el-button type="primary" :loading="userCreateSaving" @click="saveCreateUser">创建</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码 -->
    <el-dialog v-model="resetDialogVisible" title="重置密码" width="420px" :close-on-click-modal="false">
      <el-form ref="resetFormRef" :model="resetForm" :rules="resetRules" label-width="90px">
        <el-form-item label="用户">
          <span>{{ resetTarget ? (resetTarget.name || resetTarget.nickname || resetTarget.phone) + '（' + resetTarget.phone + '）' : '-' }}</span>
        </el-form-item>
        <el-form-item label="新密码" prop="password">
          <el-input v-model="resetForm.password" type="password" show-password placeholder="至少 6 位" />
        </el-form-item>
        <el-form-item label="确认密码" prop="confirm">
          <el-input v-model="resetForm.confirm" type="password" show-password placeholder="请再次输入新密码" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resetDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="resetSaving" @click="saveResetPassword">确认重置</el-button>
      </template>
    </el-dialog>

    <!-- 用户编辑 -->
    <el-dialog v-model="userDialogVisible" title="编辑用户" width="460px" :close-on-click-modal="false">
      <el-form ref="userFormRef" :model="userForm" :rules="userRules" label-width="80px">
        <el-form-item label="手机号">
          <el-input :model-value="userForm.phone" disabled />
        </el-form-item>
        <el-form-item label="姓名" prop="name">
          <el-input v-model="userForm.name" maxlength="30" show-word-limit placeholder="请输入姓名" />
        </el-form-item>
        <el-form-item label="所属组织" prop="orgId">
          <el-select v-model="userForm.orgId" clearable placeholder="未分配组织" style="width: 100%">
            <el-option v-for="o in orgOptions" :key="o.id" :label="o.label" :value="o.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-radio-group v-model="userForm.status">
            <el-radio value="active">启用</el-radio>
            <el-radio value="disabled">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="userDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="userSaving" @click="saveUser">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { orgsApi, usersApi } from '@/api'
import type { OrgNode, UserItem } from '@/api/types'
import { formatDateTime } from '@/utils/format'
import { flattenOrgOptions } from '@/utils/org'
import StatusTag from '@/components/StatusTag.vue'

const tree = ref<OrgNode[]>([])
const treeLoading = ref(false)
const rows = ref<UserItem[]>([])
const userLoading = ref(false)
const selectedId = ref<string | null>(null)
const includeChildren = ref(true)
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)

const filters = reactive({
  keyword: '',
  status: '' as '' | 'active' | 'disabled',
})

const orgOptions = computed(() => flattenOrgOptions(tree.value))

function findNode(nodes: OrgNode[], id: string): OrgNode | null {
  for (const n of nodes) {
    if (n.id === id) return n
    if (n.children?.length) {
      const hit = findNode(n.children, id)
      if (hit) return hit
    }
  }
  return null
}
const selectedNode = computed(() => (selectedId.value ? findNode(tree.value, selectedId.value) : null))

function descendantIds(node: OrgNode): string[] {
  const ids = [node.id]
  node.children?.forEach((c) => ids.push(...descendantIds(c)))
  return ids
}

async function loadTree() {
  treeLoading.value = true
  try {
    tree.value = await orgsApi.tree()
    if (selectedId.value && !findNode(tree.value, selectedId.value)) selectedId.value = null
  } finally {
    treeLoading.value = false
  }
}

async function loadUsers() {
  userLoading.value = true
  try {
    const res = await usersApi.list({
      page: page.value,
      size: pageSize.value,
      keyword: filters.keyword.trim() || undefined,
      status: filters.status || undefined,
      orgId: selectedId.value || undefined,
      includeChildren: selectedId.value ? includeChildren.value : undefined,
    })
    rows.value = res.items
    total.value = res.total
  } finally {
    userLoading.value = false
  }
}

async function reloadAll() {
  await Promise.all([loadTree(), loadUsers()])
}

function onSelect(data: OrgNode) {
  selectedId.value = selectedId.value === data.id ? null : data.id
  page.value = 1
  loadUsers()
}

function handleSearch() {
  page.value = 1
  loadUsers()
}

function handleSizeChange() {
  page.value = 1
  loadUsers()
}

function resetFilters() {
  filters.keyword = ''
  filters.status = ''
  includeChildren.value = true
  handleSearch()
}

function avatarText(u: UserItem): string {
  const name = (u.name || u.nickname || '').trim()
  if (name) return name.slice(0, 1)
  return (u.phone || '?').slice(-2)
}

function onOrgCommand(command: string, node: OrgNode) {
  if (command === 'add') openCreate(node)
  else if (command === 'edit') openEdit(node)
  else if (command === 'delete') removeOrg(node)
}

async function updateUserOrg(row: UserItem, val: string) {
  try {
    await usersApi.update(row.id, { orgId: val || '' })
    ElMessage.success(`已将「${row.name || row.nickname || row.phone}」调整到${val ? '新组织' : '未分配组织'}`)
    await reloadAll()
  } catch {
    await loadUsers()
  }
}

async function toggleUserStatus(row: UserItem) {
  const next = row.status === 'disabled' ? 'active' : 'disabled'
  await usersApi.update(row.id, { status: next, nickname: row.nickname })
  ElMessage.success(next === 'disabled' ? '已停用' : '已启用')
  await reloadAll()
}

// 创建用户
const userCreateVisible = ref(false)
const userCreateSaving = ref(false)
const userCreateFormRef = ref<FormInstance>()
const userCreateForm = reactive({
  phone: '',
  name: '',
  password: '',
  orgId: '',
  status: 'active' as 'active' | 'disabled',
})
const userCreateRules: FormRules = {
  phone: [
    { required: true, message: '请输入手机号', trigger: 'blur' },
    { pattern: /^1[3-9]\d{9}$/, message: '手机号格式不正确', trigger: 'blur' },
  ],
  name: [{ required: true, message: '请输入姓名', trigger: 'blur' }],
  password: [
    { required: true, message: '请输入初始密码', trigger: 'blur' },
    { min: 6, message: '密码至少 6 位', trigger: 'blur' },
  ],
  status: [{ required: true, message: '请选择状态', trigger: 'change' }],
}

function openCreateUser() {
  userCreateForm.phone = ''
  userCreateForm.name = ''
  userCreateForm.password = ''
  userCreateForm.orgId = selectedId.value || ''
  userCreateForm.status = 'active'
  userCreateVisible.value = true
}

async function saveCreateUser() {
  if (!userCreateFormRef.value) return
  await userCreateFormRef.value.validate()
  userCreateSaving.value = true
  try {
    await usersApi.create({
      phone: userCreateForm.phone.trim(),
      name: userCreateForm.name.trim(),
      password: userCreateForm.password,
      orgId: userCreateForm.orgId || '',
      status: userCreateForm.status,
    })
    ElMessage.success('用户已创建')
    userCreateVisible.value = false
    await reloadAll()
  } finally {
    userCreateSaving.value = false
  }
}

// 重置密码
const resetDialogVisible = ref(false)
const resetSaving = ref(false)
const resetTarget = ref<UserItem | null>(null)
const resetFormRef = ref<FormInstance>()
const resetForm = reactive({ password: '', confirm: '' })
const resetRules: FormRules = {
  password: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, message: '密码至少 6 位', trigger: 'blur' },
  ],
  confirm: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (_r, v, cb) => {
        if (v !== resetForm.password) cb(new Error('两次输入的新密码不一致'))
        else cb()
      },
      trigger: 'blur',
    },
  ],
}

function openResetPassword(row: UserItem) {
  resetTarget.value = row
  resetForm.password = ''
  resetForm.confirm = ''
  resetDialogVisible.value = true
}

async function saveResetPassword() {
  if (!resetFormRef.value || !resetTarget.value) return
  await resetFormRef.value.validate()
  resetSaving.value = true
  try {
    await usersApi.resetPassword(resetTarget.value.id, resetForm.password)
    ElMessage.success(`已重置「${resetTarget.value.name || resetTarget.value.nickname || resetTarget.value.phone}」的密码`)
    resetDialogVisible.value = false
  } finally {
    resetSaving.value = false
  }
}

// 用户编辑
const userDialogVisible = ref(false)
const userSaving = ref(false)
const userFormRef = ref<FormInstance>()
const userForm = reactive({
  id: '',
  phone: '',
  name: '',
  orgId: '',
  status: 'active' as 'active' | 'disabled',
})
const userRules: FormRules = {
  name: [{ required: true, message: '请输入姓名', trigger: 'blur' }],
  status: [{ required: true, message: '请选择状态', trigger: 'change' }],
}

function openEditUser(row: UserItem) {
  userForm.id = row.id
  userForm.phone = row.phone || ''
  userForm.name = row.name || row.nickname || ''
  userForm.orgId = row.orgId || ''
  userForm.status = (row.status as 'active' | 'disabled') || 'active'
  userDialogVisible.value = true
}

async function saveUser() {
  if (!userFormRef.value) return
  await userFormRef.value.validate()
  userSaving.value = true
  try {
    await usersApi.update(userForm.id, {
      name: userForm.name.trim(),
      status: userForm.status,
      orgId: userForm.orgId || '',
    })
    ElMessage.success('保存成功')
    userDialogVisible.value = false
    await reloadAll()
  } finally {
    userSaving.value = false
  }
}

// 组织编辑
const dialogVisible = ref(false)
const saving = ref(false)
const editingId = ref<string | null>(null)
const formRef = ref<FormInstance>()
const form = reactive<{ name: string; parentId: string | null; sortOrder: number }>({
  name: '', parentId: null, sortOrder: 0,
})
const rules: FormRules = {
  name: [{ required: true, message: '请输入组织名称', trigger: 'blur' }],
}
const dialogTitle = computed(() => (editingId.value ? '编辑组织' : '新增组织'))

const parentOptions = computed(() => {
  const exclude = new Set<string>()
  if (editingId.value) {
    const self = findNode(tree.value, editingId.value)
    if (self) descendantIds(self).forEach((id) => exclude.add(id))
  }
  return orgOptions.value
    .filter((o) => !exclude.has(o.id))
    .map((o) => ({ id: o.id, label: o.label.replace(/^　+/, '') }))
})

function openCreate(parent: OrgNode | null) {
  editingId.value = null
  form.name = ''
  form.parentId = parent?.id || null
  form.sortOrder = 0
  dialogVisible.value = true
}

function openEdit(node: OrgNode) {
  editingId.value = node.id
  form.name = node.name
  form.parentId = node.parentId || null
  form.sortOrder = node.sortOrder ?? 0
  dialogVisible.value = true
}

async function saveOrg() {
  if (!formRef.value) return
  await formRef.value.validate()
  saving.value = true
  try {
    if (editingId.value) {
      await orgsApi.update(editingId.value, { name: form.name.trim(), parentId: form.parentId || null, sortOrder: form.sortOrder })
      ElMessage.success('组织已更新')
    } else {
      await orgsApi.create({ name: form.name.trim(), parentId: form.parentId || null, sortOrder: form.sortOrder })
      ElMessage.success('组织已创建')
    }
    dialogVisible.value = false
    await loadTree()
  } finally {
    saving.value = false
  }
}

async function removeOrg(node: OrgNode) {
  await ElMessageBox.confirm(
    `确认删除组织「${node.name}」？删除后其成员将变为未分配组织，且需先删除下级组织。`,
    '删除组织',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
  )
  await orgsApi.remove(node.id)
  ElMessage.success('组织已删除')
  if (selectedId.value === node.id) selectedId.value = null
  await reloadAll()
}

onMounted(() => { loadTree(); loadUsers() })
</script>

<style scoped>
.org-row { align-items: stretch; flex: 1; min-height: 0; overflow: hidden; }
.org-col { display: flex; min-height: 0; height: 100%; max-height: 100%; overflow: hidden; }
.member-header { align-items: flex-start; flex-wrap: wrap; gap: 10px; }
.member-filters { display: flex; align-items: center; justify-content: flex-end; gap: 8px; flex-wrap: wrap; }
.member-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 4px 0 10px; flex-shrink: 0; flex-wrap: wrap; }
.member-toolbar-tip { font-size: 12px; color: var(--text-secondary); }
.member-toolbar-right { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.member-user { display: flex; align-items: center; gap: 10px; min-width: 0; }
.member-avatar {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: rgba(7, 193, 96, 0.12);
  color: var(--brand-primary, #07C160);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 600;
  flex-shrink: 0;
}
.member-user-main { min-width: 0; }
.member-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.member-phone { font-size: 11.5px; color: var(--text-secondary); margin-top: 2px; }
@media (max-width: 1200px) {
  .member-filters { width: 100%; justify-content: flex-start; margin-top: 4px; }
}
@media (max-width: 992px) {
  .org-row { overflow: visible; }
  .org-col { height: auto; max-height: none; }
}
.org-row .page-card {
  flex: 1;
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
}
.tree-scroll, .member-scroll { flex: 1; min-height: 0; overflow-y: auto; overflow-x: hidden; padding-right: 4px; }
.org-row .card-header { flex-shrink: 0; }
.org-node {
  flex: 1;
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: 12px;
  padding-right: 4px;
}
.org-name { color: #191919; font-weight: 500; white-space: nowrap; }
.org-count { color: #999; font-size: 11px; }
.org-count.admin { color: #b08d4a; }
.org-actions { margin-left: auto; display: inline-flex; align-items: center; opacity: 0.85; }
.org-more-btn {
  border: none;
  background: transparent;
  color: #666;
  cursor: pointer;
  width: 24px;
  height: 22px;
  line-height: 20px;
  padding: 0;
  border-radius: 5px;
  font-size: 16px;
}
.org-more-btn:hover { background: rgba(0, 0, 0, 0.06); color: #191919; }
.org-delete-text { color: var(--el-color-danger); }
:deep(.el-tree-node__content) { height: 32px; border-radius: 6px; }
:deep(.el-tree-node__content:hover) { background: rgba(7,193,96,0.08); }
:deep(.el-tree-node.is-current > .el-tree-node__content) { background: rgba(7,193,96,0.12); }
</style>
