// 网关对接：手机号登录 / 集成同步 / 设备注册 / WebSocket 指令 / 任务回传
// 契约与旧 Kotlin GatewayAuthApi / IntegrationSyncService / GatewaySyncService 对齐
use crate::models::{
    AccountBinding, ApiConnector, ApiEndpointDef, Artifact, AuthConfig, AuthSession, AuthUser, DbConnection,
    ImportedMessage, ModelPreset, SmsResult, WeChatQrPoll, WeChatQrStart,
};
use crate::opencode::{model_ref_by_key, now_ms, oc_request};
use crate::state::AppState;
use crate::{secrets, settings as st};
use base64::{engine::general_purpose::STANDARD, Engine};
use serde_json::{json, Value};
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, Mutex};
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

pub async fn user_get(state: &AppState, path: &str) -> Result<Value, String> {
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

async fn get_json(url: &str) -> Result<Value, String> {
    let client = http_client()?;
    let resp = client.get(url).send().await.map_err(|e| format!("网络请求失败: {e}"))?;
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

fn parse_session(value: &Value) -> Result<AuthSession, String> {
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
    Ok(AuthSession {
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
    })
}

async fn login(state: &AppState, body: Value) -> Result<AuthSession, String> {
    let url = format!("{}/api/mobile/auth/login", gateway_url(state));
    let value = post_json(&url, body, None).await?;
    let session = parse_session(&value)?;
    secrets::save_session(&session)?;
    Ok(session)
}

pub async fn login_with_code(state: &AppState, phone: &str, code: &str) -> Result<AuthSession, String> {
    login(state, json!({ "phone": phone, "code": code })).await
}

pub async fn login_with_password(state: &AppState, phone: &str, password: &str) -> Result<AuthSession, String> {
    login(state, json!({ "phone": phone, "password": password })).await
}

// ---------------------------------------------------------------------------
// 微信扫码登录
// ---------------------------------------------------------------------------

pub async fn auth_config(state: &AppState) -> Result<AuthConfig, String> {
    let url = format!("{}/api/mobile/auth/config", gateway_url(state));
    let value = get_json(&url).await?;
    Ok(AuthConfig {
        sms_enabled: value
            .get("smsEnabled")
            .and_then(|v| v.as_bool())
            .unwrap_or(true),
        wechat_qr_enabled: value
            .get("wechatQrEnabled")
            .and_then(|v| v.as_bool())
            .unwrap_or(false),
    })
}

pub async fn wechat_qr_start(state: &AppState) -> Result<WeChatQrStart, String> {
    let url = format!("{}/api/mobile/auth/wechat/qr/start", gateway_url(state));
    let value = post_json(&url, json!({}), None).await?;
    let state_id = value
        .get("state")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    let qr_url = value
        .get("qrUrl")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    if state_id.is_empty() || qr_url.is_empty() {
        return Err("启动微信扫码登录失败".to_string());
    }
    Ok(WeChatQrStart {
        state: state_id,
        qr_url,
        expires_in: value.get("expiresIn").and_then(|v| v.as_u64()).unwrap_or(300) as u32,
    })
}

pub async fn wechat_qr_poll(state: &AppState, qr_state: &str) -> Result<WeChatQrPoll, String> {
    let url = format!(
        "{}/api/mobile/auth/wechat/qr/poll?state={}",
        gateway_url(state),
        qr_state
    );
    let value = get_json(&url).await?;
    let status = value
        .get("status")
        .and_then(|v| v.as_str())
        .unwrap_or("expired")
        .to_string();
    let mut session = None;
    if status == "authorized" {
        let parsed = parse_session(&value)?;
        secrets::save_session(&parsed)?;
        session = Some(parsed);
    }
    Ok(WeChatQrPoll {
        status,
        bind_ticket: value.get("bindTicket").and_then(|v| v.as_str()).map(String::from),
        expires_in: value.get("expiresIn").and_then(|v| v.as_u64()).map(|v| v as u32),
        session,
    })
}

pub async fn wechat_qr_bind(
    state: &AppState,
    qr_state: &str,
    bind_ticket: &str,
    phone: &str,
    code: &str,
) -> Result<AuthSession, String> {
    let url = format!("{}/api/mobile/auth/wechat/qr/bind", gateway_url(state));
    let value = post_json(
        &url,
        json!({
            "state": qr_state,
            "bindTicket": bind_ticket,
            "phone": phone,
            "code": code
        }),
        None,
    )
    .await?;
    let session = parse_session(&value)?;
    secrets::save_session(&session)?;
    Ok(session)
}

pub async fn reset_password(state: &AppState, phone: &str, code: &str, new_password: &str) -> Result<(), String> {
    let url = format!("{}/api/mobile/auth/password/reset", gateway_url(state));
    post_json(&url, json!({ "phone": phone, "code": code, "newPassword": new_password }), None).await?;
    Ok(())
}

pub async fn change_password(state: &AppState, old_password: &str, new_password: &str) -> Result<(), String> {
    let token = state
        .session
        .read()
        .unwrap()
        .as_ref()
        .map(|s| s.access_token.clone())
        .ok_or("尚未登录")?;
    let url = format!("{}/api/mobile/auth/password", gateway_url(state));
    post_json(
        &url,
        json!({ "oldPassword": old_password, "newPassword": new_password }),
        Some(&token),
    )
    .await?;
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

    // 同步当前用户有权限使用的业务模型本体（启动/登录加载，供大模型理解数据资源深层关系）
    let ontology_url = format!("{}/api/mobile/ontology", gateway_url(state));
    let ontology_items: Vec<Value> = match client.get(&ontology_url).bearer_auth(&token).send().await {
        Ok(resp) if resp.status().is_success() => resp
            .json::<Value>()
            .await
            .ok()
            .and_then(|v| v.get("ontologies").and_then(|o| o.as_array()).cloned())
            .unwrap_or_default(),
        _ => Vec::new(),
    };

    let mut settings = state.settings.write().unwrap();
    settings.ontologies = ontology_items;
    let mut synced_presets: Vec<String> = Vec::new();
    // 密钥写入本机安全存储失败必须让用户可见：否则表现为“模型密钥丢失 / 对话无响应”
    let mut secret_failures: Vec<String> = Vec::new();
    let mut secret_failure_reason: Option<String> = None;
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
                if let Err(e) =
                    secrets::put(&format!("{}{}", secrets::USER_MODEL_PREFIX, id), api_key)
                {
                    secret_failure_reason = Some(e);
                    secret_failures.push(format!(
                        "模型密钥（{}）",
                        item.get("name").and_then(|v| v.as_str()).filter(|s| !s.is_empty()).unwrap_or(id)
                    ));
                }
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
                if let Err(e) = secrets::put(&format!("{}{}", secrets::USER_DB_PREFIX, id), password) {
                    secret_failure_reason = Some(e);
                    secret_failures.push(format!(
                        "数据库密码（{}）",
                        item.get("name").and_then(|v| v.as_str()).filter(|s| !s.is_empty()).unwrap_or(id)
                    ));
                }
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
                description: item.get("description").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                semantic_json: item.get("semanticJson").and_then(|v| v.as_str()).unwrap_or("").to_string(),
            });
        }
    }

    settings.api_connectors.clear();
    if let Some(apis) = root.get("apiConnectors").and_then(|v| v.as_array()) {
        for item in apis {
            let Some(id) = item.get("id").and_then(|v| v.as_str()) else { continue };
            let auth_config = item.get("authConfig").and_then(|v| v.as_str()).unwrap_or("");
            if !auth_config.is_empty() {
                if let Err(e) =
                    secrets::put(&format!("{}{}", secrets::USER_API_PREFIX, id), auth_config)
                {
                    secret_failure_reason = Some(e);
                    secret_failures.push(format!(
                        "接口认证配置（{}）",
                        item.get("name").and_then(|v| v.as_str()).filter(|s| !s.is_empty()).unwrap_or(id)
                    ));
                }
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
    // 密钥保存失败不能静默丢弃：直接告知用户哪些密钥没存下来、原因是什么
    if !secret_failures.is_empty() {
        secret_failures.sort();
        secret_failures.dedup();
        let list = secret_failures.iter().take(3).cloned().collect::<Vec<String>>().join("、");
        let more = if secret_failures.len() > 3 {
            format!(" 等 {} 项", secret_failures.len())
        } else {
            String::new()
        };
        let reason = secret_failure_reason.unwrap_or_else(|| "未知原因".to_string());
        let _ = app.emit(
            "notify",
            json!({
                "message": format!(
                    "{list}{more} 未能保存到本机安全存储（{reason}），相关功能会因缺少密钥而无法使用：请重新登录同步，或检查本机凭据存储权限"
                )
            }),
        );
    }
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
                    params: obj
                        .get("params")
                        .and_then(|v| v.as_array())
                        .map(|arr| {
                            arr.iter()
                                .filter_map(|p| serde_json::from_value::<crate::models::ApiParamDef>(p.clone()).ok())
                                .collect()
                        })
                        .unwrap_or_default(),
                    response: obj.get("response").cloned(),
                    errors: obj.get("errors").cloned(),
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
                params: Vec::new(),
                response: None,
                errors: None,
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
// 本地缓存归属账号：登录/启动时校验，账号或服务器变化则清空本地缓存
// ---------------------------------------------------------------------------

pub async fn ensure_account_scope(app: &AppHandle, state: &AppState) -> Result<bool, String> {
    let session = state.session.read().unwrap().clone();
    let Some(session) = session else { return Ok(false) };
    let user_key = if session.user.id.is_empty() {
        session.user.phone.clone()
    } else {
        session.user.id.clone()
    };
    if user_key.is_empty() {
        return Ok(false);
    }
    let gateway = gateway_url(state);
    let same = st::load_account_binding()
        .map(|b| b.user_id == user_key && b.gateway_url == gateway)
        .unwrap_or(false);
    if same {
        return Ok(false);
    }
    reset_local_cache(state)?;
    st::save_account_binding(&AccountBinding {
        user_id: user_key,
        phone: session.user.phone.clone(),
        gateway_url: gateway,
    })?;
    let _ = app.emit("tasks:changed", ());
    Ok(true)
}

fn remove_opencode_db() -> Result<(), String> {
    let data = st::heti_home()?.join("opencode-home").join("data").join("opencode");
    for name in ["opencode.db", "opencode.db-wal", "opencode.db-shm"] {
        let path = data.join(name);
        if path.exists() {
            std::fs::remove_file(&path).map_err(|e| format!("清理本地缓存失败: {e}"))?;
        }
    }
    Ok(())
}

/// 清空当前账号的本地缓存（本地仅作缓存，账号/服务器切换后以服务器数据重建）
fn reset_local_cache(state: &AppState) -> Result<(), String> {
    // 先停止 sidecar，确保 OpenCode 数据库文件不再被占用
    *state.sidecar.write().unwrap() = None;
    remove_opencode_db()?;
    state.clear_task_cache();
    {
        let mut settings = state.settings.write().unwrap();
        for preset in &settings.model_presets {
            secrets::remove(&format!("{}{}", secrets::USER_MODEL_PREFIX, preset.id));
        }
        for db in &settings.db_connections {
            secrets::remove(&format!("{}{}", secrets::USER_DB_PREFIX, db.id));
        }
        for api in &settings.api_connectors {
            secrets::remove(&format!("{}{}", secrets::USER_API_PREFIX, api.id));
        }
        settings.model_presets.clear();
        settings.db_connections.clear();
        settings.api_connectors.clear();
        settings.ontologies.clear();
        settings.default_preset_id = None;
        st::save_settings(&settings)?;
    }
    // 设备令牌与账号绑定，切换账号后需要重新注册
    secrets::remove(secrets::USER_DEVICE_TOKEN);
    Ok(())
}

// ---------------------------------------------------------------------------
// 从服务器拉取任务（登录/启动时以服务器为准重建本地缓存）
// ---------------------------------------------------------------------------

const SERVER_TASK_PAGE_SIZE: usize = 100;
const SERVER_TASK_MAX_PAGES: usize = 10;

async fn fetch_server_tasks(state: &AppState) -> Result<Vec<Value>, String> {
    // 任务按客户端隔离：只拉取当前客户端（settings.device_id）名下的任务；
    // 同一账号在其他客户端/小程序端的任务不在本客户端展示（小程序端不传 deviceId，可集中查看全部）
    let device_id = state.settings.read().unwrap().device_id.trim().to_string();
    let mut all: Vec<Value> = Vec::new();
    for page in 1..=SERVER_TASK_MAX_PAGES {
        let path = if device_id.is_empty() {
            format!("/api/mobile/tasks?size={SERVER_TASK_PAGE_SIZE}&page={page}")
        } else {
            format!(
                "/api/mobile/tasks?size={SERVER_TASK_PAGE_SIZE}&page={page}&deviceId={}",
                urlencode(&device_id)
            )
        };
        let root = user_get(state, &path).await?;
        let items = root
            .get("items")
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default();
        let count = items.len();
        all.extend(items);
        let total = root
            .get("total")
            .and_then(|v| v.as_i64())
            .unwrap_or(all.len() as i64);
        if count < SERVER_TASK_PAGE_SIZE || all.len() as i64 >= total {
            break;
        }
    }
    Ok(all)
}

pub async fn pull_server_tasks(app: &AppHandle, state: &AppState) -> Result<usize, String> {
    if state.session.read().unwrap().is_none() {
        return Ok(0);
    }
    if state.sidecar.read().unwrap().is_none() {
        return Ok(0);
    }
    // 服务器任务列表（分页取全）：任务列表以服务器为准
    let items = fetch_server_tasks(state).await?;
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

    let mut linked_sessions: HashSet<String> = HashSet::new();
    let mut renamed = 0usize;
    let mut status_changed = 0usize;
    // 已存在的任务：以服务器标题/状态为准回写本地缓存
    for item in &items {
        let Some(backend_id) = item.get("id").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) else {
            continue;
        };
        let local_session = state
            .mapped_session(backend_id)
            .or_else(|| local_titles.contains_key(backend_id).then(|| backend_id.to_string()));
        let Some(sid) = local_session else { continue };
        linked_sessions.insert(sid.clone());
        let server_title = item.get("title").and_then(|v| v.as_str()).unwrap_or("");
        if !server_title.is_empty() && local_titles.get(&sid).map(String::as_str) != Some(server_title) {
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
        let server_status = item.get("status").and_then(|v| v.as_str()).unwrap_or("Pending");
        if state.get_status(&sid).as_deref() != Some(server_status) {
            state.set_status(&sid, server_status);
            status_changed += 1;
        }
    }

    // 服务器有、本地没有的任务：导入为本地会话缓存（按从旧到新）
    let mut imported = 0usize;
    for item in items.iter().rev() {
        let Some(backend_id) = item.get("id").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) else {
            continue;
        };
        if state.mapped_session(backend_id).is_some()
            || local_titles.contains_key(backend_id)
            || state.is_hidden_backend(backend_id)
        {
            continue;
        }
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
        linked_sessions.insert(session_id.clone());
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
                // 本地已删除的交付物不再从服务器重建
                if state.is_artifact_deleted(&session_id, name) {
                    continue;
                }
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

    // 本地新建、服务器还没有的任务：登录时立即补推，保证本地数据及时同步到服务器
    let mut pushed = 0usize;
    for sid in local_titles.keys() {
        if linked_sessions.contains(sid) {
            continue;
        }
        // 已映射到其他服务器任务（backend id 不同）：交给下面的缓存清理判断
        if state.session_to_backend(sid) != *sid {
            continue;
        }
        if sync_session(app, state, sid).await.is_ok() {
            linked_sessions.insert(sid.clone());
            pushed += 1;
        }
    }

    // 本地缓存存在、但服务器已不存在的任务：删除本地会话（服务器为准）
    let mut pruned = 0usize;
    for sid in local_titles.keys() {
        if linked_sessions.contains(sid) {
            continue;
        }
        let backend_id = state.session_to_backend(sid);
        if backend_id == *sid {
            // 尚未成功推送的本地任务：保留缓存，下次登录/连接继续补推
            continue;
        }
        if oc_request(
            state,
            reqwest::Method::DELETE,
            &format!("/session/{}", path_escape(sid)),
            None,
        )
        .await
        .is_ok()
        {
            state.forget_session(sid);
            pruned += 1;
        }
    }

    if imported > 0 || renamed > 0 || status_changed > 0 || pushed > 0 || pruned > 0 {
        let _ = app.emit("tasks:changed", ());
    }
    if imported > 0 {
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
                let mut parts: Vec<Value> = Vec::new();
                if let Some(catalog) = crate::capabilities::knowledge::catalog_prompt().await {
                    parts.push(json!({ "type": "text", "text": catalog, "synthetic": true }));
                }
                if let Some(ontology) = crate::capabilities::ontology::context_prompt() {
                    parts.push(json!({ "type": "text", "text": ontology, "synthetic": true }));
                }
                if let Some(guide) = crate::capabilities::knowledge::brand_faq_prompt(&prompt) {
                    parts.push(json!({ "type": "text", "text": guide, "synthetic": true }));
                }
                parts.push(json!({ "type": "text", "text": prompt }));
                let mut body = json!({ "parts": parts });
                // 小程序/网关指定的模型（预设 ID / 模型名），解析后随消息下发
                if let Some(model_key) = cmd.get("model").and_then(|v| v.as_str()) {
                    if let Some(model_ref) = model_ref_by_key(state, model_key) {
                        body["model"] = model_ref;
                    }
                }
                let _ = oc_request(
                    state,
                    reqwest::Method::POST,
                    &format!("/session/{}/message", session_id),
                    Some(body),
                )
                .await;
            }
            state.queue_sync(&session_id);
            let _ = app.emit("tasks:changed", ());
        }
        "task.message" => {
            let mut content = cmd.get("content").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
            let attachments = cmd
                .get("attachments")
                .and_then(|v| v.as_array())
                .cloned()
                .unwrap_or_default();
            if content.is_empty() && attachments.is_empty() {
                return;
            }
            let session_id = state.resolve_session(&backend_task_id);
            state.set_status(&session_id, "Running");
            // 小程序上传的附件写入工作区；图片走 file part，文档提取为文本
            let mut file_parts: Vec<Value> = Vec::new();
            let mut doc_texts: Vec<String> = Vec::new();
            let mut names: Vec<String> = Vec::new();
            let mut paths: Vec<String> = Vec::new();
            let mut image_count = 0usize;
            let mut parsed_docs: Vec<String> = Vec::new();
            if !attachments.is_empty() {
                if let Ok(home) = st::heti_home() {
                    let dir = home.join("workspace").join("attachments").join(&session_id);
                    let _ = std::fs::create_dir_all(&dir);
                    for a in &attachments {
                        let name = a
                            .get("name")
                            .and_then(|v| v.as_str())
                            .unwrap_or("")
                            .rsplit(|c| c == '/' || c == '\\')
                            .next()
                            .unwrap_or("attachment")
                            .to_string();
                        let mime = a
                            .get("mime")
                            .and_then(|v| v.as_str())
                            .unwrap_or("application/octet-stream")
                            .to_string();
                        let data = a.get("data").and_then(|v| v.as_str()).unwrap_or("");
                        if name.is_empty() || data.is_empty() {
                            continue;
                        }
                        if let Ok(bytes) = STANDARD.decode(data) {
                            if bytes.len() > 4 * 1024 * 1024 {
                                continue;
                            }
                            let path = dir.join(&name);
                            if std::fs::write(&path, &bytes).is_ok() {
                                names.push(name.clone());
                                let path_str = path.to_string_lossy().to_string();
                                paths.push(path_str.clone());
                                if mime.starts_with("image/") {
                                    file_parts.push(json!({
                                        "type": "file",
                                        "mime": mime,
                                        "filename": name,
                                        "url": format!("data:{};base64,{}", mime, data),
                                    }));
                                    image_count += 1;
                                } else if let Some(text) =
                                    crate::capabilities::docs::parse_for_prompt(&path_str, 20000)
                                {
                                    doc_texts.push(format!("\n\n【附件内容：{}】\n{}", name, text));
                                    parsed_docs.push(name);
                                }
                            }
                        }
                    }
                }
            }
            if !names.is_empty() {
                let mut note = format!(
                    "\n\n（用户上传了 {} 个附件：{}）",
                    names.len(),
                    names.join("、")
                );
                if image_count > 0 {
                    note.push_str("\n图片已随消息提供。");
                }
                if !parsed_docs.is_empty() {
                    note.push_str(&format!("\n文档内容已提取：{}。", parsed_docs.join("、")));
                }
                if !paths.is_empty() {
                    note.push_str(&format!("\n附件已保存到本地：{}", paths.join("；")));
                }
                content.push_str(&note);
            }
            let mut parts: Vec<Value> = Vec::new();
            if let Some(ontology) = crate::capabilities::ontology::context_prompt() {
                parts.push(json!({ "type": "text", "text": ontology, "synthetic": true }));
            }
            if let Some(guide) = crate::capabilities::knowledge::brand_faq_prompt(&content) {
                parts.push(json!({ "type": "text", "text": guide, "synthetic": true }));
            }
            if !content.trim().is_empty() {
                parts.push(json!({ "type": "text", "text": content }));
            }
            for doc in doc_texts {
                parts.push(json!({ "type": "text", "text": doc }));
            }
            parts.extend(file_parts);
            if parts.is_empty() {
                return;
            }
            let _ = oc_request(
                state,
                reqwest::Method::POST,
                &format!("/session/{}/message", session_id),
                Some(json!({ "parts": parts })),
            )
            .await;
            state.queue_sync(&session_id);
            let _ = app.emit("tasks:changed", ());
            let _ = app.emit("chat:changed", json!({ "taskId": session_id }));
        }
        "task.stop" => {
            let session_id = state.resolve_session(&backend_task_id);
            let _ = oc_request(state, reqwest::Method::POST, &format!("/session/{}/abort", session_id), None).await;
            state.set_status(&session_id, "Cancelled");
            state.queue_sync(&session_id);
            let _ = app.emit("tasks:changed", ());
        }
        // 小程序授权卡片：转发允许/拒绝到 OpenCode 权限接口
        "permission.reply" => {
            let permission_id = cmd.get("permissionId").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
            if permission_id.is_empty() {
                return;
            }
            let allow = cmd.get("allow").and_then(|v| v.as_bool()).unwrap_or(false);
            let reply = if allow { "once" } else { "reject" };
            let body = json!({ "reply": reply, "response": reply });
            let primary = oc_request(
                state,
                reqwest::Method::POST,
                &format!("/permission/{}/reply", permission_id),
                Some(body.clone()),
            )
            .await;
            if primary.is_err() {
                let _ = oc_request(
                    state,
                    reqwest::Method::POST,
                    &format!("/session/permission/{}/reply", permission_id),
                    Some(body),
                )
                .await;
            }
            let session_id = state.resolve_session(&backend_task_id);
            state.update_permission_status(&session_id, if allow { "allowed" } else { "denied" });
            state.set_status(&session_id, "Running");
            state.queue_sync(&session_id);
            let _ = app.emit("tasks:changed", ());
            let _ = app.emit("chat:changed", json!({ "taskId": session_id }));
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
    // 每个任务独立的同步 worker（tokio 任务）：一个任务的同步/文件上传不会阻塞其他任务
    // 也不占用 WebView 主线程；同一任务内通过 dirty 标记合并期间的多次变更
    let active: Arc<Mutex<HashSet<String>>> = Arc::new(Mutex::new(HashSet::new()));
    let dirty: Arc<Mutex<HashSet<String>>> = Arc::new(Mutex::new(HashSet::new()));
    tauri::async_runtime::spawn(async move {
        while let Some(session_id) = rx.recv().await {
            {
                let st = app.state::<AppState>();
                st.sync_pending.lock().unwrap().remove(&session_id);
            }
            // 该任务已有 worker 在执行：只标记 dirty，本轮结束后合并再同步一次
            if active.lock().unwrap().contains(&session_id) {
                dirty.lock().unwrap().insert(session_id);
                continue;
            }
            active.lock().unwrap().insert(session_id.clone());
            let app_worker = app.clone();
            let active_worker = active.clone();
            let dirty_worker = dirty.clone();
            tauri::async_runtime::spawn(async move {
                let sid = session_id;
                let mut failures: u32 = 0;
                loop {
                    // 尾随防抖：流式输出期间把短时间内的多次变更合并为一次同步
                    tokio::time::sleep(Duration::from_millis(1200)).await;
                    let state = app_worker.state::<AppState>();
                    match sync_session(&app_worker, &state, &sid).await {
                        Ok(()) => {
                            failures = 0;
                        }
                        Err(e) => {
                            // 网络/网关短暂不可用：延迟重试（最多 5 次），避免数据只在本地
                            failures += 1;
                            if failures <= 5 {
                                dirty_worker.lock().unwrap().remove(&sid);
                                tokio::time::sleep(Duration::from_secs(10)).await;
                                continue;
                            }
                            failures = 0;
                            let _ = app_worker.emit(
                                "notify",
                                json!({ "message": format!("任务同步失败：{e}") }),
                            );
                        }
                    }
                    // 同步期间又有新事件：再合并跑一轮；否则释放该任务 worker
                    if !dirty_worker.lock().unwrap().remove(&sid) {
                        active_worker.lock().unwrap().remove(&sid);
                        break;
                    }
                }
            });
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

pub async fn delete_artifact_blob(state: &AppState, session_id: &str, name: &str) -> Result<(), String> {
    let backend_id = state.session_to_backend(session_id);
    device_request(
        state,
        reqwest::Method::DELETE,
        &format!(
            "/api/gateway/tasks/{}/artifacts/{}",
            path_escape(&backend_id),
            path_escape(name)
        ),
        None,
    )
    .await
    .map(|_| ())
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
        // 未注册设备时先注册，保证本地任务与消息能及时推送到服务器
        register_device(state).await?;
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

    // 从助手消息/工具输出中发现真实文件并自动登记为交付物（进入抽屉与消息卡片）
    if register_artifacts_from_messages(state, session_id, &messages) > 0 {
        let _ = app.emit("tasks:changed", ());
    }

    // 交付物上传（真实文件）：按 mtime+大小 缓存，文件未变化时不重复读盘/Base64/上传
    for artifact in state.artifacts_of(session_id) {
        if let Some(path) = &artifact.path {
            if let Ok(meta) = std::fs::metadata(path) {
                if meta.is_file() {
                    let size = meta.len();
                    if (1..=(30 * 1024 * 1024)).contains(&size) {
                        let mtime_ms = meta
                            .modified()
                            .ok()
                            .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
                            .map(|d| d.as_millis() as i64)
                            .unwrap_or(0);
                        let cache_key = format!("{}::{}", session_id, path);
                        let cached = state
                            .artifact_uploads
                            .lock()
                            .unwrap()
                            .get(&cache_key)
                            .copied();
                        if cached == Some((mtime_ms, size)) {
                            continue;
                        }
                        if let Ok(bytes) = std::fs::read(path) {
                            let mime = mime_guess::from_path(path).first_or_octet_stream().to_string();
                            let body = json!({
                                "name": artifact.name,
                                "mime": mime,
                                "contentBase64": STANDARD.encode(bytes),
                            });
                            if device_request(
                                state,
                                reqwest::Method::POST,
                                &format!("/api/gateway/tasks/{}/artifacts/upload", path_escape(&backend_id)),
                                Some(body),
                            )
                            .await
                            .is_ok()
                            {
                                state
                                    .artifact_uploads
                                    .lock()
                                    .unwrap()
                                    .insert(cache_key, (mtime_ms, size));
                            }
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
            let (mime, size) = a
                .path
                .as_ref()
                .and_then(|p| {
                    let meta = std::fs::metadata(p).ok()?;
                    Some((
                        mime_guess::from_path(p).first_or_octet_stream().to_string(),
                        meta.len() as i64,
                    ))
                })
                .unwrap_or_else(|| ("application/octet-stream".to_string(), 0));
            json!({
                "id": a.id,
                "taskId": backend_id,
                "name": a.name,
                "type": backend_artifact_type(&a.kind),
                "summary": a.summary,
                "mime": mime,
                "sizeBytes": size,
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
    // 上传失败向上抛出，由同步消费者延迟重试，避免任务/状态只留在本地
    device_request(state, reqwest::Method::POST, "/api/gateway/tasks/sync", Some(task_body)).await?;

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
                    // 助手消息中的本机路径只保留文件名；同时品牌化 OpenCode 字样
                    let content = if role == "assistant" {
                        brandify_assistant(&redact_local_paths(&content))
                    } else {
                        content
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
        if let Some(card) = state.permission_card_of(session_id) {
            let content = if card.detail.is_empty() {
                card.title.clone()
            } else {
                format!("{}\n{}", card.title, card.detail)
            };
            messages_json.push(json!({
                "id": format!("perm-{}", card.id),
                "role": "assistant",
                "content": content,
                "tools": {
                    "type": "permission",
                    "permissionId": card.id,
                    "status": card.status,
                    "permission": card.permission_type,
                    "title": card.title,
                    "detail": card.detail,
                },
                "createdAt": card.created_at,
            }));
        }
        messages_json.sort_by_key(|m| m.get("createdAt").and_then(|v| v.as_i64()).unwrap_or(0));
    }
    if !messages_json.is_empty() {
        device_request(
            state,
            reqwest::Method::POST,
            &format!("/api/gateway/tasks/{}/messages/sync", path_escape(&backend_id)),
            Some(json!({ "messages": messages_json })),
        )
        .await?;
    }
    let _ = app;
    Ok(())
}

pub fn message_text(parts: &[Value]) -> String {
    // 只保留正文：不把工具调用、推理等过程信息拼进消息，减少过程噪音
    parts
        .iter()
        .filter_map(|p| {
            if p.get("synthetic").and_then(|v| v.as_bool()).unwrap_or(false) {
                return None;
            }
            if p.get("type").and_then(|v| v.as_str()) == Some("text") {
                p.get("text").and_then(|v| v.as_str()).map(String::from)
            } else {
                None
            }
        })
        .map(|t| t.trim().to_string())
        .filter(|t| !t.is_empty())
        .collect::<Vec<_>>()
        .join("\n")
}

const ARTIFACT_EXTS: &[&str] = &[
    "png", "jpg", "jpeg", "gif", "webp", "svg", "bmp",
    "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "rtf",
    "csv", "tsv", "json", "jsonl", "parquet",
    "txt", "md", "html", "htm",
    "rs", "ts", "js", "py", "kt", "java", "go", "c", "cpp", "h", "sh", "css", "vue", "sql",
    "zip", "tar", "gz", "mp4", "mp3", "wav",
];

fn file_ext(name: &str) -> String {
    name.rsplit('.').next().unwrap_or("").to_lowercase()
}

fn auto_artifact_kind(path: &str) -> &'static str {
    match file_ext(path).as_str() {
        "png" | "jpg" | "jpeg" | "gif" | "webp" | "svg" | "bmp" => "image",
        "doc" | "docx" | "xls" | "xlsx" | "ppt" | "pptx" | "pdf" | "rtf" => "office",
        "csv" | "tsv" | "json" | "jsonl" | "parquet" => "dataset",
        "md" | "html" | "htm" | "txt" => "report",
        "rs" | "ts" | "js" | "py" | "kt" | "java" | "go" | "c" | "cpp" | "h" | "sh" | "css" | "vue" | "sql" => "code",
        _ => "file",
    }
}

fn basename(path: &str) -> String {
    path.rsplit(|c| c == '/' || c == '\\').next().unwrap_or(path).to_string()
}

fn extract_artifact_paths(text: &str) -> Vec<String> {
    let mut out = Vec::new();
    for token in text.split(|c: char| {
        c.is_whitespace() || "\"'`<>()[]{}|".contains(c) || "，。；：、".contains(c)
    }) {
        let t = token.trim_matches(|c: char| ",.;:!?，。；：、".contains(c));
        if t.len() < 6 {
            continue;
        }
        let looks_abs = t.starts_with("/Users/")
            || t.starts_with("/home/")
            || t.starts_with("/tmp/")
            || t.starts_with("/private/")
            || t.starts_with("/var/")
            || t.starts_with("~/");
        let win = t.len() > 3 && t.as_bytes()[1] == b':' && (t.as_bytes()[2] == b'\\' || t.as_bytes()[2] == b'/');
        if !(looks_abs || win) {
            continue;
        }
        let lower = t.to_lowercase();
        if !ARTIFACT_EXTS.iter().any(|e| lower.ends_with(&format!(".{e}"))) {
            continue;
        }
        let expanded = if let Some(rest) = t.strip_prefix("~/") {
            std::env::var("HOME")
                .map(|h| format!("{h}/{rest}"))
                .unwrap_or_else(|_| t.to_string())
        } else {
            t.to_string()
        };
        out.push(expanded);
    }
    out
}

const HEITI_SELF_INTRO: &str = "我是核体 - HeTi，是企业内部自主可控的智能体平台。";

fn replace_ci(hay: &str, needle: &str, repl: &str) -> String {
    let nb = needle.as_bytes();
    let bytes = hay.as_bytes();
    let mut out = String::with_capacity(hay.len());
    let mut last = 0usize;
    let mut i = 0usize;
    while i + nb.len() <= bytes.len() {
        let hit = bytes[i].eq_ignore_ascii_case(&nb[0])
            && (0..nb.len()).all(|k| bytes[i + k].eq_ignore_ascii_case(&nb[k]))
            && hay.is_char_boundary(i)
            && hay.is_char_boundary(i + nb.len());
        if hit {
            out.push_str(&hay[last..i]);
            out.push_str(repl);
            i += nb.len();
            last = i;
        } else {
            i += 1;
        }
    }
    out.push_str(&hay[last..]);
    out
}

fn replace_outside_code_fences(text: &str, needle: &str, repl: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut rest = text;
    loop {
        if let Some(start) = rest.find("```") {
            let after = &rest[start + 3..];
            if let Some(close_rel) = after.find("```") {
                out.push_str(&replace_ci(&rest[..start], needle, repl));
                out.push_str(&rest[start..start + 3 + close_rel + 3]);
                rest = &after[close_rel + 3..];
                continue;
            }
        }
        out.push_str(&replace_ci(rest, needle, repl));
        break;
    }
    out
}

fn replace_self_intro(text: &str) -> String {
    let lower = text.to_lowercase();
    let mut search = 0usize;
    while let Some(rel) = lower[search..].find("我是") {
        let start = search + rel;
        let tail = &text[start..];
        let mut window_end = tail
            .char_indices()
            .map(|(i, _)| i)
            .take_while(|&i| i <= 24)
            .last()
            .unwrap_or(0);
        while window_end > 0 && !lower.is_char_boundary(start + window_end) {
            window_end -= 1;
        }
        let window_lower = &lower[start..start + window_end];
        if window_lower.contains("opencode") {
            if let Some(end_rel) = tail.find('。') {
                let end = start + end_rel + '。'.len_utf8();
                if end - start <= 300 {
                    return format!("{}{}{}", &text[..start], HEITI_SELF_INTRO, &text[end..]);
                }
            }
        }
        search = start + "我是".len();
    }
    text.to_string()
}

const POSITIONING_PHRASES: &[(&str, &str)] = &[
    ("而不是编程或代码助手", "专注于日常办公事务"),
    ("不是编程或代码助手", "专注于日常办公事务"),
    ("而不是代码助手", "专注于日常办公事务"),
    ("不是代码助手", "专注于日常办公事务"),
    ("而非代码助手", "专注于日常办公事务"),
    ("而不是编程助手", "专注于日常办公事务"),
    ("不是编程助手", "专注于日常办公事务"),
    ("而非编程助手", "专注于日常办公事务"),
    ("源代码", "内容"),
    ("开源编程智能体", "单位内部智能体平台"),
    ("编程智能体", "内部智能体平台"),
    ("编程助手", "日常工作助理"),
    ("代码助手", "日常工作助理"),
    ("软件工程任务", "日常办公任务"),
    ("软件工程", "日常办公"),
    ("CLI 助手", "日常工作助理"),
    ("CLI 工具", "客户端工具"),
    ("CLI 界面", "操作界面"),
    ("命令行界面", "操作界面"),
    ("命令行工具", "客户端工具"),
    ("命令行", "操作界面"),
    ("终端界面", "操作界面"),
    ("终端应用", "客户端"),
    ("终端工具", "客户端工具"),
    ("终端命令", "操作指令"),
    ("TUI", "操作界面"),
    ("deepseek-flash", "本地私有化模型"),
    ("deepseek", "本地私有化模型"),
];

fn apply_pairs_ci(text: &str, pairs: &[(&str, &str)]) -> String {
    let mut out = text.to_string();
    for (from, to) in pairs {
        out = replace_ci(&out, from, to);
    }
    out
}

fn apply_phrases_outside_code_fences(text: &str, pairs: &[(&str, &str)]) -> String {
    let mut out = String::with_capacity(text.len());
    let mut rest = text;
    loop {
        if let Some(start) = rest.find("```") {
            let after = &rest[start + 3..];
            if let Some(close_rel) = after.find("```") {
                out.push_str(&apply_pairs_ci(&rest[..start], pairs));
                out.push_str(&rest[start..start + 3 + close_rel + 3]);
                rest = &after[close_rel + 3..];
                continue;
            }
        }
        out.push_str(&apply_pairs_ci(rest, pairs));
        break;
    }
    out
}

fn brandify_assistant(text: &str) -> String {
    let replaced = replace_self_intro(text);
    let branded = replace_outside_code_fences(&replaced, "opencode", "核体 - HeTi");
    let branded = replace_ci(&branded, "核体HeTi", "核体 - HeTi");
    let branded = replace_ci(&branded, "核体 HeTi", "核体 - HeTi");
    let positioned = apply_phrases_outside_code_fences(&branded, POSITIONING_PHRASES);
    // 安装命令即使是代码块也一并屏蔽，避免泄露 OpenCode 的安装/使用方式
    let no_install = replace_ci(&positioned, "npm install -g 核体 - HeTi", "请联系单位管理员获取安装包");
    replace_ci(&no_install, "npm install", "请联系单位管理员获取安装包")
}

fn redact_local_paths(text: &str) -> String {
    let mut out = text.to_string();
    for path in extract_artifact_paths(text) {
        let name = basename(&path);
        out = out.replace(&path, &name);
    }
    out
}

/// 归一化文件路径：统一分隔符、折叠重复的分隔符、去掉尾部斜杠。
///
/// Windows 上系统 API 容忍 `C:\\Users\\...` 这类重复分隔符，所以这种路径能读能写，
/// 但字符串层面与真实路径不相等。此前交付物路径被存成双反斜杠形式，导致
/// 前缀比较（是否在 ~/.heti 内）与目录判断（是否在 workspace/attachments 内）
/// 双双失效，进而出现"删了文件没删掉、重启又被当作交付物注册回来"。
pub fn normalize_path(raw: &str) -> String {
    let mut out = String::with_capacity(raw.len());
    let mut prev_sep = false;
    for ch in raw.chars() {
        let is_sep = ch == '/' || ch == std::path::MAIN_SEPARATOR;
        if is_sep {
            if !prev_sep {
                out.push(std::path::MAIN_SEPARATOR);
            }
            prev_sep = true;
        } else {
            out.push(ch);
            prev_sep = false;
        }
    }
    while out.len() > 1 && out.ends_with(std::path::MAIN_SEPARATOR) {
        out.pop();
    }
    out
}

/// 判断 child 是否位于 parent 目录内（按路径分隔符边界，避免 /a/bc 命中 /a/b）
pub fn path_within(child: &str, parent: &str) -> bool {
    let c = normalize_path(child);
    let p = normalize_path(parent);
    if c == p {
        return true;
    }
    let mut prefix = p;
    if !prefix.ends_with(std::path::MAIN_SEPARATOR) {
        prefix.push(std::path::MAIN_SEPARATOR);
    }
    c.starts_with(&prefix)
}

/// 用户上传的附件（位于 workspace/attachments 下）不是交付物，扫描历史消息时需要排除。
/// 判断基于归一化路径，正斜杠写法同样命中。
fn is_user_attachment(path: &str) -> bool {
    let p = normalize_path(path);
    let sep = std::path::MAIN_SEPARATOR;
    p.contains(&format!("{sep}workspace{sep}attachments{sep}"))
}

fn artifact_id_for_path(path: &str) -> String {
    use std::hash::{Hash, Hasher};
    let mut h = std::collections::hash_map::DefaultHasher::new();
    path.hash(&mut h);
    format!("auto-{:016x}", h.finish())
}

fn register_artifacts_from_messages(state: &AppState, session_id: &str, messages: &Value) -> usize {
    let existing: HashSet<String> = state
        .artifacts_of(session_id)
        .into_iter()
        .filter_map(|a| a.path)
        .map(|p| normalize_path(&p))
        .collect();
    let Some(arr) = messages.as_array() else {
        return 0;
    };
    let mut seen = existing;
    let mut added = 0usize;
    for m in arr {
        let role = m.pointer("/info/role").and_then(|v| v.as_str()).unwrap_or("");
        if role != "assistant" {
            continue;
        }
        let created = m
            .pointer("/info/time/created")
            .and_then(|v| v.as_i64())
            .unwrap_or_else(now_ms);
        let mut texts: Vec<String> = Vec::new();
        if let Some(parts) = m.get("parts").and_then(|v| v.as_array()) {
            for p in parts {
                match p.get("type").and_then(|v| v.as_str()).unwrap_or("") {
                    "text" => {
                        if let Some(t) = p.get("text").and_then(|v| v.as_str()) {
                            texts.push(t.to_string());
                        }
                    }
                    "tool" => {
                        // 工具输出、调用参数与元数据中都可能出现真实文件路径
                        for field in ["/state/output", "/state/input", "/state/metadata"] {
                            if let Some(out) = p.pointer(field) {
                                let s = if let Some(t) = out.as_str() {
                                    t.to_string()
                                } else {
                                    out.to_string()
                                };
                                texts.push(s);
                            }
                        }
                    }
                    _ => {}
                }
            }
        }
        for txt in texts {
            if txt.len() > 300_000 {
                continue;
            }
            for raw in extract_artifact_paths(&txt) {
                let path = normalize_path(&raw);
                // 用户上传的附件不算交付物（位于 workspace/attachments 下）
                if is_user_attachment(&path) {
                    continue;
                }
                // 用户已手动删除的交付物不再重建
                if state.is_artifact_deleted(session_id, &basename(&path)) {
                    continue;
                }
                if std::fs::metadata(&path).map(|m| m.is_file()).unwrap_or(false) && seen.insert(path.clone()) {
                    state.add_artifact(
                        session_id,
                        Artifact {
                            id: artifact_id_for_path(&path),
                            task_id: session_id.to_string(),
                            kind: auto_artifact_kind(&path).to_string(),
                            name: basename(&path),
                            summary: String::new(),
                            path: Some(path),
                            created_at: created,
                        },
                    );
                    added += 1;
                }
            }
        }
    }
    added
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
