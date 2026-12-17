// 全局应用状态：设置 / 会话 / sidecar / 能力服务 / 任务跟踪 / 同步队列
use crate::models::{Artifact, ImportedMessage, PermissionRequest, Settings};
use crate::{opencode, settings as st};
use std::collections::{HashMap, HashSet};
use std::sync::atomic::AtomicBool;
use std::sync::{Mutex, OnceLock, RwLock};
use tokio::sync::mpsc::{UnboundedReceiver, UnboundedSender};

pub struct CapabilitiesHandle {
    pub port: u16,
    pub token: String,
}

pub struct AppState {
    pub settings: RwLock<Settings>,
    pub session: RwLock<Option<crate::models::AuthSession>>,
    pub sidecar: RwLock<Option<opencode::SidecarHandle>>,
    pub capabilities: RwLock<Option<CapabilitiesHandle>>,
    pub pending_permission: RwLock<Option<PermissionRequest>>,
    /// OpenCode session id -> 任务状态（Pending/Running/...）
    pub status_map: Mutex<HashMap<String, String>>,
    /// OpenCode session id -> 交付物列表
    pub artifacts: Mutex<st::ArtifactStore>,
    /// OpenCode session id -> 从服务器同步的历史消息
    pub imported_messages: Mutex<HashMap<String, Vec<ImportedMessage>>>,
    /// 本地已删除的服务器任务 ID
    pub hidden_backends: Mutex<HashSet<String>>,
    /// 网关 taskId -> OpenCode session id
    pub backend_to_session: Mutex<HashMap<String, String>>,
    pub sync_tx: OnceLock<UnboundedSender<String>>,
    pub sync_rx: Mutex<Option<UnboundedReceiver<String>>>,
    /// SSE 事件循环 / 网关 WS 循环单例标记（避免重复 spawn）
    pub event_loop_running: AtomicBool,
    pub ws_loop_running: AtomicBool,
}

impl AppState {
    pub fn load() -> Self {
        let (tx, rx) = tokio::sync::mpsc::unbounded_channel();
        let state = Self {
            settings: RwLock::new(st::load_settings()),
            session: RwLock::new(None),
            sidecar: RwLock::new(None),
            capabilities: RwLock::new(None),
            pending_permission: RwLock::new(None),
            status_map: Mutex::new(st::load_status()),
            artifacts: Mutex::new(st::load_artifacts()),
            imported_messages: Mutex::new(st::load_imported_messages()),
            hidden_backends: Mutex::new(st::load_hidden_tasks()),
            backend_to_session: Mutex::new(st::load_task_map()),
            sync_tx: OnceLock::new(),
            sync_rx: Mutex::new(Some(rx)),
            event_loop_running: AtomicBool::new(false),
            ws_loop_running: AtomicBool::new(false),
        };
        let _ = state.sync_tx.set(tx);
        let _ = st::ensure_dirs();
        state
    }

    pub fn session_to_backend(&self, session_id: &str) -> String {
        let map = self.backend_to_session.lock().unwrap();
        for (backend, session) in map.iter() {
            if session == session_id {
                return backend.clone();
            }
        }
        session_id.to_string()
    }

    pub fn resolve_session(&self, backend_id: &str) -> String {
        self.backend_to_session
            .lock()
            .unwrap()
            .get(backend_id)
            .cloned()
            .unwrap_or_else(|| backend_id.to_string())
    }

    pub fn put_mapping(&self, backend_id: &str, session_id: &str) {
        {
            let mut map = self.backend_to_session.lock().unwrap();
            map.insert(backend_id.to_string(), session_id.to_string());
            st::save_task_map(&map);
        }
    }

    /// 已有映射则返回本地 session id
    pub fn mapped_session(&self, backend_id: &str) -> Option<String> {
        self.backend_to_session.lock().unwrap().get(backend_id).cloned()
    }

    pub fn remove_mapping_by_session(&self, session_id: &str) {
        {
            let mut map = self.backend_to_session.lock().unwrap();
            let backend = map
                .iter()
                .find(|(_, s)| s.as_str() == session_id)
                .map(|(b, _)| b.clone());
            if let Some(b) = backend {
                map.remove(&b);
            }
            st::save_task_map(&map);
        }
    }

    pub fn set_status(&self, session_id: &str, status: &str) {
        let mut map = self.status_map.lock().unwrap();
        map.insert(session_id.to_string(), status.to_string());
        st::save_status(&map);
    }

    pub fn get_status(&self, session_id: &str) -> Option<String> {
        self.status_map
            .lock()
            .unwrap()
            .get(session_id)
            .cloned()
    }

    pub fn imported_of(&self, session_id: &str) -> Vec<ImportedMessage> {
        self.imported_messages
            .lock()
            .unwrap()
            .get(session_id)
            .cloned()
            .unwrap_or_default()
    }

    pub fn set_imported(&self, session_id: &str, messages: Vec<ImportedMessage>) {
        if messages.is_empty() {
            return;
        }
        let mut store = self.imported_messages.lock().unwrap();
        store.insert(session_id.to_string(), messages);
        st::save_imported_messages(&store);
    }

    pub fn hide_backend(&self, backend_id: &str) {
        let mut set = self.hidden_backends.lock().unwrap();
        set.insert(backend_id.to_string());
        st::save_hidden_tasks(&set);
    }

    pub fn is_hidden_backend(&self, backend_id: &str) -> bool {
        self.hidden_backends.lock().unwrap().contains(backend_id)
    }

    pub fn add_artifact(&self, session_id: &str, artifact: Artifact) {
        {
            let mut store = self.artifacts.lock().unwrap();
            let list = store.entry(session_id.to_string()).or_default();
            if !list.iter().any(|a| a.id == artifact.id) {
                list.push(artifact);
            }
            st::save_artifacts(&store);
        }
    }

    pub fn artifacts_of(&self, session_id: &str) -> Vec<Artifact> {
        self.artifacts
            .lock()
            .unwrap()
            .get(session_id)
            .cloned()
            .unwrap_or_default()
    }

    pub fn queue_sync(&self, session_id: &str) {
        if let Some(tx) = self.sync_tx.get() {
            let _ = tx.send(session_id.to_string());
        }
    }
}
