// 统一的 Tauri invoke 封装。所有后端调用（网关/OpenCode/本地能力）都经 Rust 命令转发。
import { invoke } from "@tauri-apps/api/core";
import type {
  ArtifactPreview,
  AttachmentPayload,
  AuthConfig,
  AuthSession,
  BootProgress,
  CapabilitiesStatus,
  ChatMessage,
  PermissionRequest,
  Settings,
  SmsResult,
  StagedAttachment,
  TaskMeta,
  WeChatQrPoll,
  WeChatQrStart,
} from "./types";

export async function getSettings(): Promise<Settings> {
  return invoke<Settings>("get_settings");
}

export async function setTheme(theme: string): Promise<void> {
  return invoke("set_theme", { theme });
}

export async function setGatewayUrl(url: string): Promise<void> {
  return invoke("set_gateway_url", { url });
}

export async function restoreSession(): Promise<AuthSession | null> {
  return invoke<AuthSession | null>("restore_session");
}

export async function sendSmsCode(phone: string, purpose: string): Promise<SmsResult> {
  return invoke<SmsResult>("send_sms_code", { phone, purpose });
}

export async function loginWithCode(phone: string, code: string): Promise<AuthSession> {
  return invoke<AuthSession>("login_with_code", { phone, code });
}

export async function loginWithPassword(phone: string, password: string): Promise<AuthSession> {
  return invoke<AuthSession>("login_with_password", { phone, password });
}

export async function getAuthConfig(): Promise<AuthConfig> {
  return invoke<AuthConfig>("get_auth_config");
}

export async function wechatQrStart(): Promise<WeChatQrStart> {
  return invoke<WeChatQrStart>("wechat_qr_start");
}

export async function wechatQrPoll(qrState: string): Promise<WeChatQrPoll> {
  return invoke<WeChatQrPoll>("wechat_qr_poll", { qrState });
}

export async function wechatQrBind(
  qrState: string,
  bindTicket: string,
  phone: string,
  code: string
): Promise<AuthSession> {
  return invoke<AuthSession>("wechat_qr_bind", { qrState, bindTicket, phone, code });
}

export async function resetPassword(phone: string, code: string, newPassword: string): Promise<void> {
  return invoke("reset_password", { phone, code, newPassword });
}

export async function changePassword(oldPassword: string, newPassword: string): Promise<void> {
  return invoke("change_password", { oldPassword, newPassword });
}

export async function logout(): Promise<void> {
  return invoke("logout");
}

// 重新加载登录：管理后台改了用户资料/模型/数据库配置后，等同于重新登录一次
export async function refreshLogin(): Promise<AuthSession> {
  return invoke<AuthSession>("refresh_login");
}

export async function connectAll(): Promise<void> {
  return invoke("connect_all");
}

export async function listTasks(): Promise<TaskMeta[]> {
  return invoke<TaskMeta[]>("list_tasks");
}

export async function createTask(
  title: string,
  prompt: string,
  presetId: string | null,
  recurrence: string | null
): Promise<TaskMeta> {
  return invoke<TaskMeta>("create_task", { title, prompt, presetId, recurrence });
}

export async function sendMessage(
  taskId: string,
  text: string,
  presetId: string | null,
  attachments: AttachmentPayload[] | null
): Promise<void> {
  return invoke("send_message", { taskId, text, presetId, attachments });
}

export async function stopTask(taskId: string): Promise<void> {
  return invoke("stop_task", { taskId });
}

export async function renameTask(taskId: string, title: string): Promise<void> {
  return invoke("rename_task", { taskId, title });
}

export async function deleteTask(taskId: string): Promise<void> {
  return invoke("delete_task", { taskId });
}

export async function getMessages(taskId: string): Promise<ChatMessage[]> {
  return invoke<ChatMessage[]>("get_messages", { taskId });
}

export async function deleteMessage(taskId: string, messageId: string): Promise<void> {
  return invoke("delete_message", { taskId, messageId });
}

export async function uploadAttachment(taskId: string, filePath: string): Promise<StagedAttachment> {
  return invoke<StagedAttachment>("upload_attachment", { taskId, filePath });
}

export async function uploadAttachmentBase64(
  taskId: string,
  fileName: string,
  mime: string,
  base64: string
): Promise<StagedAttachment> {
  return invoke<StagedAttachment>("upload_attachment_base64", {
    taskId,
    fileName,
    mime,
    data: base64,
  });
}

export async function previewArtifact(path: string): Promise<ArtifactPreview> {
  return invoke<ArtifactPreview>("preview_artifact", { path });
}

export async function copyArtifact(path: string, dest: string): Promise<void> {
  return invoke("copy_artifact", { path, dest });
}

export async function deleteArtifact(taskId: string, artifactId: string): Promise<void> {
  return invoke("delete_artifact", { taskId, artifactId });
}

// 截图：Windows 先弹出框选浮层，返回 null（结果由 screenshot:staged 事件回传）；
// macOS / Linux 直接返回截好的附件
export async function captureScreenshot(taskId: string): Promise<StagedAttachment | null> {
  return invoke<StagedAttachment | null>("capture_screenshot", { taskId });
}

export async function setScreenshotShortcut(shortcut: string): Promise<void> {
  return invoke("set_screenshot_shortcut", { shortcut });
}

export async function checkRecurringTasks(): Promise<number> {
  return invoke<number>("check_recurring_tasks");
}

export async function replyPermission(permissionId: string, allow: boolean): Promise<void> {
  return invoke("reply_permission", { permissionId, allow });
}

export async function testModelPreset(presetId: string): Promise<string> {
  return invoke<string>("test_model_preset", { presetId });
}

export async function setDefaultPreset(presetId: string): Promise<void> {
  return invoke("set_default_preset", { presetId });
}

export async function testDbConnection(connectionId: string): Promise<string> {
  return invoke<string>("test_db_connection", { connectionId });
}

export async function testApiConnector(connectorId: string, endpointId: string): Promise<string> {
  return invoke<string>("test_api_connector", { connectorId, endpointId });
}

export async function getCapabilitiesStatus(): Promise<CapabilitiesStatus> {
  return invoke<CapabilitiesStatus>("get_capabilities_status");
}

export async function getAppVersion(): Promise<string> {
  return invoke<string>("get_app_version");
}

export type { BootProgress, PermissionRequest };

export interface AppUpdateInfo {
  platform: string;
  currentVersion: string;
  latestVersion: string;
  notes: string;
  downloadUrl: string;
  publishedAt: number;
  hasUpdate: boolean;
}

export async function checkAppUpdate(): Promise<AppUpdateInfo> {
  return invoke<AppUpdateInfo>("check_app_update");
}

export async function installAppUpdate(url: string, fileName?: string): Promise<string> {
  return invoke<string>("install_app_update", { url, fileName });
}
