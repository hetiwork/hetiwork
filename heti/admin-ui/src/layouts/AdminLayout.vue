<template>
  <div class="admin-shell">
    <aside class="sidebar" :class="{ collapsed: isCollapse, 'mobile-open': mobileOpen }">
      <div class="sidebar-brand">
        <BrandMark :show-text="!isCollapse" :name="siteName" sub="企业级智能体平台" light />
      </div>
      <el-menu
        :default-active="activeMenu"
        :collapse="isCollapse"
        :collapse-transition="false"
        background-color="transparent"
        text-color="rgba(255,255,255,0.78)"
        active-text-color="#FFFFFF"
        router
        class="side-menu"
        @select="onMenuSelect"
      >
        <el-menu-item index="/dashboard">
          <el-icon><DataBoard /></el-icon>
          <template #title>平台概览</template>
        </el-menu-item>
        <el-menu-item index="/users">
          <el-icon><User /></el-icon>
          <template #title>用户管理</template>
        </el-menu-item>
        <el-menu-item index="/orgs">
          <el-icon><OfficeBuilding /></el-icon>
          <template #title>组织架构</template>
        </el-menu-item>
        <el-menu-item index="/audit">
          <el-icon><DataAnalysis /></el-icon>
          <template #title>用户审计</template>
        </el-menu-item>
        <el-menu-item index="/devices">
          <el-icon><Monitor /></el-icon>
          <template #title>智能体客户端</template>
        </el-menu-item>
        <el-menu-item index="/tasks">
          <el-icon><List /></el-icon>
          <template #title>任务管理</template>
        </el-menu-item>
        <el-menu-item index="/notifications">
          <el-icon><Bell /></el-icon>
          <template #title>通知管理</template>
        </el-menu-item>
        <el-menu-item index="/documents">
          <el-icon><FolderOpened /></el-icon>
          <template #title>文档中心</template>
        </el-menu-item>
        <el-menu-item index="/models">
          <el-icon><Cpu /></el-icon>
          <template #title>模型预设</template>
        </el-menu-item>
        <el-menu-item index="/api-integrations">
          <el-icon><Connection /></el-icon>
          <template #title>API 集成</template>
        </el-menu-item>
        <el-menu-item index="/db-integrations">
          <el-icon><Coin /></el-icon>
          <template #title>数据库集成</template>
        </el-menu-item>
        <el-menu-item index="/app-releases">
          <el-icon><UploadFilled /></el-icon>
          <template #title>版本升级</template>
        </el-menu-item>
        <el-menu-item index="/settings">
          <el-icon><Setting /></el-icon>
          <template #title>系统设置</template>
        </el-menu-item>
      </el-menu>
      <div class="sidebar-footer" v-if="!isCollapse">
        <div class="sidebar-footer-title">核体 - HeTi</div>
        <div class="sidebar-footer-sub">企业级智能体平台</div>
      </div>
    </aside>

    <div class="mobile-mask" v-if="mobileOpen" @click="mobileOpen = false"></div>

    <div class="main-wrap">
      <header class="topbar">
        <div class="topbar-left">
          <button class="collapse-btn" @click="toggleSidebar" aria-label="切换菜单">
            <el-icon :size="20"><Fold v-if="!isCollapse && !isMobile" /><Expand v-else /></el-icon>
          </button>
          <el-breadcrumb separator="/">
            <el-breadcrumb-item :to="{ path: '/dashboard' }">首页</el-breadcrumb-item>
            <el-breadcrumb-item v-if="currentTitle">{{ currentTitle }}</el-breadcrumb-item>
          </el-breadcrumb>
        </div>
        <div class="topbar-right">
          <span class="env-badge">管理端</span>
          <el-dropdown trigger="click" @command="handleCommand">
            <span class="user-entry">
              <span class="avatar">{{ avatarText }}</span>
              <span class="user-name">{{ auth.displayName }}</span>
              <el-icon class="el-icon--right"><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile" disabled>
                  <span class="dropdown-username">{{ auth.user?.username || 'admin' }}</span>
                </el-dropdown-item>
                <el-dropdown-item divided command="password">
                  <el-icon><Key /></el-icon>修改密码
                </el-dropdown-item>
                <el-dropdown-item command="logout">
                  <el-icon><SwitchButton /></el-icon>退出登录
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>

      <main class="content" :class="{ 'content-fill': route.meta.fill }">
        <router-view v-slot="{ Component }">
          <component :is="Component" />
        </router-view>
      </main>
    </div>

    <el-dialog v-model="pwdVisible" title="修改密码" width="420px" :close-on-click-modal="false">
      <el-form ref="pwdFormRef" :model="pwdForm" :rules="pwdRules" label-width="88px" @submit.prevent>
        <el-form-item label="原密码" prop="oldPassword">
          <el-input v-model="pwdForm.oldPassword" type="password" show-password autocomplete="current-password" />
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword">
          <el-input v-model="pwdForm.newPassword" type="password" show-password autocomplete="new-password" />
        </el-form-item>
        <el-form-item label="确认密码" prop="confirmPassword">
          <el-input v-model="pwdForm.confirmPassword" type="password" show-password autocomplete="new-password" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pwdVisible = false">取消</el-button>
        <el-button type="primary" :loading="pwdLoading" @click="submitPassword">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, onMounted, onBeforeUnmount, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { authApi } from '@/api'
import BrandMark from '@/components/BrandMark.vue'
import { siteName, loadPublicConfig, applyDocumentTitle } from '@/utils/site'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const isCollapse = ref(false)
const mobileOpen = ref(false)
const isMobile = ref(false)

const activeMenu = computed(() => route.path)
const currentTitle = computed(() => (route.meta.title as string) || '')
watch([currentTitle, siteName], () => applyDocumentTitle(currentTitle.value), { immediate: true })
loadPublicConfig().then(() => applyDocumentTitle(currentTitle.value))
const avatarText = computed(() => {
  const name = auth.displayName || 'A'
  return name.slice(0, 1).toUpperCase()
})

function checkMobile() {
  isMobile.value = window.innerWidth < 900
  if (isMobile.value) {
    isCollapse.value = false
  }
}

onMounted(() => {
  checkMobile()
  window.addEventListener('resize', checkMobile)
})
onBeforeUnmount(() => window.removeEventListener('resize', checkMobile))

function toggleSidebar() {
  if (isMobile.value) {
    mobileOpen.value = !mobileOpen.value
  } else {
    isCollapse.value = !isCollapse.value
  }
}

function onMenuSelect() {
  if (isMobile.value) mobileOpen.value = false
}

function handleCommand(cmd: string) {
  if (cmd === 'logout') {
    auth.logout()
    ElMessage.success('已退出登录')
    router.replace('/login')
  } else if (cmd === 'password') {
    pwdVisible.value = true
  }
}

// password dialog
const pwdVisible = ref(false)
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

async function submitPassword() {
  if (!pwdFormRef.value) return
  await pwdFormRef.value.validate()
  pwdLoading.value = true
  try {
    await authApi.changePassword({ oldPassword: pwdForm.oldPassword, newPassword: pwdForm.newPassword })
    ElMessage.success('密码修改成功，请重新登录')
    pwdVisible.value = false
    pwdForm.oldPassword = ''
    pwdForm.newPassword = ''
    pwdForm.confirmPassword = ''
    auth.logout()
    router.replace('/login')
  } finally {
    pwdLoading.value = false
  }
}
</script>

<style scoped>
.admin-shell {
  display: flex;
  height: 100vh;
  overflow: hidden;
  background: var(--bg-app);
}
.sidebar {
  width: var(--layout-sidebar-width);
  background: linear-gradient(180deg, #0f3d2a 0%, #0a2e1f 100%);
  color: #fff;
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  transition: width 0.2s ease;
  position: sticky;
  top: 0;
  height: 100vh;
  overflow-y: auto;
  overflow-x: hidden;
  border-right: 1px solid rgba(255,255,255,0.06);
}
.sidebar.collapsed {
  width: 72px;
}
.sidebar-brand {
  height: 52px;
  display: flex;
  align-items: center;
  padding: 0 12px;
  border-bottom: 1px solid rgba(255,255,255,0.08);
  flex-shrink: 0;
}
.side-menu {
  flex: 1;
  padding: 8px 6px;
  background: transparent !important;
}
.side-menu:not(.el-menu--collapse) {
  width: 100%;
}
:deep(.el-menu-item) {
  border-radius: 7px;
  margin: 2px 0;
  height: 36px;
  line-height: 36px;
}
:deep(.el-menu-item:hover) {
  background: rgba(255,255,255,0.08) !important;
}
:deep(.el-menu-item.is-active) {
  background: rgba(7, 193, 96, 0.28) !important;
  color: #fff !important;
  font-weight: 600;
}
:deep(.el-menu-item .el-icon) {
  font-size: 18px;
}
.sidebar-footer {
  padding: 10px 14px 12px;
  border-top: 1px solid rgba(255,255,255,0.08);
  font-size: 12px;
  color: rgba(255,255,255,0.55);
}
.sidebar-footer-title {
  font-weight: 600;
  color: rgba(255,255,255,0.85);
  margin-bottom: 2px;
}

.main-wrap {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.topbar {
  height: var(--layout-header-height);
  background: #fff;
  border-bottom: 1px solid var(--border-default);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 14px;
  position: sticky;
  top: 0;
  z-index: 10;
  gap: 16px;
}
.topbar-left {
  display: flex;
  align-items: center;
  gap: 14px;
  min-width: 0;
}
.collapse-btn {
  border: none;
  background: transparent;
  padding: 6px;
  cursor: pointer;
  color: #595959;
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.collapse-btn:hover {
  background: #f5f5f5;
  color: var(--brand-primary);
}
.topbar-right {
  display: flex;
  align-items: center;
  gap: 16px;
}
.env-badge {
  font-size: 12px;
  color: var(--brand-primary);
  background: var(--brand-primary-soft);
  padding: 4px 10px;
  border-radius: 999px;
  font-weight: 500;
}
.user-entry {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  color: var(--text-primary);
}
.avatar {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  background: linear-gradient(135deg, #07C160, #059B4D);
  color: #fff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  font-weight: 600;
}
.user-name {
  font-size: 14px;
  max-width: 140px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.dropdown-username {
  color: var(--text-secondary);
  font-size: 12px;
}
.content {
  flex: 1;
  padding: 12px 14px;
  min-width: 0;
  overflow-y: auto;
  overflow-x: hidden;
}
.content.content-fill {
  overflow: hidden;
}
.app-footer {
  padding: 8px 16px 12px;
  text-align: center;
  font-size: 12px;
  color: #999;
}

.mobile-mask {
  display: none;
}

@media (max-width: 900px) {
  .sidebar {
    position: fixed;
    left: 0;
    top: 0;
    bottom: 0;
    height: auto;
    z-index: 1001;
    transform: translateX(-100%);
    transition: transform 0.2s ease;
    width: var(--layout-sidebar-width) !important;
  }
  .sidebar.mobile-open {
    transform: translateX(0);
  }
  .mobile-mask {
    display: block;
    position: fixed;
    inset: 0;
    background: rgba(0,0,0,0.35);
    z-index: 1000;
  }
  .content {
    padding: 14px;
  }
  .user-name { display: none; }
}
</style>
