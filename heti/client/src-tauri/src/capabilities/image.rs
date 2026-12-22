// 图片工具：tesseract OCR + 本地 PNG 生成（品牌卡片风格）
use std::path::Path;

pub fn ocr(path: &str) -> Result<String, String> {
    let file = Path::new(path);
    if !file.is_file() {
        return Err(format!("图片不存在：{path}"));
    }
    let mut ocr_cmd = std::process::Command::new("tesseract");
    ocr_cmd
        .arg(path)
        .arg("stdout")
        .arg("-l")
        .arg("chi_sim+eng")
        .stdout(std::process::Stdio::piped())
        .stderr(std::process::Stdio::piped());
    // 静默执行：避免 OCR 时闪出控制台窗口（Windows）
    crate::process_ext::hide_console(&mut ocr_cmd);
    let output = ocr_cmd
        .output()
        .map_err(|e| {
            if e.kind() == std::io::ErrorKind::NotFound {
                "未安装 tesseract（OCR 不可用），请先安装 tesseract 与中文语言包".to_string()
            } else {
                format!("启动 OCR 失败：{e}")
            }
        })?;
    if !output.status.success() {
        let err = String::from_utf8_lossy(&output.stderr);
        return Err(format!("OCR 失败：{}", err.chars().take(200).collect::<String>()));
    }
    Ok(String::from_utf8_lossy(&output.stdout).trim().to_string())
}

/// 品牌卡片风格图片：品牌渐变背景 + 白色卡片 + 品牌强调条（文字绘制将在 T1 接入字体库）
pub fn generate(prompt: &str, width: u32, height: u32, out: &Path) -> Result<(), String> {
    use image::{Rgba, RgbaImage};
    if width == 0 || height == 0 {
        return Err("图片尺寸非法".to_string());
    }
    let card_x = (width / 16).max(8);
    let card_y = (height / 8).max(8);
    let card_w = width.saturating_sub(card_x * 2).max(16);
    let card_h = height.saturating_sub(card_y * 2).max(16);
    let accent_bar_h = (card_h / 10).max(8).min(64);
    let _ = prompt;
    let img = RgbaImage::from_fn(width, height, |x, y| {
        // 品牌渐变背景 #E8F6EE -> #D9F3E4
        let t = (x as f32 / width.max(1) as f32) * 0.5 + (y as f32 / height.max(1) as f32) * 0.5;
        let bg_top = [232u8, 246, 238];
        let bg_bottom = [217u8, 243, 228];
        let mut color = [
            (bg_top[0] as f32 + (bg_bottom[0] as f32 - bg_top[0] as f32) * t) as u8,
            (bg_top[1] as f32 + (bg_bottom[1] as f32 - bg_top[1] as f32) * t) as u8,
            (bg_top[2] as f32 + (bg_bottom[2] as f32 - bg_top[2] as f32) * t) as u8,
            255u8,
        ];
        // 白色卡片
        if x >= card_x
            && x < card_x + card_w
            && y >= card_y
            && y < card_y + card_h
        {
            color = [255, 255, 255, 255];
            // 品牌强调条 #07C160
            let bar_x = card_x + (card_w / 24).max(4);
            if x >= bar_x
                && x < bar_x + 8
                && y >= card_y + (card_h / 12).max(4)
                && y < card_y + (card_h / 12).max(4) + accent_bar_h
            {
                color = [7, 193, 96, 255];
            }
        }
        Rgba(color)
    });
    img.save(out).map_err(|e| format!("保存图片失败：{e}"))?;
    Ok(())
}
