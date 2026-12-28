// 核体 HeTi 桌面客户端入口（Tauri 2 + Rust 后端）
// 前端一律经 #[tauri::command]（commands.rs）访问网关 / OpenCode / 本地能力
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod capabilities;
mod commands;
mod gateway;
mod models;
mod opencode;
mod process_ext;
mod secrets;
mod settings;
mod state;

use state::AppState;
use tauri::{Emitter, Manager};

fn main() {
    tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_global_shortcut::Builder::new().build())
        .manage(AppState::load())
        .setup(|app| {
            // 循环任务定时器：每 30 秒检查一次到点规则（创建时不再立即执行）
            let handle = app.handle().clone();
            tauri::async_runtime::spawn(async move {
                loop {
                    tokio::time::sleep(std::time::Duration::from_secs(30)).await;
                    let state = handle.state::<AppState>();
                    if state.session.read().unwrap().is_none() {
                        continue;
                    }
                    if state.sidecar.read().unwrap().is_none() {
                        continue;
                    }
                    match commands::run_recurrence_check(&handle, &state).await {
                        Ok(n) if n > 0 => {
                            let _ = handle.emit(
                                "notify",
                                serde_json::json!({ "message": format!("已按计划执行 {n} 个循环任务") }),
                            );
                        }
                        _ => {}
                    }
                }
            });
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            commands::get_settings,
            commands::set_theme,
            commands::set_gateway_url,
            commands::set_default_preset,
            commands::set_screenshot_shortcut,
            commands::restore_session,
            commands::send_sms_code,
            commands::login_with_code,
            commands::login_with_password,
            commands::get_auth_config,
            commands::wechat_qr_start,
            commands::wechat_qr_poll,
            commands::wechat_qr_bind,
            commands::reset_password,
            commands::change_password,
            commands::logout,
            commands::refresh_login,
            commands::connect_all,
            commands::list_tasks,
            commands::create_task,
            commands::send_message,
            commands::stop_task,
            commands::rename_task,
            commands::delete_task,
            commands::get_messages,
            commands::delete_message,
            commands::upload_attachment,
            commands::upload_attachment_base64,
            commands::preview_artifact,
            commands::delete_artifact,
            commands::capture_screenshot,
            commands::capture_screenshot_region,
            commands::cancel_screenshot_overlay,
            commands::copy_artifact,
            commands::check_recurring_tasks,
            commands::reply_permission,
            commands::test_model_preset,
            commands::test_db_connection,
            commands::test_api_connector,
            commands::get_capabilities_status,
            commands::get_app_version,
            commands::check_app_update,
            commands::install_app_update,
        ])
        .run(tauri::generate_context!())
        .expect("HeTi 启动失败");
}
