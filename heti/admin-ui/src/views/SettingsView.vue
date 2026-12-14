<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">系统设置</h1>
        <p class="page-desc">配置站点信息、网关地址与短信通道参数</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" @click="load" :loading="loading">重新加载</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存设置</el-button>
      </div>
    </div>

    <el-row :gutter="16">
      <el-col :xs="24" :lg="16">
        <div class="page-card">
          <div class="card-title-plain">基础配置</div>
          <div class="card-sub">影响后台展示与移动端/智能体客户端接入的基础参数</div>

          <el-form ref="formRef" :model="form" :rules="rules" label-width="140px" class="settings-form" v-loading="loading">
            <el-form-item label="站点名称" prop="siteName">
              <el-input v-model="form.siteName" placeholder="例如：核体 HeTi" maxlength="50" show-word-limit />
            </el-form-item>
            <el-form-item label="网关地址" prop="gatewayBaseUrl">
              <el-input v-model="form.gatewayBaseUrl" placeholder="https://your-domain.example.com" />
              <div class="field-hint">移动端与智能体客户端接入使用的公网/内网基地址。</div>
            </el-form-item>

            <el-divider content-position="left">短信通道</el-divider>

            <el-form-item label="短信服务商" prop="smsProvider">
              <el-radio-group v-model="form.smsProvider">
                <el-radio value="mock">Mock（开发模式）</el-radio>
                <el-radio value="aliyun">阿里云短信</el-radio>
              </el-radio-group>
            </el-form-item>

            <template v-if="form.smsProvider === 'aliyun'">
              <el-form-item label="AccessKey ID" prop="aliyunSmsKeyId">
                <el-input v-model="form.aliyunSmsKeyId" placeholder="阿里云 AccessKey ID" />
              </el-form-item>
              <el-form-item label="AccessKey Secret" prop="aliyunSmsKeySecret">
                <el-input
                  v-model="form.aliyunSmsKeySecret"
                  type="password"
                  show-password
                  placeholder="留空表示不修改"
                />
                <div class="field-hint">已保存的密钥会脱敏显示，留空则保持不变。</div>
              </el-form-item>
              <el-form-item label="短信签名" prop="aliyunSmsSignName">
                <el-input v-model="form.aliyunSmsSignName" placeholder="例如：核体科技" />
              </el-form-item>
              <el-form-item label="短信模板 Code" prop="aliyunSmsTemplateCode">
                <el-input v-model="form.aliyunSmsTemplateCode" placeholder="例如：SMS_123456789" />
              </el-form-item>
            </template>

            <el-alert
              v-else
              type="info"
              :closable="false"
              show-icon
              title="Mock 模式下验证码将由后端按开发规则处理（例如返回固定码），仅用于联调测试。"
              class="mock-alert"
            />
          </el-form>
        </div>
      </el-col>

      <el-col :xs="24" :lg="8">
        <div class="page-card">
          <div class="card-title-plain">修改管理员密码</div>
          <div class="card-sub">建议定期更新密码，生产环境首次登录后请立即修改默认密码</div>

          <el-form ref="pwdFormRef" :model="pwdForm" :rules="pwdRules" label-width="90px" class="pwd-form">
            <el-form-item label="原密码" prop="oldPassword">
              <el-input v-model="pwdForm.oldPassword" type="password" show-password autocomplete="current-password" />
            </el-form-item>
            <el-form-item label="新密码" prop="newPassword">
              <el-input v-model="pwdForm.newPassword" type="password" show-password autocomplete="new-password" />
            </el-form-item>
            <el-form-item label="确认密码" prop="confirmPassword">
              <el-input v-model="pwdForm.confirmPassword" type="password" show-password autocomplete="new-password" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="pwdLoading" @click="changePassword">更新密码</el-button>
            </el-form-item>
          </el-form>
        </div>

        <div class="page-card about-card">
          <div class="card-title-plain">关于</div>
          <div class="about-list">
            <div class="about-row"><span class="k">产品</span><span class="v">核体 HeTi 智能体运营管理后台</span></div>
            <div class="about-row"><span class="k">版本</span><span class="v">v1.0.0</span></div>
            <div class="about-row"><span class="k">许可</span><span class="v">基于 OpenCode（MIT License）构建</span></div>
          </div>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { authApi, settingsApi } from '@/api'
import type { SystemSettings } from '@/api/types'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const auth = useAuthStore()

const loading = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()

const form = reactive<SystemSettings>({
  siteName: '',
  gatewayBaseUrl: '',
  smsProvider: 'mock',
  aliyunSmsKeyId: '',
  aliyunSmsKeySecret: '',
  aliyunSmsSignName: '',
  aliyunSmsTemplateCode: '',
})

// keep original for merge (preserve unknown keys)
const originalSettings = ref<SystemSettings>({})

const rules: FormRules = {
  siteName: [{ required: true, message: '请输入站点名称', trigger: 'blur' }],
  gatewayBaseUrl: [
    {
      validator: (_r, v, cb) => {
        if (!v) return cb()
        try { new URL(v); cb() } catch { cb(new Error('请输入合法的 URL（含 http/https）')) }
      },
      trigger: 'blur',
    },
  ],
  smsProvider: [{ required: true, message: '请选择短信服务商', trigger: 'change' }],
  aliyunSmsSignName: [
    {
      validator: (_r, v, cb) => {
        if (form.smsProvider === 'aliyun' && !String(v || '').trim()) return cb(new Error('请输入短信签名'))
        cb()
      },
      trigger: 'blur',
    },
  ],
  aliyunSmsTemplateCode: [
    {
      validator: (_r, v, cb) => {
        if (form.smsProvider === 'aliyun' && !String(v || '').trim()) return cb(new Error('请输入短信模板 Code'))
        cb()
      },
      trigger: 'blur',
    },
  ],
}

function isMasked(v: unknown): boolean {
  return typeof v === 'string' && v.includes('*') && v.length > 0
}

async function load() {
  loading.value = true
  try {
    const data = await settingsApi.get()
    originalSettings.value = { ...(data || {}) }
    form.siteName = data.siteName || ''
    form.gatewayBaseUrl = data.gatewayBaseUrl || ''
    form.smsProvider = (data.smsProvider as 'mock' | 'aliyun') || 'mock'
    form.aliyunSmsKeyId = data.aliyunSmsKeyId || ''
    form.aliyunSmsKeySecret = data.aliyunSmsKeySecret || ''
    form.aliyunSmsSignName = data.aliyunSmsSignName || ''
    form.aliyunSmsTemplateCode = data.aliyunSmsTemplateCode || ''
  } finally {
    loading.value = false
  }
}

async function save() {
  if (!formRef.value) return
  await formRef.value.validate()
  saving.value = true
  try {
    const payload: SystemSettings = {
      ...originalSettings.value,
      siteName: form.siteName?.trim(),
      gatewayBaseUrl: form.gatewayBaseUrl?.trim(),
      smsProvider: form.smsProvider,
      aliyunSmsKeyId: form.aliyunSmsKeyId?.trim(),
      aliyunSmsSignName: form.aliyunSmsSignName?.trim(),
      aliyunSmsTemplateCode: form.aliyunSmsTemplateCode?.trim(),
    }
    // only send secret when user provided a new one (not masked)
    if (form.aliyunSmsKeySecret && !isMasked(form.aliyunSmsKeySecret)) {
      payload.aliyunSmsKeySecret = form.aliyunSmsKeySecret.trim()
    } else {
      // don't overwrite masked placeholder; remove so backend keeps existing
      delete payload.aliyunSmsKeySecret
    }
    await settingsApi.save(payload)
    ElMessage.success('设置已保存')
    await load()
  } finally {
    saving.value = false
  }
}

// password
const pwdLoading = ref(false)
const pwdFormRef = ref<FormInstance>()
const pwdForm = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: '',
})
const pwdRules: FormRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 8, message: '新密码至少 8 位', trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (_r, v, cb) => {
        if (v !== pwdForm.newPassword) cb(new Error('两次输入的密码不一致'))
        else cb()
      },
      trigger: 'blur',
    },
  ],
}

async function changePassword() {
  if (!pwdFormRef.value) return
  await pwdFormRef.value.validate()
  pwdLoading.value = true
  try {
    await authApi.changePassword({ oldPassword: pwdForm.oldPassword, newPassword: pwdForm.newPassword })
    ElMessage.success('密码修改成功，请重新登录')
    pwdForm.oldPassword = ''
    pwdForm.newPassword = ''
    pwdForm.confirmPassword = ''
    auth.logout()
    router.replace('/login')
  } finally {
    pwdLoading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.page-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; flex-wrap: wrap; }
.header-actions { display: flex; gap: 10px; }
.card-title-plain { font-size: 15px; font-weight: 600; color: var(--text-primary); }
.card-sub { font-size: 12px; color: var(--text-secondary); margin-top: 4px; margin-bottom: 20px; }
.settings-form { max-width: 760px; }
.field-hint { font-size: 12px; color: var(--text-secondary); line-height: 1.6; margin-top: 4px; }
.mock-alert { margin-top: 8px; }
.pwd-form { margin-top: 8px; }
.about-card { margin-top: 16px; }
.about-list { display: flex; flex-direction: column; gap: 10px; margin-top: 8px; }
.about-row { display: flex; gap: 12px; font-size: 13px; }
.about-row .k { color: var(--text-secondary); width: 40px; flex-shrink: 0; }
.about-row .v { color: var(--text-primary); }
</style>
