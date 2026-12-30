import http from './http'
import type {
  AdminCreatePayload,
  AdminItem,
  AdminModule,
  AdminUpdatePayload,
  AdminUser,
  AdminLoginResult,
  ApiConnector,
  AppRelease,
  DbAudit,
  DocumentItem,
  DocumentDetail,
  DocVersion,
  DocumentUploadResult,
  DbTemplate,
  DeviceItem,
  ModelPreset,
  NotificationItem,
  OrgNode,
  OverviewStats,
  PageResult,
  SystemSettings,
  TaskDetail,
  TaskItem,
  UserItem,
  WeChatConfig,
  OntologyDbSchema,
  OntologyDetail,
  OntologyResourceCenter,
  OntologySqlPreviewResult,
  OntologySummary,
  AuditOverview,
  AuditEventItem,
  AuditUserStat,
  AuditMeta,
} from './types'

export interface PageParams {
  page?: number
  size?: number
  keyword?: string
  status?: string
}

/** 组织+关键字查询（资源三模块共用） */
export interface OrgFilterParams {
  /** 组织 ID；'none' / 'public' 表示仅公共资源 */
  orgId?: string
}

/** 用户列表查询（支持按组织节点过滤） */
export interface UserListParams extends PageParams {
  /** 组织节点 ID；为空表示当前管理员可见范围内的全部用户 */
  orgId?: string
  /** 是否包含下级组织成员，默认 true */
  includeChildren?: boolean
}

function normalizePage<T>(data: any, page: number, size: number): PageResult<T> {
  if (Array.isArray(data)) {
    return { items: data, total: data.length, page, size }
  }
  if (data && Array.isArray(data.items)) {
    return {
      items: data.items,
      total: Number(data.total ?? data.items.length),
      page: Number(data.page ?? page),
      size: Number(data.size ?? size),
    }
  }
  // some backends use {records,total}
  if (data && Array.isArray(data.records)) {
    return {
      items: data.records,
      total: Number(data.total ?? data.records.length),
      page: Number(data.page ?? page),
      size: Number(data.size ?? size),
    }
  }
  return { items: [], total: 0, page, size }
}

export const authApi = {
  login(data: { username: string; password: string }) {
    return http.post<AdminLoginResult>('/api/admin/auth/login', data).then((r) => r.data)
  },
  me() {
    return http.get<AdminUser>('/api/admin/auth/me').then((r) => r.data)
  },
  changePassword(data: { oldPassword: string; newPassword: string }) {
    return http.post('/api/admin/auth/password', data).then((r) => r.data)
  },
}

export const statsApi = {
  overview() {
    return http.get<OverviewStats>('/api/admin/stats/overview').then((r) => r.data)
  },
}

export const usersApi = {
  async list(params: UserListParams): Promise<PageResult<UserItem>> {
    const page = params.page ?? 1
    const size = params.size ?? 20
    const { data } = await http.get('/api/admin/users', {
      params: {
        page,
        size,
        keyword: params.keyword || undefined,
        status: params.status || undefined,
        orgId: params.orgId || undefined,
        includeChildren: params.includeChildren === undefined ? undefined : params.includeChildren,
      },
    })
    return normalizePage<UserItem>(data, page, size)
  },
  get(id: string) {
    return http.get<UserItem>(`/api/admin/users/${id}`).then((r) => r.data)
  },
  update(id: string, payload: { nickname?: string; name?: string; status?: string; orgId?: string }) {
    return http.put(`/api/admin/users/${id}`, payload).then((r) => r.data)
  },
  create(payload: { phone: string; name: string; password: string; orgId?: string; status?: string }) {
    return http.post<{ id: string; message: string }>('/api/admin/users', payload).then((r) => r.data)
  },
  resetPassword(id: string, password: string) {
    return http.post(`/api/admin/users/${id}/reset-password`, { password }).then((r) => r.data)
  },
}

/** 管理员账号管理（列表非超管可读，增删改仅超管） */
export const adminsApi = {
  async modules(): Promise<AdminModule[]> {
    const { data } = await http.get('/api/admin/admins/modules')
    return Array.isArray(data) ? data : []
  },
  async list(params: PageParams): Promise<PageResult<AdminItem>> {
    const page = params.page ?? 1
    const size = params.size ?? 20
    const { data } = await http.get('/api/admin/admins', {
      params: {
        page,
        size,
        keyword: params.keyword || undefined,
        status: params.status || undefined,
      },
    })
    return normalizePage<AdminItem>(data, page, size)
  },
  get(id: string) {
    return http.get<AdminItem>(`/api/admin/admins/${id}`).then((r) => r.data)
  },
  create(payload: AdminCreatePayload) {
    return http.post<{ id: string; message: string }>('/api/admin/admins', payload).then((r) => r.data)
  },
  update(id: string, payload: AdminUpdatePayload) {
    return http.put(`/api/admin/admins/${id}`, payload).then((r) => r.data)
  },
  remove(id: string) {
    return http.delete(`/api/admin/admins/${id}`).then((r) => r.data)
  },
}

export const orgsApi = {
  async tree(): Promise<OrgNode[]> {
    const { data } = await http.get('/api/admin/orgs/tree')
    return Array.isArray(data) ? data : []
  },
  create(payload: { name: string; parentId?: string | null; sortOrder?: number }) {
    return http.post('/api/admin/orgs', payload).then((r) => r.data)
  },
  update(id: string, payload: { name?: string; parentId?: string | null; sortOrder?: number }) {
    return http.put(`/api/admin/orgs/${id}`, payload).then((r) => r.data)
  },
  remove(id: string) {
    return http.delete(`/api/admin/orgs/${id}`).then((r) => r.data)
  },
}

export const devicesApi = {
  async list(params: PageParams): Promise<PageResult<DeviceItem>> {
    const page = params.page ?? 1
    const size = params.size ?? 20
    const { data } = await http.get('/api/admin/devices', { params: { page, size, keyword: params.keyword || undefined, status: params.status || undefined } })
    return normalizePage<DeviceItem>(data, page, size)
  },
  update(id: string, payload: { name?: string; enabled?: boolean }) {
    return http.put(`/api/admin/devices/${id}`, payload).then((r) => r.data)
  },
  remove(id: string) {
    return http.delete(`/api/admin/devices/${id}`).then((r) => r.data)
  },
}

export const tasksApi = {
  async list(params: PageParams): Promise<PageResult<TaskItem>> {
    const page = params.page ?? 1
    const size = params.size ?? 20
    const { data } = await http.get('/api/admin/tasks', { params: { page, size, keyword: params.keyword || undefined, status: params.status || undefined } })
    return normalizePage<TaskItem>(data, page, size)
  },
  get(id: string) {
    return http.get<TaskDetail>(`/api/admin/tasks/${id}`).then((r) => r.data)
  },
  stop(id: string) {
    return http.post(`/api/admin/tasks/${id}/stop`).then((r) => r.data)
  },
  downloadArtifact(taskId: string, index: number) {
    return http.get(`/api/admin/tasks/${taskId}/artifacts/${index}/download`, { responseType: 'blob' })
  },
}

export const notificationsApi = {
  async list(params: PageParams): Promise<PageResult<NotificationItem>> {
    const page = params.page ?? 1
    const size = params.size ?? 20
    const { data } = await http.get('/api/admin/notifications', { params: { page, size } })
    return normalizePage<NotificationItem>(data, page, size)
  },
  create(payload: { title: string; content: string; scope?: string; userIds?: string[]; phones?: string[] }) {
    return http.post('/api/admin/notifications', payload).then((r) => r.data)
  },
}

export const wechatApi = {
  get() {
    return http.get<WeChatConfig>('/api/admin/settings/wechat').then((r) => r.data)
  },
  save(payload: WeChatConfig) {
    return http.put('/api/admin/settings/wechat', payload).then((r) => r.data)
  },
  test(payload: { phone?: string; userId?: string; event?: 'task_done' | 'approval' | 'task_failed' }) {
    return http.post('/api/admin/settings/wechat/test', payload).then((r) => r.data)
  },
}

export const modelPresetsApi = {
  async list(): Promise<ModelPreset[]> {
    const { data } = await http.get('/api/admin/model-presets')
    if (Array.isArray(data)) return data
    if (data && Array.isArray(data.items)) return data.items
    return []
  },
  create(payload: ModelPreset) {
    return http.post('/api/admin/model-presets', payload).then((r) => r.data)
  },
  update(id: string, payload: ModelPreset) {
    return http.put(`/api/admin/model-presets/${id}`, payload).then((r) => r.data)
  },
  remove(id: string) {
    return http.delete(`/api/admin/model-presets/${id}`).then((r) => r.data)
  },
}

export const apiConnectorsApi = {
  async list(params?: OrgFilterParams): Promise<ApiConnector[]> {
    const { data } = await http.get('/api/admin/api-connectors', {
      params: { orgId: params?.orgId || undefined },
    })
    if (Array.isArray(data)) return data
    if (data && Array.isArray(data.items)) return data.items
    return []
  },
  create(payload: ApiConnector) {
    return http.post('/api/admin/api-connectors', payload).then((r) => r.data)
  },
  update(id: string, payload: ApiConnector) {
    return http.put(`/api/admin/api-connectors/${id}`, payload).then((r) => r.data)
  },
  remove(id: string) {
    return http.delete(`/api/admin/api-connectors/${id}`).then((r) => r.data)
  },
  test(payload: {
    connectorId?: string
    baseUrl: string
    authType: string
    authConfig: string
    method?: string
    path?: string
    body?: string
    rootPath?: string
  }) {
    return http.post<{
      success: boolean
      status?: number
      elapsedMs?: number
      bodyPreview?: string
      error?: string
      url?: string
      rootPath?: string
      dataKind?: string
      dataFields?: { name: string; type: string; sample: string }[]
      dataPreview?: unknown
      dataError?: string
    }>('/api/admin/api-connectors/test', payload).then((r) => r.data)
  },
}

export const dbTemplatesApi = {
  async list(params?: OrgFilterParams): Promise<DbTemplate[]> {
    const { data } = await http.get('/api/admin/db-templates', {
      params: { orgId: params?.orgId || undefined },
    })
    if (Array.isArray(data)) return data
    if (data && Array.isArray(data.items)) return data.items
    return []
  },
  create(payload: DbTemplate) {
    return http.post('/api/admin/db-templates', payload).then((r) => r.data)
  },
  update(id: string, payload: Partial<DbTemplate>) {
    return http.put(`/api/admin/db-templates/${id}`, payload).then((r) => r.data)
  },
  semanticDraft(id: string) {
    return http.post<{ semanticJson: string }>(`/api/admin/db-templates/${id}/semantic/draft`).then((r) => r.data)
  },
  remove(id: string) {
    return http.delete(`/api/admin/db-templates/${id}`).then((r) => r.data)
  },
  push(id: string, phones: string) {
    return http.post(`/api/admin/db-templates/${id}/push`, { phones }).then((r) => r.data)
  },
  preview(id: string, password: string, sql = '') {
    return http.post(`/api/admin/db-templates/${id}/preview`, { password, sql }).then((r) => r.data)
  },
  async audits(params: PageParams): Promise<PageResult<DbAudit>> {
    const page = params.page ?? 1
    const size = params.size ?? 20
    const { data } = await http.get('/api/admin/db-audits', { params: { page, size } })
    return normalizePage<DbAudit>(data, page, size)
  },
}

export const settingsApi = {
  get() {
    return http.get<SystemSettings>('/api/admin/settings').then((r) => r.data)
  },
  save(payload: SystemSettings) {
    return http.put('/api/admin/settings', payload).then((r) => r.data)
  },
}

export const publicConfigApi = {
  get() {
    return http.get('/api/public/config').then((r) => r.data)
  },
}

export const auditApi = {
  meta() {
    return http.get<AuditMeta>('/api/admin/audit/meta').then((r) => r.data)
  },
  overview(params: { from: number; to: number }) {
    return http.get<AuditOverview>('/api/admin/audit/overview', { params }).then((r) => r.data)
  },
  async details(params: { from: number; to: number; userId?: string; deviceId?: string; category?: string; keyword?: string; page?: number; size?: number }): Promise<PageResult<AuditEventItem>> {
    const page = params.page ?? 1
    const size = params.size ?? 20
    const { data } = await http.get('/api/admin/audit/details', {
      params: {
        from: params.from, to: params.to, page, size,
        userId: params.userId || undefined, deviceId: params.deviceId || undefined,
        category: params.category || undefined, keyword: params.keyword || undefined,
      },
    })
    return normalizePage<AuditEventItem>(data, page, size)
  },
  async users(params: { from: number; to: number; keyword?: string; page?: number; size?: number }): Promise<PageResult<AuditUserStat>> {
    const page = params.page ?? 1
    const size = params.size ?? 12
    const { data } = await http.get('/api/admin/audit/users', {
      params: { from: params.from, to: params.to, page, size, keyword: params.keyword || undefined },
    })
    return normalizePage<AuditUserStat>(data, page, size)
  },
  userDetail(id: string, params: { from: number; to: number }) {
    return http.get(`/api/admin/audit/users/${id}`, { params }).then((r) => r.data)
  },
}

export const appReleasesApi = {
  async list(): Promise<AppRelease[]> {
    const { data } = await http.get('/api/admin/app-releases')
    if (Array.isArray(data)) return data
    if (data && Array.isArray(data.items)) return data.items
    return []
  },
  create(payload: AppRelease) {
    return http.post('/api/admin/app-releases', payload).then((r) => r.data)
  },
  update(id: string, payload: AppRelease) {
    return http.put(`/api/admin/app-releases/${id}`, payload).then((r) => r.data)
  },
  remove(id: string) {
    return http.delete(`/api/admin/app-releases/${id}`).then((r) => r.data)
  },
}

export const ontologyApi = {
  async list(params: PageParams & { orgId?: string }): Promise<PageResult<OntologySummary>> {
    const page = params.page ?? 1
    const size = params.size ?? 12
    const { data } = await http.get('/api/admin/ontologies', {
      params: {
        page,
        size,
        keyword: params.keyword || undefined,
        orgId: params.orgId || undefined,
      },
    })
    return normalizePage<OntologySummary>(data, page, size)
  },
  get(id: string) {
    return http.get<OntologyDetail>(`/api/admin/ontologies/${id}`).then((r) => r.data)
  },
  create(payload: {
    name: string
    description?: string
    semanticDescription?: string
    graph?: unknown
    enabled?: boolean
    orgId?: string
  }) {
    return http.post<{ id: string; message: string }>('/api/admin/ontologies', payload).then((r) => r.data)
  },
  update(
    id: string,
    payload: {
      name?: string
      description?: string
      semanticDescription?: string
      graph?: unknown
      enabled?: boolean
      orgId?: string
    },
  ) {
    return http.put(`/api/admin/ontologies/${id}`, payload).then((r) => r.data)
  },
  remove(id: string) {
    return http.delete(`/api/admin/ontologies/${id}`).then((r) => r.data)
  },
  resources() {
    return http.get<OntologyResourceCenter>('/api/admin/ontology/resources').then((r) => r.data)
  },
  createCustomSql(payload: { templateId: string; name: string; description?: string; sql: string }) {
    return http.post<{ id: string; fieldsInferred: boolean; message: string }>('/api/admin/ontology/custom-sql', payload).then((r) => r.data)
  },
  updateCustomSql(templateId: string, sqlId: string, payload: { name: string; description?: string; sql: string }) {
    return http.put(`/api/admin/ontology/custom-sql/${templateId}/${sqlId}`, payload).then((r) => r.data)
  },
  deleteCustomSql(templateId: string, sqlId: string) {
    return http.delete(`/api/admin/ontology/custom-sql/${templateId}/${sqlId}`).then((r) => r.data)
  },
  dbSchema(templateId: string) {
    return http.get<OntologyDbSchema>(`/api/admin/ontology/db-templates/${templateId}/schema`).then((r) => r.data)
  },
  previewDbTable(templateId: string, payload: { table: string; page: number; size: number }) {
    return http.post<OntologySqlPreviewResult>(`/api/admin/ontology/db-templates/${templateId}/table-preview`, payload).then((r) => r.data)
  },
  validateCustomSql(payload: { templateId: string; sql: string }) {
    return http.post<OntologySqlPreviewResult>('/api/admin/ontology/custom-sql/validate', payload).then((r) => r.data)
  },
  previewCustomSql(payload: { templateId: string; sql: string; page: number; size: number }) {
    return http.post<OntologySqlPreviewResult>('/api/admin/ontology/custom-sql/preview', payload).then((r) => r.data)
  },
  governance(id: string) {
    return http.get<import('./types').OntologyGovernanceReport>(`/api/admin/ontologies/${id}/governance`).then((r) => r.data)
  },
  governanceReportMarkdown(id: string) {
    return http.get<{ report: import('./types').OntologyGovernanceReport; markdown: string }>(`/api/admin/ontologies/${id}/governance/report`).then((r) => r.data)
  },
  publish(id: string, payload: { version?: string; note?: string } = {}) {
    return http.post<{ message: string; status: string; version: string; publishedAt: number }>(`/api/admin/ontologies/${id}/publish`, payload).then((r) => r.data)
  },
  review(id: string) {
    return http.post<{ message: string; reviewedAt: number }>(`/api/admin/ontologies/${id}/review`, {}).then((r) => r.data)
  },
  versions(id: string) {
    return http.get<{
      items: { id: string; version: string; note?: string; publishedBy?: string; publishedAt?: number; active?: boolean; nodeCount?: number; edgeCount?: number }[]
      count: number
      activeVersion?: string
    }>(`/api/admin/ontologies/${id}/versions`).then((r) => r.data)
  },
  rollbackVersion(id: string, versionId: string) {
    return http.post<{ message: string; version: string; publishedAt: number }>(`/api/admin/ontologies/${id}/versions/${versionId}/rollback`, {}).then((r) => r.data)
  },
  apiTest(payload: { connectorId: string; endpointName: string; args?: Record<string, unknown>; rootPath?: string }) {
    return http.post<{
      success: boolean
      statusCode?: number
      elapsedMs?: number
      bodyPreview?: string
      error?: string
      url?: string
      method?: string
      connectorName?: string
      endpointName?: string
      rootPath?: string
      dataKind?: string
      dataFields?: { name: string; type: string; sample: string }[]
      dataPreview?: unknown
      dataRowCount?: number
      dataError?: string
    }>('/api/admin/ontology/api-test', payload).then((r) => r.data)
  },
  templates() {
    return http.get<{ templates: import('./types').OntologyTemplateItem[] }>('/api/admin/ontology/templates').then((r) => r.data)
  },
  createFromTemplate(key: string, payload: { name?: string; orgId?: string; owner?: string }) {
    return http.post<{ id: string; message: string }>(`/api/admin/ontology/templates/${key}/create`, payload).then((r) => r.data)
  },
  governanceOverview() {
    return http.get<import('./types').OntologyGovernanceOverview>('/api/admin/ontology/governance-overview').then((r) => r.data)
  },
  actionRequests(params?: { status?: string; ontologyId?: string; page?: number; size?: number }) {
    return http.get<PageResult<import('./types').OntologyActionRequest>>('/api/admin/ontology/action-requests', { params }).then((r) => r.data)
  },
  actionRequestAudit(id: string) {
    return http.get<{ items: import('./types').OntologyActionAudit[]; count: number }>(`/api/admin/ontology/action-requests/${id}/audit`).then((r) => r.data)
  },
  approveAction(id: string, note = '') {
    return http.post<{ message: string; status: string }>(`/api/admin/ontology/action-requests/${id}/approve`, { note }).then((r) => r.data)
  },
  rejectAction(id: string, note = '') {
    return http.post<{ message: string; status: string }>(`/api/admin/ontology/action-requests/${id}/reject`, { note }).then((r) => r.data)
  },
  executeAction(id: string) {
    return http.post<{ success: boolean; status: string; message: string; result?: unknown }>(`/api/admin/ontology/action-requests/${id}/execute`, {}).then((r) => r.data)
  },
  feedback(params?: { status?: string; ontologyId?: string }) {
    return http.get<{ items: import('./types').OntologyFeedbackItem[]; count: number }>('/api/admin/ontology/feedback', { params }).then((r) => r.data)
  },
  resolveFeedback(id: string, resolution = '') {
    return http.post<{ message: string }>(`/api/admin/ontology/feedback/${id}/resolve`, { resolution }).then((r) => r.data)
  },
}

export const documentsApi = {
  async list(params?: OrgFilterParams): Promise<DocumentItem[]> {
    const { data } = await http.get('/api/admin/documents', {
      params: { orgId: params?.orgId || undefined },
    })
    return Array.isArray(data) ? data : (data?.items ?? [])
  },
  detail(id: string, versionId?: string) {
    return http
      .get<DocumentDetail>(`/api/admin/documents/${id}`, { params: versionId ? { versionId } : {} })
      .then((r) => r.data)
  },
  upload(payload: {
    docId?: string
    title?: string
    category?: string
    version?: string
    summary?: string
    tags?: string
    /** 所属组织；空字符串表示公共资源（仅超管） */
    orgId?: string
    fileName: string
    mime: string
    contentBase64: string
  }) {
    return http.post<DocumentUploadResult>('/api/admin/documents', payload).then((r) => r.data)
  },
  update(id: string, payload: { title?: string; category?: string; summary?: string; tags?: string; orgId?: string }) {
    return http.put(`/api/admin/documents/${id}`, payload).then((r) => r.data)
  },
  updateVersionSummary(id: string, versionId: string, summary: string) {
    return http.put(`/api/admin/documents/${id}/versions/${versionId}`, { summary }).then((r) => r.data)
  },
  publish(id: string, versionId?: string) {
    return http.post(`/api/admin/documents/${id}/publish`, versionId ? { versionId } : {}).then((r) => r.data)
  },
  remove(id: string) {
    return http.delete(`/api/admin/documents/${id}`).then((r) => r.data)
  },
}
