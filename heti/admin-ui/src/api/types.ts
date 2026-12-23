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
  status?: 'active' | 'disabled'
  /** 超级管理员：不受组织范围与模块权限限制 */
  isSuper?: boolean
  /** 被直接分配的组织节点（不含后代） */
  orgIds?: string[]
  orgNames?: string[]
  /** 可操作的后台模块 key，超管为空也可访问全部 */
  modules?: string[]
}

/** 后台模块（key + 中文标签，顺序即菜单顺序） */
export interface AdminModule {
  key: string
  label: string
}

/** 管理员管理列表项 */
export interface AdminItem {
  id: string
  username: string
  name: string
  status: 'active' | 'disabled'
  isSuper: boolean
  createdAt?: number
  role?: string
  orgIds: string[]
  orgNames: string[]
  modules: string[]
}

export interface AdminCreatePayload {
  username: string
  password: string
  name: string
  status?: 'active' | 'disabled'
  orgIds?: string[]
  modules?: string[]
}

export interface AdminUpdatePayload {
  name?: string
  status?: 'active' | 'disabled'
  password?: string
  orgIds?: string[]
  modules?: string[]
  isSuper?: boolean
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
  name?: string
  nickname: string
  status: 'active' | 'disabled'
  deviceCount?: number
  taskCount?: number
  orgId?: string | null
  orgName?: string | null
  createdAt?: string
  lastLoginAt?: string
}

export interface OrgNode {
  id: string
  name: string
  parentId?: string | null
  sortOrder?: number
  /** 直属用户数 */
  userCount?: number
  /** 被分配管理该节点（直属）的管理员数 */
  adminCount?: number
  children?: OrgNode[]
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
  /** 所属组织；空表示公共资源 */
  orgId?: string | null
  orgName?: string | null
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
  passwordMask?: string
  hasPassword?: boolean
  readOnly: boolean
  enabled: boolean
  note?: string
  description?: string
  semanticJson?: string
  /** 所属组织；空表示公共资源 */
  orgId?: string | null
  orgName?: string | null
}

export interface DbAudit {
  id: string
  templateId?: string
  templateName?: string
  connectionName?: string
  operator?: string
  userPhone?: string
  deviceId?: string
  action: string
  sqlSummary?: string
  sqlDigest?: string
  result?: string
  status?: string
  rowCount?: number | null
  durationMs?: number | null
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
  openAppId?: string
  openAppSecret?: string
  qrLoginEnabled?: boolean
  qrRedirectUri?: string
  qrCallbackUrl?: string
  bindUrl?: string
  mpBoundUsers?: number
  webBoundUsers?: number
}

export interface AuditOverview {
  from: number
  to: number
  totalEvents: number
  users: number
  devices: number
  tasks: number
  totalTokens: number
  llmCalls: number
  instructions: number
  fileUploads: number
  apiCalls: number
  dbQueries: number
  artifacts: number
  views: number
  downloads: number
  clients: number
  categoryBreakdown: { name: string; value: number }[]
  dailyTrend: { date: string; count: number }[]
}

export interface AuditEventItem {
  id: string
  userId?: string
  phone?: string
  userName?: string
  orgName?: string
  deviceId?: string
  deviceName?: string
  taskId?: string
  taskTitle?: string
  category: string
  action: string
  target?: string
  detail?: string
  model?: string
  promptTokens?: number
  completionTokens?: number
  totalTokens?: number
  durationMs?: number
  status?: string
  createdAt: number
}

export interface AuditUserStat {
  userId: string
  name: string
  phone: string
  orgName?: string
  devices: number
  tasks: number
  instructions: number
  fileUploads: number
  apiCalls: number
  dbQueries: number
  artifacts: number
  views: number
  downloads: number
  llmCalls: number
  totalTokens: number
  models: string[]
  events: number
  lastActiveAt: number
}

export interface AuditMeta {
  users: { id: string; phone: string; name: string; orgName?: string }[]
  devices: { deviceId: string; name: string; platform: string }[]
  categories: { value: string; label: string }[]
}

export interface AppRelease {
  id?: string
  platform: 'macos' | 'windows' | 'ubuntu' | 'kylin'
  version: string
  downloadUrl: string
  notes?: string
  enabled: boolean
  createdAt?: number
  updatedAt?: number
}

export interface DocumentItem {
  id: string
  title: string
  category: string
  summary: string
  tags?: string
  status: string
  currentVersion?: string
  updatedAt?: number
  versionCount?: number
  /** 所属组织；空表示公共资源 */
  orgId?: string | null
  orgName?: string | null
}

export interface DocVersion {
  id: string
  version: string
  status: string
  summary?: string
  sourceName?: string
  publishedAt?: number | null
  createdAt?: number
  sectionCount?: number
}

export interface DocSection {
  id: string
  anchor: string
  headingPath: string
  ord: number
  summary?: string
  preview?: string
  tokens?: number
}

export interface DocumentDetail {
  doc: DocumentItem
  versions: DocVersion[]
  sections: DocSection[]
  versionId: string
}

export interface DocumentUploadResult {
  docId: string
  versionId: string
  version: string
  summary: string
  sectionCount: number
  markdownPreview: string
  sections: { anchor: string; headingPath: string; summary: string }[]
}
