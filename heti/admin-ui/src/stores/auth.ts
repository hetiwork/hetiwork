import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { authApi } from '@/api'
import { clearAuth, getStoredUser, getToken, setAuth } from '@/api/http'
import type { AdminUser } from '@/api/types'
import { moduleAllowed } from '@/router/menu'

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(getToken())
  const user = ref<AdminUser | null>(getStoredUser<AdminUser>())
  /** 是否已从 /auth/me 拉取到权限信息 */
  const permsLoading = ref(false)

  const isLoggedIn = computed(() => !!token.value)
  const displayName = computed(() => user.value?.name || user.value?.username || '管理员')
  const isSuper = computed(() => user.value?.isSuper === true)
  const modules = computed<string[]>(() => user.value?.modules || [])
  /** 直接分配的组织节点（不含后代，后代由后端递归计算） */
  const orgIds = computed<string[]>(() => user.value?.orgIds || [])
  const orgNames = computed<string[]>(() => user.value?.orgNames || [])
  const permsLoaded = computed(() => !!user.value && (isSuper.value || Array.isArray(user.value.modules)))

  /**
   * 是否可访问某后台模块。
   * 超管不限；无模块权限的非超管仅可访问概览页；权限未加载时放行（由后端 403 兜底）。
   */
  function can(module: string): boolean {
    return moduleAllowed(user.value, module)
  }

  /** 是否可维护（新增/修改/删除）归属指定组织的资源；公共资源仅超管可维护 */
  function canMaintain(orgId?: string | null): boolean {
    if (isSuper.value) return true
    if (!orgId) return false
    return orgIds.value.includes(orgId)
  }

  async function login(username: string, password: string) {
    const res = await authApi.login({ username, password })
    token.value = res.token
    user.value = res.user
    setAuth(res.token, res.user)
    // 登录响应不含权限信息，登录后立即拉取 /auth/me 补齐 isSuper / orgIds / modules
    await fetchMe()
    return res
  }

  async function fetchMe() {
    if (!token.value) return null
    permsLoading.value = true
    try {
      const me = await authApi.me()
      // 后端 /auth/me 直接返回管理员对象；兼容 {user:...} 包装
      const raw = me as unknown as { user?: AdminUser } & AdminUser
      const u: AdminUser | undefined = raw && raw.user ? raw.user : raw
      if (u && u.username) {
        user.value = u
        setAuth(token.value, u)
      }
      return user.value
    } catch {
      return null
    } finally {
      permsLoading.value = false
    }
  }

  /** 权限信息缺失（例如升级前缓存的登录用户）时补拉一次 */
  async function ensurePerms() {
    if (!token.value) return null
    if (permsLoaded.value) return user.value
    return fetchMe()
  }

  function logout() {
    token.value = null
    user.value = null
    clearAuth()
  }

  return {
    token,
    user,
    isLoggedIn,
    displayName,
    isSuper,
    modules,
    orgIds,
    orgNames,
    permsLoaded,
    permsLoading,
    can,
    canMaintain,
    login,
    fetchMe,
    ensurePerms,
    logout,
  }
})
