// MCP JSON-RPC 2.0 服务端（axum，POST /mcp，X-Heti-Token / Bearer 鉴权）
// 镜像旧 Kotlin CapabilityServer：initialize / ping / tools/list / tools/call
use super::{api_tools, db_tools, docs, image, knowledge, ontology};
use crate::models::Settings;
use crate::{secrets, settings as st};
use axum::extract::State;
use axum::http::{HeaderMap, Method, StatusCode};
use axum::response::{IntoResponse, Response};
use axum::routing::post;
use axum::{Json, Router};
use serde_json::{json, Value};
use std::sync::Arc;

pub struct McpState {
    pub token: String,
}

pub async fn start(token: String) -> Result<u16, String> {
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
        .await
        .map_err(|e| format!("能力服务端口绑定失败: {e}"))?;
    let port = listener
        .local_addr()
        .map_err(|e| e.to_string())?
        .port();
    let state = Arc::new(McpState { token });
    let app = Router::new()
        .route("/mcp", post(handle_mcp).get(handle_get).delete(handle_delete))
        .with_state(state);
    tauri::async_runtime::spawn(async move {
        let _ = axum::serve(listener, app).await;
    });
    Ok(port)
}

async fn handle_get() -> Response {
    // 无状态 MCP 服务不提供独立 SSE 流
    (
        StatusCode::METHOD_NOT_ALLOWED,
        [(axum::http::header::CONTENT_TYPE, "application/json")],
        json!({ "error": "method not allowed" }).to_string(),
    )
        .into_response()
}

async fn handle_delete() -> Response {
    (StatusCode::OK, [(axum::http::header::CONTENT_TYPE, "application/json")], String::new()).into_response()
}

async fn handle_mcp(State(state): State<Arc<McpState>>, headers: HeaderMap, method: Method, body: Option<Json<Value>>) -> Response {
    if method != Method::POST {
        return error_response(StatusCode::METHOD_NOT_ALLOWED, json!({ "error": "method not allowed" }));
    }
    let provided = headers
        .get("x-heti-token")
        .and_then(|v| v.to_str().ok())
        .map(String::from)
        .or_else(|| {
            headers
                .get("authorization")
                .and_then(|v| v.to_str().ok())
                .and_then(|v| v.strip_prefix("Bearer "))
                .map(String::from)
        });
    match provided {
        Some(token) if token == state.token => {}
        _ => return error_response(StatusCode::UNAUTHORIZED, json!({ "error": "unauthorized" })),
    }
    let Some(Json(req)) = body else {
        return error_response(
            StatusCode::BAD_REQUEST,
            json!({ "jsonrpc": "2.0", "id": null, "error": { "code": -32700, "message": "parse error" } }),
        );
    };
    let id = req.get("id").cloned().unwrap_or(Value::Null);
    let method_name = req.get("method").and_then(|v| v.as_str()).unwrap_or("").to_string();
    let params = req.get("params").cloned().unwrap_or(json!({}));

    match method_name.as_str() {
        "initialize" => {
            let protocol = params
                .get("protocolVersion")
                .and_then(|v| v.as_str())
                .unwrap_or("2024-11-05");
            ok_response(json!({
                "jsonrpc": "2.0",
                "id": id,
                "result": {
                    "protocolVersion": protocol,
                    "capabilities": { "tools": {} },
                    "serverInfo": { "name": "heti-capabilities", "version": "1.0.0" }
                }
            }))
        }
        "notifications/initialized" | "notifications/cancelled" => {
            (StatusCode::ACCEPTED, [(axum::http::header::CONTENT_TYPE, "application/json")], String::new()).into_response()
        }
        "ping" => ok_response(json!({ "jsonrpc": "2.0", "id": id, "result": {} })),
        "tools/list" => ok_response(json!({ "jsonrpc": "2.0", "id": id, "result": { "tools": tools_json() } })),
        "tools/call" => {
            let name = params.get("name").and_then(|v| v.as_str()).unwrap_or("").to_string();
            let args = params.get("arguments").cloned().unwrap_or(json!({}));
            match call_tool(&name, &args).await {
                Ok(text) => ok_response(json!({
                    "jsonrpc": "2.0",
                    "id": id,
                    "result": {
                        "content": [{ "type": "text", "text": text }],
                        "isError": false
                    }
                })),
                Err(e) => ok_response(json!({
                    "jsonrpc": "2.0",
                    "id": id,
                    "result": {
                        "content": [{ "type": "text", "text": format!("工具执行失败：{e}") }],
                        "isError": true
                    }
                })),
            }
        }
        _ => ok_response(json!({
            "jsonrpc": "2.0",
            "id": id,
            "error": { "code": -32601, "message": format!("method not found: {method_name}") }
        })),
    }
}

fn ok_response(value: Value) -> Response {
    (
        StatusCode::OK,
        [
            (axum::http::header::CONTENT_TYPE, "application/json".to_string()),
            (axum::http::header::HeaderName::from_static("mcp-session-id"), "heti-local".to_string()),
        ],
        value.to_string(),
    )
        .into_response()
}

fn error_response(status: StatusCode, value: Value) -> Response {
    (
        status,
        [(axum::http::header::CONTENT_TYPE, "application/json".to_string())],
        value.to_string(),
    )
        .into_response()
}

fn tool(name: &str, desc: &str, props: Value, required: &[&str]) -> Value {
    let mut input_schema = json!({ "type": "object", "properties": props });
    if !required.is_empty() {
        input_schema["required"] = json!(required);
    }
    json!({ "name": name, "description": desc, "inputSchema": input_schema })
}

fn tools_json() -> Value {
    json!([
        tool("heti_db_list_connections", "列出已配置的数据库连接（名称、类型、主机、只读标记），不返回密码。", json!({}), &[]),
        tool("heti_db_catalog", "列出数据库连接的用途说明与表/视图/字段语义、主外键关系（优先使用，再按需 inspect/query）。", json!({}), &[]),
        tool("heti_db_inspect_schema", "查看数据库表结构：表、列、主键。", json!({
            "connectionId": { "type": "string" }, "tablePattern": { "type": "string" }
        }), &["connectionId"]),
        tool("heti_db_query", "执行只读 SQL（SELECT/EXPLAIN/SHOW/DESCRIBE 等），返回 JSON 结果集，默认最多 200 行。", json!({
            "connectionId": { "type": "string" }, "sql": { "type": "string" }, "maxRows": { "type": "integer" }
        }), &["connectionId", "sql"]),
        tool("heti_db_execute", "在可写连接上执行写操作：首次调用返回预览，确认后传 confirm=true 执行。", json!({
            "connectionId": { "type": "string" }, "sql": { "type": "string" }, "confirm": { "type": "boolean" }
        }), &["connectionId", "sql"]),
        tool("heti_api_list", "列出已配置的外部业务系统 API 连接器与端点。", json!({}), &[]),
        tool("heti_api_catalog", "列出外部接口的语义目录：接口含义、入参 schema、返回结构与错误说明（调用前优先查询）。", json!({}), &[]),
        tool("heti_api_call", "调用外部业务系统 API 端点，参数按端点语义参数传递。", json!({
            "connectorId": { "type": "string" }, "connectorName": { "type": "string" },
            "endpointName": { "type": "string" }, "arguments": { "type": "object" }
        }), &[]),
        tool("heti_document_parse", "解析 DOCX/XLSX/PPTX/PDF/TXT/MD/CSV/JSON 文档为 Markdown 文本；图片会自动走 OCR。", json!({
            "path": { "type": "string" }
        }), &["path"]),
        tool("heti_image_ocr", "对图片执行 OCR 文字识别（中文简体 + 英文）。", json!({
            "path": { "type": "string" }
        }), &["path"]),
        tool("heti_document_generate", "生成经过专业排版的 Word(.docx)/Excel(.xlsx) 交付文档（默认包含标题层级、正文段落、表格样式、页边距、页码或表头样式）；lines 中以 # 开头为标题、- 开头为列表、| 分隔为表格行，其余为正文。用户要求报告/方案/公文/分析/清单/表格等交付物时优先使用。", json!({
            "title": { "type": "string" }, "format": { "type": "string" },
            "lines": { "type": "array", "items": { "type": "string" } }
        }), &["title", "format", "lines"]),
        tool("heti_ontology_catalog", "获取当前用户有权限的业务模型本体目录：业务实体、来源绑定、关系连接条件、指标口径与 API Action（先查目录再按需 describe/read/query）。", json!({}), &[]),
        tool("heti_ontology_search", "在业务模型本体中按关键词检索业务实体、指标、Action 与文档规则资源。", json!({
            "query": { "type": "string" }
        }), &["query"]),
        tool("heti_ontology_describe", "查看指定业务实体的语义、字段、同义词、来源绑定（DB/API/文档）、业务关系与关联文档规则；可指定 ontology 缩小范围。", json!({
            "entity": { "type": "string" }, "ontology": { "type": "string" }
        }), &["entity"]),
        tool("heti_ontology_relations", "查询业务实体之间的可计算关联关系（含连接字段、基数、跨源 ID 对齐），可按深度多跳推导。", json!({
            "entity": { "type": "string" }, "depth": { "type": "integer" }, "ontology": { "type": "string" }
        }), &["entity"]),
        tool("heti_ontology_metrics", "列出业务模型本体中定义的指标与口径（公式、单位、来源实体），汇总分析时遵循统一口径。", json!({}), &[]),
        tool("heti_ontology_read", "按业务实体读取真实数据：执行器依据来源绑定自动选择受控只读数据库/API 端点/文档，返回统一记录、字段映射与证据来源。", json!({
            "entity": { "type": "string" }, "ontology": { "type": "string" },
            "filters": { "type": "object" }, "fields": { "type": "array", "items": { "type": "string" } },
            "limit": { "type": "integer" }, "sourcePreference": { "type": "string" }
        }), &["entity"]),
        tool("heti_ontology_query", "多源聚合查询：按取数计划读取多个业务实体（DB/API/文档），按本体关系或指定字段做确定性 join，并支持分组聚合。", json!({
            "ontology": { "type": "string" },
            "entities": { "type": "array", "items": { "type": "object" } },
            "joins": { "type": "array", "items": { "type": "object" } },
            "aggregate": { "type": "object" },
            "limit": { "type": "integer" }
        }), &["entities"]),
        tool("heti_ontology_action_preview", "预览业务模型本体定义的 API Action：校验参数、生成将调用的端点/URL/风险等级/审批与幂等要求（不实际调用外部 API）。", json!({
            "action": { "type": "string" }, "ontology": { "type": "string" },
            "arguments": { "type": "object" }
        }), &["action"]),
        tool("heti_ontology_action_request", "创建 Action 执行草稿，提交管理员人工审批（指定风险等级、幂等键校验与全链路审计）。", json!({
            "action": { "type": "string" }, "ontology": { "type": "string" },
            "arguments": { "type": "object" }, "reason": { "type": "string" }
        }), &["action"]),
        tool("heti_ontology_action_status", "查询当前用户的 Action 草稿/审批/执行状态与回执。", json!({
            "status": { "type": "string" }
        }), &[]),
        tool("heti_ontology_action_execute", "执行已获管理员审批通过的 Action 请求：仅已审批请求可执行，经 API 调用外部系统并写入审计日志。", json!({
            "requestId": { "type": "string" }
        }), &["requestId"]),
        tool("heti_ontology_feedback", "提交业务模型本体使用反馈（字段纠正/口径建议/数据缺口），供管理员在治理中心跟进。", json!({
            "ontology": { "type": "string" }, "entity": { "type": "string" },
            "actionKey": { "type": "string" }, "kind": { "type": "string" }, "content": { "type": "string" }
        }), &["content"]),
        tool("heti_knowledge_catalog", "获取内部知识库目录：分类、文档标题、摘要与版本（用户问及制度/手册/模板/策略时优先使用）。", json!({}), &[]),
        tool("heti_knowledge_search", "在已发布的内部知识库中检索相关章节，返回文档、版本、章节路径与片段；可按一个或多个标签（逗号分隔）过滤。", json!({
            "query": { "type": "string" }, "limit": { "type": "integer" }, "tags": { "type": "string" }
        }), &["query"]),
        tool("heti_knowledge_read", "按章节 ID 读取知识库章节正文（只读，仅已发布文档）。", json!({
            "sectionId": { "type": "string" }
        }), &["sectionId"]),
        tool("heti_image_generate", "根据文字描述本地生成一张 PNG 图片（品牌卡片风格），返回文件路径。", json!({
            "prompt": { "type": "string" }, "width": { "type": "integer" }, "height": { "type": "integer" },
            "outputName": { "type": "string" }
        }), &["prompt"]),
    ])
}

pub fn load_settings() -> Settings {
    st::load_settings()
}

pub fn db_password(connection_id: &str) -> String {
    secrets::get(&format!("{}{}", secrets::USER_DB_PREFIX, connection_id)).unwrap_or_default()
}

pub fn api_auth_config(connector_id: &str) -> Option<Value> {
    secrets::get(&format!("{}{}", secrets::USER_API_PREFIX, connector_id))
        .and_then(|t| serde_json::from_str(&t).ok())
}

async fn call_tool(name: &str, args: &Value) -> Result<String, String> {
    let arg_str = |key: &str| -> Option<String> {
        args.get(key).and_then(|v| v.as_str()).map(|s| s.trim().to_string()).filter(|s| !s.is_empty())
    };
    let arg_i64 = |key: &str, default: i64| -> i64 { args.get(key).and_then(|v| v.as_i64()).unwrap_or(default) };
    let arg_bool = |key: &str| -> bool { args.get(key).and_then(|v| v.as_bool()).unwrap_or(false) };

    match name {
        "heti_db_list_connections" => db_tools::list_connections().await,
        "heti_db_catalog" => db_tools::catalog().await,
        "heti_db_inspect_schema" => {
            let cid = arg_str("connectionId").ok_or("缺少 connectionId")?;
            let pattern = arg_str("tablePattern");
            db_tools::inspect_schema(&cid, pattern.as_deref()).await
        }
        "heti_db_query" => {
            let cid = arg_str("connectionId").ok_or("缺少 connectionId")?;
            let sql = arg_str("sql").ok_or("缺少 sql")?;
            let max_rows = arg_i64("maxRows", 200).clamp(1, 5000) as usize;
            db_tools::query(&cid, &sql, max_rows).await
        }
        "heti_db_execute" => {
            let cid = arg_str("connectionId").ok_or("缺少 connectionId")?;
            let sql = arg_str("sql").ok_or("缺少 sql")?;
            let confirm = arg_bool("confirm");
            db_tools::execute(&cid, &sql, confirm).await
        }
        "heti_api_list" => api_tools::list().await,
        "heti_api_catalog" => api_tools::catalog().await,
        "heti_api_call" => {
            let mut cid = arg_str("connectorId").unwrap_or_default();
            if cid.is_empty() {
                let cname = arg_str("connectorName").ok_or("缺少 connectorId 或 connectorName")?;
                cid = cname;
            }
            let endpoint = arg_str("endpointName").ok_or("缺少 endpointName")?;
            let arguments = args.get("arguments").cloned().unwrap_or(json!({}));
            api_tools::call(&cid, &endpoint, &arguments).await
        }
        "heti_ontology_catalog" => ontology::catalog().await,
        "heti_ontology_search" => {
            let q = arg_str("query").ok_or("缺少 query")?;
            ontology::search(&q).await
        }
        "heti_ontology_describe" => {
            let entity = arg_str("entity").ok_or("缺少 entity")?;
            ontology::describe(&entity, arg_str("ontology").as_deref()).await
        }
        "heti_ontology_relations" => {
            let entity = arg_str("entity").ok_or("缺少 entity")?;
            let depth = arg_i64("depth", 2).clamp(1, 4) as usize;
            ontology::relations(&entity, depth, arg_str("ontology").as_deref()).await
        }
        "heti_ontology_metrics" => ontology::metrics().await,
        "heti_ontology_read" => {
            let entity = arg_str("entity").ok_or("缺少 entity")?;
            let mut body = serde_json::Map::new();
            body.insert("entity".into(), json!(entity));
            if let Some(ontology) = arg_str("ontology") {
                body.insert("ontology".into(), json!(ontology));
            }
            if let Some(filters) = args.get("filters") {
                body.insert("filters".into(), filters.clone());
            }
            if let Some(fields) = args.get("fields") {
                body.insert("fields".into(), fields.clone());
            }
            if let Some(limit) = args.get("limit") {
                body.insert("limit".into(), limit.clone());
            }
            if let Some(pref) = arg_str("sourcePreference") {
                body.insert("sourcePreference".into(), json!(pref));
            }
            ontology::read(Value::Object(body)).await
        }
        "heti_ontology_query" => {
            let body = args.clone();
            ontology::query(body).await
        }
        "heti_ontology_action_preview" => {
            let action = arg_str("action").ok_or("缺少 action")?;
            let mut body = serde_json::Map::new();
            body.insert("action".into(), json!(action));
            if let Some(ontology) = arg_str("ontology") {
                body.insert("ontology".into(), json!(ontology));
            }
            if let Some(arguments) = args.get("arguments") {
                body.insert("arguments".into(), arguments.clone());
            }
            ontology::action_preview(Value::Object(body)).await
        }
        "heti_ontology_action_request" => {
            let action = arg_str("action").ok_or("缺少 action")?;
            let mut body = serde_json::Map::new();
            body.insert("action".into(), json!(action));
            if let Some(ontology) = arg_str("ontology") {
                body.insert("ontology".into(), json!(ontology));
            }
            if let Some(arguments) = args.get("arguments") {
                body.insert("arguments".into(), arguments.clone());
            }
            if let Some(reason) = arg_str("reason") {
                body.insert("reason".into(), json!(reason));
            }
            ontology::action_request(Value::Object(body)).await
        }
        "heti_ontology_action_status" => ontology::action_requests(arg_str("status").as_deref()).await,
        "heti_ontology_action_execute" => {
            let id = arg_str("requestId").ok_or("缺少 requestId")?;
            ontology::action_execute(&id).await
        }
        "heti_ontology_feedback" => {
            let content = arg_str("content").ok_or("缺少 content")?;
            let mut body = serde_json::Map::new();
            body.insert("content".into(), json!(content));
            if let Some(ontology) = arg_str("ontology") {
                body.insert("ontology".into(), json!(ontology));
            }
            if let Some(entity) = arg_str("entity") {
                body.insert("entity".into(), json!(entity));
            }
            if let Some(action_key) = arg_str("actionKey") {
                body.insert("actionKey".into(), json!(action_key));
            }
            if let Some(kind) = arg_str("kind") {
                body.insert("kind".into(), json!(kind));
            }
            ontology::feedback(Value::Object(body)).await
        }
        "heti_knowledge_catalog" => knowledge::catalog().await,
        "heti_knowledge_search" => {
            let q = arg_str("query").ok_or("缺少 query")?;
            let tags = arg_str("tags");
            knowledge::search(&q, arg_i64("limit", 6) as usize, tags.as_deref()).await
        }
        "heti_knowledge_read" => {
            let sid = arg_str("sectionId").ok_or("缺少 sectionId")?;
            knowledge::read_section(&sid).await
        }
        "heti_image_ocr" => {
            let path = arg_str("path").ok_or("缺少 path")?;
            let text = image::ocr(&path)?;
            Ok(json!({ "path": path, "text": text, "engine": "tesseract chi_sim+eng" }).to_string())
        }
        "heti_document_parse" => {
            let path = arg_str("path").ok_or("缺少 path")?;
            let markdown = docs::parse(&path)?;
            let file_name = std::path::Path::new(&path)
                .file_name()
                .and_then(|n| n.to_str())
                .unwrap_or("document")
                .to_string();
            Ok(json!({ "path": path, "name": file_name, "markdown": markdown.chars().take(30000).collect::<String>() }).to_string())
        }
        "heti_document_generate" => {
            let title = arg_str("title").unwrap_or_else(|| "文档".to_string());
            let format = arg_str("format").unwrap_or_default().to_lowercase();
            let lines: Vec<String> = args
                .get("lines")
                .and_then(|v| v.as_array())
                .map(|arr| arr.iter().filter_map(|l| l.as_str().map(String::from)).collect())
                .unwrap_or_default();
            let artifact_dir = st::heti_home()
                .map(|h| h.join("artifacts").join("capability"))
                .map_err(|e| e)?;
            docs::generate(&title, &format, &lines, &artifact_dir)
        }
        "heti_image_generate" => {
            let prompt = arg_str("prompt").ok_or("缺少 prompt")?;
            let width = arg_i64("width", 1024).clamp(256, 2048) as u32;
            let height = arg_i64("height", 640).clamp(256, 2048) as u32;
            let output_name = arg_str("outputName")
                .map(|n| if n.to_lowercase().ends_with(".png") { n } else { format!("{n}.png") })
                .unwrap_or_else(|| format!("heti-image-{}.png", crate::opencode::now_ms()));
            let dir = st::heti_home()
                .map(|h| h.join("artifacts").join("capability"))
                .map_err(|e| e)?;
            std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
            let path = dir.join(&output_name);
            image::generate(&prompt, width, height, &path)?;
            let size = std::fs::metadata(&path).map(|m| m.len()).unwrap_or(0);
            Ok(json!({
                "name": output_name,
                "path": path.to_string_lossy(),
                "sizeBytes": size,
                "mime": "image/png",
                "message": "图片已生成"
            })
            .to_string())
        }
        _ => Err(format!("未知工具：{name}")),
    }
}
