// 文档解析与生成：DOCX/XLSX/PPTX/PDF/TXT/MD/CSV/JSON 解析；DOCX/XLSX 生成
use serde_json::json;
use std::io::Read;
use std::path::Path;

// ---------------------------------------------------------------------------
// 解析
// ---------------------------------------------------------------------------

/// 提取附件文本用于对话上下文，限制长度避免撑爆上下文
pub fn parse_for_prompt(path: &str, max_chars: usize) -> Option<String> {
    let text = parse(path).ok()?;
    if text.trim().is_empty() {
        return None;
    }
    Some(text.chars().take(max_chars).collect())
}

pub fn parse(path: &str) -> Result<String, String> {
    let file = Path::new(path);
    if !file.is_file() {
        return Err(format!("文件不存在：{path}"));
    }
    let ext = file
        .extension()
        .and_then(|e| e.to_str())
        .unwrap_or("")
        .to_lowercase();
    match ext.as_str() {
        "txt" | "md" | "csv" | "json" | "xml" | "yml" | "yaml" | "log" => {
            let bytes = std::fs::read(file).map_err(|e| format!("读取文件失败：{e}"))?;
            Ok(String::from_utf8_lossy(&bytes).to_string())
        }
        "docx" => parse_docx(file),
        "pptx" => parse_pptx(file),
        "xlsx" => parse_xlsx(file),
        "pdf" => parse_pdf(file),
        "png" | "jpg" | "jpeg" | "bmp" | "gif" | "webp" | "tif" | "tiff" => {
            let text = super::image::ocr(path)?;
            Ok(format!("## 图片 OCR 识别结果\n\n{text}"))
        }
        other => Err(format!(
            "暂不支持的文档格式：{other}（旧版二进制 Office 格式将在 T2 提供）"
        )),
    }
}

fn read_zip_entry(archive: &mut zip::ZipArchive<std::fs::File>, name: &str) -> Option<String> {
    let mut entry = archive.by_name(name).ok()?;
    let mut buf: Vec<u8> = Vec::new();
    entry.read_to_end(&mut buf).ok()?;
    Some(String::from_utf8_lossy(&buf).to_string())
}

/// 极简 XML 文本提取：块级标签转换行，其余标签剔除，实体解码
fn xml_to_text(xml: &str, block_tags: &[&str]) -> String {
    let mut out = String::new();
    let mut in_tag = false;
    for chunk in xml.split_inclusive(|c| c == '<' || c == '>') {
        if chunk.starts_with('<') {
            in_tag = true;
            let tag = chunk;
            let closing = tag.starts_with("</");
            let tag_name: String = tag
                .trim_start_matches("</")
                .trim_start_matches('<')
                .chars()
                .take_while(|c| c.is_ascii_alphanumeric())
                .collect::<String>()
                .to_lowercase();
            if (closing || tag.ends_with("/>")) && block_tags.iter().any(|t| *t == tag_name) {
                out.push('\n');
            }
        } else if chunk.ends_with('>') {
            in_tag = false;
        } else if !in_tag {
            out.push_str(chunk);
        }
    }
    decode_entities(out.trim().to_string())
}

fn decode_entities(text: String) -> String {
    text.replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
}

fn parse_docx(file: &Path) -> Result<String, String> {
    let f = std::fs::File::open(file).map_err(|e| format!("打开 DOCX 失败：{e}"))?;
    let mut archive = zip::ZipArchive::new(f).map_err(|e| format!("解析 DOCX 失败：{e}"))?;
    let xml = read_zip_entry(&mut archive, "word/document.xml")
        .ok_or("DOCX 中缺少 word/document.xml")?;
    let text = xml_to_text(&xml, &["w:p", "w:br"]);
    // 按空行压缩
    let mut out = String::new();
    let mut last_blank = false;
    for line in text.lines() {
        let line = line.trim();
        if line.is_empty() {
            if !last_blank {
                out.push('\n');
            }
            last_blank = true;
        } else {
            out.push_str(line);
            out.push('\n');
            last_blank = false;
        }
    }
    Ok(out.trim().to_string())
}

fn parse_pptx(file: &Path) -> Result<String, String> {
    let f = std::fs::File::open(file).map_err(|e| format!("打开 PPTX 失败：{e}"))?;
    let mut archive = zip::ZipArchive::new(f).map_err(|e| format!("解析 PPTX 失败：{e}"))?;
    let mut slides: Vec<String> = Vec::new();
    for i in 1..=100 {
        let name = format!("ppt/slides/slide{i}.xml");
        if archive.file_names().any(|n| n == name) {
            if let Some(xml) = read_zip_entry(&mut archive, &name) {
                let text = xml_to_text(&xml, &["a:p", "a:br"]);
                if !text.trim().is_empty() {
                    slides.push(format!("## 幻灯片 {i}\n\n{}", text.trim()));
                }
            }
        } else {
            break;
        }
    }
    Ok(slides.join("\n\n"))
}

fn parse_xlsx(file: &Path) -> Result<String, String> {
    use calamine::{open_workbook_auto, Data, Reader};
    let mut workbook =
        open_workbook_auto(file).map_err(|e| format!("解析 XLSX 失败：{e}"))?;
    let names = workbook.sheet_names().to_vec();
    let mut out = String::new();
    for name in names {
        if let Ok(range) = workbook.worksheet_range(&name) {
            out.push_str(&format!("## 工作表 {name}\n\n"));
            for row in range.rows() {
                let cells: Vec<String> = row
                    .iter()
                    .map(|c| match c {
                        Data::String(s) => s.clone(),
                        Data::Float(f) => {
                            if f.fract() == 0.0 {
                                format!("{}", *f as i64)
                            } else {
                                f.to_string()
                            }
                        }
                        Data::Int(i) => i.to_string(),
                        Data::Bool(b) => b.to_string(),
                        _ => String::new(),
                    })
                    .collect();
                if cells.iter().any(|c| !c.is_empty()) {
                    out.push_str(&format!("| {} |\n", cells.join(" | ")));
                }
            }
            out.push('\n');
        }
    }
    Ok(out.trim().to_string())
}

fn parse_pdf(file: &Path) -> Result<String, String> {
    pdf_extract::extract_text(file).map_err(|e| format!("解析 PDF 失败：{e}"))
}

// ---------------------------------------------------------------------------
// 生成
// ---------------------------------------------------------------------------

#[derive(Debug, Clone)]
enum Block {
    Heading(u8, String),
    Bullet(String),
    Paragraph(String),
    Table(Vec<String>, Vec<Vec<String>>),
}

fn lines_to_blocks(lines: &[String]) -> Vec<Block> {
    let mut blocks: Vec<Block> = Vec::new();
    let mut table_rows: Vec<Vec<String>> = Vec::new();
    let flush_table = |blocks: &mut Vec<Block>, rows: &mut Vec<Vec<String>>| {
        if !rows.is_empty() {
            let headers = rows[0].clone();
            let body = rows[1..].to_vec();
            blocks.push(Block::Table(headers, body));
            rows.clear();
        }
    };
    for raw in lines {
        let line = raw.trim();
        if line.starts_with('|') && line.ends_with('|') {
            let cells: Vec<String> = line
                .trim_matches('|')
                .split('|')
                .map(|c| c.trim().to_string())
                .collect();
            if cells.iter().all(|c| c.starts_with("---") || c.is_empty() || c.trim_start_matches(':').starts_with('-')) {
                continue;
            }
            table_rows.push(cells);
            continue;
        }
        flush_table(&mut blocks, &mut table_rows);
        if let Some(h) = line.strip_prefix("### ") {
            blocks.push(Block::Heading(3, h.to_string()));
        } else if let Some(h) = line.strip_prefix("## ") {
            blocks.push(Block::Heading(2, h.to_string()));
        } else if let Some(h) = line.strip_prefix("# ") {
            blocks.push(Block::Heading(1, h.to_string()));
        } else if let Some(b) = line.strip_prefix("- ").or_else(|| line.strip_prefix("* ")) {
            blocks.push(Block::Bullet(b.to_string()));
        } else if !line.is_empty() {
            blocks.push(Block::Paragraph(line.to_string()));
        }
    }
    flush_table(&mut blocks, &mut table_rows);
    blocks
}

fn safe_file_name(title: &str) -> String {
    let cleaned: String = title
        .chars()
        .map(|c| {
            if c.is_whitespace()
                || r#"/\:*?"<>|"#.contains(c)
            {
                '_'
            } else {
                c
            }
        })
        .collect();
    if cleaned.is_empty() {
        "文档".to_string()
    } else {
        cleaned
    }
}

pub fn generate(title: &str, format: &str, lines: &[String], artifact_dir: &Path) -> Result<String, String> {
    std::fs::create_dir_all(artifact_dir).map_err(|e| e.to_string())?;
    let blocks = lines_to_blocks(lines);
    match format {
        "xlsx" | "excel" => generate_xlsx(title, &blocks, artifact_dir),
        "pptx" | "ppt" => Err("PPT 生成将在 T2 提供（模板 + 改写 slide XML 方案）".to_string()),
        _ => generate_docx(title, &blocks, artifact_dir),
    }
}

fn generate_docx(title: &str, blocks: &[Block], artifact_dir: &Path) -> Result<String, String> {
    use docx_rs::{Docx, Paragraph, Run};
    let path = artifact_dir.join(format!("{}.docx", safe_file_name(title)));
    let mut docx = Docx::new()
        .add_paragraph(
            Paragraph::new().add_run(Run::new().add_text(title).bold().size(48)),
        );
    for block in blocks {
        let paragraph = match block {
            Block::Heading(level, text) => {
                let size = match level {
                    1 => 40u32,
                    2 => 34,
                    _ => 30,
                };
                Paragraph::new().add_run(Run::new().add_text(text).bold().size(size as usize))
            }
            Block::Bullet(text) => Paragraph::new().add_run(Run::new().add_text(format!("• {text}"))),
            Block::Paragraph(text) => Paragraph::new().add_run(Run::new().add_text(text)),
            Block::Table(headers, rows) => {
                let mut text = headers.join(" | ");
                for row in rows {
                    text.push_str("\n");
                    text.push_str(&row.join(" | "));
                }
                Paragraph::new().add_run(Run::new().add_text(text))
            }
        };
        docx = docx.add_paragraph(paragraph);
    }
    let mut file = std::fs::File::create(&path).map_err(|e| format!("创建文件失败：{e}"))?;
    docx.build()
        .pack(&mut file)
        .map_err(|e| format!("生成 DOCX 失败：{e}"))?;
    let size = std::fs::metadata(&path).map(|m| m.len()).unwrap_or(0);
    Ok(json!({
        "name": path.file_name().and_then(|n| n.to_str()).unwrap_or("document.docx"),
        "path": path.to_string_lossy(),
        "sizeBytes": size,
        "mime": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "message": "文档已生成",
    })
    .to_string())
}

fn generate_xlsx(title: &str, blocks: &[Block], artifact_dir: &Path) -> Result<String, String> {
    use rust_xlsxwriter::{Format, Workbook};
    let path = artifact_dir.join(format!("{}.xlsx", safe_file_name(title)));
    let mut workbook = Workbook::new();
    let worksheet = workbook.add_worksheet();
    let _ = worksheet.set_name(&safe_file_name(title));
    let heading = Format::new().set_bold();
    let mut row: u32 = 0;
    let _ = worksheet.write_with_format(row, 0, title, &heading);
    row += 2;
    for block in blocks {
        match block {
            Block::Heading(_, text) => {
                let _ = worksheet.write_with_format(row, 0, text, &heading);
                row += 1;
            }
            Block::Bullet(text) | Block::Paragraph(text) => {
                let _ = worksheet.write(row, 0, text);
                row += 1;
            }
            Block::Table(headers, rows) => {
                for (i, h) in headers.iter().enumerate() {
                    let _ = worksheet.write_with_format(row, i as u16, h, &heading);
                }
                row += 1;
                for r in rows {
                    for (i, cell) in r.iter().enumerate() {
                        let _ = worksheet.write(row, i as u16, cell);
                    }
                    row += 1;
                }
                row += 1;
            }
        }
    }
    workbook
        .save(&path)
        .map_err(|e| format!("生成 XLSX 失败：{e}"))?;
    let size = std::fs::metadata(&path).map(|m| m.len()).unwrap_or(0);
    Ok(json!({
        "name": path.file_name().and_then(|n| n.to_str()).unwrap_or("document.xlsx"),
        "path": path.to_string_lossy(),
        "sizeBytes": size,
        "mime": "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "message": "文档已生成",
    })
    .to_string())
}
