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
  authMask?: string
  hasAuthConfig?: boolean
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
  smsProvider?: 'none' | 'mock' | 'aliyun'
  aliyunSmsKeyId?: string
  aliyunSmsKeySecret?: string
  aliyunSmsSignName?: string
  aliyunSmsTemplateCode?: string
  [key: string]: unknown
}

export interface WeChatConfig {
  enabled?: boolean
  miniProgramAppId?: string
  miniProgramSecret?: string
  miniProgramShowMessages?: boolean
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
  mpCallbackUrl?: string
  bindUrl?: string
  entryUrl?: string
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

export interface OntologyField {
  id: string
  name: string
  type: string
  note?: string
  nullable?: boolean
  primaryKey?: boolean
  sample?: string
  rules?: string
  enumValues?: string[]
  min?: string
  max?: string
  synonym?: string
  unit?: string
  sensitive?: boolean
  sourceField?: string
}

export interface OntologyNode {
  id: string
  kind: string
  name: string
  note?: string
  sourceId?: string
  sourceName?: string
  sourceKind?: string
  sql?: string
  method?: string
  path?: string
  baseUrl?: string
  sectionId?: string
  preview?: string
  entityCode?: string
  synonyms?: string[]
  owner?: string
  sensitivity?: string
  actionKey?: string
  riskLevel?: string
  requiresApproval?: boolean
  idempotencyKey?: string
  endpointName?: string
  auditFields?: string[]
  metricKey?: string
  formula?: string
  unit?: string
  sourceEntities?: string[]
  rulesText?: string
  rulesReviewed?: boolean
  x: number
  y: number
  fields?: OntologyField[]
  sampleValues?: Record<string, string>
}

export interface OntologyEdge {
  id: string
  from: string
  to: string
  fromAnchor?: string
  toAnchor?: string
  cardinality: '1:1' | '1:N' | 'N:N' | string
  label?: string
  description?: string
  relationType?: string
  fromField?: string
  toField?: string
  joinType?: string
  idAlignment?: string
  offsetX?: number
  offsetY?: number
}

export interface OntologyGraph {
  nodes: OntologyNode[]
  edges: OntologyEdge[]
}

export interface OntologyGovernanceIssue {
  severity?: 'blocker' | 'warning'
  code?: string
  message: string
  targetType?: string
  targetId?: string
  targetName?: string
}

export interface OntologyGovernanceChecklistItem {
  key: string
  label: string
  done?: boolean
  hint?: string
}

export interface OntologyGovernanceMetrics {
  entityCount?: number
  entityBoundCount?: number
  entityBindingRate?: number
  relationCount?: number
  relationComputableCount?: number
  relationComputableRate?: number
  fieldCount?: number
  fieldSemanticCount?: number
  fieldSemanticRate?: number
  docRuleCount?: number
  docRuleReviewedCount?: number
  docRuleRate?: number
  actionCount?: number
  actionGovernedCount?: number
  actionGovernanceRate?: number
  metricCount?: number
}

export interface OntologyGovernanceReport {
  ontologyId: string
  ontologyName?: string
  status?: string
  score?: number
  maxScore?: number
  level?: string
  blockerCount?: number
  warningCount?: number
  blockers?: OntologyGovernanceIssue[]
  warnings?: OntologyGovernanceIssue[]
  todos?: (OntologyGovernanceIssue & { severity?: 'blocker' | 'warning' })[]
  metrics?: OntologyGovernanceMetrics
  checklist?: OntologyGovernanceChecklistItem[]
  generatedAt?: number
}

export interface OntologySummary {
  id: string
  name: string
  description?: string
  semanticDescription?: string
  enabled?: boolean
  orgId?: string | null
  orgName?: string
  createdAt?: number
  updatedAt?: number
  nodeCount?: number
  edgeCount?: number
  owner?: string
  version?: string
  status?: 'draft' | 'published' | string
  publishedAt?: number | null
  reviewedAt?: number | null
  governanceScore?: number
  governanceLevel?: string
  blockerCount?: number
  warningCount?: number
}

export interface OntologyDetail extends OntologySummary {
  graph: OntologyGraph
  governance?: OntologyGovernanceReport
}

export interface OntologyGovernanceOverviewItem {
  id: string
  name: string
  status?: string
  version?: string
  orgName?: string
  owner?: string
  score?: number
  level?: string
  blockerCount?: number
  warningCount?: number
  metrics?: OntologyGovernanceMetrics
  todos?: OntologyGovernanceIssue[]
}

export interface OntologyGovernanceOverview {
  items: OntologyGovernanceOverviewItem[]
  count: number
  averageScore: number
  totalBlockers: number
  pendingActionRequests: number
  openFeedback: number
}

export interface OntologyTemplateItem {
  key: string
  name: string
  description?: string
  semanticDescription?: string
  nodeCount?: number
  edgeCount?: number
}

export interface OntologyActionRequest {
  id: string
  ontologyId?: string
  ontologyName?: string
  actionNodeId?: string
  actionKey?: string
  actionName?: string
  riskLevel?: string
  connectorId?: string
  endpointName?: string
  method?: string
  path?: string
  args?: Record<string, unknown>
  reason?: string
  status?: string
  requesterId?: string
  requesterName?: string
  approverId?: string
  approvalNote?: string
  idempotencyKey?: string
  result?: Record<string, unknown>
  error?: string
  createdAt?: number
  updatedAt?: number
  approvedAt?: number | null
  executedAt?: number | null
  orgId?: string
}

export interface OntologyActionAudit {
  id: string
  event: string
  actorId?: string
  actorType?: string
  detail?: string
  createdAt?: number
  actorName?: string
}

export interface OntologyFeedbackItem {
  id: string
  ontologyId?: string
  ontologyName?: string
  entityName?: string
  actionKey?: string
  kind?: string
  content?: string
  status?: string
  createdAt?: number
  resolvedAt?: number | null
  resolution?: string
  createdByName?: string
}

export interface OntologyResourceItem {
  id: string
  kind: string
  name: string
  note?: string
  sourceId?: string
  sourceName?: string
  sourceKind?: string
  customSqlId?: string
  sql?: string
  method?: string
  path?: string
  baseUrl?: string
  sectionId?: string
  preview?: string
  tokens?: number
  orgName?: string
  fields?: OntologyField[]
  relations?: unknown[]
}

export interface OntologyResourceCenter {
  databases: OntologyResourceItem[]
  apis: OntologyResourceItem[]
  documents: OntologyResourceItem[]
}

export interface OntologyDbSchemaTable {
  name: string
  kind: string
  columns: OntologyField[]
}

export interface OntologyDbSchema {
  templateId: string
  tables: OntologyDbSchemaTable[]
  linked?: boolean
  message?: string
}

export interface OntologySqlPreviewResult {
  success?: boolean
  valid?: boolean
  columns?: string[]
  rows?: string[][]
  fields?: OntologyField[]
  total?: number | null
  page?: number
  size?: number
  elapsedMs?: number
  error?: string
  warning?: string
  message?: string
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
