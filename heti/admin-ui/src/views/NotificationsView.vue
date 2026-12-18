<template>
  <div class="page page-fill">
    <div class="page-header">
      <div>
        <h1 class="page-title">通知管理</h1>
        <p class="page-desc">发送运营通知并查看推送记录</p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openSend">发送运营通知</el-button>
    </div>

    <div class="page-card list-fill">
      <div class="card-header">
        <div>
          <div class="card-title-plain">通知记录</div>
          <div class="card-sub">站内通知与服务号推送记录</div>
        </div>
        <div class="header-actions">
          <el-pagination
            v-model:current-page="page"
            v-model:page-size="size"
            :total="total"
            :page-sizes="[10, 20, 50]"
            layout="total, sizes, prev, pager, next"
            background
            size="small"
            @current-change="loadNotifications"
            @size-change="handleSizeChange"
          />
          <el-button :icon="Refresh" @click="loadNotifications" :loading="loading">刷新</el-button>
        </div>
      </div>

      <div class="list-scroll">
      <div v-loading="loading" class="notif-list">
        <div class="notif-list-head">
          <span>标题</span><span>内容</span><span>范围</span><span>时间</span><span>状态</span>
        </div>
        <div v-for="row in rows" :key="row.id" class="notif-list-row">
          <span class="notif-ellipsis" :title="row.title || '未命名通知'">{{ row.title || '未命名通知' }}</span>
          <span class="notif-ellipsis" :title="row.content || ''">{{ truncate(row.content, 160) }}</span>
          <span>{{ scopeLabel(row.scope) }}</span>
          <span class="notif-time">{{ formatDateTime(row.createdAt) }}</span>
          <span>
            <StatusTag v-if="row.status" :status="row.status" />
            <span v-else class="muted">-</span>
          </span>
        </div>
      </div>

      <el-empty v-if="!loading && rows.length === 0" description="暂无通知记录" />
      </div>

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
import { notificationsApi } from '@/api'
import type { NotificationItem } from '@/api/types'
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

onMounted(() => {
  loadNotifications()
})
</script>

<style scoped>
.page-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; }
.card-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; flex-wrap: wrap; }
.card-title-plain { font-size: 15px; font-weight: 600; color: var(--text-primary); }
.card-sub { font-size: 12px; color: var(--text-secondary); margin-top: 4px; }
.header-actions { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }

.notif-list {
  border: 1px solid var(--border-default);
  border-radius: 8px;
  overflow: hidden;
  min-width: 0;
}
.notif-list-head,
.notif-list-row {
  display: grid;
  grid-template-columns: minmax(180px, 1.1fr) minmax(0, 2fr) 90px 150px 70px;
  gap: 8px;
  padding: 8px 10px;
  font-size: 12px;
  align-items: start;
  min-width: 0;
}
.notif-list-head {
  background: #f7f8f8;
  color: var(--text-secondary);
  position: sticky;
  top: 0;
  z-index: 1;
}
.notif-list-row { border-top: 1px solid var(--border-default); }
.notif-ellipsis { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; min-width: 0; }
.notif-time { color: var(--text-secondary); white-space: nowrap; }
</style>
