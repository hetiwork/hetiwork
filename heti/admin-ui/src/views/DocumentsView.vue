<template>
  <div class="page page-fill">
    <div class="page-header">
      <div>
        <h1 class="page-title">文档中心</h1>
        <p class="page-desc">管理员维护的标准文档：上传后自动转 Markdown、按标题切片、生成摘要，发布后供 AI 检索引用</p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openUpload">上传文档</el-button>
    </div>

    <div class="page-card list-fill">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input v-model="keyword" placeholder="搜索标题 / 摘要 / 标签" clearable style="width: 260px" :prefix-icon="Search" />
          <el-select
            v-model="tagFilter"
            multiple
            clearable
            filterable
            collapse-tags
            collapse-tags-tooltip
            placeholder="按标签筛选（可多选）"
            style="width: 260px"
          >
            <el-option v-for="t in allTags" :key="t" :label="t" :value="t" />
          </el-select>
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
        <div v-loading="loading" class="entity-grid entity-grid-wide">
          <div v-for="row in filteredRows" :key="row.id" class="entity-card">
            <div class="entity-head">
              <div>
                <div class="entity-title">{{ row.title }}</div>
                <div class="entity-sub">
                  <el-tag v-for="t in splitTags(row.tags)" :key="t" size="small" effect="plain" type="success" class="doc-tag">{{ t }}</el-tag>
                  <span class="doc-version mono" v-if="row.currentVersion">v{{ row.currentVersion }}</span>
                  <span class="muted">{{ row.versionCount || 0 }} 个版本</span>
                </div>
              </div>
              <el-tag :type="row.status === 'published' ? 'success' : 'info'" size="small" effect="light">
                {{ row.status === 'published' ? '已发布' : '草稿' }}
              </el-tag>
            </div>
            <div class="entity-tags">
              <el-tag size="small" effect="plain" :type="row.orgId ? 'success' : 'info'">所属组织：{{ orgDisplayName(row.orgName) }}</el-tag>
            </div>
            <div class="entity-text doc-summary">{{ row.summary || '暂无摘要' }}</div>
            <div class="entity-fields">
              <div class="entity-field full">
                <span class="k">更新时间</span>
                <span class="v">{{ formatDateTime(row.updatedAt) }}</span>
              </div>
            </div>
            <div class="entity-actions">
              <el-button link type="primary" @click="openDetail(row)">详情</el-button>
              <template v-if="canMaintain(row)">
                <el-button link @click="openMeta(row)">编辑</el-button>
                <el-button link type="success" v-if="row.status !== 'published'" @click="publishLatest(row)">发布</el-button>
                <el-button link type="danger" @click="confirmDelete(row)">删除</el-button>
              </template>
              <el-tooltip v-else content="公共资源与非管辖组织资源仅可查看（维护需超级管理员或对应组织管理员）" placement="top">
                <span class="muted readonly-hint">只读</span>
              </el-tooltip>
            </div>
          </div>
        </div>
        <el-empty v-if="!loading && filteredRows.length === 0" description="暂无文档，点击右上角上传" />
      </div>
    </div>

    <!-- 上传文档 -->
    <el-dialog v-model="uploadVisible" title="上传文档" width="640px" :close-on-click-modal="false">
      <el-form ref="uploadFormRef" :model="uploadForm" :rules="uploadRules" label-width="96px">
        <el-form-item label="文档标题">
          <el-input v-model="uploadForm.title" placeholder="留空则使用文件名" maxlength="200" />
        </el-form-item>
        <el-form-item label="标签" prop="tags">
          <el-select
            v-model="uploadTags"
            multiple
            filterable
            allow-create
            default-first-option
            clearable
            placeholder="选择已有标签或直接输入新标签"
            style="width: 100%"
          >
            <el-option v-for="t in allTags" :key="t" :label="t" :value="t" />
          </el-select>
          <div class="field-hint">标签用于检索与筛选，可选择已有标签，也可输入后回车新增</div>
        </el-form-item>
        <el-form-item label="版本号" prop="version">
          <el-input v-model="uploadForm.version" placeholder="例如 v1.0" maxlength="32" />
        </el-form-item>
        <el-form-item label="所属组织" prop="orgId">
          <el-tree-select
            v-model="uploadForm.orgId"
            :data="orgTree"
            :props="ORG_TREE_PROPS"
            node-key="id"
            check-strictly
            clearable
            placeholder="不选择表示公共资源（客户端全站可用）"
            style="width: 100%"
          />
          <div class="field-hint">
            {{ auth.isSuper ? '公共资源全站可用；选择组织后仅该组织及其下级组织的用户可检索到本文档' : '普通管理员必须选择自己管辖的组织节点，公共资源仅超级管理员可维护' }}
          </div>
        </el-form-item>
        <el-form-item label="文件">
          <input type="file" accept=".docx,.pdf,.xlsx,.md,.txt" @change="onFileChange" />
          <div class="field-hint">支持 docx / pdf / xlsx / md / txt（≤25MB）；系统会自动转换 Markdown、按标题切片并生成摘要草稿</div>
        </el-form-item>
        <el-form-item label="摘要草稿">
          <el-input v-model="uploadForm.summary" type="textarea" :rows="3" placeholder="留空则自动生成；上传后可继续编辑" maxlength="1000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="uploadVisible = false">取消</el-button>
        <el-button type="primary" :loading="uploading" @click="submitUpload">上传并转换</el-button>
      </template>
    </el-dialog>

    <!-- 文档详情 -->
    <el-drawer v-model="detailVisible" size="760px" :with-header="true" destroy-on-close>
      <template #header>
        <div class="drawer-header">
          <div class="drawer-title">{{ detail?.doc.title || '文档详情' }}</div>
          <el-tag v-if="detail?.doc.status" :type="detail.doc.status === 'published' ? 'success' : 'info'" size="small">
            {{ detail.doc.status === 'published' ? '已发布' : '草稿' }}
          </el-tag>
        </div>
      </template>
      <div v-loading="detailLoading" class="drawer-body" v-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="当前版本">v{{ detail.doc.currentVersion || '-' }}</el-descriptions-item>
          <el-descriptions-item label="标签">
            <el-tag v-for="t in splitTags(detail.doc.tags)" :key="t" size="small" effect="plain" type="success" class="doc-tag">{{ t }}</el-tag>
            <span v-if="!splitTags(detail.doc.tags).length" class="muted">-</span>
          </el-descriptions-item>
          <el-descriptions-item label="摘要" :span="2">
            <div class="doc-summary-edit">
              <el-input v-model="summaryDraft" type="textarea" :rows="2" maxlength="1000" />
              <el-button size="small" @click="saveDocSummary">保存摘要</el-button>
            </div>
          </el-descriptions-item>
        </el-descriptions>

        <div class="section">
          <div class="section-title">版本</div>
          <div v-for="v in detail.versions" :key="v.id" class="version-row">
            <div class="version-main">
              <span class="mono">v{{ v.version }}</span>
              <el-tag size="small" :type="v.status === 'published' ? 'success' : (v.status === 'draft' ? 'info' : 'warning')">
                {{ v.status === 'published' ? '已发布' : (v.status === 'draft' ? '草稿' : '已停用') }}
              </el-tag>
              <span class="muted">{{ v.sectionCount || 0 }} 个章节 · {{ v.sourceName || '' }}</span>
            </div>
            <div class="version-actions">
              <el-button link type="primary" size="small" @click="viewVersion(v)">查看章节</el-button>
              <el-button link type="success" size="small" v-if="v.status !== 'published'" @click="publishVersion(v)">发布</el-button>
            </div>
          </div>
        </div>

        <div class="section">
          <div class="section-title">章节（{{ detail.sections.length }}）</div>
          <div v-if="detail.sections.length === 0" class="section-empty">该版本暂无章节</div>
          <div v-for="s in detail.sections" :key="s.id" class="section-item">
            <div class="section-head">
              <span class="section-heading">{{ s.headingPath }}</span>
              <span class="muted">{{ s.tokens || 0 }} tokens</span>
            </div>
            <div class="section-preview">{{ s.preview || s.summary }}</div>
          </div>
        </div>
      </div>
    </el-drawer>

    <!-- 编辑元信息 -->
    <el-dialog v-model="metaVisible" title="编辑文档信息" width="520px" :close-on-click-modal="false">
      <el-form label-width="80px" size="small">
        <el-form-item label="标题"><el-input v-model="metaForm.title" maxlength="200" /></el-form-item>
        <el-form-item label="所属组织">
          <el-tree-select
            v-model="metaForm.orgId"
            :data="orgTree"
            :props="ORG_TREE_PROPS"
            node-key="id"
            check-strictly
            clearable
            placeholder="不选择表示公共资源"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="标签">
          <el-select
            v-model="metaTags"
            multiple
            filterable
            allow-create
            default-first-option
            clearable
            placeholder="选择已有标签或新增"
            style="width: 100%"
          >
            <el-option v-for="t in allTags" :key="t" :label="t" :value="t" />
          </el-select>
        </el-form-item>
        <el-form-item label="摘要"><el-input v-model="metaForm.summary" type="textarea" :rows="4" maxlength="1000" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="metaVisible = false">取消</el-button>
        <el-button type="primary" :loading="metaSaving" @click="saveMeta">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { documentsApi, orgsApi } from '@/api'
import type { DocumentItem, DocumentDetail, DocVersion, DocumentUploadResult, OrgNode } from '@/api/types'
import { formatDateTime } from '@/utils/format'
import { ORG_TREE_PROPS, flattenOrgOptions, orgDisplayName, orgScopeSet } from '@/utils/org'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()

const loading = ref(false)
const rows = ref<DocumentItem[]>([])
const keyword = ref('')
const tagFilter = ref<string[]>([])
/** 所属组织筛选：'none' 表示仅公共资源 */
const orgFilter = ref<string>('')
const orgTree = ref<OrgNode[]>([])
const orgOptions = computed(() => flattenOrgOptions(orgTree.value))
/** 当前管理员可管辖的组织集合（含全部下级） */
const scopeOrgIds = computed(() => orgScopeSet(orgTree.value, auth.orgIds))

/** 是否可维护该资源：超管不限；普通管理员仅限自己管辖组织下的资源（公共资源仅超管可维护） */
function canMaintain(row: DocumentItem): boolean {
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

function splitTags(raw: string | undefined): string[] {
  return (raw || '')
    .split(/[,，]/)
    .map((x) => x.trim())
    .filter(Boolean)
}

const allTags = computed(() => {
  const set = new Set<string>()
  rows.value.forEach((r) => splitTags(r.tags).forEach((t) => set.add(t)))
  return Array.from(set).sort((a, b) => a.localeCompare(b, 'zh-CN'))
})

const filteredRows = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  return rows.value.filter((r) => {
    const rowTags = splitTags(r.tags)
    const tagOk = tagFilter.value.length === 0 || tagFilter.value.some((t) => rowTags.includes(t))
    if (!tagOk) return false
    if (!k) return true
    return [r.title, r.summary, r.tags].some((x) => String(x || '').toLowerCase().includes(k))
  })
})

async function load() {
  loading.value = true
  try {
    rows.value = await documentsApi.list({ orgId: orgFilter.value || undefined })
  } finally {
    loading.value = false
  }
}

// 上传
const uploadVisible = ref(false)
const uploading = ref(false)
const uploadFormRef = ref<FormInstance>()
const uploadForm = reactive({
  title: '',
  version: 'v1.0',
  summary: '',
  orgId: '',
})
const uploadTags = ref<string[]>([])
const selectedFile = ref<File | null>(null)

const uploadRules: FormRules = {
  version: [{ required: true, message: '请输入版本号', trigger: 'blur' }],
}

function openUpload() {
  uploadForm.title = ''
  uploadForm.version = 'v1.0'
  uploadForm.summary = ''
  uploadForm.orgId = ''
  uploadTags.value = []
  selectedFile.value = null
  uploadVisible.value = true
}

function onFileChange(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0] || null
  if (file && file.size > 25 * 1024 * 1024) {
    ElMessage.error('文件不能超过 25MB')
    input.value = ''
    selectedFile.value = null
    return
  }
  selectedFile.value = file
  if (file && !uploadForm.title) uploadForm.title = file.name.replace(/\.[^.]+$/, '')
}

function readBase64(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => {
      const result = String(reader.result || '')
      const idx = result.indexOf(',')
      resolve(idx >= 0 ? result.slice(idx + 1) : result)
    }
    reader.onerror = () => reject(reader.error)
    reader.readAsDataURL(file)
  })
}

async function submitUpload() {
  if (!uploadFormRef.value) return
  if (!selectedFile.value) {
    ElMessage.warning('请选择文件')
    return
  }
  if (!auth.isSuper && !uploadForm.orgId) {
    ElMessage.warning('请选择所属组织（公共资源仅超级管理员可维护）')
    return
  }
  await uploadFormRef.value.validate()
  uploading.value = true
  try {
    const file = selectedFile.value
    const contentBase64 = await readBase64(file)
    const result: DocumentUploadResult = await documentsApi.upload({
      title: uploadForm.title.trim() || undefined,
      version: uploadForm.version.trim(),
      tags: uploadTags.value.join(',') || undefined,
      summary: uploadForm.summary.trim() || undefined,
      orgId: uploadForm.orgId || '',
      fileName: file.name,
      mime: file.type || 'application/octet-stream',
      contentBase64,
    })
    ElMessage.success(`已上传并切分 ${result.sectionCount} 个章节，摘要可在详情中修改后发布`)
    uploadVisible.value = false
    await load()
  } catch (e) {
    ElMessage.error(`上传失败：${String(e)}`)
  } finally {
    uploading.value = false
  }
}

// 详情
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<DocumentDetail | null>(null)
const summaryDraft = ref('')

async function openDetail(row: DocumentItem, versionId?: string) {
  detailVisible.value = true
  detailLoading.value = true
  try {
    detail.value = await documentsApi.detail(row.id, versionId)
    summaryDraft.value = detail.value.doc.summary || ''
  } finally {
    detailLoading.value = false
  }
}

async function viewVersion(v: DocVersion) {
  if (!detail.value) return
  detailLoading.value = true
  try {
    detail.value = await documentsApi.detail(detail.value.doc.id, v.id)
  } finally {
    detailLoading.value = false
  }
}

async function saveDocSummary() {
  if (!detail.value) return
  await documentsApi.update(detail.value.doc.id, { summary: summaryDraft.value })
  ElMessage.success('摘要已保存')
  detail.value.doc.summary = summaryDraft.value
  load()
}

async function publishVersion(v: DocVersion) {
  if (!detail.value) return
  await ElMessageBox.confirm(`确定发布 v${v.version} 吗？发布后客户端将检索该版本`, '发布确认', {
    type: 'warning',
    confirmButtonText: '发布',
    cancelButtonText: '取消',
  })
  await documentsApi.publish(detail.value.doc.id, v.id)
  ElMessage.success(`v${v.version} 已发布`)
  await openDetail(detail.value.doc)
  load()
}

async function publishLatest(row: DocumentItem) {
  await ElMessageBox.confirm(`发布「${row.title}」的最新版本？`, '发布确认', {
    type: 'warning',
    confirmButtonText: '发布',
    cancelButtonText: '取消',
  })
  await documentsApi.publish(row.id)
  ElMessage.success('已发布')
  load()
}

// 元信息编辑
const metaVisible = ref(false)
const metaSaving = ref(false)
const metaForm = reactive({ id: '', title: '', summary: '', orgId: '' })
const metaTags = ref<string[]>([])

function openMeta(row: DocumentItem) {
  metaForm.id = row.id
  metaForm.title = row.title
  metaForm.summary = row.summary || ''
  metaForm.orgId = row.orgId || ''
  metaTags.value = splitTags(row.tags)
  metaVisible.value = true
}

async function saveMeta() {
  if (!auth.isSuper && !metaForm.orgId) {
    ElMessage.warning('普通管理员必须选择自己管辖的组织节点')
    return
  }
  metaSaving.value = true
  try {
    await documentsApi.update(metaForm.id, {
      title: metaForm.title.trim(),
      tags: metaTags.value.join(','),
      summary: metaForm.summary,
      orgId: metaForm.orgId || '',
    })
    ElMessage.success('已保存')
    metaVisible.value = false
    load()
  } finally {
    metaSaving.value = false
  }
}

async function confirmDelete(row: DocumentItem) {
  await ElMessageBox.confirm(`确定删除文档「${row.title}」及其所有版本吗？`, '删除确认', {
    type: 'warning',
    confirmButtonText: '删除',
    cancelButtonText: '取消',
  })
  await documentsApi.remove(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(() => { loadOrgs(); load() })
</script>

<style scoped>
.doc-tag { margin-right: 4px; }
.doc-version { margin: 0 8px; }
.doc-summary { -webkit-line-clamp: 3; }
.readonly-hint { font-size: 12px; }
.version-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 6px 0;
  border-bottom: 1px dashed var(--border-default);
}
.version-main { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; font-size: 13px; }
.section { margin-top: 16px; }
.section-title { font-size: 13px; font-weight: 600; margin-bottom: 8px; }
.section-empty { font-size: 12px; color: var(--text-secondary); }
.section-item {
  border: 1px solid var(--border-default);
  border-radius: 8px;
  padding: 8px 10px;
  margin-bottom: 8px;
}
.section-head { display: flex; justify-content: space-between; gap: 10px; font-size: 13px; }
.section-heading { font-weight: 500; }
.section-preview { font-size: 12px; color: var(--text-secondary); margin-top: 4px; white-space: pre-wrap; line-height: 1.6; }
.doc-summary-edit { display: flex; gap: 8px; align-items: flex-start; width: 100%; }
.doc-summary-edit .el-textarea { flex: 1; }
</style>
