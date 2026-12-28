// 与前端 src/types.ts 一一对应的数据模型（camelCase 序列化）
use serde::{Deserialize, Serialize};
use serde_json::Value;

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AuthUser {
    pub id: String,
    pub phone: String,
    pub nickname: String,
}

impl Default for AuthUser {
    fn default() -> Self {
        Self { id: String::new(), phone: String::new(), nickname: String::new() }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AuthSession {
    pub access_token: String,
    pub refresh_token: String,
    pub user: AuthUser,
    pub issued_at: i64,
}

/// 本地缓存所属的账号与服务器（账号/服务器变化时清空本地缓存，保证以服务器为准）
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AccountBinding {
    pub user_id: String,
    pub phone: String,
    pub gateway_url: String,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SmsResult {
    pub sent: bool,
    pub message: String,
    pub dev_code: Option<String>,
    pub cooldown_seconds: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AuthConfig {
    pub sms_enabled: bool,
    pub wechat_qr_enabled: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct WeChatQrStart {
    pub state: String,
    pub qr_url: String,
    pub expires_in: u32,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct WeChatQrPoll {
    pub status: String,
    pub bind_ticket: Option<String>,
    pub expires_in: Option<u32>,
    pub session: Option<AuthSession>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ModelPreset {
    pub id: String,
    pub provider_id: String,
    pub display_name: String,
    pub base_url: String,
    pub default_model: String,
    pub enabled: bool,
    pub api_key_masked: Option<String>,
    pub has_api_key: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DbConnection {
    pub id: String,
    pub name: String,
    pub db_type: String,
    pub host: String,
    pub port: u16,
    pub database: String,
    pub username: String,
    pub read_only: bool,
    pub enabled: bool,
    #[serde(default)]
    pub description: String,
    #[serde(default)]
    pub semantic_json: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ApiEndpointDef {
    pub id: String,
    pub name: String,
    pub method: String,
    pub path: String,
    pub description: String,
    #[serde(default)]
    pub params: Vec<ApiParamDef>,
    #[serde(default)]
    pub response: Option<Value>,
    #[serde(default)]
    pub errors: Option<Value>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct ApiParamDef {
    pub name: String,
    #[serde(rename = "in", default)]
    pub location: String,
    #[serde(rename = "type", default)]
    pub param_type: String,
    #[serde(default)]
    pub required: bool,
    #[serde(default)]
    pub description: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ApiConnector {
    pub id: String,
    pub name: String,
    pub base_url: String,
    pub auth_type: String,
    pub endpoints: Vec<ApiEndpointDef>,
    pub enabled: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Settings {
    pub gateway_url: String,
    pub device_id: String,
    pub theme: String,
    pub model_presets: Vec<ModelPreset>,
    pub default_preset_id: Option<String>,
    pub db_connections: Vec<DbConnection>,
    pub api_connectors: Vec<ApiConnector>,
    #[serde(default)]
    pub ontologies: Vec<Value>,
    #[serde(default = "default_screenshot_shortcut")]
    pub screenshot_shortcut: String,
}

pub fn default_screenshot_shortcut() -> String {
    "CommandOrControl+Shift+A".to_string()
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            gateway_url: String::from("http://127.0.0.1:8080"),
            device_id: format!("DEV-{}", uuid::Uuid::new_v4().simple().to_string().to_uppercase()[..13].to_string()),
            theme: String::from("system"),
            model_presets: Vec::new(),
            default_preset_id: None,
            db_connections: Vec::new(),
            api_connectors: Vec::new(),
            ontologies: Vec::new(),
            screenshot_shortcut: default_screenshot_shortcut(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Artifact {
    pub id: String,
    pub task_id: String,
    pub kind: String,
    pub name: String,
    pub summary: String,
    pub path: Option<String>,
    pub created_at: i64,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TaskMeta {
    pub id: String,
    pub title: String,
    pub status: String,
    pub model: Option<String>,
    pub preset_id: Option<String>,
    pub created_at: i64,
    pub updated_at: i64,
    pub artifacts: Vec<Artifact>,
    pub source: String,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ChatMessage {
    pub id: String,
    pub role: String,
    pub parts: Vec<serde_json::Value>,
    pub created_at: i64,
    pub model: Option<String>,
    /// 模型调用失败时 OpenCode 写在 assistant 消息 info.error 上的错误文本，用于会话内直接呈现
    #[serde(default)]
    pub error: Option<String>,
}

/// 从服务器拉取的历史消息（本地存储，与 sidecar 消息合并展示）
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ImportedMessage {
    pub id: String,
    pub role: String,
    pub content: String,
    pub created_at: i64,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PermissionRequest {
    pub id: String,
    pub session_id: String,
    pub message_id: Option<String>,
    #[serde(rename = "type")]
    pub permission_type: String,
    pub title: String,
    pub description: Option<String>,
    pub pattern: Option<String>,
}

/// 授权卡片（随消息流同步到服务器/小程序）
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PermissionCard {
    pub id: String,
    pub session_id: String,
    #[serde(rename = "type")]
    pub permission_type: String,
    pub title: String,
    pub detail: String,
    /// pending | allowed | denied
    pub status: String,
    pub created_at: i64,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct CapabilitiesStatus {
    pub port: u16,
    pub token: String,
    pub tools: Vec<String>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct BootProgress {
    pub step: String,
    pub ok: bool,
    pub message: String,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ArtifactPreview {
    pub kind: String, // image | text | binary
    pub name: String,
    pub size: u64,
    pub mime: String,
    pub data_url: Option<String>,
    pub text: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RecurrenceRule {
    pub session_id: String,
    pub title: String,
    pub prompt: String,
    pub preset_id: Option<String>,
    pub rule: String, // daily | weekly:1,3,5（1=周一..7=周日）
    pub last_run: String,
    /// 执行时间点 HH:MM（到点触发，错过窗口不补执行）
    #[serde(default = "default_recurrence_time")]
    pub time: String,
}

fn default_recurrence_time() -> String {
    String::from("09:00")
}

/// 前端随消息发送的附件（base64）
#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AttachmentPayload {
    pub name: String,
    pub mime: String,
    pub data: String,
    pub path: Option<String>,
}

/// 已暂存到工作区的附件（返回给前端随消息发送）
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct StagedAttachment {
    pub name: String,
    pub mime: String,
    pub path: String,
    pub data: String,
}
