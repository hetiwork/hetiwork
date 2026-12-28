import { createRouter, createWebHistory } from 'vue-router'
import { getStoredUser, getToken } from '@/api/http'
import type { AdminUser } from '@/api/types'
import { landingPath, moduleAllowed } from './menu'

const router = createRouter({
  history: createWebHistory('/admin/'),
  routes: [
    {
      path: '/login',
      name: 'Login',
      component: () => import('@/views/LoginView.vue'),
      meta: { public: true, title: '登录' },
    },
    {
      path: '/',
      component: () => import('@/layouts/AdminLayout.vue'),
      children: [
        { path: '', redirect: '/dashboard' },
        { path: 'dashboard', name: 'Dashboard', component: () => import('@/views/DashboardView.vue'), meta: { title: '平台概览', icon: 'DataBoard', module: 'dashboard' } },
        { path: 'orgs', name: 'Orgs', component: () => import('@/views/OrgsView.vue'), meta: { fill: true, title: '组织架构', icon: 'OfficeBuilding', module: 'orgs' } },
        { path: 'admins', name: 'Admins', component: () => import('@/views/AdminsView.vue'), meta: { fill: true, title: '管理员管理', icon: 'Avatar', module: 'admins' } },
        { path: 'devices', name: 'Devices', component: () => import('@/views/DevicesView.vue'), meta: { fill: true, title: '智能体客户端', icon: 'Monitor', module: 'devices' } },
        { path: 'tasks', name: 'Tasks', component: () => import('@/views/TasksView.vue'), meta: { fill: true, title: '任务管理', icon: 'List', module: 'tasks' } },
        { path: 'notifications', name: 'Notifications', component: () => import('@/views/NotificationsView.vue'), meta: { fill: true, title: '通知管理', icon: 'Bell', module: 'notifications' } },
        { path: 'ontology', name: 'Ontology', component: () => import('@/views/OntologyView.vue'), meta: { fill: true, title: '数据模型本体', icon: 'Share', module: 'ontology' } },
        { path: 'models', name: 'Models', component: () => import('@/views/ModelsView.vue'), meta: { fill: true, title: '模型预设', icon: 'Cpu', module: 'models' } },
        // 原三个资源模块已迁移到「数据模型本体」的选项卡，旧地址保留跳转
        { path: 'documents', redirect: { path: '/ontology', query: { tab: 'documents' } } },
        { path: 'api-integrations', redirect: { path: '/ontology', query: { tab: 'api' } } },
        { path: 'db-integrations', redirect: { path: '/ontology', query: { tab: 'db' } } },
        { path: 'app-releases', name: 'AppReleases', component: () => import('@/views/AppReleasesView.vue'), meta: { fill: true, title: '版本升级', icon: 'UploadFilled', module: 'releases' } },
        { path: 'audit', name: 'Audit', component: () => import('@/views/AuditView.vue'), meta: { fill: true, title: '用户审计', icon: 'DataAnalysis', module: 'audit' } },
        { path: 'settings', name: 'Settings', component: () => import('@/views/SettingsView.vue'), meta: { title: '系统设置', icon: 'Setting', module: 'settings' } },
        // 用户管理已合并进组织架构页，保留旧路径避免书签 404
        { path: 'users', redirect: '/orgs' },
      ],
    },
    {
      path: '/:pathMatch(.*)*',
      redirect: '/dashboard',
    },
  ],
})

router.beforeEach((to) => {
  const token = getToken()
  if (!to.meta.public && !token) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.path === '/login' && token) {
    return { path: '/dashboard' }
  }
  if (!to.meta.public && token) {
    const user = getStoredUser<AdminUser>()
    const module = typeof to.meta.module === 'string' ? to.meta.module : null
    if (!moduleAllowed(user, module)) {
      const target = landingPath(user)
      // 目标与当前一致时放行，交由页面内的 403 提示兜底，避免重定向死循环
      return target === to.path ? true : { path: target }
    }
  }
  return true
})

router.afterEach((to) => {
  const base = '核体 - HeTi 管理后台'
  document.title = to.meta.title ? `${to.meta.title} - ${base}` : base
})

export default router
