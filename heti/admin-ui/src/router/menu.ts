import type { AdminUser } from '@/api/types'

export interface MenuItem {
  path: string
  title: string
  icon: string
  /** 对应后端模块 key，顺序与 ADMIN_MODULES 一致 */
  module: string
}

/** 侧栏菜单与路由权限的唯一来源 */
export const MENU_ITEMS: MenuItem[] = [
  { path: '/dashboard', title: '平台概览', icon: 'DataBoard', module: 'dashboard' },
  { path: '/orgs', title: '组织架构', icon: 'OfficeBuilding', module: 'orgs' },
  { path: '/admins', title: '管理员管理', icon: 'Avatar', module: 'admins' },
  { path: '/devices', title: '智能体客户端', icon: 'Monitor', module: 'devices' },
  { path: '/tasks', title: '任务管理', icon: 'List', module: 'tasks' },
  { path: '/notifications', title: '通知管理', icon: 'Bell', module: 'notifications' },
  { path: '/documents', title: '文档中心', icon: 'FolderOpened', module: 'documents' },
  { path: '/models', title: '模型预设', icon: 'Cpu', module: 'models' },
  { path: '/api-integrations', title: 'API 集成', icon: 'Connection', module: 'api' },
  { path: '/db-integrations', title: '数据库集成', icon: 'Coin', module: 'db' },
  { path: '/app-releases', title: '版本升级', icon: 'UploadFilled', module: 'releases' },
  { path: '/audit', title: '用户审计', icon: 'DataAnalysis', module: 'audit' },
  { path: '/settings', title: '系统设置', icon: 'Setting', module: 'settings' },
]

/**
 * 是否可访问某模块：超管不限；无任何模块权限的非超管仅可访问概览页；
 * 权限信息尚未加载时放行，由后端 403 兜底。
 */
export function moduleAllowed(user: AdminUser | null | undefined, module?: string | null): boolean {
  if (!module) return true
  if (!user) return true
  if (user.isSuper) return true
  const list = user.modules
  if (!Array.isArray(list)) return true
  if (list.length === 0) return module === 'dashboard'
  return list.includes(module)
}

/** 当前管理员可见的菜单（管理员管理仅超管可见） */
export function visibleMenu(user: AdminUser | null | undefined): MenuItem[] {
  return MENU_ITEMS.filter((item) =>
    item.module === 'admins' ? !!user?.isSuper : moduleAllowed(user, item.module),
  )
}

/** 登录后默认落地页：第一个有权限的菜单 */
export function landingPath(user: AdminUser | null | undefined): string {
  const items = visibleMenu(user)
  return items.length ? items[0].path : '/dashboard'
}
