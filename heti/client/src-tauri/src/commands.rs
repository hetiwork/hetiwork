// Tauri 命令层：全部经 #[tauri::command] 暴露给前端（网关/OpenCode/本地能力统一转发）
use crate::capabilities::{api_tools, db_tools};
use crate::gateway;
use crate::models::*;
use crate::opencode::{self, oc_request};
use crate::secrets;
use crate::state::AppState;
use crate::{capabilities, settings as st};
use chrono::Datelike;
use serde_json::{json, Value};
use tauri::{AppHandle, Emitter, State};

fn boot(app: &AppHandle, step: &str, ok: bool, message: &str) {
    let _ = app.emit(
        "boot:progress",
        BootProgress { step: step.to_string(), ok, message: message.to_string() },
    );
}

fn require_sidecar(state: &AppState) -> Result<(), String> {
    if state.sidecar.read().unwrap().is_none() {
        return Err("AI 引擎尚未启动，请稍候或重新登录".to_string());
    }
    Ok(())
}

// ---------------------------------------------------------------------------
// 设置
// ---------------------------------------------------------------------------

#[tauri::command]
pub fn get_settings(state: State<'_, AppState>) -> Settings {
    state.settings.read().unwrap().clone()
}

#[tauri::command]
pub fn set_theme(app: AppHandle, state: State<'_, AppState>, theme: String) -> Result<(), String> {
    {
        let mut settings = state.settings.write().unwrap();
        settings.theme = theme;
        st::save_settings(&settings)?;
    }
    let _ = app;
    Ok(())
}

#[tauri::command]
pub fn set_gateway_url(state: State<'_, AppState>, url: String) -> Result<(), String> {
    let mut settings = state.settings.write().unwrap();
    settings.gateway_url = url.trim_end_matches('/').to_string();
    st::save_settings(&settings)
}

#[tauri::command]
pub fn set_screenshot_shortcut(state: State<'_, AppState>, shortcut: String) -> Result<(), String> {
    let shortcut = shortcut.trim().to_string();
    if shortcut.len() > 80 {
        return Err("快捷键过长".to_string());
    }
    let mut settings = state.settings.write().unwrap();
    settings.screenshot_shortcut = shortcut;
    st::save_settings(&settings)
}

#[tauri::command]
pub fn set_default_preset(state: State<'_, AppState>, preset_id: String) -> Result<(), String> {
    let mut settings = state.settings.write().unwrap();
    settings.default_preset_id = Some(preset_id);
    st::save_settings(&settings)
}

// ---------------------------------------------------------------------------
// 会话与认证
// ---------------------------------------------------------------------------

#[tauri::command]
pub fn restore_session(state: State<'_, AppState>) -> Option<AuthSession> {
    let session = secrets::load_session();
    *state.session.write().unwrap() = session.clone();
    session
}

#[tauri::command]
pub async fn send_sms_code(state: State<'_, AppState>, phone: String, purpose: String) -> Result<SmsResult, String> {
    gateway::send_sms_code(&state, &phone, &purpose).await
}

fn preset_signature(state: &AppState) -> Vec<String> {
    state
        .settings
        .read()
        .unwrap()
        .model_presets
        .iter()
        .map(|p| format!("{}|{}|{}|{}|{}", p.id, p.provider_id, p.default_model, p.base_url, p.has_api_key))
        .collect()
}

/// 同步集成配置；模型预设变化时重建 OpenCode sidecar 配置并重启引擎。
/// 否则首次登录/切换账号后 sidecar 仍使用空 provider 配置，模型会因 provider 不存在而失败。
async fn sync_integrations_and_reload_sidecar(app: &AppHandle, state: &AppState) {
    let before = preset_signature(state);
    let _ = gateway::sync_integrations(app, state).await;
    if preset_signature(state) != before {
        let old_sidecar = { state.sidecar.write().unwrap().take() };
        if let Some(handle) = old_sidecar {
            drop(handle);
        }
        let _ = opencode::ensure_started(app, state).await;
    }
}

async fn after_login(app: &AppHandle, state: &AppState, session: AuthSession) -> Result<(), String> {
    *state.session.write().unwrap() = Some(session);
    // 账号/服务器变化：清空上一账号的本地缓存，之后以服务器数据为准重建
    gateway::ensure_account_scope(app, state).await?;
    // 同步集成配置（模型 / 数据库 / API），失败不阻断登录
    sync_integrations_and_reload_sidecar(app, state).await;
    Ok(())
}

#[tauri::command]
pub async fn login_with_code(app: AppHandle, state: State<'_, AppState>, phone: String, code: String) -> Result<AuthSession, String> {
    let session = gateway::login_with_code(&state, &phone, &code).await?;
    after_login(&app, &state, session.clone()).await?;
    Ok(session)
}

#[tauri::command]
pub async fn login_with_password(app: AppHandle, state: State<'_, AppState>, phone: String, password: String) -> Result<AuthSession, String> {
    let session = gateway::login_with_password(&state, &phone, &password).await?;
    after_login(&app, &state, session.clone()).await?;
    Ok(session)
}

#[tauri::command]
pub async fn get_auth_config(state: State<'_, AppState>) -> Result<AuthConfig, String> {
    gateway::auth_config(&state).await
}

#[tauri::command]
pub async fn wechat_qr_start(state: State<'_, AppState>) -> Result<WeChatQrStart, String> {
    gateway::wechat_qr_start(&state).await
}

#[tauri::command]
pub async fn wechat_qr_poll(
    app: AppHandle,
    state: State<'_, AppState>,
    qr_state: String,
) -> Result<WeChatQrPoll, String> {
    let poll = gateway::wechat_qr_poll(&state, &qr_state).await?;
    if let Some(session) = poll.session.clone() {
        after_login(&app, &state, session).await?;
    }
    Ok(poll)
}

#[tauri::command]
pub async fn wechat_qr_bind(
    app: AppHandle,
    state: State<'_, AppState>,
    qr_state: String,
    bind_ticket: String,
    phone: String,
    code: String,
) -> Result<AuthSession, String> {
    let session = gateway::wechat_qr_bind(&state, &qr_state, &bind_ticket, &phone, &code).await?;
    after_login(&app, &state, session.clone()).await?;
    Ok(session)
}

#[tauri::command]
pub async fn reset_password(state: State<'_, AppState>, phone: String, code: String, new_password: String) -> Result<(), String> {
    gateway::reset_password(&state, &phone, &code, &new_password).await
}

#[tauri::command]
pub async fn change_password(state: State<'_, AppState>, old_password: String, new_password: String) -> Result<(), String> {
    gateway::change_password(&state, &old_password, &new_password).await
}

#[tauri::command]
pub fn logout(app: AppHandle, state: State<'_, AppState>) -> Result<(), String> {
    secrets::clear_session();
    *state.session.write().unwrap() = None;
    *state.sidecar.write().unwrap() = None;
    let _ = app.emit("gateway:status", json!({ "online": false }));
    Ok(())
}

/// 重新加载登录：等价于重新登录一次。
/// 管理后台修改用户资料（姓名等）、模型配置、数据库配置后，点此按钮即可让客户端重新拉取最新数据。
#[tauri::command]
pub async fn refresh_login(app: AppHandle, state: State<'_, AppState>) -> Result<AuthSession, String> {
    let current = state
        .session
        .read()
        .unwrap()
        .clone()
        .ok_or_else(|| "尚未登录".to_string())?;
    // 1. 重新校验登录态并拉取最新用户资料（昵称可能在管理后台被修改）
    let me = gateway::user_get(&state, "/api/mobile/auth/me").await.map_err(|e| {
        if e.contains("401") {
            "登录状态已失效，请重新登录".to_string()
        } else {
            e
        }
    })?;
    let field = |key: &str| -> Option<String> {
        me.get(key)
            .and_then(|v| v.as_str())
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
    };
    let mut session = current;
    if let Some(id) = field("id") {
        session.user.id = id;
    }
    if let Some(phone) = field("phone") {
        session.user.phone = phone;
    }
    if let Some(nickname) = field("nickname") {
        session.user.nickname = nickname;
    }
    // 2. 最新会话写回内存与本地凭据
    secrets::save_session(&session)?;
    *state.session.write().unwrap() = Some(session.clone());
    // 3. 重新同步集成配置（模型 / 数据库 / API），模型预设变化时重启本地 AI 引擎
    sync_integrations_and_reload_sidecar(&app, &state).await;
    // 4. 重新拉取本客户端任务与历史消息
    let _ = gateway::pull_server_tasks(&app, &state).await;
    let _ = app.emit("tasks:changed", ());
    Ok(session)
}

// ---------------------------------------------------------------------------
// 启动连接（boot 流程）
// ---------------------------------------------------------------------------

#[tauri::command]
pub async fn connect_all(app: AppHandle, state: State<'_, AppState>) -> Result<(), String> {
    if state.session.read().unwrap().is_none() {
        return Err("尚未登录".to_string());
    }
    // 0. 校验本地缓存归属账号：账号或服务器变化时清空缓存
    gateway::ensure_account_scope(&app, &state).await?;
    // 1. 本地能力 MCP 服务
    boot(&app, "capabilities", true, "启动能力服务…");
    if let Err(e) = capabilities::ensure_started(&app).await {
        boot(&app, "capabilities", false, &e);
        return Err(e);
    }
    // 2. OpenCode sidecar
    boot(&app, "sidecar", true, "启动本地 AI 引擎…");
    if let Err(e) = opencode::ensure_started(&app, &state).await {
        boot(&app, "sidecar", false, &e);
        return Err(e);
    }
    boot(&app, "opencode", true, "OpenCode 已就绪");
    // 3. 同步服务器数据：集成配置（模型/API/数据库）+ 服务器已有任务与历史消息
    sync_integrations_and_reload_sidecar(&app, &state).await;
    boot(&app, "sync", true, "同步任务列表…");
    let _ = gateway::pull_server_tasks(&app, &state).await;
    // 4. SSE 事件循环 / 同步消费者 / 网关 WS
    opencode::spawn_event_loop(app.clone());
    gateway::spawn_sync_consumer(app.clone());
    gateway::spawn_ws_loop(app.clone());
    boot(&app, "done", true, "就绪");
    Ok(())
}

// ---------------------------------------------------------------------------
// 任务
// ---------------------------------------------------------------------------

fn session_to_task(state: &AppState, session: &Value) -> TaskMeta {
    let id = session.get("id").and_then(|v| v.as_str()).unwrap_or("").to_string();
    let status = state
        .get_status(&id)
        .unwrap_or_else(|| "Completed".to_string());
    let model = session
        .pointer("/model/modelID")
        .and_then(|v| v.as_str())
        .map(String::from);
    TaskMeta {
        id: id.clone(),
        title: session
            .get("title")
            .and_then(|v| v.as_str())
            .filter(|s| !s.is_empty())
            .unwrap_or("未命名任务")
            .to_string(),
        status,
        model,
        preset_id: None,
        created_at: session
            .pointer("/time/created")
            .and_then(|v| v.as_i64())
            .filter(|v| *v > 0)
            .unwrap_or_else(opencode::now_ms),
        updated_at: session
            .pointer("/time/updated")
            .and_then(|v| v.as_i64())
            .filter(|v| *v > 0)
            .unwrap_or_else(opencode::now_ms),
        artifacts: state.artifacts_of(&id),
        source: "local".to_string(),
    }
}

#[tauri::command]
pub async fn list_tasks(app: AppHandle, state: State<'_, AppState>) -> Result<Vec<TaskMeta>, String> {
    require_sidecar(&state)?;
    let value = oc_request(&state, reqwest::Method::GET, "/session", None).await?;
    let list = match value {
        Value::Array(arr) => arr,
        Value::Object(obj) => obj
            .get("sessions")
            .or_else(|| obj.get("data"))
            .or_else(|| obj.get("items"))
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default(),
        _ => Vec::new(),
    };
    let _ = app;
    Ok(list.iter().map(|s| session_to_task(&state, s)).collect())
}

#[tauri::command]
pub async fn create_task(
    app: AppHandle,
    state: State<'_, AppState>,
    title: String,
    prompt: String,
    preset_id: Option<String>,
    recurrence: Option<String>,
) -> Result<TaskMeta, String> {
    require_sidecar(&state)?;
    // 发送前校验模型密钥：缺失时明确提示，避免用占位符请求后会话“无任何返回”
    if !prompt.trim().is_empty() && recurrence.is_none() {
        if let Some(hint) = opencode::model_ready_hint(&state, preset_id.as_deref()) {
            return Err(hint);
        }
    }
    let body = json!({ "title": title });
    let session = oc_request(&state, reqwest::Method::POST, "/session", Some(body)).await?;
    let task = session_to_task(&state, &session);
    let has_prompt = !prompt.trim().is_empty();
    // 循环任务：不立即执行，保存规则等待设定时间点由定时器触发
    let recurring = recurrence
        .as_deref()
        .and_then(parse_recurrence);
    if let Some((rule_str, time)) = &recurring {
        state.set_status(&task.id, "Pending");
        let mut rules = st::load_recurrence();
        rules.retain(|r| r.session_id != task.id);
        rules.push(RecurrenceRule {
            session_id: task.id.clone(),
            title: title.clone(),
            prompt: prompt.clone(),
            preset_id: preset_id.clone(),
            rule: rule_str.clone(),
            last_run: String::new(),
            time: time.clone(),
        });
        st::save_recurrence(&rules);
    } else if has_prompt {
        state.set_status(&task.id, "Running");
        let model = opencode::model_ref_for(&state, preset_id.as_deref());
        let mut parts: Vec<serde_json::Value> = Vec::new();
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
        if let Some(m) = model {
            body["model"] = m;
        }
        // 异步提交首条 prompt：立即返回，避免任务正在执行时把界面卡在“发送中”
        opencode::submit_prompt(&state, &task.id, body).await?;
    }
    state.queue_sync(&task.id);
    let _ = app.emit("tasks:changed", ());
    let mut created = task.clone();
    if has_prompt && recurring.is_none() {
        created.status = "Running".to_string();
    }
    Ok(created)
}

#[tauri::command]
pub async fn send_message(
    state: State<'_, AppState>,
    task_id: String,
    mut text: String,
    preset_id: Option<String>,
    attachments: Option<Vec<AttachmentPayload>>,
) -> Result<(), String> {
    require_sidecar(&state)?;
    // 发送前校验模型密钥：缺失时明确提示，避免用占位符请求后会话“无任何返回”
    if let Some(hint) = opencode::model_ready_hint(&state, preset_id.as_deref()) {
        return Err(hint);
    }
    // 从服务器同步来的历史任务：续聊时把历史记录带入上下文（本地会话此前为空）
    let imported = state.imported_of(&task_id);
    if !imported.is_empty() {
        let local = oc_request(
            &state,
            reqwest::Method::GET,
            &format!("/session/{}/message", task_id),
            None,
        )
        .await
        .unwrap_or(Value::Null);
        let has_user = local
            .as_array()
            .map(|arr| {
                arr.iter().any(|m| {
                    m.pointer("/info/role").and_then(|v| v.as_str()) == Some("user")
                })
            })
            .unwrap_or(false);
        if !has_user {
            let mut ctx = String::from("【历史会话记录（已从服务器同步）】\n");
            let recent: Vec<_> = imported.iter().rev().take(12).collect();
            for m in recent.into_iter().rev() {
                let role = if m.role == "user" { "用户" } else { "助手" };
                let content: String = m.content.chars().take(1200).collect();
                ctx.push_str(&format!("{role}: {content}\n"));
            }
            ctx.push_str("\n【本次指令】\n");
            ctx.push_str(&text);
            text = ctx;
        }
    }
    let model = opencode::model_ref_for(&state, preset_id.as_deref());
    let mut parts: Vec<serde_json::Value> = Vec::new();
    if let Some(ontology) = crate::capabilities::ontology::context_prompt() {
        parts.push(json!({ "type": "text", "text": ontology, "synthetic": true }));
    }
    if let Some(guide) = crate::capabilities::knowledge::brand_faq_prompt(&text) {
        parts.push(json!({ "type": "text", "text": guide, "synthetic": true }));
    }
    parts.push(json!({ "type": "text", "text": text }));
    let mut names: Vec<String> = Vec::new();
    let mut paths: Vec<String> = Vec::new();
    let mut image_count = 0usize;
    let mut parsed_docs: Vec<String> = Vec::new();
    if let Some(list) = attachments.as_ref().filter(|l| !l.is_empty()) {
        for a in list {
            let data = a.data.trim();
            if data.is_empty() {
                continue;
            }
            let path = a.path.as_deref().filter(|s| !s.is_empty());
            names.push(a.name.clone());
            if let Some(p) = path {
                paths.push(p.to_string());
            }
            // 模型只原生支持图片 file part；文档先提取为文本，避免污染会话历史导致后续请求全部失败
            if a.mime.starts_with("image/") {
                let url = format!("data:{};base64,{}", a.mime, data);
                parts.push(json!({ "type": "file", "mime": a.mime, "filename": a.name, "url": url }));
                image_count += 1;
            } else if let Some(p) = path {
                if let Some(text) = crate::capabilities::docs::parse_for_prompt(p, 20000) {
                    parts.push(json!({
                        "type": "text",
                        "text": format!("\n\n【附件内容：{}】\n{}", a.name, text)
                    }));
                    parsed_docs.push(a.name.clone());
                }
            }
        }
    }
    if !names.is_empty() {
        let mut note = format!(
            "\n\n（用户随本条消息上传了 {} 个附件：{}）",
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
        let text_index = parts
            .iter()
            .position(|p| {
                p.get("type").and_then(|v| v.as_str()) == Some("text")
                    && !p.get("synthetic").and_then(|v| v.as_bool()).unwrap_or(false)
            })
            .unwrap_or(0);
        if let Some(existing) = parts[text_index].get("text").and_then(|v| v.as_str()) {
            parts[text_index] = json!({ "type": "text", "text": format!("{}{}", existing, note) });
        }
    }
    let mut body = json!({ "parts": parts });
    if let Some(m) = model {
        body["model"] = m;
    }
    // 异步提交（/prompt_async）：立即返回，仅表示已受理；模型输出由事件流回传
    opencode::submit_prompt(&state, &task_id, body).await?;
    state.set_status(&task_id, "Running");
    state.queue_sync(&task_id);
    Ok(())
}

#[tauri::command]
pub async fn stop_task(
    app: AppHandle,
    state: State<'_, AppState>,
    task_id: String,
) -> Result<(), String> {
    require_sidecar(&state)?;
    oc_request(&state, reqwest::Method::POST, &format!("/session/{}/abort", task_id), None)
        .await
        .map_err(|e| format!("停止失败：{e}"))?;
    state.set_status(&task_id, "Cancelled");
    state.queue_sync(&task_id);
    let _ = app.emit("tasks:changed", ());
    let _ = app.emit("chat:changed", json!({ "taskId": task_id }));
    Ok(())
}

#[tauri::command]
pub async fn rename_task(state: State<'_, AppState>, task_id: String, title: String) -> Result<(), String> {
    require_sidecar(&state)?;
    oc_request(
        &state,
        reqwest::Method::PATCH,
        &format!("/session/{}", task_id),
        Some(json!({ "title": title })),
    )
    .await?;
    state.queue_sync(&task_id);
    Ok(())
}

#[tauri::command]
pub async fn delete_task(app: AppHandle, state: State<'_, AppState>, task_id: String) -> Result<(), String> {
    require_sidecar(&state)?;
    // 先取出服务器任务 ID，尝试同步删除；本地记录隐藏，避免下次启动被重新拉回
    let backend_id = state.session_to_backend(&task_id);
    state.hide_backend(&backend_id);
    if state.session.read().unwrap().is_some() && secrets::load_device_token().is_some() {
        let _ = gateway::delete_server_task(&state, &backend_id).await;
    }
    oc_request(&state, reqwest::Method::DELETE, &format!("/session/{}", task_id), None).await?;
    state.status_map.lock().unwrap().remove(&task_id);
    state.remove_mapping_by_session(&task_id);
    state.remove_imported(&task_id);
    state.remove_hidden_messages(&task_id);
    {
        let mut store = state.artifacts.lock().unwrap();
        store.remove(&task_id);
        st::save_artifacts(&store);
    }
    // 同步清理循环任务规则
    {
        let mut rules = st::load_recurrence();
        let before = rules.len();
        rules.retain(|r| r.session_id != task_id);
        if rules.len() != before {
            st::save_recurrence(&rules);
        }
    }
    let _ = app.emit("tasks:changed", ());
    Ok(())
}

/// 从 OpenCode assistant 消息的 info.error 中提取可展示的错误文本
/// （可能是字符串，也可能是 `{ message / detail / reason }` 或 `{ name, data }` 结构）
fn message_error_text(info: &Value) -> Option<String> {
    fn pick(v: &Value) -> Option<String> {
        if let Some(s) = v.as_str() {
            let s = s.trim();
            return if s.is_empty() { None } else { Some(s.to_string()) };
        }
        let obj = v.as_object()?;
        for key in ["message", "detail", "reason"] {
            if let Some(t) = obj.get(key).and_then(|x| x.as_str()) {
                if !t.trim().is_empty() {
                    return Some(t.trim().to_string());
                }
            }
        }
        if let Some(nested) = obj.get("data").and_then(pick) {
            return Some(nested);
        }
        obj.get("name")
            .and_then(|x| x.as_str())
            .filter(|s| !s.trim().is_empty())
            .map(|s| format!("模型调用失败（{s}）"))
    }
    let err = info.get("error")?;
    if err.is_null() {
        return None;
    }
    pick(err).or_else(|| Some("模型调用失败，请稍后重试".to_string()))
}

/// 裁剪 IPC 传输的大字段：图片 base64、超大工具输出、界面不展示的推理/快照片段，
/// 避免整包 JSON 序列化与前端反序列化阻塞 WebView 主线程
fn sanitize_parts_for_ipc(parts: &mut [serde_json::Value]) {
    fn truncate_value(v: &mut serde_json::Value, max: usize) {
        if let Some(s) = v.as_str() {
            if s.chars().count() > max {
                *v = serde_json::Value::String(format!("{}…（已截断）", s.chars().take(max).collect::<String>()));
            }
        } else if let Some(obj) = v.as_object_mut() {
            for (_, child) in obj.iter_mut() {
                truncate_value(child, max / 2);
            }
        } else if let Some(arr) = v.as_array_mut() {
            for child in arr.iter_mut() {
                truncate_value(child, max / 2);
            }
        }
    }
    for part in parts.iter_mut() {
        let ptype = part.get("type").and_then(|v| v.as_str()).unwrap_or("").to_string();
        match ptype.as_str() {
            "file" => {
                if let Some(obj) = part.as_object_mut() {
                    if let Some(url) = obj.get("url").and_then(|u| u.as_str()) {
                        if url.starts_with("data:") || url.len() > 512 {
                            obj.remove("url");
                            obj.insert("urlOmitted".to_string(), serde_json::Value::Bool(true));
                        }
                    }
                }
            }
            "reasoning" | "snapshot" | "patch" => {
                if let Some(obj) = part.as_object_mut() {
                    obj.remove("text");
                }
            }
            "tool" => {
                if let Some(st) = part.get_mut("state").and_then(|s| s.as_object_mut()) {
                    for key in ["output", "input", "title"] {
                        if let Some(v) = st.get_mut(key) {
                            truncate_value(v, 20000);
                        }
                    }
                }
            }
            _ => {}
        }
    }
}

#[tauri::command]
pub async fn get_messages(state: State<'_, AppState>, task_id: String) -> Result<Vec<ChatMessage>, String> {
    require_sidecar(&state)?;
    let value = oc_request(
        &state,
        reqwest::Method::GET,
        &format!("/session/{}/message", task_id),
        None,
    )
    .await?;
    let list = match value {
        Value::Array(arr) => arr,
        Value::Object(obj) => obj
            .get("messages")
            .or_else(|| obj.get("data"))
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default(),
        _ => Vec::new(),
    };
    let mut messages: Vec<ChatMessage> = list
        .iter()
        .filter_map(|m| {
            let info = m.get("info")?;
            let mut parts = m.get("parts").and_then(|v| v.as_array()).cloned().unwrap_or_default();
            sanitize_parts_for_ipc(&mut parts);
            Some(ChatMessage {
                id: info.get("id").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                role: info
                    .get("role")
                    .and_then(|v| v.as_str())
                    .unwrap_or("assistant")
                    .to_string(),
                parts,
                created_at: info
                    .pointer("/time/created")
                    .and_then(|v| v.as_i64())
                    .filter(|v| *v > 0)
                    .unwrap_or_else(opencode::now_ms),
                model: info.get("modelID").and_then(|v| v.as_str()).map(String::from),
                error: message_error_text(info),
            })
        })
        .collect();
    // 合并从服务器拉取的历史消息（按角色+内容去重，HashSet 避免 O(n²) 扫描）
    let imported = state.imported_of(&task_id);
    if !imported.is_empty() {
        let mut seen: std::collections::HashSet<(String, String)> = std::collections::HashSet::new();
        for m in &messages {
            for p in &m.parts {
                if let Some(t) = p.get("text").and_then(|v| v.as_str()) {
                    seen.insert((m.role.clone(), t.to_string()));
                }
            }
        }
        for im in imported {
            if !seen.insert((im.role.clone(), im.content.clone())) {
                continue;
            }
            messages.push(ChatMessage {
                id: im.id,
                role: im.role,
                parts: vec![json!({ "type": "text", "text": im.content })],
                created_at: im.created_at,
                model: None,
                error: None,
            });
        }
        messages.sort_by_key(|m| m.created_at);
    }
    let hidden = state.hidden_messages_of(&task_id);
    if !hidden.is_empty() {
        messages.retain(|m| !hidden.contains(&m.id));
    }
    Ok(messages)
}

#[tauri::command]
pub async fn delete_message(
    app: AppHandle,
    state: State<'_, AppState>,
    task_id: String,
    message_id: String,
) -> Result<(), String> {
    require_sidecar(&state)?;
    state.hide_message(&task_id, &message_id);
    state.remove_imported_message(&task_id, &message_id);
    let path = format!(
        "/session/{}/message/{}",
        gateway::path_escape(&task_id),
        gateway::path_escape(&message_id)
    );
    let _ = oc_request(&state, reqwest::Method::DELETE, &path, None).await;
    let _ = app.emit("chat:changed", json!({ "taskId": task_id }));
    Ok(())
}

// ---------------------------------------------------------------------------
// 附件：暂存到工作区（sidecar 无 attachment 端点，文件随消息以 file part 发送）
// ---------------------------------------------------------------------------

fn stage_dir(task_id: &str) -> Result<std::path::PathBuf, String> {
    let dir = st::heti_home()?
        .join("workspace")
        .join("attachments")
        .join(task_id);
    std::fs::create_dir_all(&dir).map_err(|e| format!("创建附件目录失败：{e}"))?;
    Ok(dir)
}

fn sanitize_file_name(name: &str) -> String {
    let cleaned: String = name
        .chars()
        .map(|c| if c.is_alphanumeric() || "-_.（）() ".contains(c) { c } else { '_' })
        .collect();
    let trimmed = cleaned.trim();
    if trimmed.is_empty() {
        String::from("attachment")
    } else {
        trimmed.chars().take(120).collect()
    }
}

fn unique_path(dir: &std::path::Path, name: &str) -> std::path::PathBuf {
    let first = dir.join(name);
    if !first.exists() {
        return first;
    }
    let (stem, ext) = match name.rsplit_once('.') {
        Some((s, e)) => (s.to_string(), e.to_string()),
        None => (name.to_string(), String::new()),
    };
    for i in 2..1000 {
        let candidate = if ext.is_empty() {
            dir.join(format!("{stem}-{i}"))
        } else {
            dir.join(format!("{stem}-{i}.{ext}"))
        };
        if !candidate.exists() {
            return candidate;
        }
    }
    dir.join(format!(
        "{}-{}",
        std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis())
            .unwrap_or(0),
        name
    ))
}

fn stage_attachment(
    task_id: &str,
    name: &str,
    mime: &str,
    bytes: Vec<u8>,
) -> Result<StagedAttachment, String> {
    use base64::Engine as _;
    if bytes.is_empty() {
        return Err("附件内容为空".to_string());
    }
    if bytes.len() > 30 * 1024 * 1024 {
        return Err("附件过大（超过 30MB）".to_string());
    }
    let dir = stage_dir(task_id)?;
    let name = sanitize_file_name(name);
    let path = unique_path(&dir, &name);
    std::fs::write(&path, &bytes).map_err(|e| format!("保存附件失败：{e}"))?;
    Ok(StagedAttachment {
        name: path
            .file_name()
            .and_then(|n| n.to_str())
            .unwrap_or(&name)
            .to_string(),
        mime: mime.to_string(),
        path: path.to_string_lossy().to_string(),
        data: base64::engine::general_purpose::STANDARD.encode(bytes),
    })
}

#[tauri::command]
pub async fn upload_attachment(
    state: State<'_, AppState>,
    task_id: String,
    file_path: String,
) -> Result<StagedAttachment, String> {
    let _ = &state;
    let bytes = std::fs::read(&file_path).map_err(|e| format!("读取附件失败：{e}"))?;
    let name = std::path::Path::new(&file_path)
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("attachment")
        .to_string();
    let mime = mime_guess::from_path(&file_path).first_or_octet_stream().to_string();
    stage_attachment(&task_id, &name, &mime, bytes)
}

// 粘贴上传：前端将剪贴板文件读为 base64 传入（无磁盘路径）
#[tauri::command]
pub async fn upload_attachment_base64(
    state: State<'_, AppState>,
    task_id: String,
    file_name: String,
    mime: String,
    data: String,
) -> Result<StagedAttachment, String> {
    let _ = &state;
    use base64::Engine as _;
    let bytes = base64::engine::general_purpose::STANDARD
        .decode(data.trim())
        .map_err(|e| format!("解码附件失败：{e}"))?;
    stage_attachment(&task_id, &file_name, &mime, bytes)
}

const IMAGE_EXTS: [&str; 6] = ["png", "jpg", "jpeg", "gif", "webp", "bmp"];
const TEXT_EXTS: [&str; 21] = [
    "txt", "md", "json", "csv", "xml", "yml", "yaml", "html", "css", "js", "ts", "py", "java",
    "rs", "go", "sql", "log", "toml", "ini", "sh", "conf",
];

// 交付物预览：图片返回 dataUrl，文本返回内容，其余返回元信息
#[tauri::command]
pub async fn preview_artifact(path: String) -> Result<ArtifactPreview, String> {
    use base64::Engine as _;
    let p = std::path::Path::new(&path);
    if !p.is_file() {
        return Err("文件不存在或已被移动".to_string());
    }
    let name = p
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("artifact")
        .to_string();
    let meta = std::fs::metadata(p).map_err(|e| format!("读取文件信息失败：{e}"))?;
    let ext = p
        .extension()
        .and_then(|e| e.to_str())
        .map(|e| e.to_ascii_lowercase())
        .unwrap_or_default();
    let mime = mime_guess::from_path(p).first_or_octet_stream().to_string();
    let base = ArtifactPreview {
        kind: "binary".to_string(),
        name,
        size: meta.len(),
        mime,
        data_url: None,
        text: None,
    };
    // Office/PDF/媒体文件直接内联为 data URL，避免 asset 协议在部分环境不可用导致预览空白
    let inline_data = if meta.len() <= 20 * 1024 * 1024 {
        std::fs::read(p)
            .ok()
            .map(|bytes| format!("data:{};base64,{}", base.mime, base64::engine::general_purpose::STANDARD.encode(bytes)))
    } else {
        None
    };
    if IMAGE_EXTS.contains(&ext.as_str()) {
        if meta.len() > 8 * 1024 * 1024 {
            return Ok(ArtifactPreview { kind: "binary".to_string(), ..base });
        }
        let bytes = std::fs::read(p).map_err(|e| format!("读取文件失败：{e}"))?;
        let data_url = format!(
            "data:{};base64,{}",
            base.mime,
            base64::engine::general_purpose::STANDARD.encode(bytes)
        );
        return Ok(ArtifactPreview { kind: "image".to_string(), data_url: Some(data_url), ..base });
    }
    // 视频 / 音频通过 asset 协议直接预览
    const VIDEO_EXTS: [&str; 5] = ["mp4", "mov", "m4v", "webm", "ogv"];
    const AUDIO_EXTS: [&str; 6] = ["mp3", "wav", "m4a", "aac", "ogg", "flac"];
    if VIDEO_EXTS.contains(&ext.as_str()) {
        if inline_data.is_none() {
            return Ok(ArtifactPreview { kind: "binary".to_string(), ..base });
        }
        return Ok(ArtifactPreview { kind: "video".to_string(), data_url: inline_data, ..base });
    }
    if AUDIO_EXTS.contains(&ext.as_str()) {
        return Ok(ArtifactPreview { kind: "audio".to_string(), data_url: inline_data, ..base });
    }
    // Word / Excel / PDF 由客户端用专用渲染器直接预览
    if ext == "docx" {
        if inline_data.is_none() {
            return Ok(base);
        }
        return Ok(ArtifactPreview { kind: "docx".to_string(), data_url: inline_data, ..base });
    }
    if ext == "xlsx" || ext == "xls" {
        if inline_data.is_none() {
            return Ok(base);
        }
        return Ok(ArtifactPreview { kind: "xlsx".to_string(), data_url: inline_data, ..base });
    }
    if ext == "pdf" {
        if inline_data.is_none() {
            return Ok(base);
        }
        return Ok(ArtifactPreview { kind: "pdf".to_string(), data_url: inline_data, ..base });
    }
    // PPT 暂以文本方式预览（版式渲染后续接入）
    if ext == "pptx" {
        if let Ok(markdown) = crate::capabilities::docs::parse(&path) {
            let text = format!(
                "（PPT 内容文本预览，版式可能简化；可使用“系统打开”查看原文件）\n\n{}",
                markdown.chars().take(200_000).collect::<String>()
            );
            return Ok(ArtifactPreview { kind: "text".to_string(), text: Some(text), ..base });
        }
        return Ok(base);
    }
    if TEXT_EXTS.contains(&ext.as_str()) || base.mime.starts_with("text/") {
        if meta.len() > 1024 * 1024 {
            return Ok(ArtifactPreview { kind: "binary".to_string(), ..base });
        }
        let bytes = std::fs::read(p).map_err(|e| format!("读取文件失败：{e}"))?;
        let text = String::from_utf8_lossy(&bytes).to_string();
        return Ok(ArtifactPreview { kind: "text".to_string(), text: Some(text), ..base });
    }
    Ok(base)
}

// 删除交付物：移除本地记录与文件，并通知服务器清理
#[tauri::command]
pub async fn delete_artifact(
    app: AppHandle,
    state: State<'_, AppState>,
    task_id: String,
    artifact_id: String,
) -> Result<(), String> {
    let Some(artifact) = state.remove_artifact(&task_id, &artifact_id) else {
        return Err("交付物不存在或已删除".to_string());
    };
    // 留删除墓碑：重启后从服务器任务或历史消息重建交付物时都会被跳过
    state.mark_artifact_deleted(&task_id, &artifact.name);
    let mut warnings: Vec<String> = Vec::new();
    if let Some(raw) = &artifact.path {
        // 路径统一归一化后再比较与删除：历史数据里存在被双重转义的路径，
        // 直接 starts_with 判断会失配，导致文件始终删不掉、重启后被重新注册。
        let path = gateway::normalize_path(raw);
        if let Ok(home) = st::heti_home() {
            let home_norm = gateway::normalize_path(&home.to_string_lossy());
            if gateway::path_within(&path, &home_norm) {
                match std::fs::remove_file(&path) {
                    Ok(()) => {}
                    Err(e) if e.kind() == std::io::ErrorKind::NotFound => {}
                    Err(e) => warnings.push(format!("本地文件删除失败（{e}）：{path}")),
                }
            } else {
                warnings.push(format!("文件不在 Heti 目录内，未删除：{path}"));
            }
        }
    }
    state.queue_sync(&task_id);
    if let Err(e) = gateway::delete_artifact_blob(&state, &task_id, &artifact.name).await {
        warnings.push(format!("服务器交付物清理失败：{e}"));
    }
    for w in &warnings {
        let _ = app.emit("notify", serde_json::json!({ "message": w }));
    }
    let _ = app.emit("tasks:changed", ());
    Ok(())
}

// ---------------------------------------------------------------------------
// 截图
//   Windows：先弹出全屏框选浮层（独立 Tauri 窗口），用户框选后只截取该区域；
//   macOS / Linux：保持原有行为，调用系统截图工具（macOS 自带框选、Linux 见候选列表）。
// ---------------------------------------------------------------------------

#[cfg(target_os = "windows")]
use tauri::Manager;

#[cfg(target_os = "windows")]
const SCREENSHOT_OVERLAY_LABEL: &str = "screenshot";

// 打开全屏框选浮层：已存在则只把它重新显示并聚焦
#[cfg(target_os = "windows")]
fn open_screenshot_overlay(app: &AppHandle, task_id: &str) -> Result<(), String> {
    if let Some(win) = app.get_webview_window(SCREENSHOT_OVERLAY_LABEL) {
        let _ = win.show();
        let _ = win.set_focus();
        return Ok(());
    }
    // 取所有显示器物理像素的并集，覆盖整个虚拟桌面，支持跨屏框选（副屏原点可能为负）
    let monitors = app
        .available_monitors()
        .map_err(|e| format!("读取显示器信息失败：{e}"))?;
    let (mut left, mut top) = (i32::MAX, i32::MAX);
    let (mut right, mut bottom) = (i32::MIN, i32::MIN);
    for m in monitors.iter() {
        let p = m.position();
        let s = m.size();
        left = left.min(p.x);
        top = top.min(p.y);
        right = right.max(p.x.saturating_add(s.width as i32));
        bottom = bottom.max(p.y.saturating_add(s.height as i32));
    }
    if right <= left || bottom <= top {
        return Err("未检测到可用显示器".to_string());
    }
    // 任务 id 用初始化脚本注入（打包后 URL 查询参数不可靠）
    let init = format!(
        "window.__HETI_SHOT_TASK_ID__ = {};",
        serde_json::to_string(task_id).unwrap_or_else(|_| "\"\"".to_string())
    );
    let win = tauri::WebviewWindowBuilder::new(
        app,
        SCREENSHOT_OVERLAY_LABEL,
        tauri::WebviewUrl::App("screenshot.html".into()),
    )
    .title("框选截图")
    .decorations(false)
    .transparent(true)
    .always_on_top(true)
    .skip_taskbar(true)
    .resizable(false)
    .shadow(false)
    .focused(true)
    .visible(false)
    .initialization_script(&init)
    .build()
    .map_err(|e| format!("打开截图浮层失败：{e}"))?;
    win.set_position(tauri::PhysicalPosition::new(left, top))
        .map_err(|e| format!("设置截图浮层位置失败：{e}"))?;
    win.set_size(tauri::PhysicalSize::new(
        (right - left) as u32,
        (bottom - top) as u32,
    ))
    .map_err(|e| format!("设置截图浮层尺寸失败：{e}"))?;
    win.show().map_err(|e| format!("显示截图浮层失败：{e}"))?;
    let _ = win.set_focus();
    Ok(())
}

// 非 Windows 平台没有框选浮层（不会走到这里）
#[cfg(not(target_os = "windows"))]
fn open_screenshot_overlay(_app: &AppHandle, _task_id: &str) -> Result<(), String> {
    Err("当前平台不支持框选截图".to_string())
}

// 按物理像素矩形抓屏：先 SetProcessDPIAware，避免系统虚拟化缩放导致坐标偏移
#[cfg(target_os = "windows")]
fn capture_screen_rect(
    x: i32,
    y: i32,
    width: u32,
    height: u32,
    out: &std::path::Path,
) -> Result<(), String> {
    let script = r#"
Add-Type -AssemblyName System.Drawing
Add-Type -Namespace Heti -Name Dpi -MemberDefinition '[DllImport("user32.dll")] public static extern bool SetProcessDPIAware();'
[Heti.Dpi]::SetProcessDPIAware() | Out-Null
$w = [int]$env:HETI_SHOT_W
$h = [int]$env:HETI_SHOT_H
$bmp = New-Object System.Drawing.Bitmap($w, $h)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.CopyFromScreen([int]$env:HETI_SHOT_X, [int]$env:HETI_SHOT_Y, 0, 0, (New-Object System.Drawing.Size($w, $h)))
$bmp.Save($env:HETI_SHOT_OUT, [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose()
$bmp.Dispose()
"#;
    let mut ps = std::process::Command::new("powershell");
    ps.args([
        "-NoProfile",
        "-NonInteractive",
        "-ExecutionPolicy",
        "Bypass",
        "-Command",
        script,
    ])
    .env("HETI_SHOT_X", x.to_string())
    .env("HETI_SHOT_Y", y.to_string())
    .env("HETI_SHOT_W", width.to_string())
    .env("HETI_SHOT_H", height.to_string())
    .env("HETI_SHOT_OUT", out.to_string_lossy().to_string());
    // 静默执行：避免抓屏时闪出 PowerShell 控制台窗口
    crate::process_ext::hide_console(&mut ps);
    let status = ps
        .status()
        .map_err(|e| format!("无法启动截图工具：{e}"))?;
    if !status.success() {
        return Err("截图失败".to_string());
    }
    Ok(())
}

// 截图入口：Windows 弹出框选浮层（结果由 screenshot:staged 事件回传），其它平台立即返回附件
#[tauri::command]
pub async fn capture_screenshot(
    app: AppHandle,
    state: State<'_, AppState>,
    task_id: String,
) -> Result<Option<StagedAttachment>, String> {
    if cfg!(target_os = "windows") {
        open_screenshot_overlay(&app, &task_id)?;
        return Ok(None);
    }
    capture_screenshot_native(&state, &task_id).await.map(Some)
}

// 框选结果：把 CSS 像素矩形换算成物理像素，隐藏浮层后抓屏，暂存为任务附件并通知主窗口
#[tauri::command]
pub async fn capture_screenshot_region(
    app: AppHandle,
    state: State<'_, AppState>,
    task_id: String,
    x: f64,
    y: f64,
    width: f64,
    height: f64,
) -> Result<(), String> {
    #[cfg(target_os = "windows")]
    {
        use tauri::{Emitter as _, Manager as _};
        let _ = &state;
        let win = app.get_webview_window(SCREENSHOT_OVERLAY_LABEL);
        // CSS 像素 × 缩放比例 + 浮层原点（虚拟桌面坐标，副屏为负也成立）
        let scale = win
            .as_ref()
            .and_then(|w| w.scale_factor().ok())
            .unwrap_or(1.0);
        let origin = win
            .as_ref()
            .and_then(|w| w.outer_position().ok())
            .unwrap_or(tauri::PhysicalPosition::new(0, 0));
        let px = origin.x + (x * scale).round() as i32;
        let py = origin.y + (y * scale).round() as i32;
        let pw = (width * scale).round().max(1.0) as u32;
        let ph = (height * scale).round().max(1.0) as u32;
        // 先隐藏浮层并等待一帧，确保遮罩不会被截进画面
        if let Some(w) = win.as_ref() {
            let _ = w.hide();
        }
        tokio::time::sleep(std::time::Duration::from_millis(240)).await;

        let dir = st::heti_home()?.join("screenshots");
        std::fs::create_dir_all(&dir).map_err(|e| format!("创建截图目录失败：{e}"))?;
        let stamp = chrono::Local::now().format("%Y%m%d-%H%M%S").to_string();
        let path = dir.join(format!("screenshot-{stamp}.png"));
        let captured = capture_screen_rect(px, py, pw, ph, &path);
        if let Some(w) = win.as_ref() {
            let _ = w.close();
        }
        captured?;

        let bytes = std::fs::read(&path).map_err(|e| format!("读取截图失败：{e}"))?;
        let _ = std::fs::remove_file(&path);
        if bytes.is_empty() {
            return Err("已取消截图".to_string());
        }
        let staged = stage_attachment(
            &task_id,
            &format!("screenshot-{stamp}.png"),
            "image/png",
            bytes,
        )?;
        let _ = app.emit_to("main", "screenshot:staged", staged);
        Ok(())
    }
    #[cfg(not(target_os = "windows"))]
    {
        let _ = (&app, &state, task_id, x, y, width, height);
        Err("当前平台不支持框选截图".to_string())
    }
}

// 取消框选（Esc / 右键）：关闭浮层，不产生任何附件
#[tauri::command]
pub async fn cancel_screenshot_overlay(app: AppHandle) -> Result<(), String> {
    #[cfg(target_os = "windows")]
    {
        use tauri::Manager as _;
        if let Some(win) = app.get_webview_window(SCREENSHOT_OVERLAY_LABEL) {
            let _ = win.close();
        }
    }
    let _ = &app;
    Ok(())
}

// macOS / Linux：调用系统截图工具直接取图（保持原有行为）
async fn capture_screenshot_native(
    state: &AppState,
    task_id: &str,
) -> Result<StagedAttachment, String> {
    let _ = state;
    let dir = st::heti_home()?.join("screenshots");
    std::fs::create_dir_all(&dir).map_err(|e| format!("创建截图目录失败：{e}"))?;
    let stamp = chrono::Local::now().format("%Y%m%d-%H%M%S").to_string();
    let path = dir.join(format!("screenshot-{stamp}.png"));

    #[cfg(target_os = "macos")]
    {
        let status = std::process::Command::new("screencapture")
            .arg("-i")
            .arg("-x")
            .arg(&path)
            .status()
            .map_err(|e| format!("无法启动截图工具：{e}"))?;
        if !status.success() && !path.exists() {
            return Err("已取消截图".to_string());
        }
    }
    #[cfg(target_os = "linux")]
    {
        // Wayland（GNOME/KDE 等）已普遍不再预装截图命令行工具：优先走 xdg-desktop-portal
        // 的 Screenshot 接口，由用户在系统浮层里框选区域
        let mut notes: Vec<String> = Vec::new();
        if is_wayland_session() {
            // zbus 阻塞 API 会阻塞当前线程：交给 blocking 线程池执行，不占用 async runtime
            let portal_path = path.clone();
            let portal = tokio::task::spawn_blocking(move || portal_capture_region(&portal_path))
                .await;
            match portal {
                Ok(Ok(())) => {}
                Ok(Err(RegionShot::Cancelled)) => return Err("已取消截图".to_string()),
                Ok(Err(RegionShot::Unavailable(reason))) => notes.push(reason),
                Err(e) => notes.push(format!("截图任务执行失败：{e}")),
            }
        }
        if !path.exists() {
            if let Err(reason) = cli_capture_region(&path) {
                notes.push(reason);
                return Err(format!(
                    "当前环境没有可用的截图工具，无法框选截图（{}）。请安装 gnome-screenshot / spectacle / scrot / maim / grim+slurp 之一，或确认 xdg-desktop-portal 与 xdg-desktop-portal-gnome 已安装并正常运行",
                    notes.join("；")
                ));
            }
        }
    }

    if !path.exists() {
        return Err("已取消截图".to_string());
    }
    let bytes = std::fs::read(&path).map_err(|e| format!("读取截图失败：{e}"))?;
    if bytes.is_empty() {
        let _ = std::fs::remove_file(&path);
        return Err("已取消截图".to_string());
    }
    let staged = stage_attachment(task_id, &format!("screenshot-{stamp}.png"), "image/png", bytes)?;
    let _ = std::fs::remove_file(&path);
    Ok(staged)
}

// ---------------------------------------------------------------------------
// Linux 框选截图：优先 xdg-desktop-portal（Screenshot 接口，Wayland 下唯一可靠途径），
// 再依次尝试 gnome-screenshot / spectacle / scrot / maim / grim+slurp / ImageMagick import
// ---------------------------------------------------------------------------

#[cfg(target_os = "linux")]
enum RegionShot {
    Cancelled,
    Unavailable(String),
}

// 门户 Request.Response 信号解析结果（监听线程 → 主线程）
#[cfg(target_os = "linux")]
struct PortalResponse {
    path: String,
    code: u32,
    uri: Option<String>,
}

#[cfg(target_os = "linux")]
fn is_wayland_session() -> bool {
    std::env::var_os("WAYLAND_DISPLAY").is_some()
        || std::env::var("XDG_SESSION_TYPE")
            .map(|v| v.eq_ignore_ascii_case("wayland"))
            .unwrap_or(false)
}

#[cfg(target_os = "linux")]
fn command_exists(name: &str) -> bool {
    std::process::Command::new("sh")
        .arg("-c")
        .arg(format!("command -v {name} >/dev/null 2>&1"))
        .status()
        .map(|s| s.success())
        .unwrap_or(false)
}

// file:// URI → 本地路径（含 %XX 百分号解码）
#[cfg(target_os = "linux")]
fn file_uri_to_path(uri: &str) -> Option<std::path::PathBuf> {
    let rest = uri.strip_prefix("file://")?;
    let path = rest.strip_prefix("localhost").unwrap_or(rest);
    let bytes = path.as_bytes();
    let mut out: Vec<u8> = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            let hex = std::str::from_utf8(&bytes[i + 1..i + 3]).ok()?;
            match u8::from_str_radix(hex, 16) {
                Ok(v) => {
                    out.push(v);
                    i += 3;
                }
                Err(_) => {
                    out.push(bytes[i]);
                    i += 1;
                }
            }
        } else {
            out.push(bytes[i]);
            i += 1;
        }
    }
    Some(std::path::PathBuf::from(String::from_utf8_lossy(&out).to_string()))
}

// 经桌面门户截图。注意：门户的 Request.Response 是**定向信号**，只会回到发起调用的
// 那一条 D-Bus 连接，独立进程（gdbus monitor / dbus-monitor）永远收不到。因此必须
// 在同一个连接上「先订阅、后调用」：
//   1) Connection::session() 建立连接，按门户规则预测 request 路径
//      （sender 段＝唯一名去冒号、点换下划线；token 段＝自生成的 handle_token）
//   2) 用 MatchRule 在该连接上注册 interface=org.freedesktop.portal.Request、member=Response
//   3) 调 Screenshot("", {interactive: true, handle_token}) 让用户框选
//   4) 从信号体 (u32 code, a{sv} results) 取 uri；code=1 表示用户取消，2 表示其它失败
#[cfg(target_os = "linux")]
fn portal_capture_region(out: &std::path::Path) -> Result<(), RegionShot> {
    let conn = zbus::blocking::Connection::session().map_err(|e| {
        RegionShot::Unavailable(format!("连接会话 D-Bus 失败（截图门户不可用）：{e}"))
    })?;
    // 无论结果如何都关闭连接：消息流随之结束，监听线程退出并注销匹配规则
    let result = portal_capture_with(&conn, out);
    let _ = conn.close();
    result
}

#[cfg(target_os = "linux")]
fn portal_capture_with(
    conn: &zbus::blocking::Connection,
    out: &std::path::Path,
) -> Result<(), RegionShot> {
    use std::collections::HashMap;
    use zbus::blocking::MessageIterator;
    use zbus::zvariant::{OwnedObjectPath, OwnedValue, Value};

    const PORTAL_DEST: &str = "org.freedesktop.portal.Desktop";
    const PORTAL_PATH: &str = "/org/freedesktop/portal/desktop";

    // 门户按调用方唯一连接名生成 request 路径：:1.42 → 1_42
    let unique = conn
        .unique_name()
        .map(|n| n.as_str().to_string())
        .ok_or_else(|| RegionShot::Unavailable("未能获取会话总线唯一连接名".to_string()))?;
    let sender = unique.trim_start_matches(':').replace('.', "_");
    let token = format!(
        "heti{}_{}",
        std::process::id(),
        std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.subsec_nanos())
            .unwrap_or(0)
    );
    let predicted = format!("/org/freedesktop/portal/desktop/request/{sender}/{token}");

    // 先订阅再调用：两条语句都走同一个 Connection，响应一定能收到
    let rule = zbus::MatchRule::builder()
        .msg_type(zbus::message::Type::Signal)
        .interface("org.freedesktop.portal.Request")
        .and_then(|b| b.member("Response"))
        .map_err(|e| RegionShot::Unavailable(format!("构造门户响应匹配规则失败：{e}")))?
        .build();
    let iterator = MessageIterator::for_match_rule(rule, conn, Some(64))
        .map_err(|e| RegionShot::Unavailable(format!("订阅门户响应信号失败：{e}")))?;

    let (tx, rx) = std::sync::mpsc::channel::<PortalResponse>();
    std::thread::spawn(move || {
        for msg in iterator {
            let Ok(msg) = msg else { break };
            let path = msg
                .header()
                .path()
                .map(|p| p.to_string())
                .unwrap_or_default();
            // 信号体：(u32 response, a{sv} results)
            let (code, uri) =
                match msg.body().deserialize::<(u32, HashMap<String, OwnedValue>)>() {
                    Ok((code, mut results)) => {
                        let uri = results
                            .remove("uri")
                            .and_then(|v| String::try_from(v).ok());
                        (code, uri)
                    }
                    Err(_) => (2u32, None),
                };
            if tx.send(PortalResponse { path, code, uri }).is_err() {
                break;
            }
        }
    });

    // interactive=true：由用户在系统截屏浮层里框选区域；handle_token 决定 request 路径
    let mut options: HashMap<&str, Value<'_>> = HashMap::new();
    options.insert("interactive", Value::from(true));
    options.insert("handle_token", Value::from(token.clone()));
    let reply = conn
        .call_method(
            Some(PORTAL_DEST),
            PORTAL_PATH,
            Some("org.freedesktop.portal.Screenshot"),
            "Screenshot",
            &("", options),
        )
        .map_err(|e| RegionShot::Unavailable(format!("调用系统截图门户失败：{e}")))?;
    // 门户返回的请求对象路径：正常情况下与预测一致，不一致时按实际路径匹配
    let actual = reply
        .body()
        .deserialize::<OwnedObjectPath>()
        .map(|p| p.to_string())
        .unwrap_or_else(|_| predicted.clone());

    let deadline = std::time::Instant::now() + std::time::Duration::from_secs(60);
    loop {
        let now = std::time::Instant::now();
        if now >= deadline {
            return Err(RegionShot::Unavailable("等待框选超时（60 秒）".to_string()));
        }
        let resp = match rx.recv_timeout(deadline - now) {
            Ok(resp) => resp,
            Err(std::sync::mpsc::RecvTimeoutError::Timeout) => {
                return Err(RegionShot::Unavailable("等待框选超时（60 秒）".to_string()))
            }
            Err(std::sync::mpsc::RecvTimeoutError::Disconnected) => {
                return Err(RegionShot::Unavailable(
                    "系统截图门户的响应监听已中断".to_string(),
                ))
            }
        };
        // 只接受本次请求的响应，避免其它请求的 Response 干扰
        if resp.path != predicted && resp.path != actual {
            continue;
        }
        if resp.code == 1 {
            return Err(RegionShot::Cancelled);
        }
        if resp.code != 0 {
            return Err(RegionShot::Unavailable(
                "系统截图门户拒绝了本次截图".to_string(),
            ));
        }
        let Some(uri) = resp.uri else {
            return Err(RegionShot::Unavailable(
                "系统截图门户返回成功，但没有给出图片路径".to_string(),
            ));
        };
        let src = file_uri_to_path(&uri)
            .ok_or_else(|| RegionShot::Unavailable(format!("无法解析截图路径：{uri}")))?;
        std::fs::copy(&src, out).map_err(|e| RegionShot::Unavailable(format!("保存截图失败：{e}")))?;
        return Ok(());
    }
}

// 命令行工具兜底：按可用性与优先级逐个尝试区域模式，第一个能启动的工具即使用
#[cfg(target_os = "linux")]
fn cli_capture_region(out: &std::path::Path) -> Result<(), String> {
    let out_str = out.to_string_lossy().to_string();
    let mut candidates: Vec<(String, Vec<String>)> = Vec::new();
    if command_exists("gnome-screenshot") {
        candidates.push((
            "gnome-screenshot".to_string(),
            vec!["-a".to_string(), "-f".to_string(), out_str.clone()],
        ));
    }
    if command_exists("spectacle") {
        candidates.push((
            "spectacle".to_string(),
            vec![
                "-r".to_string(),
                "-b".to_string(),
                "-n".to_string(),
                "-o".to_string(),
                out_str.clone(),
            ],
        ));
    }
    if command_exists("scrot") {
        candidates.push(("scrot".to_string(), vec!["-s".to_string(), out_str.clone()]));
    }
    if command_exists("maim") {
        candidates.push(("maim".to_string(), vec!["-s".to_string(), out_str.clone()]));
    }
    if command_exists("grim") && command_exists("slurp") {
        // grim 需要 slurp 提供框选几何：grim -g "$(slurp)" <out>
        let quoted = out_str.replace('\'', "'\\''");
        candidates.push((
            "sh".to_string(),
            vec!["-c".to_string(), format!("grim -g \"$(slurp)\" '{quoted}'")],
        ));
    }
    if command_exists("import") {
        // ImageMagick：无 -window 时由用户拖拽框选
        candidates.push(("import".to_string(), vec![out_str.clone()]));
    }
    if candidates.is_empty() {
        return Err(
            "未找到 gnome-screenshot / spectacle / scrot / maim / grim+slurp / import".to_string(),
        );
    }
    for (cmd, args) in candidates {
        if std::process::Command::new(&cmd).args(&args).status().is_ok() {
            // 已拉起交互式框选：成功与否交给上层按输出文件判断（取消时无文件）
            return Ok(());
        }
    }
    Err("截图工具均无法启动".to_string())
}

// 交付物另存为（下载）：目标路径由前端保存对话框选择
#[tauri::command]
pub async fn copy_artifact(path: String, dest: String) -> Result<(), String> {
    let bytes = std::fs::read(&path).map_err(|e| format!("读取文件失败：{e}"))?;
    std::fs::write(&dest, bytes).map_err(|e| format!("写入文件失败：{e}"))?;
    Ok(())
}

fn today_local() -> String {
    chrono::Local::now().format("%Y-%m-%d").to_string()
}

// 解析循环规则："daily@HH:MM" / "weekly:1,3,5@HH:MM"（旧格式无 @ 时默认 09:00）
fn parse_recurrence(raw: &str) -> Option<(String, String)> {
    if raw.is_empty() || raw == "none" {
        return None;
    }
    let (rule, time) = match raw.split_once('@') {
        Some((r, t)) => (r.to_string(), t.to_string()),
        None => (raw.to_string(), String::from("09:00")),
    };
    let valid_time = time.len() == 5
        && time.as_bytes()[2] == b':'
        && time[..2].bytes().all(|b| b.is_ascii_digit())
        && time[3..].bytes().all(|b| b.is_ascii_digit());
    let time = if valid_time { time } else { String::from("09:00") };
    Some((rule, time))
}

// 到期判断：当天匹配（daily / weekly 星期）且当前时间落在 [设定时间, +10min] 窗口内，
// 当天已执行过（last_run=today）或错过窗口则不触发
fn recurrence_due(rule: &RecurrenceRule, now: chrono::DateTime<chrono::Local>) -> bool {
    let today = now.format("%Y-%m-%d").to_string();
    if rule.last_run == today {
        return false;
    }
    let scheduled = chrono::NaiveTime::parse_from_str(&rule.time, "%H:%M")
        .unwrap_or_else(|_| chrono::NaiveTime::from_hms_opt(9, 0, 0).unwrap_or_default());
    let now_t = now.time();
    let window_end = scheduled
        + chrono::TimeDelta::new(10 * 60, 0).unwrap_or_default();
    if now_t < scheduled || now_t > window_end {
        return false;
    }
    if rule.rule == "daily" {
        return true;
    }
    if let Some(days) = rule.rule.strip_prefix("weekly:") {
        let weekday = now.weekday().number_from_monday();
        return days.split(',').any(|d| d.trim() == weekday.to_string());
    }
    false
}

/// 循环任务检查：由定时器周期调用（也供手动命令触发），到点未执行的规则在绑定会话中发送 prompt
pub async fn run_recurrence_check(app: &AppHandle, state: &AppState) -> Result<u32, String> {
    if state.sidecar.read().unwrap().is_none() {
        return Ok(0);
    }
    let now = chrono::Local::now();
    let today = today_local();
    let rules = st::load_recurrence();
    let mut spawned = 0u32;
    let mut updated: Vec<RecurrenceRule> = Vec::new();
    for rule in rules {
        if rule.prompt.trim().is_empty() {
            updated.push(rule);
            continue;
        }
        if !recurrence_due(&rule, now) {
            updated.push(rule);
            continue;
        }
        let mut msg = json!({ "parts": [{ "type": "text", "text": rule.prompt }] });
        if let Some(m) = opencode::model_ref_for(state, rule.preset_id.as_deref()) {
            msg["model"] = m;
        }
        match oc_request(
            state,
            reqwest::Method::POST,
            &format!("/session/{}/message", rule.session_id),
            Some(msg),
        )
        .await
        {
            Ok(_) => {
                state.set_status(&rule.session_id, "Running");
                state.queue_sync(&rule.session_id);
                spawned += 1;
                updated.push(RecurrenceRule { last_run: today.clone(), ..rule });
            }
            Err(_) => {
                // 会话可能已被删除或引擎暂不可用：保留规则，窗口内下轮重试
                updated.push(rule);
            }
        }
    }
    if spawned > 0 {
        let _ = app.emit("tasks:changed", ());
    }
    st::save_recurrence(&updated);
    Ok(spawned)
}

#[tauri::command]
pub async fn check_recurring_tasks(app: AppHandle, state: State<'_, AppState>) -> Result<u32, String> {
    run_recurrence_check(&app, &state).await
}

#[tauri::command]
pub async fn reply_permission(
    app: tauri::AppHandle,
    state: State<'_, AppState>,
    permission_id: String,
    allow: bool,
) -> Result<(), String> {
    require_sidecar(&state)?;
    let reply = if allow { "once" } else { "reject" };
    let body = json!({ "reply": reply, "response": reply });
    let primary = oc_request(
        &state,
        reqwest::Method::POST,
        &format!("/permission/{}/reply", permission_id),
        Some(body.clone()),
    )
    .await;
    if primary.is_err() {
        oc_request(
            &state,
            reqwest::Method::POST,
            &format!("/session/permission/{}/reply", permission_id),
            Some(body),
        )
        .await?;
    }
    let pending = state.pending_permission.read().unwrap().clone();
    if let Some(p) = pending {
        state.update_permission_status(&p.session_id, if allow { "allowed" } else { "denied" });
        state.set_status(&p.session_id, "Running");
        state.queue_sync(&p.session_id);
        let _ = tauri::Emitter::emit(&app, "tasks:changed", ());
        let _ = tauri::Emitter::emit(&app, "chat:changed", json!({ "taskId": p.session_id }));
    }
    *state.pending_permission.write().unwrap() = None;
    Ok(())
}

// ---------------------------------------------------------------------------
// 集成测试
// ---------------------------------------------------------------------------

#[tauri::command]
pub async fn test_model_preset(state: State<'_, AppState>, preset_id: String) -> Result<String, String> {
    let settings = state.settings.read().unwrap().clone();
    let preset = settings
        .model_presets
        .iter()
        .find(|p| p.id == preset_id)
        .ok_or_else(|| format!("未找到模型预设：{preset_id}"))?;
    let api_key = secrets::get(&format!("{}{}", secrets::USER_MODEL_PREFIX, preset.id)).unwrap_or_default();
    let base = preset.base_url.trim_end_matches('/');
    let url = if base.ends_with("/models") {
        base.to_string()
    } else {
        format!("{}/models", base)
    };
    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(10))
        .build()
        .map_err(|e| e.to_string())?;
    let mut req = client.get(&url);
    if !api_key.is_empty() {
        req = req.bearer_auth(&api_key);
    }
    let started = std::time::Instant::now();
    let resp = req.send().await.map_err(|e| format!("连接失败：{e}"))?;
    Ok(format!("HTTP {}（{}ms）", resp.status(), started.elapsed().as_millis()))
}

#[tauri::command]
pub async fn test_db_connection(connection_id: String) -> Result<String, String> {
    db_tools::test_connection(&connection_id).await
}

#[tauri::command]
pub async fn test_api_connector(connector_id: String, endpoint_id: String) -> Result<String, String> {
    api_tools::test_connector(&connector_id, &endpoint_id).await
}

// ---------------------------------------------------------------------------
// 其他
// ---------------------------------------------------------------------------

#[tauri::command]
pub fn get_capabilities_status(state: State<'_, AppState>) -> Result<CapabilitiesStatus, String> {
    let guard = state.capabilities.read().unwrap();
    let handle = guard.as_ref().ok_or("能力服务未启动")?;
    Ok(CapabilitiesStatus {
        port: handle.port,
        token: handle.token.clone(),
        tools: TOOLS.map(String::from).to_vec(),
    })
}

const TOOLS: [&str; 27] = [
    "heti_db_list_connections",
    "heti_db_catalog",
    "heti_api_catalog",
    "heti_ontology_catalog",
    "heti_knowledge_catalog",
    "heti_knowledge_search",
    "heti_knowledge_read",
    "heti_db_inspect_schema",
    "heti_db_query",
    "heti_db_execute",
    "heti_api_list",
    "heti_api_call",
    "heti_document_parse",
    "heti_document_generate",
    "heti_image_ocr",
    "heti_image_generate",
    "heti_ontology_search",
    "heti_ontology_describe",
    "heti_ontology_relations",
    "heti_ontology_metrics",
    "heti_ontology_read",
    "heti_ontology_query",
    "heti_ontology_action_preview",
    "heti_ontology_action_request",
    "heti_ontology_action_status",
    "heti_ontology_action_execute",
    "heti_ontology_feedback",
];

#[tauri::command]
pub fn get_app_version() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}

// ---------------------------------------------------------------------------
// 客户端版本升级
// ---------------------------------------------------------------------------

fn client_platform() -> &'static str {
    if cfg!(target_os = "macos") {
        "macos"
    } else if cfg!(target_os = "windows") {
        "windows"
    } else {
        let os_release = std::fs::read_to_string("/etc/os-release")
            .unwrap_or_default()
            .to_lowercase();
        if os_release.contains("kylin") {
            "kylin"
        } else {
            "ubuntu"
        }
    }
}

fn version_parts(v: &str) -> Vec<u64> {
    v.trim()
        .trim_start_matches('v')
        .split(|c| c == '.' || c == '-' || c == '+' || c == ' ')
        .take(3)
        .map(|s| s.parse::<u64>().unwrap_or(0))
        .collect()
}

fn version_gt(a: &str, b: &str) -> bool {
    let pa = version_parts(a);
    let pb = version_parts(b);
    for i in 0..3 {
        let x = pa.get(i).copied().unwrap_or(0);
        let y = pb.get(i).copied().unwrap_or(0);
        if x > y {
            return true;
        }
        if x < y {
            return false;
        }
    }
    false
}

#[tauri::command]
pub async fn check_app_update(state: State<'_, AppState>) -> Result<Value, String> {
    let platform = client_platform();
    let current = env!("CARGO_PKG_VERSION").to_string();
    let list = gateway::user_get(&state, "/api/mobile/app-releases").await?;
    let latest = list
        .as_array()
        .and_then(|arr| {
            arr.iter()
                .find(|r| r.get("platform").and_then(|v| v.as_str()) == Some(platform))
        })
        .cloned();
    match latest {
        Some(r) => {
            let latest_version = r
                .get("version")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            let has_update = !latest_version.is_empty() && version_gt(&latest_version, &current);
            Ok(json!({
                "platform": platform,
                "currentVersion": current,
                "latestVersion": latest_version,
                "notes": r.get("notes").and_then(|v| v.as_str()).unwrap_or(""),
                "downloadUrl": r.get("downloadUrl").and_then(|v| v.as_str()).unwrap_or(""),
                "publishedAt": r.get("updatedAt").and_then(|v| v.as_i64()).unwrap_or(0),
                "hasUpdate": has_update,
            }))
        }
        None => Ok(json!({
            "platform": platform,
            "currentVersion": current,
            "latestVersion": "",
            "notes": "",
            "downloadUrl": "",
            "publishedAt": 0,
            "hasUpdate": false,
        })),
    }
}

#[tauri::command]
pub async fn install_app_update(
    app: AppHandle,
    url: String,
    file_name: Option<String>,
) -> Result<String, String> {
    if !(url.starts_with("http://") || url.starts_with("https://")) {
        return Err("下载地址不合法".to_string());
    }
    let raw_name = file_name
        .filter(|s| !s.trim().is_empty())
        .unwrap_or_else(|| {
            url.rsplit('/')
                .next()
                .unwrap_or("heti-update")
                .split('?')
                .next()
                .unwrap_or("heti-update")
                .to_string()
        });
    let safe_name: String = raw_name
        .chars()
        .map(|c| {
            if c.is_alphanumeric() || c == '.' || c == '-' || c == '_' {
                c
            } else {
                '_'
            }
        })
        .collect();
    let path = std::env::temp_dir().join(if safe_name.is_empty() {
        "heti-update".to_string()
    } else {
        safe_name
    });
    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(1800))
        .build()
        .map_err(|e| e.to_string())?;
    let mut resp = client
        .get(&url)
        .send()
        .await
        .map_err(|e| format!("下载失败：{e}"))?;
    if !resp.status().is_success() {
        return Err(format!("下载失败 HTTP {}", resp.status()));
    }
    let total = resp.content_length().unwrap_or(0);
    let mut file = tokio::fs::File::create(&path)
        .await
        .map_err(|e| format!("创建安装包文件失败：{e}"))?;
    use tokio::io::AsyncWriteExt;
    let mut downloaded: u64 = 0;
    while let Some(chunk) = resp.chunk().await.map_err(|e| format!("下载中断：{e}"))? {
        file.write_all(&chunk)
            .await
            .map_err(|e| format!("写入安装包失败：{e}"))?;
        downloaded += chunk.len() as u64;
        let percent = if total > 0 {
            ((downloaded * 100) / total) as u32
        } else {
            0
        };
        let _ = app.emit(
            "update:progress",
            json!({ "percent": percent, "downloaded": downloaded, "total": total }),
        );
    }
    file.flush().await.map_err(|e| e.to_string())?;
    drop(file);
    let _ = app.emit(
        "update:progress",
        json!({ "percent": 100, "downloaded": downloaded, "total": total }),
    );
    // 打开安装包，进入系统安装流程
    let opened = if cfg!(target_os = "macos") {
        std::process::Command::new("open").arg(&path).spawn()
    } else if cfg!(target_os = "windows") {
        let mut open_cmd = std::process::Command::new("cmd");
        open_cmd.args(["/C", "start", "", &path.to_string_lossy()]);
        // 静默执行：避免启动安装包时闪出 CMD 窗口
        crate::process_ext::hide_console(&mut open_cmd);
        open_cmd.spawn()
    } else {
        std::process::Command::new("xdg-open").arg(&path).spawn()
    };
    opened.map_err(|e| format!("无法打开安装包：{e}"))?;
    Ok(path.display().to_string())
}
