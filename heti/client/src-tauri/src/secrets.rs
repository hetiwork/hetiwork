// 平台安全存储（keyring）封装：模型密钥 / 数据库密码 / API 认证 / 会话令牌
use crate::models::AuthSession;

const SERVICE: &str = "ai.heti.desktop";

pub const USER_SESSION: &str = "session";
pub const USER_DEVICE_TOKEN: &str = "device-token";
pub const USER_MODEL_PREFIX: &str = "model:";
pub const USER_DB_PREFIX: &str = "db:";
pub const USER_API_PREFIX: &str = "api:";

pub fn put(user: &str, secret: &str) -> Result<(), String> {
    keyring::Entry::new(SERVICE, user)
        .and_then(|e| e.set_password(secret))
        .map_err(|e| format!("写入安全存储失败: {e}"))
}

pub fn get(user: &str) -> Option<String> {
    keyring::Entry::new(SERVICE, user).ok()?.get_password().ok()
}

pub fn remove(user: &str) {
    if let Ok(entry) = keyring::Entry::new(SERVICE, user) {
        let _ = entry.delete_credential();
    }
}

pub fn save_session(session: &AuthSession) -> Result<(), String> {
    let text = serde_json::to_string(session).map_err(|e| e.to_string())?;
    put(USER_SESSION, &text)
}

pub fn load_session() -> Option<AuthSession> {
    get(USER_SESSION).and_then(|t| serde_json::from_str(&t).ok())
}

pub fn clear_session() {
    remove(USER_SESSION);
    remove(USER_DEVICE_TOKEN);
}

pub fn save_device_token(token: &str) {
    let _ = put(USER_DEVICE_TOKEN, token);
}

pub fn load_device_token() -> Option<String> {
    get(USER_DEVICE_TOKEN)
}
