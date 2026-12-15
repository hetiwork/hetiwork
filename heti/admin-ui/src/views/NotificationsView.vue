<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">通知管理</h1>
        <p class="page-desc">发送运营通知并管理微信服务号推送配置</p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openSend">发送运营通知</el-button>
    </div>

    <div class="page-card">
      <div class="card-header">
        <div>
          <div class="card-title-plain">通知记录</div>
          <div class="card-sub">站内通知与服务号推送记录</div>
        </div>
        <el-button :icon="Refresh" @click="loadNotifications" :loading="loading">刷新</el-button>
      </div>

      <div v-loading="loading" class="entity-grid entity-grid-wide">
        <div v-for="row in rows" :key="row.id" class="entity-card">
          <div class="entity-head">
            <div class="entity-title">{{ row.title || '未命名通知' }}</div>
            <StatusTag v-if="row.status" :status="row.status" />
            <span v-else class="muted">-</span>
          </div>
          <div class="entity-text">{{ truncate(row.content, 160) }}</div>
          <div class="entity-fields">
            <div class="entity-field">
              <span class="k">通知类型 / 范围</span>
              <span class="v">{{ scopeLabel(row.scope) }}</span>
            </div>
            <div class="entity-field">
              <span class="k">创建时间</span>
              <span class="v">{{ formatDateTime(row.createdAt) }}</span>
            </div>
          </div>
        </div>
      </div>

      <el-empty v-if="!loading && rows.length === 0" description="暂无通知记录" />

      <div class="pagination-wrap">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next, jumper"
          background
          @current-change="loadNotifications"
          @size-change="handleSizeChange"
        />
      </div>
    </div>

    <div class="page-card wechat-card">
      <div class="card-header">
        <div>
          <div class="card-title-plain">微信服务号配置</div>
          <div class="card-sub">用于小程序绑定与服务号模板消息推送。密钥字段留空表示不修改。</div>
        </div>
        <div class="header-actions">
          <el-button :icon="Refresh" @click="loadWechat" :loading="wechatLoading">重新加载</el-button>
          <el-button type="primary" :loading="wechatSaving" @click="saveWechat">保存配置</el-button>
        </div>
      </div>

      <el-form ref="wechatFormRef" :model="wechatForm" label-width="160px" class="wechat-form" v-loading="wechatLoading">
        <el-divider content-position="left">小程序</el-divider>
        <el-row :gutter="20">
          <el-col :xs="24" :md="12">
            <el-form-item label="小程序 AppID">
              <el-input v-model="wechatForm.miniProgramAppId" placeholder="wx..." />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :md="12">
            <el-form-item label="小程序 Secret">
              <el-input v-model="wechatForm.miniProgramSecret" type="password" show-password placeholder="留空表示不修改" />
            </el-form-item>
          </el-col>
        </el-row>

        <el-divider content-position="left">服务号</el-divider>
        <el-row :gutter="20">
          <el-col :xs="24" :md="12">
            <el-form-item label="服务号 AppID">
              <el-input v-model="wechatForm.serviceAppId" placeholder="wx..." />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :md="12">
            <el-form-item label="服务号 Secret">
              <el-input v-model="wechatForm.serviceAppSecret" type="password" show-password placeholder="留空表示不修改" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :md="12">
            <el-form-item label="服务号 Token">
              <el-input v-model="wechatForm.serviceToken" type="password" show-password placeholder="留空表示不修改" />
            </el-form-item>
          </el-col>
        </el-row>

        <el-divider content-position="left">模板消息 ID</el-divider>
        <el-row :gutter="20">
          <el-col :xs="24" :md="12">
            <el-form-item label="任务完成模板">
              <el-input v-model="wechatForm.templateTaskDone" placeholder="模板 ID" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :md="12">
            <el-form-item label="审批提醒模板">
              <el-input v-model="wechatForm.templateApproval" placeholder="模板 ID" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :md="12">
            <el-form-item label="异常告警模板">
              <el-input v-model="wechatForm.templateFailed" placeholder="模板 ID" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
    </div>

    <el-dialog v-model="sendVisible" title="发送运营通知" width="560px" :close-on-click-modal="false">
      <el-form ref="sendFormRef" :model="sendForm" :rules="sendRules" label-width="80px">
        <el-form-item label="标题" prop="title">
          <el-input v-model="sendForm.title" maxlength="60" show-word-limit placeholder="通知标题" />
        </el-form-item>
        <el-form-item label="内容" prop="content">
          <el-input v-model="sendForm.content" type="textarea" :rows="5" maxlength="500" show-word-limit placeholder="通知正文内容" />
        </el-form-item>
        <el-form-item label="发送范围" prop="scope">
          <el-radio-group v-model="sendForm.scope">
            <el-radio value="all">全部用户</el-radio>
            <el-radio value="online">当前在线</el-radio>
            <el-radio value="specific">指定用户</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="sendForm.scope === 'specific'" label="用户手机号" prop="userIdsText">
          <el-input
            v-model="sendForm.userIdsText"
            type="textarea"
            :rows="3"
            placeholder="每行一个手机号，或用逗号分隔，例如：13800138000"
          />
          <div class="field-hint">系统会按手机号匹配用户并发送通知。</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="sendVisible = false">取消</el-button>
        <el-button type="primary" :loading="sending" @click="submitSend">发送</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, onMounted } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { notificationsApi, wechatApi } from '@/api'
import type { NotificationItem, WeChatConfig } from '@/api/types'
import { formatDateTime, truncate } from '@/utils/format'
import StatusTag from '@/components/StatusTag.vue'

const loading = ref(false)
const rows = ref<NotificationItem[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)

function scopeLabel(scope?: string) {
  const map: Record<string, string> = { all: '全部用户', online: '当前在线', specific: '指定用户' }
  return map[scope || ''] || scope || '全部'
}

async function loadNotifications() {
  loading.value = true
  try {
    const res = await notificationsApi.list({ page: page.value, size: size.value })
    rows.value = res.items
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function handleSizeChange() {
  page.value = 1
  loadNotifications()
}

// send dialog
const sendVisible = ref(false)
const sending = ref(false)
const sendFormRef = ref<FormInstance>()
const sendForm = reactive({
  title: '',
  content: '',
  scope: 'all' as 'all' | 'online' | 'specific',
  userIdsText: '',
})

const sendRules: FormRules = {
  title: [{ required: true, message: '请输入通知标题', trigger: 'blur' }],
  content: [{ required: true, message: '请输入通知内容', trigger: 'blur' }],
  scope: [{ required: true, message: '请选择发送范围', trigger: 'change' }],
  userIdsText: [
    {
      validator: (_r, v, cb) => {
        if (sendForm.scope === 'specific' && !String(v || '').trim()) cb(new Error('请输入至少一个用户手机号'))
        else cb()
      },
      trigger: 'blur',
    },
  ],
}

function openSend() {
  sendForm.title = ''
  sendForm.content = ''
  sendForm.scope = 'all'
  sendForm.userIdsText = ''
  sendVisible.value = true
}

function parseUserIds(text: string): string[] {
  return text
    .split(/[\n,，\s]+/)
    .map((s) => s.trim())
    .filter(Boolean)
}

async function submitSend() {
  if (!sendFormRef.value) return
  await sendFormRef.value.validate()
  sending.value = true
  try {
    await notificationsApi.create({
      title: sendForm.title.trim(),
      content: sendForm.content.trim(),
      scope: sendForm.scope,
      phones: sendForm.scope === 'specific' ? parseUserIds(sendForm.userIdsText) : undefined,
    })
    ElMessage.success('通知已创建并推送')
    sendVisible.value = false
    page.value = 1
    loadNotifications()
  } finally {
    sending.value = false
  }
}

// wechat config
const wechatLoading = ref(false)
const wechatSaving = ref(false)
const wechatFormRef = ref<FormInstance>()
const wechatForm = reactive<WeChatConfig>({
  miniProgramAppId: '',
  miniProgramSecret: '',
  serviceAppId: '',
  serviceAppSecret: '',
  serviceToken: '',
  templateTaskDone: '',
  templateApproval: '',
  templateFailed: '',
})

async function loadWechat() {
  wechatLoading.value = true
  try {
    const data = await wechatApi.get()
    wechatForm.miniProgramAppId = data.miniProgramAppId || ''
    wechatForm.miniProgramSecret = data.miniProgramSecret || ''
    wechatForm.serviceAppId = data.serviceAppId || ''
    wechatForm.serviceAppSecret = data.serviceAppSecret || ''
    wechatForm.serviceToken = data.serviceToken || ''
    wechatForm.templateTaskDone = data.templateTaskDone || ''
    wechatForm.templateApproval = data.templateApproval || ''
    wechatForm.templateFailed = data.templateFailed || ''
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
      miniProgramAppId: wechatForm.miniProgramAppId?.trim(),
      serviceAppId: wechatForm.serviceAppId?.trim(),
      templateTaskDone: wechatForm.templateTaskDone?.trim(),
      templateApproval: wechatForm.templateApproval?.trim(),
      templateFailed: wechatForm.templateFailed?.trim(),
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
    await wechatApi.save(payload)
    ElMessage.success('微信配置已保存')
    loadWechat()
  } finally {
    wechatSaving.value = false
  }
}

onMounted(() => {
  loadNotifications()
  loadWechat()
})
</script>

<style scoped>
.page-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; }
.card-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; flex-wrap: wrap; }
.card-title-plain { font-size: 15px; font-weight: 600; color: var(--text-primary); }
.card-sub { font-size: 12px; color: var(--text-secondary); margin-top: 4px; }
.wechat-card { margin-top: 16px; }
.header-actions { display: flex; gap: 10px; }
.wechat-form { max-width: 1100px; }
</style>
