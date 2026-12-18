// 数据库工具：sqlx any 驱动（MySQL / PostgreSQL / SQLite），默认只读
use super::server::{db_password, load_settings};
use serde_json::{json, Value};
use sqlx::any::{install_default_drivers, AnyPoolOptions};
use sqlx::{AnyPool, Column, Row};
use std::time::Instant;

fn find_connection(cid: &str) -> Result<crate::models::DbConnection, String> {
    load_settings()
        .db_connections
        .into_iter()
        .find(|c| c.id == cid || c.name == cid)
        .ok_or_else(|| format!("未找到数据库连接：{cid}"))
}

fn connection_url(conn: &crate::models::DbConnection) -> Result<String, String> {
    let password = db_password(&conn.id);
    let db_type = conn.db_type.to_lowercase();
    match db_type.as_str() {
        "mysql" | "mariadb" => Ok(format!(
            "mysql://{}:{}@{}:{}/{}",
            conn.username, password, conn.host, conn.port, conn.database
        )),
        "postgres" | "postgresql" => Ok(format!(
            "postgres://{}:{}@{}:{}/{}",
            conn.username, password, conn.host, conn.port, conn.database
        )),
        "sqlite" => {
            let path = if conn.database.starts_with('/') {
                conn.database.clone()
            } else {
                conn.database.clone()
            };
            Ok(format!("sqlite://{path}"))
        }
        other => Err(format!(
            "暂不支持的数据库类型：{other}（Oracle/SqlServer 将在 T2 提供）"
        )),
    }
}

async fn connect(conn: &crate::models::DbConnection) -> Result<AnyPool, String> {
    install_default_drivers();
    let url = connection_url(conn)?;
    AnyPoolOptions::new()
        .max_connections(2)
        .acquire_timeout(std::time::Duration::from_secs(10))
        .connect(&url)
        .await
        .map_err(|e| format!("连接数据库失败：{e}"))
}

fn cell_value(row: &sqlx::any::AnyRow, index: usize) -> Value {
    if let Ok(v) = row.try_get::<String, _>(index) {
        return json!(v);
    }
    if let Ok(v) = row.try_get::<i64, _>(index) {
        return json!(v);
    }
    if let Ok(v) = row.try_get::<f64, _>(index) {
        return json!(v);
    }
    if let Ok(v) = row.try_get::<bool, _>(index) {
        return json!(v);
    }
    if let Ok(v) = row.try_get::<Vec<u8>, _>(index) {
        return json!(String::from_utf8_lossy(&v).to_string());
    }
    Value::Null
}

pub async fn list_connections() -> Result<String, String> {
    let settings = load_settings();
    let list: Vec<Value> = settings
        .db_connections
        .iter()
        .map(|c| {
            json!({
                "connectionId": c.id,
                "name": c.name,
                "dbType": c.db_type,
                "host": format!("{}:{}", c.host, c.port),
                "database": c.database,
                "readOnly": c.read_only,
                "enabled": c.enabled,
                "description": c.description,
            })
        })
        .collect();
    Ok(Value::Array(list).to_string())
}

/// 语义目录：连接用途 + 表/视图/字段描述 + 关系（优先让模型先看这个）
pub async fn catalog() -> Result<String, String> {
    let settings = load_settings();
    let list: Vec<Value> = settings
        .db_connections
        .iter()
        .map(|c| {
            let semantic = semantic_of(&c.semantic_json, None);
            json!({
                "connectionId": c.id,
                "name": c.name,
                "dbType": c.db_type,
                "database": c.database,
                "readOnly": c.read_only,
                "description": c.description,
                "tables": semantic,
            })
        })
        .collect();
    Ok(json!({
        "connections": list,
        "hint": "优先根据语义目录选择连接与表/视图；需要实时结构时再调用 heti_db_inspect_schema，查询用 heti_db_query（只读）。"
    })
    .to_string())
}

fn semantic_of(raw: &str, table_pattern: Option<&str>) -> Vec<Value> {
    if raw.trim().is_empty() {
        return Vec::new();
    }
    let Ok(value) = serde_json::from_str::<Value>(raw) else { return Vec::new() };
    let Some(tables) = value.get("tables").and_then(|v| v.as_array()) else { return Vec::new() };
    tables
        .iter()
        .filter(|t| {
            if let Some(p) = table_pattern {
                t.get("name").and_then(|v| v.as_str()).map(|n| n.contains(p)).unwrap_or(false)
            } else {
                true
            }
        })
        .take(200)
        .cloned()
        .collect()
}

fn is_read_only_sql(sql: &str) -> bool {
    let first = sql
        .trim_start()
        .trim_start_matches('(')
        .split_whitespace()
        .next()
        .unwrap_or("")
        .to_uppercase();
    matches!(first.as_str(), "SELECT" | "SHOW" | "EXPLAIN" | "DESCRIBE" | "DESC" | "PRAGMA" | "WITH")
}

pub async fn query(cid: &str, sql: &str, max_rows: usize) -> Result<String, String> {
    let conn = find_connection(cid)?;
    if !is_read_only_sql(sql) {
        return Err("heti_db_query 仅允许只读语句（SELECT/EXPLAIN/SHOW/DESCRIBE/PRAGMA），写操作请使用 heti_db_execute".to_string());
    }
    let pool = connect(&conn).await?;
    let started = Instant::now();
    let rows = sqlx::query(sql)
        .fetch_all(&pool)
        .await
        .map_err(|e| format!("执行查询失败：{e}"))?;
    let columns: Vec<String> = rows
        .first()
        .map(|r| r.columns().iter().map(|c| c.name().to_string()).collect())
        .unwrap_or_default();
    let total = rows.len();
    let mut truncated = false;
    let data: Vec<Value> = rows
        .iter()
        .take(max_rows)
        .map(|row| {
            let mut obj = serde_json::Map::new();
            for (i, col) in row.columns().iter().enumerate() {
                obj.insert(col.name().to_string(), cell_value(row, i));
            }
            Value::Object(obj)
        })
        .collect();
    if total > max_rows {
        truncated = true;
    }
    Ok(json!({
        "columns": columns,
        "rows": data,
        "rowCount": total,
        "truncated": truncated,
        "elapsedMs": started.elapsed().as_millis() as u64,
    })
    .to_string())
}

pub async fn inspect_schema(cid: &str, table_pattern: Option<&str>) -> Result<String, String> {
    let conn = find_connection(cid)?;
    let pool = connect(&conn).await?;
    let db_type = conn.db_type.to_lowercase();
    let mut tables: Vec<Value> = Vec::new();

    match db_type.as_str() {
        "sqlite" => {
            let rows = sqlx::query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")
                .fetch_all(&pool)
                .await
                .map_err(|e| format!("读取表列表失败：{e}"))?;
            for row in rows {
                let table: String = row.try_get(0).map_err(|e| e.to_string())?;
                if let Some(p) = table_pattern {
                    if !table.contains(p) {
                        continue;
                    }
                }
                let cols = sqlx::query(&format!("PRAGMA table_info({table})"))
                    .fetch_all(&pool)
                    .await
                    .map_err(|e| format!("读取列失败：{e}"))?;
                let mut columns: Vec<Value> = Vec::new();
                let mut pks: Vec<String> = Vec::new();
                for col in &cols {
                    let name: String = col.try_get(1).map_err(|e| e.to_string())?;
                    let col_type: String = col.try_get(2).unwrap_or_else(|_| "TEXT".to_string());
                    let not_null: i64 = col.try_get(3).unwrap_or(0);
                    let pk: i64 = col.try_get(5).unwrap_or(0);
                    if pk > 0 {
                        pks.push(name.clone());
                    }
                    columns.push(json!({ "name": name, "type": col_type, "nullable": not_null == 0 }));
                }
                tables.push(json!({ "name": table, "columns": columns, "primaryKeys": pks }));
            }
        }
        "mysql" | "mariadb" => {
            let sql = "SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE, IS_NULLABLE, COLUMN_KEY FROM information_schema.columns WHERE TABLE_SCHEMA = ? ORDER BY TABLE_NAME, ORDINAL_POSITION";
            let rows = sqlx::query(sql)
                .bind(&conn.database)
                .fetch_all(&pool)
                .await
                .map_err(|e| format!("读取表结构失败：{e}"))?;
            let mut index: std::collections::HashMap<String, (Vec<Value>, Vec<String>)> =
                std::collections::HashMap::new();
            for row in &rows {
                let table: String = row.try_get(0).map_err(|e| e.to_string())?;
                if let Some(p) = table_pattern {
                    if !table.contains(p) {
                        continue;
                    }
                }
                let column: String = row.try_get(1).map_err(|e| e.to_string())?;
                let data_type: String = row.try_get(2).unwrap_or_default();
                let nullable: String = row.try_get(3).unwrap_or_default();
                let key: String = row.try_get(4).unwrap_or_default();
                let entry = index.entry(table.clone()).or_default();
                if key == "PRI" {
                    entry.1.push(column.clone());
                }
                entry.0.push(json!({ "name": column, "type": data_type, "nullable": nullable == "YES" }));
            }
            for (table, (columns, pks)) in index {
                tables.push(json!({ "name": table, "columns": columns, "primaryKeys": pks }));
            }
        }
        "postgres" | "postgresql" => {
            let sql = "SELECT table_name, column_name, data_type, is_nullable FROM information_schema.columns WHERE table_schema = 'public' ORDER BY table_name, ordinal_position";
            let rows = sqlx::query(sql)
                .fetch_all(&pool)
                .await
                .map_err(|e| format!("读取表结构失败：{e}"))?;
            let mut index: std::collections::HashMap<String, Vec<Value>> = std::collections::HashMap::new();
            for row in &rows {
                let table: String = row.try_get(0).map_err(|e| e.to_string())?;
                if let Some(p) = table_pattern {
                    if !table.contains(p) {
                        continue;
                    }
                }
                let column: String = row.try_get(1).map_err(|e| e.to_string())?;
                let data_type: String = row.try_get(2).unwrap_or_default();
                let nullable: String = row.try_get(3).unwrap_or_default();
                index.entry(table.clone()).or_default().push(json!({
                    "name": column, "type": data_type, "nullable": nullable == "YES"
                }));
            }
            for (table, columns) in index {
                tables.push(json!({ "name": table, "columns": columns, "primaryKeys": [] }));
            }
        }
        other => return Err(format!("暂不支持的数据库类型：{other}")),
    }

    tables.sort_by(|a, b| {
        a.get("name")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .cmp(b.get("name").and_then(|v| v.as_str()).unwrap_or(""))
    });
    let truncated = tables.len() > 200;
    let semantic = semantic_of(&conn.semantic_json, table_pattern);
    Ok(json!({
        "connectionId": cid,
        "tables": tables.into_iter().take(200).collect::<Vec<_>>(),
        "truncated": truncated,
        "semantic": semantic,
    })
    .to_string())
}

pub async fn execute(cid: &str, sql: &str, confirm: bool) -> Result<String, String> {
    let conn = find_connection(cid)?;
    if is_read_only_sql(sql) {
        return Err("该语句为只读语句，请使用 heti_db_query 执行".to_string());
    }
    if conn.read_only {
        return Err(format!("连接 {} 为只读连接，禁止执行写操作", conn.name));
    }
    if !confirm {
        let first = sql.trim_start().split_whitespace().next().unwrap_or("").to_uppercase();
        let mut warnings: Vec<String> = Vec::new();
        if matches!(first.as_str(), "DROP" | "TRUNCATE") {
            warnings.push(format!("高风险语句：{first}"));
        }
        return Ok(json!({
            "preview": true,
            "sqlSummary": sql.chars().take(500).collect::<String>(),
            "warnings": warnings,
            "message": "写操作预览已生成，请确认后再次调用并传入 confirm=true 执行",
        })
        .to_string());
    }
    let pool = connect(&conn).await?;
    let result = sqlx::query(sql)
        .execute(&pool)
        .await
        .map_err(|e| format!("执行失败：{e}"))?;
    Ok(json!({
        "preview": false,
        "rowCount": result.rows_affected(),
        "message": "执行完成",
    })
    .to_string())
}

/// 测试连接（设置面板用）
pub async fn test_connection(cid: &str) -> Result<String, String> {
    let conn = find_connection(cid)?;
    let pool = connect(&conn).await?;
    let probe = match conn.db_type.to_lowercase().as_str() {
        "mysql" | "mariadb" => "SELECT 1",
        "postgres" | "postgresql" => "SELECT 1",
        _ => "SELECT 1",
    };
    let started = Instant::now();
    sqlx::query(probe)
        .fetch_one(&pool)
        .await
        .map_err(|e| format!("连接测试失败：{e}"))?;
    Ok(format!("连接成功（{}ms）", started.elapsed().as_millis()))
}
