<template>
  <div class="page page-fill">
    <div class="page-header">
      <div>
        <h1 class="page-title">组织架构</h1>
        <p class="page-desc">维护组织树（新增 / 删除 / 修改），并管理用户的所属组织</p>
      </div>
    </div>

    <el-row :gutter="10" class="org-row">
      <el-col :xs="24" :md="6" class="org-col">
        <div class="page-card">
          <div class="card-header">
            <div>
              <div class="card-title-plain">组织树</div>
              <div class="card-sub">点击组织查看成员</div>
            </div>
            <div class="header-actions">
              <el-button size="small" type="primary" :icon="Plus" @click="openCreate(null)">新增根组织</el-button>
              <el-button size="small" :icon="Refresh" :loading="treeLoading" @click="loadTree">刷新</el-button>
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
                <span class="org-count">{{ countUsers(data) }} 人</span>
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
              <div class="card-title-plain">{{ selectedNode ? selectedNode.name + ' · 成员' : '全部成员' }}</div>
              <div class="card-sub">共 {{ filteredUsers.length }} 人，可直接调整成员所属组织</div>
            </div>
            <div class="member-filters">
              <el-input
                v-model="memberKeyword"
                placeholder="姓名 / 手机号"
                clearable
                style="width: 190px"
                :prefix-icon="Search"
                @clear="applyMemberFilters"
                @keyup.enter="applyMemberFilters"
              />
              <el-select
                v-model="memberStatus"
                placeholder="全部状态"
                clearable
                style="width: 120px"
                @change="applyMemberFilters"
              >
                <el-option label="启用" value="active" />
                <el-option label="停用" value="disabled" />
              </el-select>
              <el-button type="primary" :icon="Search" @click="applyMemberFilters">查询</el-button>
              <el-button :icon="Refresh" @click="resetMemberFilters">重置</el-button>
            </div>
          </div>

          <div class="member-toolbar">
            <span class="member-toolbar-tip">按选中组织展示成员，支持姓名、手机号与状态筛选</span>
            <div class="member-toolbar-right">
              <el-pagination
                v-model:current-page="memberPage"
                v-model:page-size="memberPageSize"
                :total="filteredUsers.length"
                :page-sizes="[12, 24, 48]"
                :pager-count="5"
                layout="total, sizes, prev, pager, next"
                background
                size="small"
                @size-change="memberPage = 1"
              />
              <el-button size="small" :icon="Refresh" :loading="userLoading" @click="loadUsers">刷新</el-button>
            </div>
          </div>

          <div class="member-scroll">
            <div class="member-list">
              <div class="member-list-head">
                <span class="col-user">成员</span>
                <span class="col-org">所属组织</span>
                <span class="col-status">状态</span>
                <span class="col-meta">客户端 / 任务</span>
              </div>
              <div v-for="u in pagedMembers" :key="u.id" class="member-row">
                <div class="member-user">
                  <span class="member-avatar">{{ avatarText(u) }}</span>
                  <div class="member-user-main">
                    <div class="member-name">{{ u.name || u.nickname || '未设置姓名' }}</div>
                    <div class="member-phone mono">{{ u.phone }}</div>
                  </div>
                </div>
                <div class="member-org">
                  <el-select
                    v-model="u.orgId"
                    size="small"
                    clearable
                    placeholder="未分配组织"
                    style="width: 100%"
                    @change="(val: string) => updateUserOrg(u, val)"
                  >
                    <el-option v-for="o in orgOptions" :key="o.id" :label="o.label" :value="o.id" />
                  </el-select>
                </div>
                <div class="member-status"><StatusTag :status="u.status || 'active'" /></div>
                <div class="member-meta">
                  <span><b>{{ u.deviceCount ?? 0 }}</b> 客户端</span>
                  <span><b>{{ u.taskCount ?? 0 }}</b> 任务</span>
                </div>
              </div>
            </div>
            <el-empty v-if="!userLoading && filteredUsers.length === 0" description="没有匹配的成员" :image-size="60" />
          </div>
        </div>
      </el-col>
    </el-row>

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
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, onMounted, watch } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { orgsApi, usersApi } from '@/api'
import type { OrgNode, UserItem } from '@/api/types'
import StatusTag from '@/components/StatusTag.vue'

const tree = ref<OrgNode[]>([])
const treeLoading = ref(false)
const users = ref<UserItem[]>([])
const userLoading = ref(false)
const selectedId = ref<string | null>(null)
const memberKeyword = ref('')
const memberStatus = ref('')
const appliedKeyword = ref('')
const appliedStatus = ref('')

function flatten(nodes: OrgNode[], depth = 0): { id: string; label: string }[] {
  const out: { id: string; label: string }[] = []
  nodes.forEach((n) => {
    out.push({ id: n.id, label: '　'.repeat(depth) + n.name })
    if (n.children?.length) out.push(...flatten(n.children, depth + 1))
  })
  return out
}
const orgOptions = computed(() => flatten(tree.value))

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

function countUsers(node: OrgNode): number {
  const own = users.value.filter((u) => u.orgId === node.id).length
  const children = (node.children || []).reduce((sum, child) => sum + countUsers(child), 0)
  return own + children
}

const filteredUsers = computed(() => {
  let list = users.value
  const node = selectedNode.value
  if (node) {
    const ids = new Set(descendantIds(node))
    list = list.filter((u) => u.orgId && ids.has(u.orgId))
  }
  const keyword = appliedKeyword.value.trim().toLowerCase()
  if (keyword) {
    list = list.filter((u) => {
      const name = (u.name || u.nickname || '').toLowerCase()
      return name.includes(keyword) || (u.phone || '').includes(keyword)
    })
  }
  if (appliedStatus.value) {
    list = list.filter((u) => (u.status || 'active') === appliedStatus.value)
  }
  return list
})

const memberPage = ref(1)
const memberPageSize = ref(24)
const pagedMembers = computed(() => {
  const start = (memberPage.value - 1) * memberPageSize.value
  return filteredUsers.value.slice(start, start + memberPageSize.value)
})
watch(filteredUsers, () => {
  const maxPage = Math.max(1, Math.ceil(filteredUsers.value.length / memberPageSize.value))
  if (memberPage.value > maxPage) memberPage.value = maxPage
})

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
    const res = await usersApi.list({ page: 1, size: 200 })
    users.value = (res.items || []).map((u) => ({ ...u, orgId: u.orgId || '' }))
  } finally {
    userLoading.value = false
  }
}

function onSelect(data: OrgNode) {
  selectedId.value = selectedId.value === data.id ? null : data.id
  memberPage.value = 1
}

function applyMemberFilters() {
  appliedKeyword.value = memberKeyword.value.trim()
  appliedStatus.value = memberStatus.value
  memberPage.value = 1
}

function resetMemberFilters() {
  memberKeyword.value = ''
  memberStatus.value = ''
  appliedKeyword.value = ''
  appliedStatus.value = ''
  memberPage.value = 1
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
    await Promise.all([loadUsers(), loadTree()])
  } catch {
    await loadUsers()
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
  return flatten(tree.value)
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
  await Promise.all([loadTree(), loadUsers()])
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
.member-list { border: 1px solid var(--border-default); border-radius: 10px; overflow: hidden; background: var(--bg-card); }
.member-list-head, .member-row {
  display: grid;
  grid-template-columns: minmax(190px, 1.35fr) minmax(170px, 1.1fr) 88px 130px;
  gap: 12px;
  align-items: center;
}
.member-list-head {
  padding: 10px 14px;
  background: #fafbfa;
  border-bottom: 1px solid var(--border-default);
  font-size: 12px;
  color: var(--text-secondary);
}
.member-row { padding: 10px 14px; border-bottom: 1px solid #f0f1f0; }
.member-row:last-child { border-bottom: 0; }
.member-row:hover { background: rgba(7, 193, 96, 0.035); }
.member-user { display: flex; align-items: center; gap: 10px; min-width: 0; }
.member-avatar {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: rgba(7, 193, 96, 0.12);
  color: var(--brand-primary, #07C160);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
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
.member-org { min-width: 0; }
.member-status { justify-self: start; }
.member-meta { display: flex; gap: 14px; font-size: 11.5px; color: var(--text-secondary); white-space: nowrap; }
.member-meta b { color: var(--text-primary); font-weight: 600; }
@media (max-width: 1200px) {
  .member-filters { width: 100%; justify-content: flex-start; margin-top: 4px; }
  .member-list-head, .member-row {
    grid-template-columns: minmax(170px, 1.2fr) minmax(150px, 1fr) 80px 110px;
    gap: 10px;
  }
}
@media (max-width: 760px) {
  .member-list-head { display: none; }
  .member-row { grid-template-columns: 1fr; gap: 10px; padding: 12px; }
  .member-meta { justify-content: flex-start; }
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
