// 外部 API 工具：列出连接器、按端点调用（Bearer / ApiKey / Basic 认证）
use super::server::{api_auth_config, load_settings};
use serde_json::{json, Value};
use std::time::{Duration, Instant};

pub async fn list() -> Result<String, String> {
    let settings = load_settings();
    let list: Vec<Value> = settings
        .api_connectors
        .iter()
        .map(|c| {
            json!({
                "connectorId": c.id,
                "name": c.name,
                "baseUrl": c.base_url,
                "authType": c.auth_type,
                "enabled": c.enabled,
                "endpoints": c.endpoints.iter().map(|e| json!({
                    "name": e.name, "method": e.method, "path": e.path, "description": e.description
                })).collect::<Vec<_>>(),
            })
        })
        .collect();
    Ok(Value::Array(list).to_string())
}

pub async fn call(cid_or_name: &str, endpoint_name: &str, arguments: &Value) -> Result<String, String> {
    let settings = load_settings();
    let connector = settings
        .api_connectors
        .iter()
        .find(|c| c.id == cid_or_name || c.name == cid_or_name)
        .ok_or_else(|| format!("未找到连接器：{cid_or_name}"))?;
    let endpoint = connector
        .endpoints
        .iter()
        .find(|e| e.name == endpoint_name || e.id == endpoint_name)
        .ok_or_else(|| format!("未找到端点：{endpoint_name}"))?;

    let mut url = format!("{}{}", connector.base_url.trim_end_matches('/'), endpoint.path);
    // 简单路径参数替换：/users/{id} + arguments.id
    let mut substituted = url.clone();
    if let Some(obj) = arguments.as_object() {
        for (key, value) in obj {
            let placeholder = format!("{{{key}}}");
            if url.contains(&placeholder) {
                substituted = substituted.replace(&placeholder, &value.to_string().replace('"', ""));
            }
        }
    }
    url = substituted;

    let method = reqwest::Method::from_bytes(endpoint.method.to_uppercase().as_bytes())
        .map_err(|_| format!("非法 HTTP 方法：{}", endpoint.method))?;
    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(30))
        .build()
        .map_err(|e| e.to_string())?;
    let mut req = client.request(method, &url);
    req = apply_auth(req, connector);
    if !arguments.is_null() && !arguments.as_object().map(|o| o.is_empty()).unwrap_or(true) {
        req = req.json(arguments);
    }
    let started = Instant::now();
    let resp = req.send().await.map_err(|e| format!("调用失败：{e}"))?;
    let status = resp.status().as_u16();
    let body = resp.text().await.unwrap_or_default();
    let elapsed = started.elapsed().as_millis() as u64;
    let ok = (200..300).contains(&status);
    Ok(json!({
        "success": ok,
        "statusCode": status,
        "elapsedMs": elapsed,
        "bodyPreview": body.chars().take(4000).collect::<String>(),
        "error": if ok { Value::Null } else { json!(format!("HTTP {status}")) },
    })
    .to_string())
}

fn apply_auth(mut req: reqwest::RequestBuilder, connector: &crate::models::ApiConnector) -> reqwest::RequestBuilder {
    let auth_config = api_auth_config(&connector.id).unwrap_or(json!({}));
    let auth_type = connector.auth_type.to_lowercase();
    match auth_type.as_str() {
        "bearer" => {
            let token = auth_config
                .get("token")
                .or_else(|| auth_config.get("apiKey"))
                .and_then(|v| v.as_str())
                .unwrap_or("");
            if !token.is_empty() {
                req = req.bearer_auth(token);
            }
        }
        "apikey" => {
            let key = auth_config
                .get("apiKey")
                .or_else(|| auth_config.get("token"))
                .and_then(|v| v.as_str())
                .unwrap_or("");
            let header = auth_config
                .get("header")
                .and_then(|v| v.as_str())
                .filter(|s| !s.is_empty())
                .unwrap_or("X-API-Key");
            if !key.is_empty() {
                req = req.header(header, key);
            }
        }
        "basic" => {
            let user = auth_config.get("username").and_then(|v| v.as_str()).unwrap_or("");
            let pass = auth_config.get("password").and_then(|v| v.as_str()).unwrap_or("");
            if !user.is_empty() {
                req = req.basic_auth(user, Some(pass));
            }
        }
        _ => {}
    }
    req
}

/// 测试连接器端点（设置面板用）
pub async fn test_connector(cid: &str, endpoint_id: &str) -> Result<String, String> {
    let settings = load_settings();
    let connector = settings
        .api_connectors
        .iter()
        .find(|c| c.id == cid)
        .ok_or_else(|| format!("未找到连接器：{cid}"))?;
    let endpoint = connector
        .endpoints
        .iter()
        .find(|e| e.id == endpoint_id || e.name == endpoint_id)
        .ok_or_else(|| format!("未找到端点：{endpoint_id}"))?;
    call(&connector.id, &endpoint.name, &json!({})).await
}
