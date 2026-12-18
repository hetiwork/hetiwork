// 外部 API 工具：列出连接器、按端点调用（Bearer / ApiKey / Basic 认证）
use super::server::{api_auth_config, load_settings};
use serde_json::{json, Value};
use std::time::{Duration, Instant};

fn endpoints_json(endpoints: &[crate::models::ApiEndpointDef]) -> Vec<Value> {
    endpoints
        .iter()
        .map(|e| {
            json!({
                "name": e.name,
                "method": e.method,
                "path": e.path,
                "purpose": e.description,
                "params": e.params,
                "response": e.response,
                "errors": e.errors,
            })
        })
        .collect()
}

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
                "endpoints": endpoints_json(&c.endpoints),
            })
        })
        .collect();
    Ok(Value::Array(list).to_string())
}

/// 接口语义目录：先看含义/入参/返回，再决定调用哪个端点
pub async fn catalog() -> Result<String, String> {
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
                "endpoints": endpoints_json(&c.endpoints),
            })
        })
        .collect();
    Ok(json!({
        "connectors": list,
        "hint": "根据接口含义与参数说明选择端点；调用使用 heti_api_call(connectorId/connectorName, endpointName, arguments)，arguments 按参数 in 字段区分 path/query/header/body。"
    })
    .to_string())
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

    fn scalar(value: &Value) -> String {
        if let Some(text) = value.as_str() {
            text.to_string()
        } else {
            value.to_string().trim_matches('"').to_string()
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

    let mut url = format!("{}{}", connector.base_url.trim_end_matches('/'), endpoint.path);
    let args_obj = arguments.as_object();
    let defs = &endpoint.params;
    if !defs.is_empty() {
        let missing: Vec<String> = defs
            .iter()
            .filter(|d| d.required && args_obj.map(|o| !o.contains_key(&d.name)).unwrap_or(true))
            .map(|d| d.name.clone())
            .collect();
        if !missing.is_empty() {
            return Err(format!("缺少必填参数：{}", missing.join("、")));
        }
    }
    let mut query_pairs: Vec<(String, String)> = Vec::new();
    let mut header_pairs: Vec<(String, String)> = Vec::new();
    let mut body = serde_json::Map::new();
    if let Some(obj) = args_obj {
        for (key, value) in obj {
            let location = defs
                .iter()
                .find(|d| d.name == *key)
                .map(|d| d.location.to_lowercase())
                .unwrap_or_default();
            match location.as_str() {
                "path" => {
                    url = url.replace(&format!("{{{key}}}"), &scalar(value));
                }
                "query" => query_pairs.push((key.clone(), scalar(value))),
                "header" => header_pairs.push((key.clone(), scalar(value))),
                _ => {
                    if defs.is_empty() {
                        url = url.replace(&format!("{{{key}}}"), &scalar(value));
                    }
                    body.insert(key.clone(), value.clone());
                }
            }
        }
    }
    if !query_pairs.is_empty() {
        let qs = query_pairs
            .iter()
            .map(|(k, v)| format!("{}={}", urlencode(k), urlencode(v)))
            .collect::<Vec<_>>()
            .join("&");
        url.push(if url.contains('?') { '&' } else { '?' });
        url.push_str(&qs);
    }

    let method = reqwest::Method::from_bytes(endpoint.method.to_uppercase().as_bytes())
        .map_err(|e| format!("非法 HTTP 方法：{}", endpoint.method))?;
    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(30))
        .build()
        .map_err(|e| e.to_string())?;
    let mut req = client.request(method, &url);
    for (k, v) in header_pairs {
        req = req.header(k, v);
    }
    req = apply_auth(req, connector);
    if !body.is_empty() {
        req = req.json(&Value::Object(body));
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
