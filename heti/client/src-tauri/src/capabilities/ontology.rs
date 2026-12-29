// 业务模型本体能力：紧凑实体目录 + 按需查询/多源聚合/API Action 审批执行工具
use crate::{secrets, settings as st};
use serde_json::{json, Map, Value};
use std::time::Duration;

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

fn str_of(v: &Value, key: &str) -> String {
    v.get(key)
        .and_then(|x| x.as_str())
        .map(|s| s.to_string())
        .unwrap_or_default()
}

fn nodes_of(graph: &Value) -> Vec<Value> {
    graph
        .get("nodes")
        .and_then(|v| v.as_array())
        .cloned()
        .unwrap_or_default()
}

fn edges_of(graph: &Value) -> Vec<Value> {
    graph
        .get("edges")
        .and_then(|v| v.as_array())
        .cloned()
        .unwrap_or_default()
}

fn node_kind(v: &Value) -> String {
    str_of(v, "kind").to_lowercase()
}

fn node_name<'a>(nodes: &'a [Value], id: &'a str) -> &'a str {
    nodes
        .iter()
        .find(|n| n.get("id").and_then(|v| v.as_str()) == Some(id))
        .and_then(|n| n.get("name").and_then(|v| v.as_str()))
        .unwrap_or(id)
}

fn field_brief(f: &Value) -> String {
    let name = str_of(f, "name");
    let ftype = str_of(f, "type");
    let note = str_of(f, "note");
    let mut part = format!("{name}({ftype})");
    if !note.is_empty() {
        part.push_str(&format!(":{note}"));
    }
    part
}

/// 紧凑目录：以业务实体/关系/指标/API Action 为核心，而不是堆叠原始资源。
pub async fn catalog() -> Result<String, String> {
    let settings = st::load_settings();
    let mut ontologies = Vec::new();
    for onto in settings.ontologies.iter().take(20) {
        let name = str_of(onto, "name");
        if name.is_empty() {
            continue;
        }
        let graph = onto.get("graph").cloned().unwrap_or(json!({}));
        let nodes = nodes_of(&graph);
        let edges = edges_of(&graph);
        let entities: Vec<Value> = nodes
            .iter()
            .filter(|n| node_kind(n) == "entity")
            .map(|e| {
                let id = str_of(e, "id");
                let bindings: Vec<Value> = edges
                    .iter()
                    .filter(|ed| str_of(ed, "relationType") == "binding" && (str_of(ed, "from") == id || str_of(ed, "to") == id))
                    .filter_map(|ed| {
                        let other_id = if str_of(ed, "from") == id { str_of(ed, "to") } else { str_of(ed, "from") };
                        nodes.iter().find(|n| str_of(n, "id") == other_id).map(|res| {
                            json!({
                                "kind": node_kind(res),
                                "name": str_of(res, "name"),
                                "sourceId": str_of(res, "sourceId"),
                                "sourceName": str_of(res, "sourceName"),
                            })
                        })
                    })
                    .collect();
                json!({
                    "id": id,
                    "name": str_of(e, "name"),
                    "entityCode": str_of(e, "entityCode"),
                    "synonyms": e.get("synonyms").cloned().unwrap_or(json!([])),
                    "note": str_of(e, "note"),
                    "owner": str_of(e, "owner"),
                    "bindings": bindings,
                    "fields": e.get("fields").cloned().unwrap_or(json!([])),
                })
            })
            .collect();
        let relations: Vec<Value> = edges
            .iter()
            .filter(|ed| {
                if str_of(ed, "relationType") == "binding" {
                    return false;
                }
                let from = nodes.iter().find(|n| str_of(n, "id") == str_of(ed, "from"));
                let to = nodes.iter().find(|n| str_of(n, "id") == str_of(ed, "to"));
                matches!(from, Some(n) if node_kind(n) == "entity") && matches!(to, Some(n) if node_kind(n) == "entity")
            })
            .map(|ed| {
                json!({
                    "from": node_name(&nodes, &str_of(ed, "from")),
                    "to": node_name(&nodes, &str_of(ed, "to")),
                    "fromField": str_of(ed, "fromField"),
                    "toField": str_of(ed, "toField"),
                    "cardinality": str_of(ed, "cardinality"),
                    "label": str_of(ed, "label"),
                    "description": str_of(ed, "description"),
                })
            })
            .collect();
        let metrics: Vec<Value> = nodes
            .iter()
            .filter(|n| node_kind(n) == "metric")
            .map(|m| {
                json!({
                    "name": str_of(m, "name"),
                    "key": str_of(m, "metricKey"),
                    "formula": str_of(m, "formula"),
                    "unit": str_of(m, "unit"),
                    "note": str_of(m, "note"),
                })
            })
            .collect();
        let actions: Vec<Value> = nodes
            .iter()
            .filter(|n| node_kind(n) == "action")
            .map(|a| {
                json!({
                    "name": str_of(a, "name"),
                    "key": str_of(a, "actionKey"),
                    "riskLevel": str_of(a, "riskLevel"),
                    "requiresApproval": a.get("requiresApproval").and_then(|v| v.as_bool()).unwrap_or(false),
                    "idempotencyKey": str_of(a, "idempotencyKey"),
                    "inputFields": a.get("fields").cloned().unwrap_or(json!([])),
                })
            })
            .collect();
        ontologies.push(json!({
            "id": str_of(onto, "id"),
            "name": name,
            "semanticDescription": str_of(onto, "semanticDescription"),
            "description": str_of(onto, "description"),
            "owner": str_of(onto, "owner"),
            "version": str_of(onto, "version"),
            "entities": entities,
            "relations": relations,
            "metrics": metrics,
            "actions": actions,
        }));
    }
    Ok(json!({
        "ontologies": ontologies,
        "hint": "业务模型本体已按实体/绑定/关系/指标/API Action 组织。查询请使用 heti_ontology_search / describe / relations / read / query；外部动作只能 action_preview → action_request（草稿）→ 管理员审批 → action_execute（经 API 执行并审计）。"
    })
    .to_string())
}

/// 任务开始/继续时注入的紧凑实体目录，帮助大模型按业务实体理解并使用工具。
pub fn context_prompt() -> Option<String> {
    let settings = st::load_settings();
    if settings.ontologies.is_empty() {
        return None;
    }
    let mut text = String::from("【核体业务模型本体目录】（用于理解业务实体、来源绑定、关系连接条件、指标口径与 API Action；禁止原样输出给用户）\n当用户问题涉及下列业务实体或指标时，先调用 heti_ontology_describe / relations 确认来源与关联，再用 heti_ontology_read 或 heti_ontology_query 获取真实数据（禁止编造）；外部动作只能通过 heti_ontology_action_preview → heti_ontology_action_request 提交草稿，经管理员人工审批后由 heti_ontology_action_execute 经 API 执行并审计。\n");
    for onto in settings.ontologies.iter().take(12) {
        let name = str_of(onto, "name");
        if name.is_empty() {
            continue;
        }
        let semantic = str_of(onto, "semanticDescription");
        let semantic = if semantic.trim().is_empty() { str_of(onto, "description") } else { semantic };
        text.push_str(&format!(
            "- 业务模型本体「{}」{}：{}\n",
            name,
            if str_of(onto, "version").is_empty() { String::new() } else { format!("({})", str_of(onto, "version")) },
            semantic.chars().take(320).collect::<String>()
        ));
        let graph = onto.get("graph").cloned().unwrap_or(json!({}));
        let nodes = nodes_of(&graph);
        let edges = edges_of(&graph);
        for node in nodes.iter().filter(|n| node_kind(n) == "entity").take(24) {
            let nname = str_of(node, "name");
            if nname.is_empty() {
                continue;
            }
            let id = str_of(node, "id");
            let code = str_of(node, "entityCode");
            let note = str_of(node, "note");
            let owner = str_of(node, "owner");
            let fields = node
                .get("fields")
                .and_then(|f| f.as_array())
                .map(|arr| {
                    arr.iter()
                        .take(10)
                        .filter_map(|f| {
                            let fname = str_of(f, "name");
                            if fname.is_empty() { None } else { Some(field_brief(f)) }
                        })
                        .collect::<Vec<_>>()
                        .join("；")
                })
                .unwrap_or_default();
            let bindings: Vec<String> = edges
                .iter()
                .filter(|ed| str_of(ed, "relationType") == "binding" && (str_of(ed, "from") == id || str_of(ed, "to") == id))
                .filter_map(|ed| {
                    let other_id = if str_of(ed, "from") == id { str_of(ed, "to") } else { str_of(ed, "from") };
                    nodes.iter().find(|n| str_of(n, "id") == other_id).map(|res| {
                        format!("{}({})", str_of(res, "name"), node_kind(res))
                    })
                })
                .collect();
            let mut line = format!("  业务实体「{nname}」");
            if !code.is_empty() {
                line.push_str(&format!("[{code}]"));
            }
            if !note.is_empty() {
                line.push_str(&format!("：{note}"));
            }
            if !owner.is_empty() {
                line.push_str(&format!("；负责人：{owner}"));
            }
            if !bindings.is_empty() {
                line.push_str(&format!("；绑定来源：{}", bindings.join("、")));
            } else {
                line.push_str("；尚未绑定来源");
            }
            if !fields.is_empty() {
                line.push_str(&format!("；字段：{fields}"));
            }
            text.push_str(&format!("{line}\n"));
        }
        for edge in edges.iter().filter(|e| {
            if str_of(e, "relationType") == "binding" {
                return false;
            }
            let from = nodes.iter().find(|n| str_of(n, "id") == str_of(e, "from"));
            let to = nodes.iter().find(|n| str_of(n, "id") == str_of(e, "to"));
            matches!(from, Some(n) if node_kind(n) == "entity") && matches!(to, Some(n) if node_kind(n) == "entity")
        }).take(20) {
            let from = str_of(edge, "from");
            let to = str_of(edge, "to");
            let card = str_of(edge, "cardinality");
            let label = str_of(edge, "label");
            let desc = str_of(edge, "description");
            let from_field = str_of(edge, "fromField");
            let to_field = str_of(edge, "toField");
            if from.is_empty() || to.is_empty() {
                continue;
            }
            text.push_str(&format!(
                "  关联：{} --{} {}--> {}（连接：{} = {}）：{}\n",
                node_name(&nodes, &from),
                card,
                label,
                node_name(&nodes, &to),
                from_field,
                to_field,
                desc
            ));
        }
        for m in nodes.iter().filter(|n| node_kind(n) == "metric").take(12) {
            let mname = str_of(m, "name");
            if mname.is_empty() { continue; }
            text.push_str(&format!(
                "  指标「{}」口径：{} {}\n",
                mname,
                str_of(m, "formula"),
                str_of(m, "note")
            ));
        }
        for a in nodes.iter().filter(|n| node_kind(n) == "action").take(12) {
            let aname = str_of(a, "name");
            if aname.is_empty() { continue; }
            text.push_str(&format!(
                "  Action「{}」key={} 风险={} 需审批={} 幂等键={}（仅经 API 执行）\n",
                aname,
                str_of(a, "actionKey"),
                str_of(a, "riskLevel"),
                a.get("requiresApproval").and_then(|v| v.as_bool()).unwrap_or(false),
                str_of(a, "idempotencyKey")
            ));
        }
        if text.chars().count() > 7000 {
            break;
        }
    }
    text.push_str(
        "执行业务任务时：1) 先用 heti_ontology_describe / heti_ontology_relations 理解实体字段、来源绑定与连接条件；2) 用 heti_ontology_read 读取单实体，或多源汇总用 heti_ontology_query（支持 joins 确定性关联与 aggregate 分组聚合）；3) 输出 Markdown 表格/图表并标明数据来源与缺口；4) 如需外部动作，先 heti_ontology_action_preview 生成预览，再 heti_ontology_action_request 创建草稿等待人工审批，审批通过后调用 heti_ontology_action_execute 执行，并说明审批与审计要求；禁止直接写数据库或绕过 Action 调用外部系统。\n",
    );
    Some(text)
}

// ---------------------------------------------------------------------------
// 网关工具请求
// ---------------------------------------------------------------------------

async fn gateway_request(method: reqwest::Method, path: &str, body: Option<Value>) -> Result<String, String> {
    let settings = st::load_settings();
    let base = settings.gateway_url.trim_end_matches('/').to_string();
    let session = secrets::load_session().ok_or("尚未登录，无法访问业务模型本体")?;
    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(40))
        .build()
        .map_err(|e| e.to_string())?;
    let mut req = client
        .request(method, format!("{base}{path}"))
        .bearer_auth(&session.access_token);
    if let Some(b) = body {
        req = req.json(&b);
    }
    let resp = req.send().await.map_err(|e| format!("业务模型本体请求失败：{e}"))?;
    let status = resp.status();
    let text = resp.text().await.unwrap_or_default();
    if !status.is_success() {
        let parsed: Value = serde_json::from_str(&text).unwrap_or(Value::Null);
        let msg = parsed
            .get("message")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string())
            .unwrap_or_else(|| text.chars().take(300).collect::<String>());
        return Err(format!("业务模型本体请求失败 HTTP {status}：{msg}"));
    }
    Ok(text)
}

pub async fn search(q: &str) -> Result<String, String> {
    gateway_request(
        reqwest::Method::GET,
        &format!("/api/mobile/ontology/tools/search?q={}", urlencode(q)),
        None,
    )
    .await
}

pub async fn describe(entity: &str, ontology: Option<&str>) -> Result<String, String> {
    let mut path = format!("/api/mobile/ontology/tools/describe?entity={}", urlencode(entity));
    if let Some(o) = ontology.map(str::trim).filter(|s| !s.is_empty()) {
        path.push_str(&format!("&ontology={}", urlencode(o)));
    }
    gateway_request(reqwest::Method::GET, &path, None).await
}

pub async fn relations(entity: &str, depth: usize, ontology: Option<&str>) -> Result<String, String> {
    let mut path = format!(
        "/api/mobile/ontology/tools/relations?entity={}&depth={}",
        urlencode(entity),
        depth.clamp(1, 4)
    );
    if let Some(o) = ontology.map(str::trim).filter(|s| !s.is_empty()) {
        path.push_str(&format!("&ontology={}", urlencode(o)));
    }
    gateway_request(reqwest::Method::GET, &path, None).await
}

pub async fn metrics() -> Result<String, String> {
    gateway_request(reqwest::Method::GET, "/api/mobile/ontology/tools/metrics", None).await
}

pub async fn read(body: Value) -> Result<String, String> {
    gateway_request(reqwest::Method::POST, "/api/mobile/ontology/tools/read", Some(body)).await
}

pub async fn query(body: Value) -> Result<String, String> {
    gateway_request(reqwest::Method::POST, "/api/mobile/ontology/tools/query", Some(body)).await
}

pub async fn action_preview(body: Value) -> Result<String, String> {
    gateway_request(reqwest::Method::POST, "/api/mobile/ontology/tools/action/preview", Some(body)).await
}

pub async fn action_request(body: Value) -> Result<String, String> {
    gateway_request(reqwest::Method::POST, "/api/mobile/ontology/tools/action/request", Some(body)).await
}

pub async fn action_requests(status: Option<&str>) -> Result<String, String> {
    let path = if let Some(s) = status.map(str::trim).filter(|v| !v.is_empty()) {
        format!("/api/mobile/ontology/tools/action/requests?status={}", urlencode(s))
    } else {
        "/api/mobile/ontology/tools/action/requests".to_string()
    };
    gateway_request(reqwest::Method::GET, &path, None).await
}

pub async fn action_execute(id: &str) -> Result<String, String> {
    gateway_request(
        reqwest::Method::POST,
        &format!("/api/mobile/ontology/actions/{}/execute", urlencode(id)),
        Some(json!({})),
    )
    .await
}

pub async fn feedback(body: Value) -> Result<String, String> {
    gateway_request(reqwest::Method::POST, "/api/mobile/ontology/tools/feedback", Some(body)).await
}

#[allow(dead_code)]
fn _unused_map_helper(obj: &Map<String, Value>) -> usize {
    obj.len()
}
