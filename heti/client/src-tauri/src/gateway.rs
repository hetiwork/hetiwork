// 网关对接：手机号登录 / 集成同步 / 设备注册 / WebSocket 指令 / 任务回传
// 契约与旧 Kotlin GatewayAuthApi / IntegrationSyncService / GatewaySyncService 对齐
use crate::models::{
    ApiConnector, ApiEndpointDef, Artifact, AuthSession, AuthUser, DbConnection, ImportedMessage, ModelPreset, SmsResult,
};
use crate::opencode::{now_ms, oc_request};
use crate::state::AppState;
use crate::{secrets, settings as st};
use base64::{engine::general_purpose::STANDARD, Engine};
use serde_json::{json, Value};
use std::collections::{HashMap, HashSet};
use std::time::Duration;
use tauri::{AppHandle, Emitter, Manager};

fn http_client() -> Result<reqwest::Client, String> {
    reqwest::Client::builder()
        .timeout(Duration::from_secs(20))
        .build()
        .map_err(|e| e.to_string())
}

fn gateway_url(state: &AppState) -> String {
    state.settings.read().unwrap().gateway_url.trim_end_matches('/').to_string()
}

async fn user_get(state: &AppState, path: &str) -> Result<Value, String> {
    let token = state
        .session
        .read()
        .unwrap()
        .as_ref()
        .map(|s| s.access_token.clone())
        .ok_or("尚未登录")?;
    let client = http_client()?;
    let url = format!("{}{}", gateway_url(state), path);
    let resp = client
        .get(&url)
        .bearer_auth(&token)
        .send()
        .await
        .map_err(|e| format!("网络请求失败: {e}"))?;
    let status = resp.status();
    let text = resp.text().await.unwrap_or_default();
    if !status.is_success() {
        return Err(format!("HTTP {status}"));
    }
    if text.trim().is_empty() {
        return Ok(Value::Null);
    }
    serde_json::from_str(&text).map_err(|e| e.to_string())
}

async fn post_json(url: &str, body: Value, bearer: Option<&str>) -> Result<Value, String> {
    let client = http_client()?;
    let mut req = client.post(url).json(&body);
    if let Some(token) = bearer {
        req = req.bearer_auth(token);
    }
    let resp = req.send().await.map_err(|e| format!("网络请求失败: {e}"))?;
    let status = resp.status();
    let text = resp.text().await.unwrap_or_default();
    if !status.is_success() {
        let message = serde_json::from_str::<Value>(&text)
            .ok()
            .and_then(|v| {
                v.get("message")
                    .or_else(|| v.get("error").and_then(|e| e.get("message")))
                    .and_then(|m| m.as_str().map(String::from))
            })
            .unwrap_or_else(|| {
                if text.is_empty() { format!("HTTP {status}") } else { text.chars().take(300).collect() }
            });
        return Err(message);
    }
    if text.trim().is_empty() {
        return Ok(Value::Null);
    }
    serde_json::from_str(&text).map_err(|e| format!("解析响应失败: {e}"))
}

// ---------------------------------------------------------------------------
// 认证
// ---------------------------------------------------------------------------

pub async fn send_sms_code(state: &AppState, phone: &str, purpose: &str) -> Result<SmsResult, String> {
    let url = format!("{}/api/mobile/auth/sms/send", gateway_url(state));
    let value = post_json(&url, json!({ "phone": phone, "purpose": purpose }), None).await?;
    let sent = value.get("sent").and_then(|v| v.as_bool()).unwrap_or(true);
    Ok(SmsResult {
        sent,
        message: value
            .get("message")
            .and_then(|v| v.as_str())
            .map(String::from)
            .unwrap_or_else(|| if sent { "验证码已发送".into() } else { "验证码发送失败".into() }),
        dev_code: value.get("devCode").and_then(|v| v.as_str()).map(String::from),
        cooldown_seconds: value.get("cooldownSeconds").and_then(|v| v.as_u64()).unwrap_or(60) as u32,
    })
}

async fn login(state: &AppState, body: Value) -> Result<AuthSession, String> {
    let url = format!("{}/api/mobile/auth/login", gateway_url(state));
    let value = post_json(&url, body, None).await?;
    let access = value
        .get("token")
        .or_else(|| value.get("accessToken"))
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    if access.is_empty() {
        return Err("登录响应缺少 token".to_string());
    }
    let user = value.get("user").cloned().unwrap_or(Value::Null);
    let session = AuthSession {
        access_token: access,
        refresh_token: value
            .get("refreshToken")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string(),
        user: AuthUser {
            id: user.get("id").and_then(|v| v.as_str()).unwrap_or("").to_string(),
            phone: user.get("phone").and_then(|v| v.as_str()).unwrap_or("").to_string(),
            nickname: user.get("nickname").and_then(|v| v.as_str()).unwrap_or("").to_string(),
        },
        issued_at: now_ms(),
    };
    secrets::save_session(&session)?;
    Ok(session)
}

pub async fn login_with_code(state: &AppState, phone: &str, code: &str) -> Result<AuthSession, String> {
    login(state, json!({ "phone": phone, "code": code })).await
}

pub async fn login_with_password(state: &AppState, phone: &str, password: &str) -> Result<AuthSession, String> {
    login(state, json!({ "phone": phone, "password": password })).await
}

pub async fn reset_password(state: &AppState, phone: &str, code: &str, new_password: &str) -> Result<(), String> {
    let url = format!("{}/api/mobile/auth/password/reset", gateway_url(state));
    post_json(&url, json!({ "phone": phone, "code": code, "newPassword": new_password }), None).await?;
    Ok(())
}

// ---------------------------------------------------------------------------
// 集成同步（模型 / 数据库 / API 连接器）
// ---------------------------------------------------------------------------

pub async fn sync_integrations(app: &AppHandle, state: &AppState) -> Result<(), String> {
    let token = state
        .session
        .read()
        .unwrap()
        .as_ref()
        .map(|s| s.access_token.clone())
        .ok_or("尚未登录")?;
    let url = format!("{}/api/mobile/integrations", gateway_url(state));
    let client = http_client()?;
    let resp = client
        .get(&url)
        .bearer_auth(&token)
        .send()
        .await
        .map_err(|e| format!("同步集成配置失败: {e}"))?;
    let status = resp.status();
    let text = resp.text().await.unwrap_or_default();
    if !status.is_success() {
        return Err(format!("同步集成配置失败 HTTP {status}"));
    }
    let root: Value = serde_json::from_str(&text).map_err(|e| format!("解析集成配置失败: {e}"))?;

    let mut settings = state.settings.write().unwrap();
    let mut synced_presets: Vec<String> = Vec::new();
    if let Some(models) = root.get("models").and_then(|v| v.as_array()) {
        for item in models {
            let Some(id) = item.get("id").and_then(|v| v.as_str()) else { continue };
            let api_key = item.get("apiKey").and_then(|v| v.as_str()).unwrap_or("");
            let provider = item.get("provider").and_then(|v| v.as_str()).unwrap_or("").to_lowercase();
            let base_url = item.get("baseUrl").and_then(|v| v.as_str()).unwrap_or("");
            let lower_base = base_url.to_lowercase();
            let is_local = lower_base.contains("127.0.0.1")
                || lower_base.contains("localhost")
                || lower_base.contains("0.0.0.0")
                || provider == "ollama";
            // 只同步已配置 appkey 的云端模型与本地模型，未配置的不进入客户端列表
            if api_key.is_empty() && !is_local {
                continue;
            }
            if !api_key.is_empty() {
                let _ = secrets::put(&format!("{}{}", secrets::USER_MODEL_PREFIX, id), api_key);
            }
            let preset = ModelPreset {
                id: id.to_string(),
                provider_id: item.get("provider").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                display_name: item
                    .get("name")
                    .and_then(|v| v.as_str())
                    .filter(|s| !s.is_empty())
                    .unwrap_or(id)
                    .to_string(),
                base_url: item.get("baseUrl").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                default_model: item.get("defaultModel").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                enabled: true,
                api_key_masked: mask(api_key),
                has_api_key: !api_key.is_empty(),
            };
            settings
                .model_presets
                .retain(|p| p.id != preset.id);
            settings.model_presets.push(preset);
            synced_presets.push(id.to_string());
        }
    }
    // 清理后台已删除的预设与本机密钥
    settings
        .model_presets
        .retain(|p| synced_presets.contains(&p.id) || p.id.starts_with("preset-"));
    for preset in settings.model_presets.clone() {
        if !synced_presets.contains(&preset.id) && !preset.id.starts_with("preset-") {
            secrets::remove(&format!("{}{}", secrets::USER_MODEL_PREFIX, preset.id));
        }
    }
    settings.model_presets.retain(|p| synced_presets.contains(&p.id));

    settings.db_connections.clear();
    if let Some(dbs) = root.get("dbTemplates").and_then(|v| v.as_array()) {
        for item in dbs {
            let Some(id) = item.get("id").and_then(|v| v.as_str()) else { continue };
            let password = item.get("password").and_then(|v| v.as_str()).unwrap_or("");
            if !password.is_empty() {
                let _ = secrets::put(&format!("{}{}", secrets::USER_DB_PREFIX, id), password);
            }
            let db_type = item.get("dbType").and_then(|v| v.as_str()).unwrap_or("mysql").to_lowercase();
            let default_port: u16 = match db_type.as_str() {
                "postgres" | "postgresql" => 5432,
                "mysql" | "mariadb" => 3306,
                "sqlite" => 0,
                _ => 3306,
            };
            settings.db_connections.push(DbConnection {
                id: id.to_string(),
                name: item
                    .get("name")
                    .and_then(|v| v.as_str())
                    .filter(|s| !s.is_empty())
                    .unwrap_or(id)
                    .to_string(),
                db_type,
                host: item
                    .get("host")
                    .and_then(|v| v.as_str())
                    .filter(|s| !s.is_empty())
                    .unwrap_or("127.0.0.1")
                    .to_string(),
                port: item.get("port").and_then(|v| v.as_u64()).unwrap_or(default_port as u64) as u16,
                database: item.get("databaseName").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                username: item.get("username").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                read_only: item.get("readOnly").and_then(|v| v.as_bool()).unwrap_or(true),
                enabled: true,
            });
        }
    }

    settings.api_connectors.clear();
    if let Some(apis) = root.get("apiConnectors").and_then(|v| v.as_array()) {
        for item in apis {
            let Some(id) = item.get("id").and_then(|v| v.as_str()) else { continue };
            let auth_config = item.get("authConfig").and_then(|v| v.as_str()).unwrap_or("");
            if !auth_config.is_empty() {
                let _ = secrets::put(&format!("{}{}", secrets::USER_API_PREFIX, id), auth_config);
            }
            let endpoints = parse_endpoints(item.get("endpoints").and_then(|v| v.as_str()).unwrap_or(""));
            settings.api_connectors.push(ApiConnector {
                id: id.to_string(),
                name: item
                    .get("name")
                    .and_then(|v| v.as_str())
                    .filter(|s| !s.is_empty())
                    .unwrap_or(id)
                    .to_string(),
                base_url: item.get("baseUrl").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                auth_type: item.get("authType").and_then(|v| v.as_str()).unwrap_or("none").to_lowercase(),
                endpoints,
                enabled: true,
            });
        }
    }

    st::save_settings(&settings)?;
    drop(settings);
    let _ = app;
    Ok(())
}

fn parse_endpoints(raw: &str) -> Vec<ApiEndpointDef> {
    let Ok(arr) = serde_json::from_str::<Value>(raw) else { return Vec::new() };
    let Some(items) = arr.as_array() else { return Vec::new() };
    items
        .iter()
        .enumerate()
        .filter_map(|(index, item)| {
            if let Some(obj) = item.as_object() {
                return Some(ApiEndpointDef {
                    id: obj.get("id").and_then(|v| v.as_str()).unwrap_or(&format!("ep-{}", index + 1)).to_string(),
                    name: obj
                        .get("name")
                        .and_then(|v| v.as_str())
                        .filter(|s| !s.is_empty())
                        .unwrap_or(&format!("端点 {}", index + 1))
                        .to_string(),
                    method: obj.get("method").and_then(|v| v.as_str()).unwrap_or("GET").to_uppercase(),
                    path: obj.get("path").and_then(|v| v.as_str()).unwrap_or("/").to_string(),
                    description: obj.get("description").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                });
            }
            let text = item.as_str()?;
            let parts: Vec<&str> = text.trim().splitn(2, char::is_whitespace).collect();
            let method = if parts.len() == 2 && ["GET", "POST", "PUT", "PATCH", "DELETE"].contains(&parts[0].to_uppercase().as_str()) {
                parts[0].to_uppercase()
            } else {
                "GET".to_string()
            };
            let path = if parts.len() == 2 { parts[1] } else { text };
            Some(ApiEndpointDef {
                id: format!("ep-{}", index + 1),
                name: "在线请求".to_string(),
                method,
                path: path.to_string(),
                description: text.to_string(),
            })
        })
        .collect()
}

fn mask(value: &str) -> Option<String> {
    if value.is_empty() {
        return None;
    }
    if value.len() <= 6 {
        return Some("******".to_string());
    }
    Some(format!("{}****{}", &value[..3], &value[value.len() - 3..]))
}

// ---------------------------------------------------------------------------
// 从服务器拉取任务（登录/启动时补齐服务器已有、客户端缺失的任务与历史消息）
// ---------------------------------------------------------------------------

pub async fn pull_server_tasks(app: &AppHandle, state: &AppState) -> Result<usize, String> {
    if state.session.read().unwrap().is_none() {
        return Ok(0);
    }
    if state.sidecar.read().unwrap().is_none() {
        return Ok(0);
    }
    let root = user_get(state, "/api/mobile/tasks?size=100").await?;
    let items = root
        .get("items")
        .and_then(|v| v.as_array())
        .cloned()
        .unwrap_or_default();
    // 已映射任务：服务器改名/重命名同步回本地会话
    let local = oc_request(state, reqwest::Method::GET, "/session", None)
        .await
        .unwrap_or(Value::Null);
    let local_titles: HashMap<String, String> = local
        .as_array()
        .map(|arr| {
            arr.iter()
                .filter_map(|s| {
                    let id = s.get("id").and_then(|v| v.as_str())?.to_string();
                    let title = s.get("title").and_then(|v| v.as_str()).unwrap_or("").to_string();
                    Some((id, title))
                })
                .collect()
        })
        .unwrap_or_default();
    let mut renamed = 0usize;
    for item in &items {
        let Some(backend_id) = item.get("id").and_then(|v| v.as_str()) else { continue };
        let Some(sid) = state.mapped_session(backend_id) else { continue };
        let server_title = item.get("title").and_then(|v| v.as_str()).unwrap_or("");
        if server_title.is_empty() || local_titles.get(&sid).map(String::as_str) == Some(server_title) {
            continue;
        }
        if oc_request(
            state,
            reqwest::Method::PATCH,
            &format!("/session/{}", path_escape(&sid)),
            Some(json!({ "title": server_title })),
        )
        .await
        .is_ok()
        {
            renamed += 1;
        }
    }
    if renamed > 0 {
        let _ = app.emit("tasks:changed", ());
    }
    // 服务器按更新时间倒序；取最新 30 个未映射任务，按从旧到新导入
    let candidates: Vec<Value> = items
        .iter()
        .filter(|item| {
            item.get("id")
                .and_then(|v| v.as_str())
                .map(|id| {
                    !id.is_empty()
                        && state.mapped_session(id).is_none()
                        && !state.is_hidden_backend(id)
                })
                .unwrap_or(false)
        })
        .take(30)
        .cloned()
        .collect();
    let mut imported = 0usize;
    for item in candidates.into_iter().rev() {
        let Some(backend_id) = item.get("id").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) else {
            continue;
        };
        let title = item
            .get("title")
            .and_then(|v| v.as_str())
            .filter(|s| !s.is_empty())
            .unwrap_or("未命名任务");
        let session = match oc_request(
            state,
            reqwest::Method::POST,
            "/session",
            Some(json!({ "title": title })),
        )
        .await
        {
            Ok(s) => s,
            Err(_) => continue,
        };
        let Some(session_id) = session.get("id").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) else {
            continue;
        };
        let session_id = session_id.to_string();
        state.put_mapping(backend_id, &session_id);
        let status = item.get("status").and_then(|v| v.as_str()).unwrap_or("Pending");
        state.set_status(&session_id, status);
        // 交付物元数据（服务器侧文件无本地路径，预览为占位）
        if let Some(arts) = item.get("artifacts").and_then(|v| v.as_array()) {
            let created = item.get("createdAt").and_then(|v| v.as_i64()).unwrap_or_else(now_ms);
            for (idx, a) in arts.iter().enumerate() {
                let name = a
                    .get("name")
                    .and_then(|v| v.as_str())
                    .filter(|s| !s.is_empty())
                    .unwrap_or("交付物");
                let kind = match a.get("type").and_then(|v| v.as_str()).unwrap_or("File").to_lowercase().as_str() {
                    "image" => "image",
                    "report" => "report",
                    "code" => "code",
                    "officedocument" | "office" => "office",
                    "dataset" => "dataset",
                    _ => "file",
                };
                state.add_artifact(
                    &session_id,
                    Artifact {
                        id: format!("{backend_id}-{idx}"),
                        task_id: backend_id.to_string(),
                        kind: kind.to_string(),
                        name: name.to_string(),
                        summary: a
                            .get("summary")
                            .and_then(|v| v.as_str())
                            .unwrap_or("")
                            .to_string(),
                        path: None,
                        created_at: created,
                    },
                );
            }
        }
        // 历史消息（详情接口一次返回全部）
        if let Ok(detail) = user_get(state, &format!("/api/mobile/tasks/{}", urlencode(backend_id))).await {
            if let Some(msgs) = detail.get("messages").and_then(|v| v.as_array()) {
                let list: Vec<ImportedMessage> = msgs
                    .iter()
                    .filter_map(|m| {
                        let content = m.get("content").and_then(|v| v.as_str())?.trim();
                        if content.is_empty() {
                            return None;
                        }
                        Some(ImportedMessage {
                            id: m
                                .get("id")
                                .and_then(|v| v.as_str())
                                .unwrap_or("imported")
                                .to_string(),
                            role: match m.get("role").and_then(|v| v.as_str()).unwrap_or("assistant") {
                                "user" => "user",
                                "system" => "system",
                                _ => "assistant",
                            }
                            .to_string(),
                            content: content.chars().take(100_000).collect(),
                            created_at: m
                                .get("createdAt")
                                .and_then(|v| v.as_i64())
                                .filter(|v| *v > 0)
                                .unwrap_or_else(now_ms),
                        })
                    })
                    .collect();
                state.set_imported(&session_id, list);
            }
        }
        imported += 1;
    }
    if imported > 0 {
        let _ = app.emit("tasks:changed", ());
        let _ = app.emit("notify", json!({ "message": format!("已从服务器同步 {imported} 个任务") }));
    }
    Ok(imported)
}

// ---------------------------------------------------------------------------
// 设备注册与 WebSocket
// ---------------------------------------------------------------------------

async fn register_device(state: &AppState) -> Result<String, String> {
    let access = state
        .session
        .read()
        .unwrap()
        .as_ref()
        .map(|s| s.access_token.clone())
        .ok_or("尚未登录")?;
    let settings = state.settings.read().unwrap().clone();
    let platform = if cfg!(target_os = "windows") {
        "windows"
    } else if cfg!(target_os = "macos") {
        "macos"
    } else {
        "linux"
    };
    let body = json!({
        "deviceId": settings.device_id,
        "deviceName": hostname(),
        "platform": platform,
        "appVersion": "2.0.0",
    });
    let url = format!("{}/api/gateway/devices/register", gateway_url(state));
    let value = post_json(&url, body, Some(&access)).await?;
    let token = value
        .get("deviceToken")
        .and_then(|v| v.as_str())
        .ok_or("注册设备响应缺少 deviceToken")?;
    secrets::save_device_token(token);
    Ok(token.to_string())
}

fn hostname() -> String {
    std::env::var("COMPUTERNAME")
        .or_else(|_| std::env::var("HOSTNAME"))
        .unwrap_or_else(|_| "HeTi Desktop".to_string())
}

pub fn spawn_ws_loop(app: AppHandle) {
    // 单例：重复调用（多次 connect）不会启动多个循环
    {
        let state = app.state::<AppState>();
        if state
            .ws_loop_running
            .swap(true, std::sync::atomic::Ordering::SeqCst)
        {
            return;
        }
    }
    tauri::async_runtime::spawn(async move {
        let mut backoff = 2u64;
        loop {
            let state = app.state::<AppState>();
            // 未登录：静默等待，不产生任何提示
            if state.session.read().unwrap().is_none() {
                tokio::time::sleep(Duration::from_secs(2)).await;
                backoff = 2;
                continue;
            }
            match ws_connect_once(&app, &state).await {
                Ok(()) => backoff = 2,
                Err(e) => {
                    let _ = app.emit("notify", json!({ "message": format!("网关连接重试：{e}") }));
                }
            }
            let _ = app.emit("gateway:status", json!({ "online": false }));
            tokio::time::sleep(Duration::from_secs(backoff)).await;
            backoff = (backoff * 2).min(15);
        }
    });
}

async fn ws_connect_once(app: &AppHandle, state: &AppState) -> Result<(), String> {
    // 需要登录
    if state.session.read().unwrap().is_none() {
        return Err("尚未登录".to_string());
    }
    let token = match secrets::load_device_token() {
        Some(t) => t,
        None => register_device(state).await?,
    };
    let settings = state.settings.read().unwrap().clone();
    let ws_base = settings
        .gateway_url
        .trim_end_matches('/')
        .replacen("http://", "ws://", 1)
        .replacen("https://", "wss://", 1);
    let ws_url = |token: &str| -> String {
        format!(
            "{}/ws/device?deviceId={}&token={}",
            ws_base,
            urlencode(&settings.device_id),
            urlencode(token)
        )
    };
    let ws = match tokio_tungstenite::connect_async(ws_url(&token)).await {
        Ok((ws, _)) => ws,
        Err(e) => {
            // 令牌可能失效（后台重置/旧客户端残留），重新注册一次再连
            let fresh = register_device(state).await?;
            let retry = tokio_tungstenite::connect_async(ws_url(&fresh)).await;
            match retry {
                Ok((ws, _)) => ws,
                Err(e2) => return Err(format!("WebSocket 连接失败: {e} / 重试: {e2}")),
            }
        }
    };
    let _ = app.emit("gateway:status", json!({ "online": true }));

    let (mut write, mut read) = futures_util::StreamExt::split(ws);
    let mut heartbeat = tokio::time::interval(Duration::from_secs(20));
    heartbeat.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Skip);
    loop {
        tokio::select! {
            _ = heartbeat.tick() => {
                use futures_util::SinkExt;
                let msg = tokio_tungstenite::tungstenite::Message::text("{\"type\":\"heartbeat\"}");
                if write.send(msg).await.is_err() {
                    return Ok(());
                }
            }
            frame = futures_util::StreamExt::next(&mut read) => {
                let Some(Ok(msg)) = frame else { return Ok(()) };
                if msg.is_text() || msg.is_binary() {
                    let text = msg.into_text().unwrap_or_default();
                    if !text.is_empty() {
                        handle_ws_frame(app, state, &text).await;
                    }
                }
            }
        }
    }
}

async fn handle_ws_frame(app: &AppHandle, state: &AppState, text: &str) {
    let Ok(value) = serde_json::from_str::<Value>(text) else { return };
    let frame_type = value.get("type").and_then(|v| v.as_str()).unwrap_or("");
    if frame_type != "command" {
        return;
    }
    let Some(cmd) = value.get("command") else { return };
    let action = cmd.get("action").and_then(|v| v.as_str()).unwrap_or("");
    let backend_task_id = cmd.get("taskId").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
    if backend_task_id.is_empty() {
        return;
    }
    match action {
        "task.create" => {
            let title = cmd
                .get("title")
                .and_then(|v| v.as_str())
                .filter(|s| !s.trim().is_empty())
                .unwrap_or("新建任务");
            let prompt = cmd.get("prompt").and_then(|v| v.as_str()).unwrap_or("");
            // 拉取同步可能已为该任务创建本地会话，复用避免重复任务
            let session_id = if let Some(existing) = state.mapped_session(&backend_task_id) {
                existing
            } else {
                let Ok(session) = oc_request(state, reqwest::Method::POST, "/session", Some(json!({ "title": title }))).await
                else {
                    return;
                };
                let sid = session.get("id").and_then(|v| v.as_str()).unwrap_or("").to_string();
                if sid.is_empty() {
                    return;
                }
                state.put_mapping(&backend_task_id, &sid);
                sid
            };
            state.set_status(&session_id, if prompt.is_empty() { "Pending" } else { "Running" });
            if !prompt.is_empty() {
                let _ = oc_request(
                    state,
                    reqwest::Method::POST,
                    &format!("/session/{}/message", session_id),
                    Some(json!({ "parts": [{ "type": "text", "text": prompt }] })),
                )
                .await;
            }
            state.queue_sync(&session_id);
            let _ = app.emit("tasks:changed", ());
        }
        "task.message" => {
            let content = cmd.get("content").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
            if content.is_empty() {
                return;
            }
            let session_id = state.resolve_session(&backend_task_id);
            state.set_status(&session_id, "Running");
            let _ = oc_request(
                state,
                reqwest::Method::POST,
                &format!("/session/{}/message", session_id),
                Some(json!({ "parts": [{ "type": "text", "text": content }] })),
            )
            .await;
            state.queue_sync(&session_id);
        }
        "task.stop" => {
            let session_id = state.resolve_session(&backend_task_id);
            let _ = oc_request(state, reqwest::Method::POST, &format!("/session/{}/abort", session_id), None).await;
            state.set_status(&session_id, "Cancelled");
            state.queue_sync(&session_id);
            let _ = app.emit("tasks:changed", ());
        }
        _ => {}
    }
}

fn urlencode(value: &str) -> String {
    let mut out = String::new();
    for byte in value.bytes() {
        match byte {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => out.push(byte as char),
            _ => out.push_str(&format!("%{byte:02X}")),
        }
    }
    out
}

// ---------------------------------------------------------------------------
// 任务回传（sync 队列消费）
// ---------------------------------------------------------------------------

pub fn spawn_sync_consumer(app: AppHandle) {
    let rx = {
        let state = app.state::<AppState>();
        let mut guard = state.sync_rx.lock().unwrap();
        guard.take()
    };
    let Some(mut rx) = rx else { return };
    tauri::async_runtime::spawn(async move {
        let mut failures: HashMap<String, u32> = HashMap::new();
        loop {
            let Some(first) = rx.recv().await else {
                tokio::time::sleep(Duration::from_millis(500)).await;
                continue;
            };
            // 防抖：合并短时间内的重复同步请求
            let mut pending: Vec<String> = vec![first];
            let deadline = tokio::time::Instant::now() + Duration::from_millis(900);
            loop {
                let now = tokio::time::Instant::now();
                if now >= deadline {
                    break;
                }
                match tokio::time::timeout(deadline - now, rx.recv()).await {
                    Ok(Some(id)) => {
                        if !pending.contains(&id) {
                            pending.push(id);
                        }
                    }
                    Ok(None) => break,
                    Err(_) => break,
                }
            }
            for session_id in pending {
                let state = app.state::<AppState>();
                match sync_session(&app, &state, &session_id).await {
                    Ok(()) => {
                        failures.remove(&session_id);
                    }
                    Err(e) => {
                        // 网络/网关短暂不可用：延迟重试（最多 5 次），避免数据只在本地
                        let count = failures.entry(session_id.clone()).or_insert(0);
                        *count += 1;
                        if *count <= 5 {
                            let sid = session_id.clone();
                            let app_retry = app.clone();
                            tauri::async_runtime::spawn(async move {
                                tokio::time::sleep(Duration::from_secs(10)).await;
                                let st = app_retry.state::<AppState>();
                                st.queue_sync(&sid);
                            });
                        } else {
                            failures.remove(&session_id);
                            let _ = app.emit("notify", json!({ "message": format!("任务同步失败：{e}") }));
                        }
                    }
                }
            }
        }
    });
}

async fn device_request(state: &AppState, method: reqwest::Method, path: &str, body: Option<Value>) -> Result<Value, String> {
    let token = secrets::load_device_token().ok_or("尚未注册设备")?;
    let client = http_client()?;
    let url = format!("{}{}", gateway_url(state), path);
    let mut req = client
        .request(method, &url)
        .timeout(Duration::from_secs(30))
        .bearer_auth(&token)
        .header("Content-Type", "application/json");
    if let Some(b) = body {
        req = req.json(&b);
    }
    let resp = req.send().await.map_err(|e| format!("{e}"))?;
    let status = resp.status();
    let text = resp.text().await.unwrap_or_default();
    if !status.is_success() {
        return Err(format!("HTTP {status}"));
    }
    if text.trim().is_empty() {
        return Ok(Value::Null);
    }
    serde_json::from_str(&text).map_err(|e| e.to_string())
}

pub async fn delete_server_task(state: &AppState, backend_id: &str) -> Result<(), String> {
    device_request(
        state,
        reqwest::Method::DELETE,
        &format!("/api/gateway/tasks/{}", path_escape(backend_id)),
        None,
    )
    .await
    .map(|_| ())
}

pub async fn sync_session(app: &AppHandle, state: &AppState, session_id: &str) -> Result<(), String> {
    if state.session.read().unwrap().is_none() {
        return Ok(());
    }
    if secrets::load_device_token().is_none() {
        return Ok(());
    }
    let session = oc_request(state, reqwest::Method::GET, &format!("/session/{}", path_escape(session_id)), None).await?;
    let messages = oc_request(
        state,
        reqwest::Method::GET,
        &format!("/session/{}/message", path_escape(session_id)),
        None,
    )
    .await
    .unwrap_or(Value::Array(Vec::new()));

    let backend_id = state.session_to_backend(session_id);
    let title = session
        .get("title")
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
        .unwrap_or("未命名任务")
        .to_string();
    let status = state
        .get_status(session_id)
        .unwrap_or_else(|| "Pending".to_string());
    let created_at = session
        .pointer("/time/created")
        .and_then(|v| v.as_i64())
        .filter(|v| *v > 0)
        .unwrap_or_else(now_ms);
    let updated_at = session
        .pointer("/time/updated")
        .and_then(|v| v.as_i64())
        .filter(|v| *v > 0)
        .unwrap_or_else(now_ms);
    let model = messages
        .as_array()
        .and_then(|arr| {
            arr.iter()
                .rev()
                .find_map(|m| m.pointer("/info/modelID").and_then(|v| v.as_str()).map(String::from))
        })
        .filter(|s| !s.is_empty());
    let prompt = messages
        .as_array()
        .and_then(|arr| {
            arr.iter()
                .find(|m| m.pointer("/info/role").and_then(|v| v.as_str()) == Some("user"))
                .and_then(|m| m.get("parts").and_then(|p| p.as_array()).map(|p| p.to_vec()))
        })
        .map(|parts| message_text(&parts))
        .map(|t| t.chars().take(20000).collect::<String>())
        .unwrap_or_default();

    // 交付物上传（真实文件）
    for artifact in state.artifacts_of(session_id) {
        if let Some(path) = &artifact.path {
            if let Ok(meta) = std::fs::metadata(path) {
                if meta.is_file() {
                    let size = meta.len();
                    if (1..=(30 * 1024 * 1024)).contains(&size) {
                        if let Ok(bytes) = std::fs::read(path) {
                            let mime = mime_guess::from_path(path).first_or_octet_stream().to_string();
                            let body = json!({
                                "name": artifact.name,
                                "mime": mime,
                                "contentBase64": STANDARD.encode(bytes),
                            });
                            let _ = device_request(
                                state,
                                reqwest::Method::POST,
                                &format!("/api/gateway/tasks/{}/artifacts/upload", path_escape(&backend_id)),
                                Some(body),
                            )
                            .await;
                        }
                    }
                }
            }
        }
    }

    let artifacts_json: Vec<Value> = state
        .artifacts_of(session_id)
        .iter()
        .map(|a| {
            json!({
                "id": a.id,
                "taskId": backend_id,
                "name": a.name,
                "type": backend_artifact_type(&a.kind),
                "summary": a.summary,
                "mime": "application/octet-stream",
                "sizeBytes": 0,
                "createdAt": a.created_at,
                "path": a.path,
            })
        })
        .collect();

    let mut task_body = json!({
        "id": backend_id,
        "title": title,
        "prompt": prompt,
        "status": status,
        "artifacts": artifacts_json,
        "createdAt": created_at,
        "updatedAt": updated_at,
    });
    if let Some(m) = &model {
        task_body["model"] = json!(m);
    }
    let _ = device_request(state, reqwest::Method::POST, "/api/gateway/tasks/sync", Some(task_body)).await;

    let mut messages_json: Vec<Value> = messages
        .as_array()
        .map(|arr| {
            arr.iter()
                .filter_map(|m| {
                    let info = m.get("info")?;
                    let content = message_text(m.get("parts").and_then(|p| p.as_array()).map(|p| p.to_vec()).as_deref().unwrap_or(&[]));
                    if content.is_empty() {
                        return None;
                    }
                    let role = match info.get("role").and_then(|v| v.as_str()).unwrap_or("assistant").to_lowercase().as_str() {
                        "user" => "user",
                        "system" => "system",
                        _ => "assistant",
                    };
                    Some(json!({
                        "id": info.get("id").and_then(|v| v.as_str()).filter(|s| !s.is_empty()).unwrap_or("msg"),
                        "role": role,
                        "content": content.chars().take(100000).collect::<String>(),
                        "createdAt": info.pointer("/time/created").and_then(|v| v.as_i64()).filter(|v| *v > 0).unwrap_or_else(now_ms),
                    }))
                })
                .collect()
        })
        .unwrap_or_default();
    // 同步时带上从服务器拉取的历史消息，避免本地续聊后用空快照覆盖服务器记录
    {
        let mut seen: HashSet<(String, String)> = messages_json
            .iter()
            .map(|m| {
                (
                    m.get("role").and_then(|v| v.as_str()).unwrap_or("assistant").to_string(),
                    m.get("content").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                )
            })
            .collect();
        for im in state.imported_of(session_id) {
            let key = (im.role.clone(), im.content.clone());
            if !seen.insert(key) {
                continue;
            }
            messages_json.push(json!({
                "id": im.id,
                "role": im.role,
                "content": im.content,
                "createdAt": im.created_at,
            }));
        }
        messages_json.sort_by_key(|m| m.get("createdAt").and_then(|v| v.as_i64()).unwrap_or(0));
    }
    if !messages_json.is_empty() {
        let _ = device_request(
            state,
            reqwest::Method::POST,
            &format!("/api/gateway/tasks/{}/messages/sync", path_escape(&backend_id)),
            Some(json!({ "messages": messages_json })),
        )
        .await;
    }
    let _ = app;
    Ok(())
}

pub fn message_text(parts: &[Value]) -> String {
    parts
        .iter()
        .filter_map(|p| {
            match p.get("type").and_then(|v| v.as_str()).unwrap_or("") {
                "text" | "reasoning" => p.get("text").and_then(|v| v.as_str()).map(String::from),
                "tool" => {
                    let tool = p.get("tool").and_then(|v| v.as_str()).unwrap_or("tool");
                    let status = p.pointer("/state/status").and_then(|v| v.as_str()).unwrap_or("pending");
                    Some(format!("[工具] {tool}（{status}）"))
                }
                _ => None,
            }
        })
        .map(|t| t.trim().to_string())
        .filter(|t| !t.is_empty())
        .collect::<Vec<_>>()
        .join("\n")
}

fn backend_artifact_type(kind: &str) -> &'static str {
    match kind {
        "code" => "Code",
        "report" => "Report",
        "image" => "Image",
        "office" => "OfficeDocument",
        "dataset" => "Dataset",
        _ => "File",
    }
}

pub fn path_escape(value: &str) -> String {
    urlencode(value)
}
