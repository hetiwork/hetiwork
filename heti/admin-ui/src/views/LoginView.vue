<template>
  <div class="login-page">
    <div class="login-bg-decor"></div>
    <div class="login-panel">
      <div class="login-brand">
        <BrandMark :show-text="true" :name="siteName" sub="智能体运营管理后台" />
        <p class="login-slogan">统一管理用户、智能体客户端、任务与集成配置</p>
        <p v-if="noticeText" class="login-notice">{{ noticeText }}</p>
      </div>

      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        size="large"
        class="login-form"
        @keyup.enter="handleLogin"
      >
        <el-form-item prop="username">
          <el-input
            v-model="form.username"
            placeholder="管理员账号"
            :prefix-icon="User"
            autocomplete="username"
          />
        </el-form-item>
        <el-form-item prop="password">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            placeholder="密码"
            :prefix-icon="Lock"
            autocomplete="current-password"
          />
        </el-form-item>
        <el-form-item class="login-actions">
          <el-button type="primary" class="login-btn" :loading="loading" @click="handleLogin">
            登 录
          </el-button>
        </el-form-item>
      </el-form>
      
      <div class="login-footer">
        核体 HeTi v1.0.0 · 基于 OpenCode（MIT License）构建
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import BrandMark from '@/components/BrandMark.vue'
import { siteName, loadPublicConfig, applyDocumentTitle, noticeText } from '@/utils/site'

const router = useRouter()
const route = useRoute()
loadPublicConfig().then(() => applyDocumentTitle('登录'))
const auth = useAuthStore()

const formRef = ref<FormInstance>()
const loading = ref(false)
const form = reactive({
  username: '',
  password: '',
})

const rules: FormRules = {
  username: [{ required: true, message: '请输入管理员账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
}

async function handleLogin() {
  if (!formRef.value) return
  await formRef.value.validate()
  loading.value = true
  try {
    await auth.login(form.username.trim(), form.password)
    ElMessage.success('登录成功')
    const redirect = (route.query.redirect as string) || '/dashboard'
    router.replace(redirect)
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #f3f6f4;
  position: relative;
  overflow: hidden;
  padding: 24px;
}
.login-bg-decor {
  position: absolute;
  inset: 0;
  background:
    radial-gradient(ellipse 600px 400px at 15% 20%, rgba(7,193,96,0.16), transparent 70%),
    radial-gradient(ellipse 500px 500px at 85% 75%, rgba(7,193,96,0.10), transparent 70%),
    linear-gradient(180deg, #eef7f2 0%, #f5f5f5 100%);
  pointer-events: none;
}
.login-panel {
  position: relative;
  width: 100%;
  max-width: 440px;
  background: #ffffff;
  border: 1px solid #e8ebe9;
  border-radius: 16px;
  padding: 40px 36px 28px;
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.06);
}
.login-brand {
  margin-bottom: 28px;
}
.login-slogan {
  margin: 16px 0 0;
  color: #888;
  font-size: 13px;
}
.login-form :deep(.el-form-item) {
  margin-bottom: 20px;
}
.login-btn {
  width: 100%;
  height: 44px;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 2px;
}
.login-footer {
  margin-top: 28px;
  text-align: center;
  font-size: 12px;
  color: #aaa;
  line-height: 1.6;
}
@media (max-width: 480px) {
  .login-panel {
    padding: 28px 22px 22px;
  }
}

.login-notice { margin: 2px 0 0; font-size: 11px; color: #059b4d; }
</style>
