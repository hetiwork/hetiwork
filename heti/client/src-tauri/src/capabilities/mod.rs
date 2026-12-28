// 本地能力服务（MCP over HTTP，仅 127.0.0.1）：数据库 / 外部 API / 文档 / 图片 十工具
pub mod api_tools;
pub mod db_tools;
pub mod knowledge;
pub mod ontology;
pub mod docs;
pub mod image;
pub mod server;

use crate::state::{AppState, CapabilitiesHandle};
use tauri::{AppHandle, Manager};

pub async fn ensure_started(app: &AppHandle) -> Result<CapabilitiesHandle, String> {
    let state = app.state::<AppState>();
    {
        let guard = state.capabilities.read().unwrap();
        if let Some(handle) = guard.as_ref() {
            return Ok(CapabilitiesHandle { port: handle.port, token: handle.token.clone() });
        }
    }
    let token = uuid::Uuid::new_v4().simple().to_string();
    let port = server::start(token.clone()).await?;
    let handle = CapabilitiesHandle { port, token };
    *state.capabilities.write().unwrap() = Some(CapabilitiesHandle { port: handle.port, token: handle.token.clone() });
    Ok(handle)
}
