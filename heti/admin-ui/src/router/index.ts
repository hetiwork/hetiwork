import { createRouter, createWebHistory } from 'vue-router'
import { getToken } from '@/api/http'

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
        { path: 'dashboard', name: 'Dashboard', component: () => import('@/views/DashboardView.vue'), meta: { title: '平台概览', icon: 'DataBoard' } },
        { path: 'users', name: 'Users', component: () => import('@/views/UsersView.vue'), meta: { fill: true, title: '用户管理', icon: 'User' } },
        { path: 'audit', name: 'Audit', component: () => import('@/views/AuditView.vue'), meta: { fill: true, title: '用户审计', icon: 'DataAnalysis' } },
        { path: 'orgs', name: 'Orgs', component: () => import('@/views/OrgsView.vue'), meta: { fill: true, title: '组织架构', icon: 'OfficeBuilding' } },
        { path: 'devices', name: 'Devices', component: () => import('@/views/DevicesView.vue'), meta: { fill: true, title: '智能体客户端', icon: 'Monitor' } },
        { path: 'tasks', name: 'Tasks', component: () => import('@/views/TasksView.vue'), meta: { fill: true, title: '任务管理', icon: 'List' } },
        { path: 'notifications', name: 'Notifications', component: () => import('@/views/NotificationsView.vue'), meta: { fill: true, title: '通知管理', icon: 'Bell' } },
        { path: 'documents', name: 'Documents', component: () => import('@/views/DocumentsView.vue'), meta: { fill: true, title: '文档中心', icon: 'FolderOpened' } },
        { path: 'models', name: 'Models', component: () => import('@/views/ModelsView.vue'), meta: { fill: true, title: '模型预设', icon: 'Cpu' } },
        { path: 'api-integrations', name: 'ApiIntegrations', component: () => import('@/views/ApiIntegrationsView.vue'), meta: { fill: true, title: 'API 集成', icon: 'Connection' } },
        { path: 'db-integrations', name: 'DbIntegrations', component: () => import('@/views/DbIntegrationsView.vue'), meta: { fill: true, title: '数据库集成', icon: 'Coin' } },
        { path: 'app-releases', name: 'AppReleases', component: () => import('@/views/AppReleasesView.vue'), meta: { fill: true, title: '版本升级', icon: 'UploadFilled' } },
        { path: 'settings', name: 'Settings', component: () => import('@/views/SettingsView.vue'), meta: { title: '系统设置', icon: 'Setting' } },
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
  return true
})

router.afterEach((to) => {
  const base = '核体 - HeTi 管理后台'
  document.title = to.meta.title ? `${to.meta.title} - ${base}` : base
})

export default router
