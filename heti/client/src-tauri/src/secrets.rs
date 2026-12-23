// 平台安全存储封装：模型密钥 / 数据库密码 / API 认证 / 会话令牌
//
// 后端选择（对外接口 put/get/remove 与 save_*/load_* 保持不变）：
// - Windows / macOS：系统原生凭据存储（凭据管理器 / 钥匙串），行为与历史版本一致；
// - Linux：默认写入 ~/.heti/secrets.json（目录 0700、文件 0600，临时文件 + rename 原子写入）。
//   历史版本 Cargo.toml 只为 keyring 启用了 apple-native / windows-native，
//   Linux 没有任何后端，put/get 必然失败，模型密钥因此丢失，opencode 用占位符
//   apiKey 请求云端得到 401，而客户端不呈现该错误，用户看到的就是“发送后无任何返回”。
//   内核 keyutils 后端在多数 Ubuntu 桌面上不可持久（重启 / 切换会话即丢），
//   无 Secret Service 会话（headless / 容器 / 未装 gnome-keyring）时会直接报错，
//   因此 Linux 默认使用文件存储保证可用；如需系统密钥环，可用
//   `--features linux-keyring` 构建：此时优先写系统密钥环，不可用时自动回退到同一文件。
use crate::models::AuthSession;

// 仅系统 keyring 后端（Windows / macOS / --features linux-keyring）使用
#[allow(dead_code)]
const SERVICE: &str = "ai.heti.desktop";

pub const USER_SESSION: &str = "session";
pub const USER_DEVICE_TOKEN: &str = "device-token";
pub const USER_MODEL_PREFIX: &str = "model:";
pub const USER_DB_PREFIX: &str = "db:";
pub const USER_API_PREFIX: &str = "api:";

pub fn put(user: &str, secret: &str) -> Result<(), String> {
    store_put(user, secret)
}

pub fn get(user: &str) -> Option<String> {
    store_get(user)
}

pub fn remove(user: &str) {
    store_remove(user)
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

// ---------------- Windows / macOS：系统原生凭据存储（保持不变） ----------------

#[cfg(not(target_os = "linux"))]
fn store_put(user: &str, secret: &str) -> Result<(), String> {
    keyring::Entry::new(SERVICE, user)
        .and_then(|e| e.set_password(secret))
        .map_err(|e| format!("写入安全存储失败: {e}"))
}

#[cfg(not(target_os = "linux"))]
fn store_get(user: &str) -> Option<String> {
    keyring::Entry::new(SERVICE, user).ok()?.get_password().ok()
}

#[cfg(not(target_os = "linux"))]
fn store_remove(user: &str) {
    if let Ok(entry) = keyring::Entry::new(SERVICE, user) {
        let _ = entry.delete_credential();
    }
}

// ---------------- Linux：文件存储（可选系统密钥环 + 自动回退） ----------------

#[cfg(target_os = "linux")]
fn store_put(user: &str, secret: &str) -> Result<(), String> {
    #[cfg(feature = "linux-keyring")]
    {
        // 系统密钥环（gnome-keyring / KWallet 的 Secret Service 接口）可用时优先使用
        if keyring::Entry::new(SERVICE, user)
            .and_then(|e| e.set_password(secret))
            .is_ok()
        {
            return Ok(());
        }
        // 无 Secret Service 会话 / 未解锁：回退文件存储，避免密钥直接丢失
        eprintln!("[secrets] system keyring unavailable, falling back to secrets file");
    }
    linux_file::put(user, secret)
}

#[cfg(target_os = "linux")]
fn store_get(user: &str) -> Option<String> {
    #[cfg(feature = "linux-keyring")]
    {
        if let Some(v) = keyring::Entry::new(SERVICE, user)
            .ok()
            .and_then(|e| e.get_password().ok())
            .filter(|s| !s.is_empty())
        {
            return Some(v);
        }
    }
    linux_file::get(user)
}

#[cfg(target_os = "linux")]
fn store_remove(user: &str) {
    #[cfg(feature = "linux-keyring")]
    {
        if let Ok(entry) = keyring::Entry::new(SERVICE, user) {
            let _ = entry.delete_credential();
        }
    }
    linux_file::remove(user);
}

/// Linux 文件后端：~/.heti/secrets.json，目录 0700 / 文件 0600；
/// 写入走「临时文件 + rename」，避免半截文件导致全部密钥解析失败。
#[cfg(target_os = "linux")]
mod linux_file {
    use std::collections::BTreeMap;
    use std::io::Write;
    use std::os::unix::fs::{OpenOptionsExt, PermissionsExt};
    use std::path::PathBuf;

    fn dir() -> Result<PathBuf, String> {
        let dir = crate::settings::heti_home()?;
        std::fs::create_dir_all(&dir).map_err(|e| format!("创建配置目录失败: {e}"))?;
        let _ = std::fs::set_permissions(&dir, std::fs::Permissions::from_mode(0o700));
        Ok(dir)
    }

    fn path() -> Result<PathBuf, String> {
        Ok(dir()?.join("secrets.json"))
    }

    fn load() -> BTreeMap<String, String> {
        let Ok(path) = path() else { return BTreeMap::new() };
        let Ok(text) = std::fs::read_to_string(&path) else { return BTreeMap::new() };
        serde_json::from_str(&text).unwrap_or_default()
    }

    fn persist(map: &BTreeMap<String, String>) -> Result<(), String> {
        let path = path()?;
        let text = serde_json::to_string_pretty(map).map_err(|e| format!("序列化密钥失败: {e}"))?;
        let tmp = path.with_file_name("secrets.json.tmp");
        let mut file = std::fs::OpenOptions::new()
            .write(true)
            .create(true)
            .truncate(true)
            .mode(0o600)
            .open(&tmp)
            .map_err(|e| format!("写入密钥文件失败: {e}"))?;
        file.write_all(text.as_bytes())
            .map_err(|e| format!("写入密钥文件失败: {e}"))?;
        file.sync_all().ok();
        drop(file);
        let _ = std::fs::set_permissions(&tmp, std::fs::Permissions::from_mode(0o600));
        std::fs::rename(&tmp, &path).map_err(|e| format!("保存密钥文件失败: {e}"))?;
        let _ = std::fs::set_permissions(&path, std::fs::Permissions::from_mode(0o600));
        Ok(())
    }

    pub fn put(user: &str, secret: &str) -> Result<(), String> {
        let mut map = load();
        map.insert(user.to_string(), secret.to_string());
        persist(&map)
    }

    pub fn get(user: &str) -> Option<String> {
        load().get(user).cloned().filter(|s| !s.is_empty())
    }

    pub fn remove(user: &str) {
        let mut map = load();
        if map.remove(user).is_some() {
            let _ = persist(&map);
        }
    }
}
