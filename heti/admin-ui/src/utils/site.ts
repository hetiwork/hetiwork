import { ref } from 'vue'
import http from '@/api/http'

export interface PublicConfig {
  siteName: string
  gatewayBaseUrl: string
  noticeText: string
}

export const siteName = ref('核体 - HeTi')
export const gatewayBaseUrl = ref('')
export const noticeText = ref('')
let loaded = false

export async function loadPublicConfig(force = false): Promise<PublicConfig> {
  if (loaded && !force) return { siteName: siteName.value, gatewayBaseUrl: gatewayBaseUrl.value, noticeText: noticeText.value }
  try {
    const { data } = await http.get<PublicConfig>('/api/public/config')
    if (data?.siteName) siteName.value = data.siteName
    gatewayBaseUrl.value = data.gatewayBaseUrl || ''
    noticeText.value = data.noticeText || ''
  } catch {
    /* 使用默认值 */
  }
  loaded = true
  return { siteName: siteName.value, gatewayBaseUrl: gatewayBaseUrl.value, noticeText: noticeText.value }
}

export function applyDocumentTitle(pageTitle?: string) {
  const base = `${siteName.value} · 企业级智能体平台`
  document.title = pageTitle ? `${pageTitle} - ${base}` : base
}
