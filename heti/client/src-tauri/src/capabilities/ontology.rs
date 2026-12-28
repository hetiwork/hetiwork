// 数据模型本体能力：读取当前用户有权限的模型本体目录，并构造任务上下文提示
use crate::settings as st;
use serde_json::{json, Value};

fn node_name<'a>(nodes: &'a [Value], id: &'a str) -> &'a str {
    nodes
        .iter()
        .find(|n| n.get("id").and_then(|v| v.as_str()) == Some(id))
        .and_then(|n| n.get("name").and_then(|v| v.as_str()))
        .unwrap_or(id)
}

pub async fn catalog() -> Result<String, String> {
    let settings = st::load_settings();
    Ok(json!({
        "ontologies": settings.ontologies,
        "hint": "先根据模型本体语义描述、对象字段与关联关系判断应调用哪些模型本体及其下属数据库/API/文档资源；执行结果优先用 Markdown 表格/图表集中展示，并生成对应文档交付物。"
    })
    .to_string())
}

/// 任务开始/继续时注入的模型本体上下文，帮助大模型理解数据资源深层关系。
pub fn context_prompt() -> Option<String> {
    let settings = st::load_settings();
    if settings.ontologies.is_empty() {
        return None;
    }
    let mut text = String::from("【核体数据模型本体目录】（用于理解数据资源深层关系并推断需要调用的模型本体与资源；禁止原样输出给用户）\n当用户问题涉及下列任一模型本体资源时，必须调用对应工具获取真实数据后再回答，不得凭空编造。\n");
    for onto in settings.ontologies.iter().take(12) {
        let name = onto.get("name").and_then(|v| v.as_str()).unwrap_or("");
        if name.is_empty() {
            continue;
        }
        let semantic = onto
            .get("semanticDescription")
            .and_then(|v| v.as_str())
            .filter(|s| !s.trim().is_empty())
            .or_else(|| onto.get("description").and_then(|v| v.as_str()))
            .unwrap_or("");
        text.push_str(&format!(
            "- 模型本体「{}」语义描述：{}\n",
            name,
            semantic.chars().take(320).collect::<String>()
        ));
        let nodes: Vec<Value> = onto
            .get("graph")
            .and_then(|g| g.get("nodes"))
            .and_then(|n| n.as_array())
            .cloned()
            .unwrap_or_default();
        for node in nodes.iter().take(24) {
            let nname = node.get("name").and_then(|v| v.as_str()).unwrap_or("");
            if nname.is_empty() {
                continue;
            }
            let kind = node.get("kind").and_then(|v| v.as_str()).unwrap_or("");
            let note = node.get("note").and_then(|v| v.as_str()).unwrap_or("");
            let source_kind = node.get("sourceKind").and_then(|v| v.as_str()).unwrap_or("");
            let source_id = node.get("sourceId").and_then(|v| v.as_str()).unwrap_or("");
            let section_id = node.get("sectionId").and_then(|v| v.as_str()).unwrap_or("");
            let method = node.get("method").and_then(|v| v.as_str()).unwrap_or("");
            let fields = node
                .get("fields")
                .and_then(|v| v.as_array())
                .map(|arr| {
                    arr.iter()
                        .take(12)
                        .filter_map(|f| {
                            let fname = f.get("name").and_then(|v| v.as_str()).unwrap_or("");
                            if fname.is_empty() {
                                return None;
                            }
                            let ftype = f.get("type").and_then(|v| v.as_str()).unwrap_or("");
                            let fnote = f.get("note").and_then(|v| v.as_str()).unwrap_or("");
                            let sample = f.get("sample").and_then(|v| v.as_str()).unwrap_or("");
                            let mut part = format!("{fname}({ftype})");
                            if !fnote.is_empty() {
                                part.push_str(&format!(":{fnote}"));
                            }
                            if !sample.is_empty() {
                                part.push_str(&format!("[例:{sample}]"));
                            }
                            Some(part)
                        })
                        .collect::<Vec<_>>()
                        .join("；")
                })
                .unwrap_or_default();
            let mut line = format!("  对象「{nname}」({kind})");
            if !note.is_empty() {
                line.push_str(&format!("：{note}"));
            }
            if !source_id.is_empty() {
                line.push_str(&format!("；来源 {}:{}", if source_kind.is_empty() { "资源" } else { source_kind }, source_id));
            }
            if kind == "api_endpoint" && !source_id.is_empty() {
                let method = if method.is_empty() { "GET" } else { method };
                line.push_str(&format!("；调用方式 heti_api_call(connectorId={source_id}, endpointName={nname}) {method}"));
            } else if kind.starts_with("db") && !source_id.is_empty() {
                line.push_str(&format!("；数据库 connectionId={source_id}，用 heti_db_catalog / heti_db_inspect_schema / heti_db_query 获取数据"));
            } else if kind == "doc_section" {
                if !section_id.is_empty() {
                    line.push_str(&format!("；读取分片用 heti_knowledge_read(sectionId={section_id})"));
                } else {
                    line.push_str("；用 heti_knowledge_search / heti_knowledge_read 检索读取");
                }
            }
            if !fields.is_empty() {
                line.push_str(&format!("；字段：{fields}"));
            }
            text.push_str(&format!("{line}\n"));
        }
        let edges: Vec<Value> = onto
            .get("graph")
            .and_then(|g| g.get("edges"))
            .and_then(|e| e.as_array())
            .cloned()
            .unwrap_or_default();
        for edge in edges.iter().take(32) {
            let from = edge.get("from").and_then(|v| v.as_str()).unwrap_or("");
            let to = edge.get("to").and_then(|v| v.as_str()).unwrap_or("");
            let card = edge.get("cardinality").and_then(|v| v.as_str()).unwrap_or("1:N");
            let label = edge.get("label").and_then(|v| v.as_str()).unwrap_or("");
            let desc = edge.get("description").and_then(|v| v.as_str()).unwrap_or("");
            if from.is_empty() || to.is_empty() {
                continue;
            }
            text.push_str(&format!(
                "  关联：{} --{} {}--> {}：{}\n",
                node_name(&nodes, from),
                card,
                label,
                node_name(&nodes, to),
                desc
            ));
        }
        if text.chars().count() > 6500 {
            break;
        }
    }
    text.push_str(
        "执行模型本体相关业务时：先结合模型本体语义描述与对象/字段/关联关系，推断需要调用哪些模型本体及下属数据库、API、文档资源，并调用对应工具获取真实数据；优先使用一个或多个 Markdown 表格或图表在回答中集中展示关键结果；同时调用 heti_document_generate 生成对应的 Word（docx）或 Excel（xlsx）文档交付物。\n",
    );
    Some(text)
}
