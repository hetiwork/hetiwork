import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { authApi } from '@/api'
import { clearAuth, getStoredUser, getToken, setAuth } from '@/api/http'
import type { AdminUser } from '@/api/types'

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(getToken())
  const user = ref<AdminUser | null>(getStoredUser<AdminUser>())

  const isLoggedIn = computed(() => !!token.value)
  const displayName = computed(() => user.value?.name || user.value?.username || '管理员')

  async function login(username: string, password: string) {
    const res = await authApi.login({ username, password })
    token.value = res.token
    user.value = res.user
    setAuth(res.token, res.user)
    return res
  }

  async function fetchMe() {
    if (!token.value) return null
    try {
      const me = await authApi.me()
      // backend may return {user:...} or the user directly
      const u = (me && me.user) ? me.user : me
      if (u && u.username) {
        user.value = u
        setAuth(token.value, u)
      }
      return user.value
    } catch {
      return null
    }
  }

  function logout() {
    token.value = null
    user.value = null
    clearAuth()
  }

  return { token, user, isLoggedIn, displayName, login, fetchMe, logout }
})
