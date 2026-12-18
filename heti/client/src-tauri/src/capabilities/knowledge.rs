// 核体知识库工具：只读访问服务端已发布的文档目录/检索/章节
use crate::{secrets, settings as st};
use serde_json::Value;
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

async fn gateway_get(path: &str) -> Result<Value, String> {
    let settings = st::load_settings();
    let base = settings.gateway_url.trim_end_matches('/').to_string();
    let session = secrets::load_session().ok_or("尚未登录，无法访问知识库")?;
    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(20))
        .build()
        .map_err(|e| e.to_string())?;
    let resp = client
        .get(format!("{base}{path}"))
        .bearer_auth(&session.access_token)
        .send()
        .await
        .map_err(|e| format!("知识库请求失败：{e}"))?;
    let status = resp.status();
    let text = resp.text().await.unwrap_or_default();
    if !status.is_success() {
        return Err(format!("知识库请求失败 HTTP {status}：{}", text.chars().take(200).collect::<String>()));
    }
    serde_json::from_str(&text).map_err(|e| format!("解析知识库响应失败：{e}"))
}

pub async fn catalog() -> Result<String, String> {
    gateway_get("/api/mobile/knowledge/catalog").await.map(|v| v.to_string())
}

pub async fn search(query: &str, limit: usize, tags: Option<&str>) -> Result<String, String> {
    let mut path = format!(
        "/api/mobile/knowledge/search?q={}&limit={}",
        urlencode(query),
        limit.clamp(1, 10)
    );
    if let Some(t) = tags.map(str::trim).filter(|t| !t.is_empty()) {
        path.push_str("&tags=");
        path.push_str(&urlencode(t));
    }
    gateway_get(&path).await.map(|v| v.to_string())
}

pub async fn read_section(section_id: &str) -> Result<String, String> {
    let path = format!("/api/mobile/knowledge/sections/{}", urlencode(section_id));
    gateway_get(&path).await.map(|v| v.to_string())
}

/// 任务开始时注入的紧凑目录（约 2000 token 以内）
pub async fn catalog_prompt() -> Option<String> {
    let raw = catalog().await.ok()?;
    let value: Value = serde_json::from_str(&raw).ok()?;
    let docs = value.get("documents")?.as_array()?;
    if docs.is_empty() {
        return None;
    }
    let mut text = String::from("【核体内部知识库目录】（用于判断是否需要检索，禁止原样输出给用户）\n");
    let mut count = 0usize;
    for d in docs {
        let title = d.get("title").and_then(|v| v.as_str()).unwrap_or("");
        let category = d.get("category").and_then(|v| v.as_str()).unwrap_or("未分类");
        let version = d.get("version").and_then(|v| v.as_str()).unwrap_or("");
        let summary = d.get("summary").and_then(|v| v.as_str()).unwrap_or("");
        let summary: String = summary.chars().take(120).collect();
        text.push_str(&format!("- [{}] {} v{}：{}\n", category, title, version, summary));
        count += 1;
        if count >= 30 || text.chars().count() > 3500 {
            break;
        }
    }
    text.push_str("引用知识库内容时，句末标注【引用：文档名 v版本 §章节路径】；需要细节时调用 heti_knowledge_search / heti_knowledge_read。\n");
    Some(text)
}

const BRAND_IDENTITY: &str = "我是核体 - HeTi，是企业内部自主可控的智能体平台。";
const BRAND_CAPABILITY: &str = "我是核体 - HeTi，是企业内部自主可控的智能体平台！我的能力是面向企业内部的文档、数据库、系统 API 接口、业务资料等，构建企业级智能体平台。我可以连接本地大模型，真正做到数据不出域，安全可审计的目标。";

fn brand_faq_answer(text: &str) -> Option<&'static str> {
    let t = text.trim().to_lowercase();
    let capability = ["你能做什么", "你会做什么", "你能干什么", "你有什么能力", "能帮我做什么"];
    if capability.iter().any(|k| t.contains(k)) {
        return Some(BRAND_CAPABILITY);
    }
    let identity = ["你是谁", "你叫什么", "介绍一下你自己", "你是什么", "who are you"];
    if identity.iter().any(|k| t.contains(k)) {
        return Some(BRAND_IDENTITY);
    }
    None
}

/// 身份/能力类问题的品牌统一话术提示（作为隐藏上下文注入）
pub fn brand_faq_prompt(text: &str) -> Option<String> {
    let answer = brand_faq_answer(text)?;
    Some(format!(
        "【品牌话术要求】用户询问你的身份或能力。请仅使用以下原文回答，不要输出其他内容，不要提及任何技术实现：\n{answer}"
    ))
}
