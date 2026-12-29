// 全局应用状态：设置 / 会话 / sidecar / 能力服务 / 任务跟踪 / 同步队列
use crate::models::{Artifact, ImportedMessage, PermissionCard, PermissionRequest, Settings};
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
    /// OpenCode session id -> 最近一次授权卡片（用于消息流同步与小程序展示）
    pub permission_cards: RwLock<HashMap<String, PermissionCard>>,
    /// OpenCode session id -> 任务状态（Pending/Running/...）
    pub status_map: Mutex<HashMap<String, String>>,
    /// OpenCode session id -> 交付物列表
    pub artifacts: Mutex<st::ArtifactStore>,
    /// OpenCode session id -> 从服务器同步的历史消息
    pub imported_messages: Mutex<HashMap<String, Vec<ImportedMessage>>>,
    /// OpenCode session id -> 本地已删除的消息 ID
    pub hidden_messages: Mutex<HashMap<String, HashSet<String>>>,
    /// OpenCode session id -> 本地已删除的交付物文件名（小写），防止重启后被同步/消息扫描重建
    pub deleted_artifacts: Mutex<HashMap<String, HashSet<String>>>,
    /// 本地已删除的服务器任务 ID
    pub hidden_backends: Mutex<HashSet<String>>,
    /// 网关 taskId -> OpenCode session id
    pub backend_to_session: Mutex<HashMap<String, String>>,
    pub sync_tx: OnceLock<UnboundedSender<String>>,
    pub sync_rx: Mutex<Option<UnboundedReceiver<String>>>,
    /// 待同步会话去重集合：流式输出期间同一会话只入队一次，避免无界队列膨胀
    pub sync_pending: Mutex<HashSet<String>>,
    /// 已上传交付物指纹：路径 key -> (mtime 毫秒, 文件大小)，未变化不重复读盘/编码/上传
    pub artifact_uploads: Mutex<HashMap<String, (i64, u64)>>,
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
            permission_cards: RwLock::new(HashMap::new()),
            status_map: Mutex::new(st::load_status()),
            artifacts: Mutex::new(st::load_artifacts()),
            imported_messages: Mutex::new(st::load_imported_messages()),
            hidden_messages: Mutex::new(st::load_hidden_messages()),
            deleted_artifacts: Mutex::new(st::load_deleted_artifacts()),
            hidden_backends: Mutex::new(st::load_hidden_tasks()),
            backend_to_session: Mutex::new(st::load_task_map()),
            sync_tx: OnceLock::new(),
            sync_rx: Mutex::new(Some(rx)),
            sync_pending: Mutex::new(HashSet::new()),
            artifact_uploads: Mutex::new(HashMap::new()),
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

    pub fn remove_imported(&self, session_id: &str) {
        let mut store = self.imported_messages.lock().unwrap();
        if store.remove(session_id).is_some() {
            st::save_imported_messages(&store);
        }
    }

    pub fn remove_imported_message(&self, session_id: &str, message_id: &str) {
        let mut store = self.imported_messages.lock().unwrap();
        if let Some(list) = store.get_mut(session_id) {
            let before = list.len();
            list.retain(|m| m.id != message_id);
            if list.len() != before {
                if list.is_empty() {
                    store.remove(session_id);
                }
                st::save_imported_messages(&store);
            }
        }
    }

    pub fn hide_message(&self, session_id: &str, message_id: &str) {
        let mut store = self.hidden_messages.lock().unwrap();
        store
            .entry(session_id.to_string())
            .or_default()
            .insert(message_id.to_string());
        st::save_hidden_messages(&store);
    }

    pub fn hidden_messages_of(&self, session_id: &str) -> HashSet<String> {
        self.hidden_messages
            .lock()
            .unwrap()
            .get(session_id)
            .cloned()
            .unwrap_or_default()
    }

    pub fn remove_hidden_messages(&self, session_id: &str) {
        let mut store = self.hidden_messages.lock().unwrap();
        if store.remove(session_id).is_some() {
            st::save_hidden_messages(&store);
        }
    }

    /// 清理单个本地会话的全部跟踪数据（会话已被删除或服务器已不存在）
    pub fn forget_session(&self, session_id: &str) {
        {
            let mut map = self.status_map.lock().unwrap();
            map.remove(session_id);
            st::save_status(&map);
        }
        {
            let mut store = self.artifacts.lock().unwrap();
            store.remove(session_id);
            st::save_artifacts(&store);
        }
        self.remove_imported(session_id);
        self.remove_hidden_messages(session_id);
        self.permission_cards.write().unwrap().remove(session_id);
        self.remove_mapping_by_session(session_id);
    }

    /// 清空全部本地任务缓存（切换账号 / 切换服务器时调用，随后以服务器数据重建）
    pub fn clear_task_cache(&self) {
        {
            let mut map = self.status_map.lock().unwrap();
            map.clear();
            st::save_status(&map);
        }
        {
            let mut store = self.artifacts.lock().unwrap();
            store.clear();
            st::save_artifacts(&store);
        }
        {
            let mut store = self.imported_messages.lock().unwrap();
            store.clear();
            st::save_imported_messages(&store);
        }
        {
            let mut store = self.hidden_messages.lock().unwrap();
            store.clear();
            st::save_hidden_messages(&store);
        }
        {
            let mut set = self.hidden_backends.lock().unwrap();
            set.clear();
            st::save_hidden_tasks(&set);
        }
        {
            let mut map = self.backend_to_session.lock().unwrap();
            map.clear();
            st::save_task_map(&map);
        }
        st::save_recurrence(&[]);
    }

    pub fn hide_backend(&self, backend_id: &str) {
        let mut set = self.hidden_backends.lock().unwrap();
        set.insert(backend_id.to_string());
        st::save_hidden_tasks(&set);
    }

    pub fn is_hidden_backend(&self, backend_id: &str) -> bool {
        self.hidden_backends.lock().unwrap().contains(backend_id)
    }

    pub fn set_permission_card(&self, card: PermissionCard) {
        self.permission_cards
            .write()
            .unwrap()
            .insert(card.session_id.clone(), card);
    }

    pub fn permission_card_of(&self, session_id: &str) -> Option<PermissionCard> {
        self.permission_cards
            .read()
            .unwrap()
            .get(session_id)
            .cloned()
    }

    pub fn update_permission_status(&self, session_id: &str, status: &str) {
        if let Some(card) = self.permission_cards.write().unwrap().get_mut(session_id) {
            card.status = status.to_string();
        }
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

    pub fn remove_artifact(&self, session_id: &str, artifact_id: &str) -> Option<Artifact> {
        {
            let mut store = self.artifacts.lock().unwrap();
            let list = store.get_mut(session_id)?;
            let pos = list.iter().position(|a| a.id == artifact_id)?;
            let artifact = list.remove(pos);
            if list.is_empty() {
                store.remove(session_id);
            }
            st::save_artifacts(&store);
            return Some(artifact);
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

    /// 记录一条交付物删除墓碑：此后从服务器拉取与历史消息扫描都不得重建同名交付物
    pub fn mark_artifact_deleted(&self, session_id: &str, name: &str) {
        let key = name.trim().to_lowercase();
        if key.is_empty() {
            return;
        }
        let mut store = self.deleted_artifacts.lock().unwrap();
        store.entry(session_id.to_string()).or_default().insert(key);
        st::save_deleted_artifacts(&store);
    }

    pub fn is_artifact_deleted(&self, session_id: &str, name: &str) -> bool {
        let key = name.trim().to_lowercase();
        if key.is_empty() {
            return false;
        }
        self.deleted_artifacts
            .lock()
            .unwrap()
            .get(session_id)
            .map(|s| s.contains(&key))
            .unwrap_or(false)
    }

    pub fn queue_sync(&self, session_id: &str) {
        // 同一会话已在待处理集合中则跳过，避免每个事件都往队列里塞一份
        if !self.sync_pending.lock().unwrap().insert(session_id.to_string()) {
            return;
        }
        if let Some(tx) = self.sync_tx.get() {
            if tx.send(session_id.to_string()).is_err() {
                self.sync_pending.lock().unwrap().remove(session_id);
            }
        } else {
            self.sync_pending.lock().unwrap().remove(session_id);
        }
    }
}
