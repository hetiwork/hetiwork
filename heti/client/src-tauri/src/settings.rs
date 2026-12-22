// ~/.heti 目录与 settings.json / task-map.json / artifacts.json / recurrence.json / task-status.json / imported-messages.json 持久化
use crate::models::{AccountBinding, ImportedMessage, RecurrenceRule, Settings};
use std::collections::{HashMap, HashSet};
use std::path::PathBuf;

pub fn heti_home() -> Result<PathBuf, String> {
    dirs::home_dir()
        .map(|h| h.join(".heti"))
        .ok_or_else(|| "无法定位用户主目录".to_string())
}

pub fn settings_path() -> Result<PathBuf, String> {
    Ok(heti_home()?.join("settings.json"))
}

pub fn ensure_dirs() -> Result<(), String> {
    let home = heti_home()?;
    for dir in ["bin", "workspace", "opencode-home", "artifacts", "artifacts/capability"] {
        std::fs::create_dir_all(home.join(dir)).map_err(|e| format!("创建目录失败 {dir}: {e}"))?;
    }
    Ok(())
}

// 当前本地缓存归属的账号（userId + gatewayUrl），用于登录切换账号时清空缓存
pub fn load_account_binding() -> Option<AccountBinding> {
    let home = heti_home().ok()?;
    std::fs::read_to_string(home.join("account.json"))
        .ok()
        .and_then(|t| serde_json::from_str(&t).ok())
}

pub fn save_account_binding(binding: &AccountBinding) -> Result<(), String> {
    ensure_dirs()?;
    let home = heti_home()?;
    let text = serde_json::to_string_pretty(binding).map_err(|e| e.to_string())?;
    std::fs::write(home.join("account.json"), text).map_err(|e| format!("写入账号信息失败: {e}"))
}

pub fn load_settings() -> Settings {
    let path = settings_path().unwrap_or_else(|_| PathBuf::from(".heti-settings.json"));
    match std::fs::read_to_string(&path) {
        Ok(text) => serde_json::from_str(&text).unwrap_or_default(),
        Err(_) => {
            let settings = Settings::default();
            let _ = save_settings(&settings);
            settings
        }
    }
}

pub fn save_settings(settings: &Settings) -> Result<(), String> {
    ensure_dirs()?;
    let path = settings_path()?;
    let text = serde_json::to_string_pretty(settings).map_err(|e| e.to_string())?;
    std::fs::write(&path, text).map_err(|e| format!("写入设置失败: {e}"))
}

// backend taskId <-> OpenCode session id 映射
pub fn load_task_map() -> HashMap<String, String> {
    let Ok(home) = heti_home() else { return HashMap::new() };
    std::fs::read_to_string(home.join("task-map.json"))
        .ok()
        .and_then(|t| serde_json::from_str(&t).ok())
        .unwrap_or_default()
}

pub fn save_task_map(map: &HashMap<String, String>) {
    if let Ok(home) = heti_home() {
        if let Ok(text) = serde_json::to_string(map) {
            let _ = std::fs::write(home.join("task-map.json"), text);
        }
    }
}

// sessionId -> 交付物列表
pub type ArtifactStore = HashMap<String, Vec<crate::models::Artifact>>;

pub fn load_artifacts() -> ArtifactStore {
    let Ok(home) = heti_home() else { return HashMap::new() };
    std::fs::read_to_string(home.join("artifacts.json"))
        .ok()
        .and_then(|t| serde_json::from_str(&t).ok())
        .unwrap_or_default()
}

pub fn save_artifacts(store: &ArtifactStore) {
    if let Ok(home) = heti_home() {
        if let Ok(text) = serde_json::to_string(store) {
            let _ = std::fs::write(home.join("artifacts.json"), text);
        }
    }
}

// 循环任务规则（sessionId -> 规则）
pub fn load_recurrence() -> Vec<RecurrenceRule> {
    let Ok(home) = heti_home() else { return Vec::new() };
    std::fs::read_to_string(home.join("recurrence.json"))
        .ok()
        .and_then(|t| serde_json::from_str(&t).ok())
        .unwrap_or_default()
}

pub fn save_recurrence(rules: &[RecurrenceRule]) {
    if let Ok(home) = heti_home() {
        if let Ok(text) = serde_json::to_string(rules) {
            let _ = std::fs::write(home.join("recurrence.json"), text);
        }
    }
}

// sessionId -> 任务状态（重启后保持）
pub fn load_status() -> HashMap<String, String> {
    let Ok(home) = heti_home() else { return HashMap::new() };
    std::fs::read_to_string(home.join("task-status.json"))
        .ok()
        .and_then(|t| serde_json::from_str(&t).ok())
        .unwrap_or_default()
}

pub fn save_status(map: &HashMap<String, String>) {
    if let Ok(home) = heti_home() {
        if let Ok(text) = serde_json::to_string(map) {
            let _ = std::fs::write(home.join("task-status.json"), text);
        }
    }
}

// sessionId -> 从服务器拉取的历史消息（与本地 sidecar 消息合并展示）
pub fn load_imported_messages() -> HashMap<String, Vec<ImportedMessage>> {
    let Ok(home) = heti_home() else { return HashMap::new() };
    std::fs::read_to_string(home.join("imported-messages.json"))
        .ok()
        .and_then(|t| serde_json::from_str(&t).ok())
        .unwrap_or_default()
}

pub fn save_imported_messages(store: &HashMap<String, Vec<ImportedMessage>>) {
    if let Ok(home) = heti_home() {
        if let Ok(text) = serde_json::to_string(store) {
            let _ = std::fs::write(home.join("imported-messages.json"), text);
        }
    }
}

// 本地已删除的服务器任务 ID（避免下次启动被重新拉回）
pub fn load_hidden_tasks() -> HashSet<String> {
    let Ok(home) = heti_home() else { return HashSet::new() };
    std::fs::read_to_string(home.join("hidden-tasks.json"))
        .ok()
        .and_then(|t| serde_json::from_str(&t).ok())
        .unwrap_or_default()
}

pub fn save_hidden_tasks(set: &HashSet<String>) {
    if let Ok(home) = heti_home() {
        if let Ok(text) = serde_json::to_string(set) {
            let _ = std::fs::write(home.join("hidden-tasks.json"), text);
        }
    }
}

// 本地已删除的聊天消息（session id -> message ids），避免同步/重启后重新出现
pub fn load_hidden_messages() -> HashMap<String, HashSet<String>> {
    let Ok(home) = heti_home() else { return HashMap::new() };
    std::fs::read_to_string(home.join("hidden-messages.json"))
        .ok()
        .and_then(|t| serde_json::from_str(&t).ok())
        .unwrap_or_default()
}

pub fn save_hidden_messages(store: &HashMap<String, HashSet<String>>) {
    if let Ok(home) = heti_home() {
        if let Ok(text) = serde_json::to_string(store) {
            let _ = std::fs::write(home.join("hidden-messages.json"), text);
        }
    }
}

// 本地已删除的交付物（session id -> 文件名小写）
// 交付物重建有两条回溯通路：服务器任务拉取（artifacts 数组）与本地历史消息扫描。
// 只删记录与文件不够，重启后会被这两条通路重新写回，因此额外留一份删除墓碑。
pub fn load_deleted_artifacts() -> HashMap<String, HashSet<String>> {
    let Ok(home) = heti_home() else { return HashMap::new() };
    std::fs::read_to_string(home.join("deleted-artifacts.json"))
        .ok()
        .and_then(|t| serde_json::from_str(&t).ok())
        .unwrap_or_default()
}

pub fn save_deleted_artifacts(store: &HashMap<String, HashSet<String>>) {
    if let Ok(home) = heti_home() {
        if let Ok(text) = serde_json::to_string(store) {
            let _ = std::fs::write(home.join("deleted-artifacts.json"), text);
        }
    }
}
