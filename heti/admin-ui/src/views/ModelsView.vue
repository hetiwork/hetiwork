<template>
  <div class="page page-fill">
    <div class="page-header">
      <div>
        <h1 class="page-title">模型预设</h1>
        <p class="page-desc">管理可供桌面端与网关使用的模型提供商与默认模型配置</p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新增预设</el-button>
    </div>

    <div class="page-card list-fill">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-input v-model="keyword" placeholder="搜索名称 / 提供商 / 模型" clearable style="width: 260px" :prefix-icon="Search" />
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
              <div class="entity-title">{{ row.name || row.provider }}</div>
              <div class="entity-sub">{{ providerLabel(row.provider) }}</div>
            </div>
            <el-tag :type="row.enabled ? 'success' : 'info'" size="small" effect="light">
              {{ row.enabled ? '启用' : '停用' }}
            </el-tag>
          </div>
          <div class="entity-fields">
            <div class="entity-field">
              <span class="k">默认模型</span>
              <span class="v mono">{{ row.defaultModel || '-' }}</span>
            </div>
            <div class="entity-field">
              <span class="k">API Key</span>
              <span class="v mono">{{ row.apiKey || row.apiKeyMask || '未设置' }}</span>
            </div>
            <div class="entity-field full">
              <span class="k">Base URL</span>
              <span class="v mono muted wrap">{{ row.baseUrl || '-' }}</span>
            </div>
          </div>
          <div class="entity-actions">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" @click="confirmDelete(row)">删除</el-button>
          </div>
        </div>
      </div>

      <el-empty v-if="!loading && filteredRows.length === 0" description="暂无模型预设" />
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑模型预设' : '新增模型预设'" width="560px" :close-on-click-modal="false">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="例如：公司默认 GPT-4o" maxlength="60" show-word-limit />
        </el-form-item>
        <el-form-item label="提供商" prop="provider">
          <el-select v-model="form.provider" placeholder="选择提供商" style="width: 100%">
            <el-option v-for="p in providers" :key="p.value" :label="p.label" :value="p.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="Base URL" prop="baseUrl">
          <el-input v-model="form.baseUrl" placeholder="https://api.example.com/v1" />
        </el-form-item>
        <el-form-item label="默认模型" prop="defaultModel">
          <el-input v-model="form.defaultModel" placeholder="例如：gpt-4o-mini" />
        </el-form-item>
        <el-form-item label="API Key" prop="apiKey">
          <el-input
            v-model="form.apiKey"
            type="password"
            show-password
            :placeholder="editingId ? '留空表示不修改（已配置则显示掩码）' : '请输入 API Key'"
          />
          <div class="field-hint" v-if="editingId">已保存的密钥不会明文回显，留空则保持不变。</div>
          <div class="field-hint">API Key 加密保存并同步下发给客户端使用。</div>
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
import { computed, reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { modelPresetsApi } from '@/api'
import type { ModelPreset } from '@/api/types'

const loading = ref(false)
const saving = ref(false)
const rows = ref<ModelPreset[]>([])
const keyword = ref('')

const providers = [
  { value: 'openai', label: 'OpenAI' },
  { value: 'anthropic', label: 'Anthropic' },
  { value: 'google', label: 'Google' },
  { value: 'deepseek', label: 'DeepSeek（深度求索）' },
  { value: 'qwen', label: '通义千问（阿里云百炼）' },
  { value: 'kimi', label: 'Kimi（月之暗面）' },
  { value: 'glm', label: 'GLM（智谱）' },
  { value: 'baidu', label: '百度千帆（文心一言）' },
  { value: 'doubao', label: '字节豆包（火山方舟）' },
  { value: 'hunyuan', label: '腾讯混元（Hunyuan）' },
  { value: 'spark', label: '讯飞星火（Spark）' },
  { value: 'minimax', label: 'MiniMax（稀宇科技）' },
  { value: 'stepfun', label: '阶跃星辰（StepFun）' },
  { value: 'baichuan', label: '百川智能（Baichuan）' },
  { value: 'yi', label: '零一万物（Yi）' },
  { value: 'siliconflow', label: '硅基流动（SiliconFlow）' },
  { value: 'sensenova', label: '商汤日日新（SenseNova）' },
  { value: 'openrouter', label: 'OpenRouter' },
  { value: 'ollama', label: 'Ollama（本地）' },
]

function providerLabel(v: string) {
  return providers.find((p) => p.value === v)?.label || v || '-'
}

const filteredRows = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  if (!k) return rows.value
  return rows.value.filter((r) =>
    [r.name, r.provider, providerLabel(r.provider), r.defaultModel, r.baseUrl].some((x) => String(x || '').toLowerCase().includes(k)),
  )
})

async function load() {
  loading.value = true
  try {
    rows.value = await modelPresetsApi.list()
  } finally {
    loading.value = false
  }
}

const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const formRef = ref<FormInstance>()
const form = reactive<ModelPreset>({
  provider: 'openai',
  name: '',
  baseUrl: '',
  defaultModel: '',
  apiKey: '',
  enabled: true,
})

const rules: FormRules = {
  name: [{ required: true, message: '请输入名称', trigger: 'blur' }],
  provider: [{ required: true, message: '请选择提供商', trigger: 'change' }],
  defaultModel: [{ required: true, message: '请输入默认模型', trigger: 'blur' }],
  baseUrl: [
    {
      validator: (_r, v, cb) => {
        if (!v) return cb()
        try { new URL(v); cb() } catch { cb(new Error('请输入合法的 URL')) }
      },
      trigger: 'blur',
    },
  ],
}

function openCreate() {
  editingId.value = null
  form.provider = 'openai'
  form.name = ''
  form.baseUrl = ''
  form.defaultModel = ''
  form.apiKey = ''
  form.enabled = true
  dialogVisible.value = true
}

function openEdit(row: ModelPreset) {
  editingId.value = row.id || null
  form.provider = row.provider
  form.name = row.name
  form.baseUrl = row.baseUrl || ''
  form.defaultModel = row.defaultModel || ''
  // keep masked value as placeholder hint; user clears it to keep unchanged
  form.apiKey = row.apiKey || ''
  form.enabled = row.enabled !== false
  dialogVisible.value = true
}

function isMasked(v: string | undefined) {
  return !!v && v.includes('*')
}

async function save() {
  if (!formRef.value) return
  await formRef.value.validate()
  saving.value = true
  try {
    const payload: ModelPreset = {
      provider: form.provider,
      name: form.name.trim(),
      baseUrl: form.baseUrl?.trim() || '',
      defaultModel: form.defaultModel.trim(),
      enabled: form.enabled,
    }
    // only send apiKey when it's a real new value (not the masked echo)
    if (form.apiKey && !isMasked(form.apiKey)) {
      payload.apiKey = form.apiKey.trim()
    } else if (!editingId.value && form.apiKey) {
      payload.apiKey = form.apiKey.trim()
    }
    if (editingId.value) {
      await modelPresetsApi.update(editingId.value, payload)
      ElMessage.success('已更新')
    } else {
      // create requires key if provided
      if (form.apiKey && !isMasked(form.apiKey)) payload.apiKey = form.apiKey.trim()
      await modelPresetsApi.create(payload)
      ElMessage.success('已创建')
    }
    dialogVisible.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function confirmDelete(row: ModelPreset) {
  await ElMessageBox.confirm(`确认删除模型预设「${row.name}」？`, '删除确认', {
    type: 'warning',
    confirmButtonText: '删除',
    cancelButtonText: '取消',
  })
  if (!row.id) return
  await modelPresetsApi.remove(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>

<style scoped>
.page-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; }
.field-hint { font-size: 12px; color: var(--text-secondary); line-height: 1.6; margin-top: 4px; }
</style>
