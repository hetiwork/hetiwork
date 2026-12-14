export interface PageResult<T> {
  items: T[]
  total: number
  page: number
  size: number
}

export interface NameValue {
  name: string
  value: number
}

export interface AdminUser {
  id: string
  username: string
  name: string
  role: string
}

export interface AdminLoginResult {
  token: string
  user: AdminUser
}

export interface OverviewStats {
  users: number
  devices: number
  onlineDevices: number
  tasks: number
  runningTasks: number
  notifications: number
  apiConnectors: number
  dbTemplates: number
  taskTrend: { date: string; count: number }[]
  devicePlatform: NameValue[]
  taskStatus: NameValue[]
}

export interface UserItem {
  id: string
  phone: string
  nickname: string
  status: 'active' | 'disabled'
  deviceCount?: number
  taskCount?: number
  createdAt?: string
  lastLoginAt?: string
}

export interface DeviceItem {
  id: string
  deviceId?: string
  userId?: string
  userPhone?: string
  userNickname?: string
  name: string
  platform: string
  appVersion: string
  status?: 'online' | 'offline'
  online?: boolean
  enabled: boolean
  lastOnlineAt?: string
  createdAt?: string
}

export interface TaskItem {
  id: string
  title: string
  prompt?: string
  status: string
  deviceId?: string
  deviceName?: string
  userId?: string
  userPhone?: string
  model?: string
  createdAt?: string
  updatedAt?: string
  finishedAt?: string
  artifactTags?: string[]
  source?: string
  userNickname?: string
}

export interface TaskMessage {
  id?: string
  role: string
  content: string
  createdAt?: string
}

export interface TaskArtifact {
  id?: string
  name: string
  type?: string
  url?: string
  size?: number
  createdAt?: string
}

export interface TaskEvent {
  id?: string
  type: string
  status?: string
  message?: string
  createdAt?: string
}

export interface TaskDetail extends TaskItem {
  messages?: TaskMessage[]
  artifacts?: TaskArtifact[]
  events?: TaskEvent[]
  timeline?: TaskEvent[]
}

export interface NotificationItem {
  id: string
  title: string
  content: string
  scope?: string
  status?: string
  createdAt?: string
}

export interface ModelPreset {
  id?: string
  provider: string
  name: string
  baseUrl: string
  defaultModel: string
  apiKey?: string
  apiKeyMask?: string
  enabled: boolean
}

export interface ApiConnector {
  id?: string
  name: string
  baseUrl: string
  authType: 'none' | 'bearer' | 'apiKey' | 'basic' | 'oauth2'
  authConfig?: string
  endpoints: string
  enabled: boolean
}

export interface DbTemplate {
  id?: string
  name: string
  dbType: 'postgresql' | 'mysql' | 'sqlserver' | 'oracle' | 'sqlite'
  host: string
  port: number
  databaseName: string
  username: string
  password?: string
  readOnly: boolean
  enabled: boolean
  note?: string
}

export interface DbAudit {
  id: string
  templateId?: string
  templateName?: string
  operator?: string
  action: string
  sqlSummary?: string
  result?: string
  createdAt?: string
}

export interface SystemSettings {
  siteName?: string
  gatewayBaseUrl?: string
  smsProvider?: 'mock' | 'aliyun'
  aliyunSmsKeyId?: string
  aliyunSmsKeySecret?: string
  aliyunSmsSignName?: string
  aliyunSmsTemplateCode?: string
  [key: string]: unknown
}

export interface WeChatConfig {
  miniProgramAppId?: string
  miniProgramSecret?: string
  serviceAppId?: string
  serviceAppSecret?: string
  serviceToken?: string
  templateTaskDone?: string
  templateApproval?: string
  templateFailed?: string
}
