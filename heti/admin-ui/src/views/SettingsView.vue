<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">系统设置</h1>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" @click="load" :loading="loading">重新加载</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存设置</el-button>
      </div>
    </div>

    <el-row :gutter="16">
      <el-col :xs="24" :lg="24">
        <div class="page-card">
          <div class="card-title-plain">基础配置</div>
          
          <el-form ref="formRef" :model="form" :rules="rules" label-width="140px" class="settings-form" v-loading="loading">
            <el-form-item label="站点名称" prop="siteName">
              <el-input v-model="form.siteName" placeholder="例如：核体 - HeTi" maxlength="50" show-word-limit />
              <div class="field-hint">用于管理后台登录页/侧栏品牌名与浏览器标题。</div>
            </el-form-item>
            <el-form-item label="网关地址" prop="gatewayBaseUrl">
              <el-input v-model="form.gatewayBaseUrl" placeholder="https://your-domain.example.com" />
              <div class="field-hint">用于智能体客户端注册后下发的网关 WebSocket 地址（ws://…/ws/device）。</div>
            </el-form-item>

            <el-divider content-position="left">短信通道</el-divider>

            <el-form-item label="短信服务商" prop="smsProvider">
              <el-radio-group v-model="form.smsProvider">
                <el-radio value="none">不启用</el-radio>
                <el-radio value="mock">Mock（开发模式）</el-radio>
                <el-radio value="aliyun">阿里云短信</el-radio>
              </el-radio-group>
              <div class="field-hint">不启用时：客户端默认采用账号密码登录并隐藏短信验证码登录；小程序首次登录通过账号密码绑定微信 OpenID。</div>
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
              v-else-if="form.smsProvider === 'mock'"
              type="info"
              :closable="false"
              show-icon
              title="Mock 模式下验证码将由后端按开发规则处理（例如返回固定码），仅用于联调测试。"
              class="mock-alert"
            />
            <el-alert
              v-else
              type="warning"
              :closable="false"
              show-icon
              title="短信通道未启用：客户端默认采用账号密码登录并隐藏短信验证码登录；小程序首次登录通过账号密码绑定微信 OpenID。"
              class="mock-alert"
            />
          </el-form>
        </div>

        <div class="page-card wechat-card">
          <div class="card-header">
            <div>
              <div class="card-title-plain">微信生态配置</div>
            </div>
            <div class="header-actions">
              <el-button :icon="Refresh" @click="loadWechat" :loading="wechatLoading">重新加载</el-button>
              <el-button type="primary" :loading="wechatSaving" @click="saveWechat">保存配置</el-button>
            </div>
          </div>

          <el-form ref="wechatFormRef" :model="wechatForm" label-width="160px" class="wechat-form" v-loading="wechatLoading">
            <el-form-item label="微信生态总开关">
              <el-switch v-model="wechatForm.enabled" active-text="启用" inactive-text="关闭" />
              <div class="field-hint">关闭后：客户端隐藏「微信扫码」登录选项卡；停止服务号模板消息推送；服务号菜单与微信授权入口不可进入小程序。</div>
            </el-form-item>
            <el-alert
              v-if="!wechatForm.enabled"
              type="warning"
              :closable="false"
              show-icon
              title="微信生态当前已关闭，保存后以下各入口将全部停用。"
              class="mock-alert"
            />

            <el-divider content-position="left">小程序</el-divider>
            <el-row :gutter="20">
              <el-col :xs="24" :md="24">
                <el-form-item label="任务详情展示交互消息">
                  <el-switch v-model="wechatForm.miniProgramShowMessages" active-text="开启" inactive-text="关闭" />
                  <div class="field-hint">开启后，小程序任务详情页可查看任务的历史交互信息（只读）；关闭时仅展示任务状态、任务信息与交付物，与旧版本一致。</div>
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="24">
                <el-form-item label="小程序 AppID">
                  <el-input v-model="wechatForm.miniProgramAppId" placeholder="wx..." />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="24">
                <el-form-item label="小程序 Secret">
                  <el-input v-model="wechatForm.miniProgramSecret" type="password" show-password placeholder="留空表示不修改" />
                </el-form-item>
              </el-col>
            </el-row>

            <el-divider content-position="left">服务号</el-divider>
            <el-row :gutter="20">
              <el-col :xs="24" :md="24">
                <el-form-item label="服务号 AppID">
                  <el-input v-model="wechatForm.serviceAppId" placeholder="wx..." />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="24">
                <el-form-item label="服务号 Secret">
                  <el-input v-model="wechatForm.serviceAppSecret" type="password" show-password placeholder="留空表示不修改" />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="24">
                <el-form-item label="服务号 Token">
                  <el-input v-model="wechatForm.serviceToken" type="password" show-password placeholder="留空表示不修改" />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="24">
                <el-form-item label="服务器回调 URL">
                  <el-input :model-value="wechatForm.mpCallbackUrl || ''" readonly />
                  <div class="field-hint">填到服务号「设置与开发 → 基本配置 → 服务器配置 → URL」；Token 填上方服务号 Token，消息加解密方式选「明文模式」。</div>
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="24">
                <el-form-item label="绑定账号菜单 URL">
                  <el-input :model-value="wechatForm.bindUrl || ''" readonly />
                  <div class="field-hint">服务号自定义菜单「绑定账号」指向此 URL；绑定服务号 openid 后才能接收模板消息。</div>
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="24">
                <el-form-item label="任务中心菜单 URL">
                  <el-input :model-value="wechatForm.entryUrl || ''" readonly />
                  <div class="field-hint">服务号自定义菜单「任务中心」指向此 URL，开启总开关后跳转小程序任务列表；关闭后不可进入。</div>
                </el-form-item>
              </el-col>
            </el-row>

            <el-divider content-position="left">微信开放平台 · 客户端扫码登录</el-divider>
            <el-row :gutter="20">
              <el-col :xs="24" :md="24">
                <el-form-item label="网站应用 AppID">
                  <el-input v-model="wechatForm.openAppId" placeholder="wx..." />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="24">
                <el-form-item label="网站应用 Secret">
                  <el-input v-model="wechatForm.openAppSecret" type="password" show-password placeholder="留空表示不修改" />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="24">
                <el-form-item label="启用扫码登录">
                  <el-switch v-model="wechatForm.qrLoginEnabled" active-text="启用" inactive-text="停用" />
                  <div class="field-hint">关闭后客户端不再展示微信扫码登录入口。</div>
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="24">
                <el-form-item label="授权回调地址">
                  <el-input v-model="wechatForm.qrRedirectUri" placeholder="留空自动使用网关地址" />
                  <div class="field-hint">当前生效：{{ wechatForm.qrCallbackUrl || '—' }}；需与微信开放平台网站应用的回调域一致。</div>
                </el-form-item>
              </el-col>
            </el-row>
            <el-alert
              type="info"
              :closable="false"
              show-icon
              title="首次扫码登录仍需绑定手机号；绑定关系会与小程序、服务号按 unionid / 手机号打通。"
              class="mock-alert"
            />

            <el-divider content-position="left">模板消息 ID</el-divider>
            <el-row :gutter="20">
              <el-col :xs="24" :md="24">
                <el-form-item label="任务完成模板">
                  <el-input v-model="wechatForm.templateTaskDone" placeholder="模板 ID" />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="24">
                <el-form-item label="审批提醒模板">
                  <el-input v-model="wechatForm.templateApproval" placeholder="模板 ID" />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="24">
                <el-form-item label="异常告警模板">
                  <el-input v-model="wechatForm.templateFailed" placeholder="模板 ID" />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="24">
                <el-form-item label="发送测试消息">
                  <div class="test-row">
                    <el-input v-model="wechatTestPhone" placeholder="接收人手机号" style="width: 200px" />
                    <el-button type="primary" :loading="wechatTesting === 'task_done'" @click="sendWechatTest('task_done')">任务完成测试</el-button>
                    <el-button type="primary" plain :loading="wechatTesting === 'approval'" @click="sendWechatTest('approval')">审批提醒测试</el-button>
                    <el-button type="warning" plain :loading="wechatTesting === 'task_failed'" @click="sendWechatTest('task_failed')">异常告警测试</el-button>
                  </div>
                  <div class="field-hint">向该手机号绑定的用户发送对应场景的测试模板消息（标题、内容、日期三个字段）；三项模板可填写同一个统一模板 ID，未填写的场景会自动复用已配置的模板。</div>
                </el-form-item>
              </el-col>
            </el-row>
          </el-form>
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
import { authApi, settingsApi, wechatApi } from '@/api'
import type { SystemSettings, WeChatConfig } from '@/api/types'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const auth = useAuthStore()

const loading = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()

const form = reactive<SystemSettings>({
  siteName: '',
  gatewayBaseUrl: '',
  smsProvider: 'none',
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
    form.smsProvider = (data.smsProvider as 'none' | 'mock' | 'aliyun') || 'none'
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
    // 微信配置由独立表单维护，避免基础配置保存时用页面加载时的旧值覆盖
    Object.keys(payload).forEach((key) => {
      if (key.startsWith('wechat.')) delete payload[key]
    })
    await settingsApi.save(payload)
    ElMessage.success('设置已保存')
    await load()
  } finally {
    saving.value = false
  }
}


// wechat config
const wechatLoading = ref(false)
const wechatSaving = ref(false)
const wechatTesting = ref<string | null>(null)
const wechatTestPhone = ref('')
const wechatFormRef = ref<FormInstance>()
const wechatForm = reactive<WeChatConfig>({
  enabled: true,
  miniProgramAppId: '',
  miniProgramSecret: '',
  miniProgramShowMessages: false,
  serviceAppId: '',
  serviceAppSecret: '',
  serviceToken: '',
  templateTaskDone: '',
  templateApproval: '',
  templateFailed: '',
  openAppId: '',
  openAppSecret: '',
  qrLoginEnabled: true,
  qrRedirectUri: '',
  qrCallbackUrl: '',
  mpCallbackUrl: '',
  bindUrl: '',
  entryUrl: '',
})

async function loadWechat() {
  wechatLoading.value = true
  try {
    const data = await wechatApi.get()
    wechatForm.enabled = data.enabled !== false
    wechatForm.miniProgramAppId = data.miniProgramAppId || ''
    wechatForm.miniProgramSecret = data.miniProgramSecret || ''
    wechatForm.miniProgramShowMessages = data.miniProgramShowMessages === true
    wechatForm.serviceAppId = data.serviceAppId || ''
    wechatForm.serviceAppSecret = data.serviceAppSecret || ''
    wechatForm.serviceToken = data.serviceToken || ''
    wechatForm.templateTaskDone = data.templateTaskDone || ''
    wechatForm.templateApproval = data.templateApproval || ''
    wechatForm.templateFailed = data.templateFailed || ''
    wechatForm.openAppId = data.openAppId || ''
    wechatForm.openAppSecret = data.openAppSecret || ''
    wechatForm.qrLoginEnabled = data.qrLoginEnabled !== false
    wechatForm.qrRedirectUri = data.qrRedirectUri || ''
    wechatForm.qrCallbackUrl = data.qrCallbackUrl || ''
    wechatForm.mpCallbackUrl = data.mpCallbackUrl || ''
    wechatForm.bindUrl = data.bindUrl || ''
    wechatForm.entryUrl = data.entryUrl || ''
  } finally {
    wechatLoading.value = false
  }
}

function isMaskedSecret(v: string | undefined): boolean {
  if (!v) return false
  // backend masks secrets like "******" or "ab***cd"
  return v.includes('*')
}

async function saveWechat() {
  wechatSaving.value = true
  try {
    const payload: WeChatConfig = {
      enabled: wechatForm.enabled,
      miniProgramAppId: wechatForm.miniProgramAppId?.trim(),
      miniProgramShowMessages: wechatForm.miniProgramShowMessages,
      serviceAppId: wechatForm.serviceAppId?.trim(),
      templateTaskDone: wechatForm.templateTaskDone?.trim(),
      templateApproval: wechatForm.templateApproval?.trim(),
      templateFailed: wechatForm.templateFailed?.trim(),
      openAppId: wechatForm.openAppId?.trim(),
      qrLoginEnabled: wechatForm.qrLoginEnabled,
      qrRedirectUri: wechatForm.qrRedirectUri?.trim(),
    }
    // only send secrets when user actually typed a new value (not masked placeholder)
    if (wechatForm.miniProgramSecret && !isMaskedSecret(wechatForm.miniProgramSecret)) {
      payload.miniProgramSecret = wechatForm.miniProgramSecret.trim()
    }
    if (wechatForm.serviceAppSecret && !isMaskedSecret(wechatForm.serviceAppSecret)) {
      payload.serviceAppSecret = wechatForm.serviceAppSecret.trim()
    }
    if (wechatForm.serviceToken && !isMaskedSecret(wechatForm.serviceToken)) {
      payload.serviceToken = wechatForm.serviceToken.trim()
    }
    if (wechatForm.openAppSecret && !isMaskedSecret(wechatForm.openAppSecret)) {
      payload.openAppSecret = wechatForm.openAppSecret.trim()
    }
    await wechatApi.save(payload)
    ElMessage.success('微信生态配置已保存')
    loadWechat()
  } finally {
    wechatSaving.value = false
  }
}

async function sendWechatTest(event: 'task_done' | 'approval' | 'task_failed' = 'task_done') {
  const phone = wechatTestPhone.value.trim()
  if (!phone) {
    ElMessage.warning('请输入接收人手机号')
    return
  }
  wechatTesting.value = event
  try {
    const res = await wechatApi.test({ phone, event })
    const result = res?.result
    if (result === 'sent') {
      ElMessage.success(res?.message || '测试消息已发送')
    } else {
      ElMessage.warning(`测试未发送（${result || '未知'}）：${res?.message || ''}`)
    }
  } finally {
    wechatTesting.value = null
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

onMounted(() => {
  load()
  loadWechat()
})
</script>

<style scoped>
.page-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; flex-wrap: wrap; }
.header-actions { display: flex; gap: 10px; }
.card-title-plain { font-size: 15px; font-weight: 600; color: var(--text-primary); }
.card-sub { font-size: 12px; color: var(--text-secondary); margin-top: 4px; margin-bottom: 20px; }
.settings-form,
.wechat-form { width: 100%; }
.settings-form :deep(.el-form-item),
.wechat-form :deep(.el-form-item) { width: 100%; }
.settings-form :deep(.el-input),
.wechat-form :deep(.el-input) { width: 100%; }
.wechat-card { margin-top: 16px; }
.card-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; flex-wrap: wrap; }
.field-hint { font-size: 12px; color: var(--text-secondary); line-height: 1.6; margin-top: 4px; }
.mock-alert { margin-top: 8px; }
.test-row { display: flex; gap: 10px; align-items: center; }
.pwd-form { margin-top: 8px; }
.about-card { margin-top: 16px; }
.about-list { display: flex; flex-direction: column; gap: 10px; margin-top: 8px; }
.about-row { display: flex; gap: 12px; font-size: 13px; }
.about-row .k { color: var(--text-secondary); width: 40px; flex-shrink: 0; }
.about-row .v { color: var(--text-primary); }
</style>
