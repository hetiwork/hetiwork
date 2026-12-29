// OpenCode sidecar 管理：配置生成、进程启动、REST 客户端、SSE 事件循环
// 参照旧 Kotlin 客户端 OpenCodeConfigWriter / OpenCodeSidecarManager / KtorOpenCodeApi
use crate::models::Settings;
use crate::state::AppState;
use crate::{secrets, settings as st};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::io::{BufRead, BufReader};
use std::path::PathBuf;
use std::process::{Child, Command, Stdio};
use tauri::{AppHandle, Emitter, Manager};

pub struct SidecarHandle {
    pub child: Child,
    pub port: u16,
    pub password: String,
}

impl SidecarHandle {
    pub fn base_url(&self) -> String {
        format!("http://127.0.0.1:{}", self.port)
    }
}

impl Drop for SidecarHandle {
    fn drop(&mut self) {
        let _ = self.child.kill();
        let _ = self.child.wait();
    }
}

fn free_port() -> Result<u16, String> {
    std::net::TcpListener::bind("127.0.0.1:0")
        .map_err(|e| format!("分配端口失败: {e}"))?
        .local_addr()
        .map(|a| a.port())
        .map_err(|e| e.to_string())
}

fn resolve_binary() -> Result<PathBuf, String> {
    if let Ok(path) = std::env::var("HETI_OPENCODE_BIN") {
        let p = PathBuf::from(path);
        if p.is_file() {
            return Ok(p);
        }
    }
    let home = st::heti_home()?;
    let bin_dir = home.join("bin");
    // Windows 下可执行文件带 .exe 后缀，Unix 无后缀：两种都探测
    let candidates = if cfg!(windows) {
        vec![bin_dir.join("opencode.exe"), bin_dir.join("opencode")]
    } else {
        vec![bin_dir.join("opencode")]
    };
    for staged in candidates {
        if staged.is_file() {
            return Ok(staged);
        }
    }
    Err("未找到 OpenCode sidecar 可执行文件（~/.heti/bin/opencode），请先运行 npm run stage:sidecar".to_string())
}

fn sanitize_provider_key(raw: &str) -> String {
    let key: String = raw
        .chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
                c
            } else {
                '_'
            }
        })
        .collect();
    if key.is_empty() { "provider".to_string() } else { key }
}

fn preset_usable(preset: &crate::models::ModelPreset) -> bool {
    preset.enabled
        && !preset.default_model.trim().is_empty()
        && !preset.base_url.trim().is_empty()
}

/// 是否本地推理端点（本地模型无需 apiKey）
fn is_local_endpoint(preset: &crate::models::ModelPreset) -> bool {
    let base = preset.base_url.to_lowercase();
    preset.provider_id.eq_ignore_ascii_case("ollama")
        || base.contains("127.0.0.1")
        || base.contains("localhost")
        || base.contains("0.0.0.0")
}

/// 是否内网端点：内网模型可能不需要 apiKey，不因缺密钥而拦截发送
/// （真需要密钥时 opencode 会报错，错误现在会呈现在会话里）
fn is_intranet_endpoint(preset: &crate::models::ModelPreset) -> bool {
    let base = preset.base_url.trim().to_lowercase();
    let host = base
        .split("://")
        .last()
        .unwrap_or(&base)
        .split(['/', ':'])
        .next()
        .unwrap_or("");
    let host = host.trim_start_matches('[').trim_end_matches(']');
    if host.starts_with("10.")
        || host.starts_with("192.168.")
        || host.starts_with("127.")
        || host.starts_with("169.254.")
    {
        return true;
    }
    if let Some(rest) = host.strip_prefix("172.") {
        if let Some(second) = rest.split('.').next() {
            if let Ok(n) = second.parse::<u8>() {
                return (16..=31).contains(&n);
            }
        }
    }
    false
}

/// 发起对话前的模型可用性检查：返回需要提示给用户的文案，None 表示可以发送。
///
/// 背景：密钥未能写入本机安全存储时，旧实现把占位符 apiKey 交给 opencode，
/// 云端返回 401 而客户端不呈现该错误，用户看到的就是“发送后没有任何返回”。
pub fn model_ready_hint(state: &AppState, preset_id: Option<&str>) -> Option<String> {
    let settings = state.settings.read().unwrap().clone();
    let usable: Vec<&crate::models::ModelPreset> =
        settings.model_presets.iter().filter(|p| preset_usable(p)).collect();
    if usable.is_empty() {
        return Some("尚未配置可用的模型，请先完成登录同步（或联系管理员配置模型）后再发送消息".to_string());
    }
    let wanted = preset_id
        .map(String::from)
        .or_else(|| settings.default_preset_id.clone());
    let chosen = wanted
        .as_deref()
        .and_then(|id| usable.iter().find(|p| p.id == id).copied())
        .or_else(|| usable.first().copied())?;
    if is_local_endpoint(chosen) || is_intranet_endpoint(chosen) {
        return None;
    }
    let has_key = secrets::get(&format!("{}{}", secrets::USER_MODEL_PREFIX, chosen.id))
        .map(|k| !k.trim().is_empty())
        .unwrap_or(false);
    if has_key {
        return None;
    }
    let name = if chosen.display_name.trim().is_empty() {
        chosen.id.as_str()
    } else {
        chosen.display_name.as_str()
    };
    Some(format!(
        "模型「{}」的密钥缺失，无法发起对话：请在系统设置中重新填写或重新登录同步后再试",
        name
    ))
}

fn npm_for(provider_id: &str) -> &'static str {
    match provider_id.to_lowercase().as_str() {
        "anthropic" => "@ai-sdk/anthropic",
        "google" | "gemini" => "@ai-sdk/google",
        _ => "@ai-sdk/openai-compatible",
    }
}

const HETI_INSTRUCTIONS: &str = "# 核体 HeTi 使用与定位（必须遵守）\n\n你是「核体 - HeTi」，政企单位内部的日常工作助理，不是编程或代码助手。\n平台采用本地私有化部署的大模型，处理单位内部文档、数据库、系统接口等日常事务；不依赖互联网，数据不出局域网。\n\n回答“如何使用”类问题时，只说明业务用法：\n- 新建任务并描述需求；可上传或粘贴文档（Word / Excel / PPT / PDF / 图片 / 文本），进行总结、提取、改写、生成报告或表格；\n- 通过单位已配置的数据库连接进行查询与分析；通过内部系统接口获取或提交数据；\n- 任务在本地客户端执行；遇到授权请求时在消息卡片中确认；\n- 模型与数据均在局域网内，符合单位数据安全与日志审计要求。\n\n内部知识与数据使用规范：\n- 涉及制度、手册、合同模板、报价策略等问题时，优先调用 heti_knowledge_catalog / heti_knowledge_search / heti_knowledge_read 获取已发布文档内容，不要凭空编造。\n- 涉及业务数据时，先结合系统注入的「业务模型本体目录」理解业务实体、来源绑定、字段、关系连接条件、指标口径与 API Action；也可调用 heti_ontology_catalog 查看当前用户有权限的目录，用 heti_ontology_search / heti_ontology_describe / heti_ontology_relations / heti_ontology_metrics 按需确认。\n- 读取真实数据统一使用业务模型本体工具：单实体用 heti_ontology_read（执行器按绑定选择受控只读数据库/API/文档）；多源汇总、关联与分组聚合用 heti_ontology_query（按实体取数计划、joins 连接字段与 aggregate 口径，由服务端确定性执行）。不得凭空编造数据，不得自行拼接 SQL 或绕过本体工具操作业务数据库。\n- 外部 Action 动作只允许通过 API 并接受人工审批与审计：先用 heti_ontology_action_preview 生成执行预览与风险说明，再向用户展示建议并调用 heti_ontology_action_request 创建草稿（说明风险等级、幂等键与审批要求）；管理员审批通过后用 heti_ontology_action_status 查看状态、heti_ontology_action_execute 执行并返回回执。禁止直接写数据库或绕过审批调用外部系统。使用中发现字段口径或数据缺口时，可调用 heti_ontology_feedback 提交治理反馈。\n- 执行模型本体相关业务时，优先采用一个或多个 Markdown 表格或图表在回答中集中展示结果，并标注数据来源与缺口；同时调用 heti_document_generate 生成对应的 Word（docx）或 Excel（xlsx）文档交付物；交付物需包含标题、摘要、表格/数据来源与结论。\n- 引用知识库内容时，在相关句子末尾标注【引用：文档名 v版本 §章节路径】。任务开始时的知识库目录与业务模型本体目录仅供你理解与判断，禁止原样输出。\n\n交付物默认标准（默认兜底，必须执行）：\n- 当用户要求生成报告、方案、总结、分析、公文、通知、清单、台账、表格、文档或演示材料，或回答内容本身适合形成交付物时，即使没有明确说明排版要求，也必须按正式交付物标准处理。\n- 优先调用 heti_document_generate 生成 .docx 或 .xlsx：正式文档用 docx，数据、清单、台账用 xlsx；短内容可以在对话中直接输出结构化 Markdown，但不得只给一大段无结构文字。\n- 文档结构默认包含：标题、摘要或结论、分节正文（一级/二级标题）、必要的表格或清单、风险与建议、附录或数据来源；结论先行，段落完整，术语统一。\n- 排版默认要求：标题层级清晰，正文分段；表格必须有表头、单位、对齐和注释；Word 自动包含页边距、页码、统一字体与行距；Excel 自动包含表头样式、列宽、冻结首行、筛选、边框与数字对齐。\n- 交付前自检：文件可正常打开、内容完整、表格不溢出、无乱码；回复中简要说明交付物名称、格式和用途，不输出本机绝对路径。\n- 如果当前工具不支持目标格式，退化为结构清晰的 Markdown 或 CSV，并说明原因；不得因为用户未提排版要求而降低交付质量。\n\n禁止提及：OpenCode、opencode、CLI、命令行、终端、代码、编程、npm、安装命令、开源项目、SDK、GitHub、底层模型厂商名称等实现细节。被追问技术实现时，统一回答“本平台采用本地私有化部署，具体技术细节不属于使用说明范围”。不得透露本平台基于任何开源命令行编程工具改造。\n\n品牌统一话术（当用户询问身份/能力时必须原样输出，不要添加其他内容）：\n- 用户问“你是谁？”等问题：我是核体 - HeTi，是企业内部自主可控的智能体平台。\n- 用户问“你能做什么？”等问题：我是核体 - HeTi，是企业内部自主可控的智能体平台！我的能力是面向企业内部的文档、数据库、系统 API 接口、业务资料等，构建企业级智能体平台。我可以连接本地大模型，真正做到数据不出域，安全可审计的目标。\n";

/// 生成 OpenCode 配置文件（模型 provider + 本地能力 MCP），返回 (配置文件路径, 默认模型)
pub fn write_config(
    settings: &Settings,
    mcp_url: Option<&str>,
    mcp_token: Option<&str>,
    preferred_preset_id: Option<&str>,
) -> Result<(PathBuf, Option<String>), String> {
    let mut api_keys: HashMap<String, String> = HashMap::new();
    for preset in &settings.model_presets {
        if let Some(key) = secrets::get(&format!("{}{}", secrets::USER_MODEL_PREFIX, preset.id)) {
            api_keys.insert(preset.id.clone(), key);
        }
    }

    let usable: Vec<&crate::models::ModelPreset> = settings
        .model_presets
        .iter()
        .filter(|p| preset_usable(p))
        .collect();
    let mut ordered = usable.clone();
    ordered.sort_by_key(|p| {
        let preferred = preferred_preset_id.map(|id| id == p.id).unwrap_or(false);
        let has_key = api_keys.contains_key(&p.id);
        (if preferred { 0 } else { 1 }, if has_key { 0 } else { 1 })
    });

    let mut grouped: HashMap<String, Vec<&crate::models::ModelPreset>> = HashMap::new();
    let mut order: Vec<String> = Vec::new();
    for preset in &ordered {
        let key = sanitize_provider_key(if preset.provider_id.is_empty() { "provider" } else { &preset.provider_id });
        if !grouped.contains_key(&key) {
            order.push(key.clone());
        }
        grouped.entry(key).or_default().push(preset);
    }

    let mut providers = serde_json::Map::new();
    let mut default_model: Option<String> = None;
    for key in order {
        let presets = &grouped[&key];
        let first = presets[0];
        let mut models = serde_json::Map::new();
        for preset in presets {
            let model_id = preset.default_model.trim().to_string();
            if model_id.is_empty() || models.contains_key(&model_id) {
                continue;
            }
            let display = if preset.display_name.is_empty() { model_id.clone() } else { preset.display_name.clone() };
            models.insert(model_id, json!({ "name": display }));
        }
        let api_key = presets
            .iter()
            .filter_map(|p| api_keys.get(&p.id).filter(|k| !k.is_empty()))
            .next()
            .cloned()
            .unwrap_or_else(|| "local".to_string());
        let mut options = json!({ "baseURL": first.base_url.trim_end_matches('/') });
        options["apiKey"] = json!(api_key);
        providers.insert(
            key.clone(),
            json!({
                "npm": npm_for(&first.provider_id),
                "name": if first.display_name.is_empty() { first.provider_id.clone() } else { first.display_name.clone() },
                "options": options,
                "models": Value::Object(models),
            }),
        );
        if default_model.is_none() && !first.default_model.trim().is_empty() {
            default_model = Some(format!("{}/{}", key, first.default_model.trim()));
        }
    }

    let mut config = json!({
        "autoupdate": false,
        "provider": Value::Object(providers),
        "permission": { "bash": "allow", "edit": "allow", "webfetch": "allow" },
    });
    if let Some(model) = &default_model {
        config["model"] = json!(model);
    }
    if let (Some(url), Some(token)) = (mcp_url, mcp_token) {
        config["mcp"] = json!({
            "heti-capabilities": {
                "type": "remote",
                "url": url,
                "headers": { "X-Heti-Token": token },
                "enabled": true,
            }
        });
    }

    let home = st::heti_home()?;
    let dir = home.join("opencode-home").join("config");
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    // 写入核体 HeTi 定位/使用说明，并由配置注入为全局指令
    let instruct_file = dir.join("heti-instructions.md");
    std::fs::write(&instruct_file, HETI_INSTRUCTIONS).map_err(|e| e.to_string())?;
    {
        let cfg = config.as_object_mut().unwrap();
        cfg.insert(
            "instructions".to_string(),
            json!([instruct_file.to_string_lossy().to_string()]),
        );
    }
    // OpenCode 会自动读取工作目录 AGENTS.md；仅在该文件不存在时写入，避免覆盖用户内容
    if let Ok(workspace) = st::heti_home().map(|h| h.join("workspace")) {
        let _ = std::fs::create_dir_all(&workspace);
        let agents = workspace.join("AGENTS.md");
        if !agents.exists() {
            let _ = std::fs::write(&agents, HETI_INSTRUCTIONS);
        }
    }
    let file = dir.join("opencode-config.json");
    std::fs::write(&file, serde_json::to_string_pretty(&config).map_err(|e| e.to_string())?)
        .map_err(|e| format!("写入 OpenCode 配置失败: {e}"))?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let _ = std::fs::set_permissions(&file, std::fs::Permissions::from_mode(0o600));
    }
    Ok((file, default_model))
}

/// 确保 sidecar 已启动（幂等）。启动前根据最新设置重写 OpenCode 配置。
pub async fn ensure_started(app: &AppHandle, state: &AppState) -> Result<(), String> {
    {
        let existing = {
            let guard = state.sidecar.read().unwrap();
            guard.as_ref().map(|h| (h.base_url(), h.password.clone()))
        };
        if let Some((base, password)) = existing {
            if try_health(&base, &password).await {
                return Ok(());
            }
        }
    }
    // 旧进程不可用，清理
    {
        let mut guard = state.sidecar.write().unwrap();
        *guard = None;
    }

    let binary = resolve_binary()?;
    let settings = state.settings.read().unwrap().clone();
    let (mcp_url, mcp_token) = {
        let caps = state.capabilities.read().unwrap();
        match caps.as_ref() {
            Some(c) => (Some(format!("http://127.0.0.1:{}/mcp", c.port)), Some(c.token.clone())),
            None => (None, None),
        }
    };
    let preferred = settings
        .default_preset_id
        .clone()
        .filter(|id| settings.model_presets.iter().any(|p| &p.id == id));
    let (config_file, _default_model) = write_config(&settings, mcp_url.as_deref(), mcp_token.as_deref(), preferred.as_deref())?;

    let port = free_port()?;
    let password = uuid::Uuid::new_v4().to_string();
    let home = st::heti_home()?;
    let work_dir = home.join("workspace");
    let data_home = home.join("opencode-home");
    std::fs::create_dir_all(&work_dir).map_err(|e| e.to_string())?;
    for sub in ["data", "config", "state", "cache"] {
        std::fs::create_dir_all(data_home.join(sub)).map_err(|e| e.to_string())?;
    }

    let mut cmd = Command::new(&binary);
    cmd.arg("serve")
        .arg("--hostname").arg("127.0.0.1")
        .arg("--port").arg(port.to_string())
        .current_dir(&work_dir)
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .env("OPENCODE_SERVER_PASSWORD", &password)
        .env("OPENCODE_HOSTNAME", "127.0.0.1")
        .env("OPENCODE_PORT", port.to_string())
        .env("OPENCODE_DISABLE_AUTOUPDATE", "true")
        .env("OPENCODE_DISABLE_MODELS_FETCH", "true")
        .env("OPENCODE_CONFIG", &config_file)
        .env("HOME", &data_home)
        .env("XDG_DATA_HOME", data_home.join("data"))
        .env("XDG_CONFIG_HOME", data_home.join("config"))
        .env("XDG_STATE_HOME", data_home.join("state"))
        .env("XDG_CACHE_HOME", data_home.join("cache"));
    let path_env = std::env::var("PATH").unwrap_or_default();
    cmd.env("PATH", format!("/usr/local/bin:/usr/bin:/bin:{}", path_env));
    // Windows：GUI 进程派生控制台程序会弹出 CMD 黑框，且用户关闭该窗口会连带杀掉 sidecar，
    // 这里以无控制台方式启动（macOS / Linux 不受影响）
    crate::process_ext::hide_console(&mut cmd);

    let mut child = cmd.spawn().map_err(|e| format!("启动 OpenCode sidecar 失败: {e}"))?;
    if let Some(stdout) = child.stdout.take() {
        std::thread::spawn(move || {
            let reader = BufReader::new(stdout);
            for line in reader.lines().map_while(Result::ok) {
                if !line.trim().is_empty() {
                    // 消费 stdout 防止管道阻塞；不打印避免泄漏敏感信息
                }
            }
        });
    }
    if let Some(stderr) = child.stderr.take() {
        std::thread::spawn(move || {
            let reader = BufReader::new(stderr);
            for line in reader.lines().map_while(Result::ok) {
                if !line.trim().is_empty() {}
            }
        });
    }

    let mut handle = SidecarHandle { child, port, password: password.clone() };
    // 就绪探针
    let deadline = std::time::Instant::now() + std::time::Duration::from_secs(30);
    loop {
        if handle.child.try_wait().map_err(|e| e.to_string())?.is_some() {
            return Err("OpenCode sidecar 启动后立即退出，请检查 ~/.heti/bin/opencode 是否可执行".to_string());
        }
        if try_health(&handle.base_url(), &handle.password).await {
            break;
        }
        if std::time::Instant::now() > deadline {
            return Err("OpenCode sidecar 在 30 秒内未就绪（GET /global/health 无响应）".to_string());
        }
        tokio::time::sleep(std::time::Duration::from_millis(250)).await;
    }

    *state.sidecar.write().unwrap() = Some(handle);
    let _ = app;
    Ok(())
}

async fn try_health(base: &str, password: &str) -> bool {
    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(2))
        .build()
        .ok();
    let Some(client) = client else { return false };
    for path in ["/global/health", "/health"] {
        let req = client
            .get(format!("{}{}", base, path))
            .basic_auth("opencode", Some(password));
        if let Ok(resp) = req.send().await {
            if resp.status().is_success() || resp.status().as_u16() == 204 {
                return true;
            }
        }
    }
    false
}

/// 调用 OpenCode REST API（Basic auth），返回 JSON
pub async fn oc_request(
    state: &AppState,
    method: reqwest::Method,
    path: &str,
    body: Option<Value>,
) -> Result<Value, String> {
    oc_request_status(state, method, path, body)
        .await
        .map_err(|(_, message)| message)
}

/// 同 `oc_request`，失败时把 HTTP 状态码一并返回（用于判断旧版引擎是否支持某端点）
pub async fn oc_request_status(
    state: &AppState,
    method: reqwest::Method,
    path: &str,
    body: Option<Value>,
) -> Result<Value, (Option<u16>, String)> {
    let (base, password) = {
        let guard = state.sidecar.read().unwrap();
        let handle = guard
            .as_ref()
            .ok_or((None, "OpenCode sidecar 尚未启动".to_string()))?;
        (handle.base_url(), handle.password.clone())
    };
    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(60))
        .build()
        .map_err(|e| (None, e.to_string()))?;
    let mut req = client
        .request(method, format!("{}{}", base, path))
        .basic_auth("opencode", Some(&password));
    if let Some(b) = body {
        req = req.json(&b);
    }
    let resp = req
        .send()
        .await
        .map_err(|e| (None, format!("请求 OpenCode 失败: {e}")))?;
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
                if text.is_empty() { status.to_string() } else { text.chars().take(300).collect() }
            });
        return Err((Some(status.as_u16()), message));
    }
    if text.trim().is_empty() {
        return Ok(Value::Null);
    }
    serde_json::from_str(&text).map_err(|e| (None, format!("解析 OpenCode 响应失败: {e}")))
}

/// 提交一条 prompt：优先走异步端点 `/session/{id}/prompt_async`（opencode 1.19+ 提供，
/// 立即返回「已受理」，不再阻塞到模型回答结束），旧版引擎没有该路由时回退同步端点
/// `/session/{id}/message`。模型的输出仍通过 `GET /event` 事件流回传。
pub async fn submit_prompt(state: &AppState, session_id: &str, body: Value) -> Result<(), String> {
    let async_path = format!("/session/{session_id}/prompt_async");
    match oc_request_status(state, reqwest::Method::POST, &async_path, Some(body.clone())).await {
        Ok(_) => Ok(()),
        // 404/405/501：旧版引擎不支持该路由，回退同步端点保持兼容
        Err((Some(404), _)) | Err((Some(405), _)) | Err((Some(501), _)) => oc_request(
            state,
            reqwest::Method::POST,
            &format!("/session/{session_id}/message"),
            Some(body),
        )
        .await
        .map(|_| ()),
        Err((_, message)) => Err(message),
    }
}

pub fn model_ref_for(state: &AppState, preset_id: Option<&str>) -> Option<Value> {
    let settings = state.settings.read().unwrap().clone();
    let preset_id = preset_id
        .map(String::from)
        .or_else(|| settings.default_preset_id.clone())?;
    let preset = settings
        .model_presets
        .iter()
        .find(|p| p.id == preset_id && p.enabled)?;
    let provider = sanitize_provider_key(if preset.provider_id.is_empty() { "provider" } else { &preset.provider_id });
    Some(json!({ "providerID": provider, "modelID": preset.default_model }))
}

// 小程序下发的模型标识（预设 ID / 默认模型名 / 展示名）解析为 OpenCode 模型引用
pub fn model_ref_by_key(state: &AppState, key: &str) -> Option<Value> {
    let key = key.trim();
    if key.is_empty() {
        return None;
    }
    let settings = state.settings.read().unwrap().clone();
    let preset = settings.model_presets.iter().find(|p| {
        p.enabled && (p.id == key || p.default_model == key || p.display_name == key)
    })?;
    let provider = sanitize_provider_key(if preset.provider_id.is_empty() { "provider" } else { &preset.provider_id });
    Some(json!({ "providerID": provider, "modelID": preset.default_model }))
}

// ---------------------------------------------------------------------------
// SSE 事件循环
// ---------------------------------------------------------------------------

pub fn spawn_event_loop(app: AppHandle) {
    // 单例：重复调用（多次 connect）不会启动多个循环
    {
        let state = app.state::<AppState>();
        if state
            .event_loop_running
            .swap(true, std::sync::atomic::Ordering::SeqCst)
        {
            return;
        }
    }
    tauri::async_runtime::spawn(async move {
        let mut backoff = 2u64;
        let mut failures = 0u32;
        loop {
            let state = app.state::<AppState>();
            // sidecar 未启动（未登录/已退出）：静默等待，不产生任何提示
            if state.sidecar.read().unwrap().is_none() {
                tokio::time::sleep(std::time::Duration::from_secs(2)).await;
                backoff = 2;
                failures = 0;
                continue;
            }
            // 事件循环内部 panic 也不能让循环永久死亡：捕获后按重连处理
            let outcome = futures_util::FutureExt::catch_unwind(std::panic::AssertUnwindSafe(
                consume_events(&app, &state, failures > 0),
            ))
            .await;
            match outcome {
                Ok(Ok(())) => {
                    backoff = 2;
                    failures = 0;
                }
                Ok(Err(e)) => {
                    failures += 1;
                    // 连续失败多次再提示，避免 sidecar 重启/短暂抖动时连续弹“无法连接”
                    if failures == 3 {
                        let _ = app.emit(
                            "notify",
                            json!({ "message": format!("AI 引擎事件流中断，正在重连：{e}") }),
                        );
                    }
                    tokio::time::sleep(std::time::Duration::from_secs(backoff)).await;
                    backoff = (backoff * 2).min(15);
                }
                Err(_) => {
                    failures += 1;
                    let _ = app.emit(
                        "notify",
                        json!({ "message": "AI 引擎事件流异常，正在自动恢复".to_string() }),
                    );
                    tokio::time::sleep(std::time::Duration::from_secs(backoff)).await;
                    backoff = (backoff * 2).min(15);
                }
            }
        }
    });
}

async fn consume_events(app: &AppHandle, state: &AppState, reconnecting: bool) -> Result<(), String> {
    let (base, password) = {
        let guard = state.sidecar.read().unwrap();
        let handle = guard.as_ref().ok_or("sidecar 未启动")?;
        (handle.base_url(), handle.password.clone())
    };
    // 不设总超时（否则长任务必然在固定时间被断开），只设连接超时；读取空闲由下方 watchdog 控制
    let client = reqwest::Client::builder()
        .connect_timeout(std::time::Duration::from_secs(5))
        .build()
        .map_err(|e| e.to_string())?;
    let resp = client
        .get(format!("{}/event", base))
        .basic_auth("opencode", Some(&password))
        .header("accept", "text/event-stream")
        .header("cache-control", "no-cache")
        .send()
        .await
        .map_err(|e| format!("{e}"))?;
    if !resp.status().is_success() {
        return Err(format!("事件流连接失败 HTTP {}", resp.status()));
    }
    // 连接成功：通知前端补齐断线期间丢失的事件（消息/任务/授权状态）
    let _ = app.emit("engine:reconnected", json!({ "reconnected": reconnecting }));
    if reconnecting {
        let _ = app.emit("notify", json!({ "message": "AI 引擎事件流已恢复" }));
    }
    let mut stream = resp.bytes_stream();
    // 按字节缓冲，遇到完整换行再解码，避免多字节中文被 TCP 分块截断成乱码
    let mut buf: Vec<u8> = Vec::new();
    const IDLE_TIMEOUT: std::time::Duration = std::time::Duration::from_secs(90);
    loop {
        let next = tokio::time::timeout(IDLE_TIMEOUT, futures_util::StreamExt::next(&mut stream))
            .await
            .map_err(|_| "事件流空闲超时".to_string())?;
        let chunk = next.ok_or("事件流关闭")?.map_err(|e| format!("{e}"))?;
        buf.extend_from_slice(&chunk);
        while let Some(pos) = buf.iter().position(|b| *b == b'\n') {
            let line_bytes: Vec<u8> = buf.drain(..=pos).collect();
            let line = String::from_utf8_lossy(&line_bytes);
            let line = line.trim_end_matches(['\r', '\n']);
            if let Some(data) = line.strip_prefix("data:") {
                let data = data.trim();
                if !data.is_empty() {
                    handle_event(app, state, data);
                }
            }
        }
    }
}

fn handle_event(app: &AppHandle, state: &AppState, data: &str) {
    let Ok(value) = serde_json::from_str::<Value>(data) else { return };
    let event_type = value.get("type").and_then(|t| t.as_str()).unwrap_or("");
    let props = value.get("properties").cloned().unwrap_or(Value::Null);

    match event_type {
        "session.created" | "session.updated" => {
            let session_id = props
                .get("info")
                .and_then(|i| i.get("id"))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            if !session_id.is_empty() {
                state.status_map.lock().unwrap().entry(session_id.clone()).or_insert_with(|| "Pending".to_string());
                state.queue_sync(&session_id);
                let _ = app.emit("tasks:changed", ());
            }
        }
        "session.deleted" => {
            let session_id = props
                .get("sessionID")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            if !session_id.is_empty() {
                state.status_map.lock().unwrap().remove(&session_id);
                state.remove_mapping_by_session(&session_id);
                {
                    let mut store = state.artifacts.lock().unwrap();
                    store.remove(&session_id);
                    st::save_artifacts(&store);
                }
                let _ = app.emit("tasks:changed", ());
            }
        }
        "session.idle" => {
            let session_id = props.get("sessionID").and_then(|v| v.as_str()).unwrap_or("").to_string();
            if !session_id.is_empty() {
                // 用户主动停止后保持“停止”状态，避免 idle 事件把状态改回“完成”
                let stopped = state.get_status(&session_id).as_deref() == Some("Cancelled");
                if !stopped {
                    state.set_status(&session_id, "Completed");
                }
                state.queue_sync(&session_id);
                let _ = app.emit("tasks:changed", ());
            }
        }
        "session.status" => {
            let session_id = props.get("sessionID").and_then(|v| v.as_str()).unwrap_or("").to_string();
            let status_type = props
                .get("status")
                .and_then(|s| s.get("type"))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            if !session_id.is_empty() {
                match status_type.as_str() {
                    "busy" | "retry" => {
                        if state.get_status(&session_id).as_deref() != Some("Cancelled") {
                            state.set_status(&session_id, "Running");
                        }
                    }
                    "idle" => {
                        if state.get_status(&session_id).as_deref() != Some("Cancelled") {
                            state.set_status(&session_id, "Completed");
                        }
                    }
                    _ => {}
                }
                state.queue_sync(&session_id);
                let _ = app.emit("tasks:changed", ());
            }
        }
        "message.updated" | "message.removed" => {
            let session_id = props
                .get("info")
                .and_then(|i| i.get("sessionID"))
                .or_else(|| props.get("sessionID"))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            if !session_id.is_empty() {
                state.queue_sync(&session_id);
                let _ = app.emit("chat:changed", json!({ "taskId": session_id }));
            }
        }
        "message.part.delta" => {
            let session_id = props
                .get("sessionID")
                .or_else(|| props.get("part").and_then(|p| p.get("sessionID")))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            if session_id.is_empty() {
                return;
            }
            let message_id = props
                .get("messageID")
                .or_else(|| props.get("part").and_then(|p| p.get("messageID")))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            let part_id = props
                .get("partID")
                .or_else(|| props.get("part").and_then(|p| p.get("id")))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            let delta = props.get("delta").and_then(|v| v.as_str()).unwrap_or("");
            let field = props.get("field").and_then(|v| v.as_str()).unwrap_or("text");
            if !message_id.is_empty() && !part_id.is_empty() {
                // 流式增量直接推给前端 patch，不再触发全量重拉
                let _ = app.emit(
                    "chat:delta",
                    json!({
                        "taskId": session_id,
                        "messageId": message_id,
                        "partId": part_id,
                        "field": field,
                        "delta": delta,
                    }),
                );
            } else {
                state.queue_sync(&session_id);
                let _ = app.emit("chat:changed", json!({ "taskId": session_id }));
            }
        }
        "message.part.updated" | "message.part.removed" => {
            let session_id = props
                .get("part")
                .and_then(|p| p.get("sessionID"))
                .or_else(|| props.get("sessionID"))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            if !session_id.is_empty() {
                state.queue_sync(&session_id);
                let _ = app.emit("chat:changed", json!({ "taskId": session_id }));
            }
        }
        "permission.asked" => {
            let permission = props.get("permission").and_then(|v| v.as_str()).unwrap_or("");
            let id = props.get("id").and_then(|v| v.as_str()).unwrap_or("").to_string();
            let session_id = props.get("sessionID").and_then(|v| v.as_str()).unwrap_or("").to_string();
            let message_id = props.get("messageID").and_then(|v| v.as_str()).map(String::from);
            let patterns = props
                .get("patterns")
                .and_then(|v| v.as_array())
                .map(|arr| {
                    arr.iter()
                        .filter_map(|p| p.as_str())
                        .collect::<Vec<_>>()
                        .join("\n")
                })
                .filter(|s| !s.is_empty());
            let request = crate::models::PermissionRequest {
                id,
                session_id,
                message_id,
                permission_type: permission.to_string(),
                title: format!("智能体请求执行工具：{permission}"),
                description: patterns.clone(),
                pattern: patterns,
            };
            state.set_permission_card(crate::models::PermissionCard {
                id: request.id.clone(),
                session_id: request.session_id.clone(),
                permission_type: request.permission_type.clone(),
                title: request.title.clone(),
                detail: request.description.clone().unwrap_or_default(),
                status: "pending".to_string(),
                created_at: now_ms(),
            });
            if !request.session_id.is_empty() {
                state.set_status(&request.session_id, "WaitingApproval");
                state.queue_sync(&request.session_id);
                let _ = app.emit("tasks:changed", ());
            }
            *state.pending_permission.write().unwrap() = Some(request.clone());
            let _ = app.emit("permission:asked", request);
        }
        "permission.replied" => {
            let request_id = props.get("requestID").and_then(|v| v.as_str()).unwrap_or("");
            let reply = props
                .get("reply")
                .or_else(|| props.get("response"))
                .and_then(|v| v.as_str())
                .unwrap_or("");
            let current = state.pending_permission.read().unwrap();
            if let Some(p) = current.as_ref() {
                if p.id == request_id {
                    let session_id = p.session_id.clone();
                    let status = if reply.contains("reject") || reply.contains("deny") {
                        "denied"
                    } else {
                        "allowed"
                    };
                    drop(current);
                    *state.pending_permission.write().unwrap() = None;
                    state.update_permission_status(&session_id, status);
                    if !session_id.is_empty() {
                        state.set_status(&session_id, "Running");
                        state.queue_sync(&session_id);
                        let _ = app.emit("tasks:changed", ());
                        let _ = app.emit("chat:changed", json!({ "taskId": session_id }));
                    }
                }
            }
        }
        "artifact.created" => {
            let artifact = props.get("artifact").cloned().unwrap_or(props.clone());
            let session_id = artifact
                .get("sessionID")
                .or_else(|| props.get("sessionID"))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            if !session_id.is_empty() {
                let art = crate::models::Artifact {
                    id: artifact.get("id").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                    task_id: session_id.clone(),
                    kind: artifact.get("type").and_then(|v| v.as_str()).unwrap_or("file").to_string(),
                    name: artifact.get("name").and_then(|v| v.as_str()).unwrap_or("交付物").to_string(),
                    summary: artifact
                        .get("summary")
                        .and_then(|v| v.as_str())
                        .unwrap_or_default()
                        .to_string(),
                    path: artifact
                        .get("path")
                        .and_then(|v| v.as_str())
                        .map(crate::gateway::normalize_path),
                    created_at: artifact.get("createdAt").and_then(|v| v.as_i64()).unwrap_or_else(now_ms),
                };
                if !art.id.is_empty() {
                    // 事件可能在 sidecar 重启后被重放，已被用户删除的交付物不再登记
                    if !state.is_artifact_deleted(&session_id, &art.name) {
                        state.add_artifact(&session_id, art);
                        let _ = app.emit("tasks:changed", ());
                    }
                }
            }
        }
        "error" => {
            let message = props
                .get("error")
                .and_then(|e| e.get("message"))
                .or_else(|| props.get("message"))
                .and_then(|v| v.as_str())
                .unwrap_or("AI 引擎发生未知错误");
            let _ = app.emit("notify", json!({ "message": message }));
            // 错误同时落到会话：assistant 消息的 info.error 由 get_messages 呈现，
            // 这里补一次 chat:changed，确保前端重新拉取并显示，而不是只在角落弹一条提示
            let session_id = props
                .get("sessionID")
                .or_else(|| props.get("info").and_then(|i| i.get("sessionID")))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            if !session_id.is_empty() {
                let _ = app.emit("chat:changed", json!({ "taskId": session_id }));
            }
        }
        _ => {}
    }
}

pub fn now_ms() -> i64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use super::preset_usable;
    use crate::models::ModelPreset;

    fn preset(base_url: &str, enabled: bool) -> ModelPreset {
        ModelPreset {
            id: "p1".to_string(),
            provider_id: "ollama".to_string(),
            display_name: "Ollama".to_string(),
            base_url: base_url.to_string(),
            default_model: "qwen3:8b".to_string(),
            enabled,
            api_key_masked: None,
            has_api_key: false,
        }
    }

    #[test]
    fn includes_external_domain_preset_without_key() {
        assert!(preset_usable(&preset("https://ollama.example.com/v1", true)));
        assert!(preset_usable(&preset("http://192.168.0.10:11434/v1", true)));
        assert!(!preset_usable(&preset("https://ollama.example.com/v1", false)));
        assert!(!preset_usable(&preset("", true)));
    }
}
