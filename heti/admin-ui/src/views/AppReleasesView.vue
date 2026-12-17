<template>
  <div class="page page-fill">
    <div class="page-header">
      <div>
        <h1 class="page-title">版本升级</h1>
        <p class="page-desc">维护各平台客户端安装包版本、下载地址与版本说明，客户端「关于」中检查并升级</p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新增版本</el-button>
    </div>

    <div class="page-card list-fill">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-tag v-for="p in platforms" :key="p.value" effect="plain" type="info">{{ p.label }}</el-tag>
        </div>
        <div class="toolbar-right">
          <el-button :icon="Refresh" @click="load" :loading="loading">刷新</el-button>
        </div>
      </div>

      <div class="list-scroll">
        <div v-loading="loading" class="entity-grid entity-grid-wide">
          <div v-for="row in rows" :key="row.id" class="entity-card">
            <div class="entity-head">
              <div>
                <div class="entity-title">
                  <el-tag size="small" effect="dark" :type="platformTagType(row.platform)">{{ platformLabel(row.platform) }}</el-tag>
                  <span class="release-version">v{{ row.version }}</span>
                </div>
                <div class="entity-sub mono">{{ row.downloadUrl || '-' }}</div>
              </div>
              <el-tag :type="row.enabled ? 'success' : 'info'" size="small" effect="light">
                {{ row.enabled ? '启用' : '停用' }}
              </el-tag>
            </div>
            <div class="entity-text release-notes">{{ row.notes || '暂无版本说明' }}</div>
            <div class="entity-fields">
              <div class="entity-field">
                <span class="k">更新时间</span>
                <span class="v">{{ formatDateTime(row.updatedAt) }}</span>
              </div>
              <div class="entity-field">
                <span class="k">安装包</span>
                <span class="v mono">{{ fileName(row.downloadUrl) }}</span>
              </div>
            </div>
            <div class="entity-actions">
              <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
              <el-button link type="danger" @click="confirmDelete(row)">删除</el-button>
            </div>
          </div>
        </div>
        <el-empty v-if="!loading && rows.length === 0" description="暂无版本记录，点击右上角「新增版本」" />
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑版本' : '新增版本'" width="600px" :close-on-click-modal="false">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="平台" prop="platform">
          <el-select v-model="form.platform" style="width: 100%">
            <el-option v-for="p in platforms" :key="p.value" :label="p.label" :value="p.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="版本号" prop="version">
          <el-input v-model="form.version" placeholder="例如：2.0.1" maxlength="32" show-word-limit />
        </el-form-item>
        <el-form-item label="下载地址" prop="downloadUrl">
          <el-input v-model="form.downloadUrl" placeholder="https://example.com/heiti-2.0.1.dmg" />
          <div class="field-hint">支持 http/https 直链；客户端下载后会调起系统安装流程。</div>
        </el-form-item>
        <el-form-item label="版本描述" prop="notes">
          <el-input v-model="form.notes" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="本次更新内容（会展示在客户端「关于」升级面板）" />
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
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { appReleasesApi } from '@/api'
import type { AppRelease } from '@/api/types'
import { formatDateTime } from '@/utils/format'

const platforms = [
  { value: 'macos' as const, label: 'macOS' },
  { value: 'windows' as const, label: 'Windows' },
  { value: 'ubuntu' as const, label: 'Ubuntu' },
  { value: 'kylin' as const, label: '麒麟 Linux' },
]

function platformLabel(v: string) {
  return platforms.find((p) => p.value === v)?.label || v || '-'
}

function platformTagType(v: string): 'success' | 'warning' | 'info' | 'primary' {
  const map: Record<string, 'success' | 'warning' | 'info' | 'primary'> = {
    macos: 'info',
    windows: 'primary',
    ubuntu: 'success',
    kylin: 'warning',
  }
  return map[v] || 'info'
}

function fileName(url: string) {
  if (!url) return '-'
  const part = url.split('?')[0].split('/').pop() || url
  return part.length > 40 ? part.slice(0, 40) + '…' : part
}

const loading = ref(false)
const saving = ref(false)
const rows = ref<AppRelease[]>([])
const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const formRef = ref<FormInstance>()
const form = reactive<AppRelease>({
  platform: 'macos',
  version: '',
  downloadUrl: '',
  notes: '',
  enabled: true,
})

const rules: FormRules = {
  platform: [{ required: true, message: '请选择平台', trigger: 'change' }],
  version: [{ required: true, message: '请输入版本号', trigger: 'blur' }],
  downloadUrl: [
    { required: true, message: '请输入下载地址', trigger: 'blur' },
    {
      validator: (_r, v, cb) => {
        if (!v) return cb()
        try {
          new URL(v)
          cb()
        } catch {
          cb(new Error('请输入合法的 URL'))
        }
      },
      trigger: 'blur',
    },
  ],
}

async function load() {
  loading.value = true
  try {
    rows.value = await appReleasesApi.list()
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  form.platform = 'macos'
  form.version = ''
  form.downloadUrl = ''
  form.notes = ''
  form.enabled = true
  dialogVisible.value = true
}

function openEdit(row: AppRelease) {
  editingId.value = row.id || null
  form.platform = row.platform
  form.version = row.version
  form.downloadUrl = row.downloadUrl
  form.notes = row.notes || ''
  form.enabled = row.enabled
  dialogVisible.value = true
}

async function save() {
  if (!formRef.value) return
  await formRef.value.validate()
  saving.value = true
  try {
    const payload: AppRelease = {
      platform: form.platform,
      version: form.version.trim(),
      downloadUrl: form.downloadUrl.trim(),
      notes: form.notes?.trim() || '',
      enabled: form.enabled,
    }
    if (editingId.value) {
      await appReleasesApi.update(editingId.value, payload)
      ElMessage.success('已更新')
    } else {
      await appReleasesApi.create(payload)
      ElMessage.success('已创建')
    }
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function confirmDelete(row: AppRelease) {
  await ElMessageBox.confirm(`确定删除 ${platformLabel(row.platform)} v${row.version} 吗？`, '删除版本', {
    type: 'warning',
    confirmButtonText: '删除',
    cancelButtonText: '取消',
  })
  if (!row.id) return
  await appReleasesApi.remove(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>

<style scoped>
.release-version {
  margin-left: 8px;
  font-weight: 600;
}
.release-notes {
  white-space: pre-wrap;
  word-break: break-word;
  -webkit-line-clamp: 4;
}
</style>
