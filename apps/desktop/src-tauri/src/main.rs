use serde::Serialize;

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
struct DesktopClientConfig {
    base_url: String,
    token: String,
}

#[tauri::command]
fn load_client_config() -> Option<DesktopClientConfig> {
    everything_client::load_config()
        .ok()
        .map(|cfg| DesktopClientConfig {
            base_url: cfg.base_url,
            token: cfg.token,
        })
}

fn main() -> Result<(), tauri::Error> {
    tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        .invoke_handler(tauri::generate_handler![load_client_config])
        .run(tauri::generate_context!())?;
    Ok(())
}
