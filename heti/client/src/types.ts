// 与 src-tauri Rust 侧模型一一对应的数据类型

export interface AuthUser {
  id: string;
  phone: string;
  nickname: string;
}

export interface AuthSession {
  accessToken: string;
  refreshToken: string;
  user: AuthUser;
  issuedAt: number;
}

export interface SmsResult {
  sent: boolean;
  message: string;
  devCode: string | null;
  cooldownSeconds: number;
}

export interface AuthConfig {
  smsEnabled: boolean;
  wechatQrEnabled: boolean;
}

export interface WeChatQrStart {
  state: string;
  qrUrl: string;
  expiresIn: number;
}

export interface WeChatQrPoll {
  status: "pending" | "need_bind" | "authorized" | "expired" | string;
  bindTicket: string | null;
  expiresIn: number | null;
  session: AuthSession | null;
}

export interface ModelPreset {
  id: string;
  providerId: string;
  displayName: string;
  baseUrl: string;
  defaultModel: string;
  enabled: boolean;
  apiKeyMasked: string | null;
  hasApiKey: boolean;
}

export interface DbConnection {
  id: string;
  name: string;
  dbType: string;
  host: string;
  port: number;
  database: string;
  username: string;
  readOnly: boolean;
  enabled: boolean;
}

export interface ApiEndpointDef {
  id: string;
  name: string;
  method: string;
  path: string;
  description: string;
}

export interface ApiConnector {
  id: string;
  name: string;
  baseUrl: string;
  authType: string;
  endpoints: ApiEndpointDef[];
  enabled: boolean;
}

export interface ClientOntologyField {
  id?: string;
  name: string;
  type?: string;
  note?: string;
  nullable?: boolean;
  primaryKey?: boolean;
  sample?: string;
  rules?: string;
  enumValues?: string[];
  min?: string;
  max?: string;
  synonym?: string;
  unit?: string;
  sensitive?: boolean;
  sourceField?: string;
}

export interface ClientOntologyNode {
  id: string;
  kind: string;
  name: string;
  note?: string;
  sourceId?: string;
  sourceName?: string;
  sourceKind?: string;
  sectionId?: string;
  method?: string;
  path?: string;
  baseUrl?: string;
  sql?: string;
  preview?: string;
  entityCode?: string;
  synonyms?: string[];
  owner?: string;
  sensitivity?: string;
  actionKey?: string;
  riskLevel?: string;
  requiresApproval?: boolean;
  idempotencyKey?: string;
  endpointName?: string;
  metricKey?: string;
  formula?: string;
  unit?: string;
  rulesText?: string;
  rulesReviewed?: boolean;
  fields?: ClientOntologyField[];
}

export interface ClientOntologyEdge {
  id: string;
  from: string;
  to: string;
  cardinality?: string;
  label?: string;
  description?: string;
  relationType?: string;
  fromField?: string;
  toField?: string;
  joinType?: string;
  idAlignment?: string;
}

export interface ClientOntology {
  id: string;
  name: string;
  description?: string;
  semanticDescription?: string;
  owner?: string;
  version?: string;
  updatedAt?: number;
  graph?: {
    nodes: ClientOntologyNode[];
    edges: ClientOntologyEdge[];
  };
}

export interface Settings {
  gatewayUrl: string;
  deviceId: string;
  theme: string; // system | light | dark
  modelPresets: ModelPreset[];
  defaultPresetId: string | null;
  dbConnections: DbConnection[];
  apiConnectors: ApiConnector[];
  ontologies?: ClientOntology[];
  screenshotShortcut: string;
}

export type TaskStatus =
  | "Pending"
  | "Running"
  | "WaitingApproval"
  | "Completed"
  | "Failed"
  | "Cancelled";

export interface Artifact {
  id: string;
  taskId: string;
  kind: string; // file | code | report | image | office | dataset
  name: string;
  summary: string;
  path: string | null;
  createdAt: number;
}

export interface TaskMeta {
  id: string;
  title: string;
  status: TaskStatus;
  model: string | null;
  presetId: string | null;
  createdAt: number;
  updatedAt: number;
  artifacts: Artifact[];
  source: string; // local | gateway
}

export interface ChatMessage {
  id: string;
  role: "user" | "assistant";
  parts: Record<string, unknown>[];
  createdAt: number;
  model: string | null;
  error?: string | null;
}

export interface PermissionRequest {
  id: string;
  sessionId: string;
  messageId: string | null;
  type: string;
  title: string;
  description: string | null;
  pattern: string | null;
}

export interface BootProgress {
  step: string;
  ok: boolean;
  message: string;
}

export interface CapabilitiesStatus {
  port: number;
  token: string;
  tools: string[];
}

export interface ArtifactPreview {
  kind: string; // image | text | binary
  name: string;
  size: number;
  mime: string;
  dataUrl: string | null;
  text: string | null;
}

export interface StagedAttachment {
  name: string;
  mime: string;
  path: string;
  data: string;
}

export interface AttachmentPayload {
  name: string;
  mime: string;
  data: string;
  path: string | null;
}
