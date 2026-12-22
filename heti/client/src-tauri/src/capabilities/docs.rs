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

const DOC_WIDTH: usize = 9026;

fn display_units(value: &str) -> usize {
    value
        .chars()
        .map(|c| if c.is_ascii() { 1 } else { 2 })
        .sum()
}

fn numeric_value(value: &str) -> Option<f64> {
    let text = value.trim().replace(',', "");
    if text.is_empty() {
        return None;
    }
    if text.len() > 1 && text.starts_with('0') && !text.starts_with("0.") {
        return None;
    }
    text.parse::<f64>().ok()
}

fn docx_body_fonts() -> docx_rs::RunFonts {
    use docx_rs::RunFonts;
    RunFonts::new().ascii("Calibri").hi_ansi("Calibri").east_asia("宋体")
}

fn docx_heading_fonts() -> docx_rs::RunFonts {
    use docx_rs::RunFonts;
    RunFonts::new().ascii("Arial").hi_ansi("Arial").east_asia("黑体")
}

fn docx_body_run(text: &str) -> docx_rs::Run {
    use docx_rs::Run;
    Run::new()
        .add_text(text)
        .size(22)
        .color("1F2937")
        .fonts(docx_body_fonts())
}

fn docx_paragraph(text: &str) -> docx_rs::Paragraph {
    use docx_rs::{AlignmentType, LineSpacing, Paragraph};
    Paragraph::new()
        .first_line_chars(2)
        .align(AlignmentType::Both)
        .line_spacing(LineSpacing::new().line(360).after(120))
        .add_run(docx_body_run(text))
}

fn docx_bullet(text: &str) -> docx_rs::Paragraph {
    use docx_rs::{AlignmentType, LineSpacing, Paragraph, Run, SpecialIndentType};
    Paragraph::new()
        .indent(Some(420), Some(SpecialIndentType::Hanging(240)), None, None)
        .align(AlignmentType::Left)
        .line_spacing(LineSpacing::new().line(320).after(80))
        .add_run(
            Run::new()
                .add_text("• ")
                .size(22)
                .bold()
                .color("07C160")
                .fonts(docx_body_fonts()),
        )
        .add_run(docx_body_run(text))
}

fn docx_heading(level: u8, text: &str) -> docx_rs::Paragraph {
    use docx_rs::{LineSpacing, Paragraph, Run};
    let (size, color, before, after) = match level {
        1 => (32usize, "0B5D36", 360u32, 160u32),
        2 => (26, "111827", 260, 120),
        _ => (22, "374151", 200, 100),
    };
    let mut paragraph = Paragraph::new()
        .keep_next(true)
        .line_spacing(LineSpacing::new().before(before).after(after).line(300));
    if level == 1 {
        paragraph = paragraph.add_run(
            Run::new()
                .add_text("▌ ")
                .size(30)
                .bold()
                .color("07C160")
                .fonts(docx_heading_fonts()),
        );
    }
    paragraph.add_run(
        Run::new()
            .add_text(text)
            .size(size)
            .bold()
            .color(color)
            .fonts(docx_heading_fonts()),
    )
}

fn docx_table_widths(headers: &[String], rows: &[Vec<String>]) -> Vec<usize> {
    let columns = headers.len().max(1);
    let mut weights = vec![8usize; columns];
    for (i, header) in headers.iter().enumerate() {
        weights[i] = weights[i].max(display_units(header).clamp(6, 30));
    }
    for row in rows {
        for (i, cell) in row.iter().enumerate().take(columns) {
            weights[i] = weights[i].max(display_units(cell).clamp(6, 40));
        }
    }
    let weight_sum = weights.iter().sum::<usize>().max(1);
    let minimum = (DOC_WIDTH / columns).min(850).max(300);
    let mut widths: Vec<usize> = weights
        .iter()
        .map(|w| (DOC_WIDTH * w / weight_sum).max(minimum))
        .collect();
    let mut sum = widths.iter().sum::<usize>();
    if sum < DOC_WIDTH {
        if let Some(last) = widths.last_mut() {
            *last += DOC_WIDTH - sum;
        }
    } else {
        while sum > DOC_WIDTH {
            let Some((idx, _)) = widths.iter().enumerate().max_by_key(|(_, w)| **w) else {
                break;
            };
            if widths[idx] <= minimum {
                break;
            }
            widths[idx] -= 20;
            sum = widths.iter().sum();
        }
    }
    widths
}

fn docx_table(headers: &[String], rows: &[Vec<String>]) -> docx_rs::Table {
    use docx_rs::*;
    let headers = if headers.is_empty() {
        vec![String::new()]
    } else {
        headers.to_vec()
    };
    let widths = docx_table_widths(&headers, rows);
    let mut table_rows: Vec<TableRow> = Vec::new();
    let header_cells: Vec<TableCell> = headers
        .iter()
        .enumerate()
        .map(|(i, header)| {
            TableCell::new()
                .width(widths[i], WidthType::Dxa)
                .vertical_align(VAlignType::Center)
                .shading(Shading::new().fill("07C160"))
                .add_paragraph(
                    Paragraph::new()
                        .align(AlignmentType::Center)
                        .line_spacing(LineSpacing::new().line(260).before(40).after(40))
                        .add_run(
                            Run::new()
                                .add_text(header)
                                .size(20)
                                .bold()
                                .color("FFFFFF")
                                .fonts(docx_heading_fonts()),
                        ),
                )
        })
        .collect();
    table_rows.push(TableRow::new(header_cells));
    for (row_index, row) in rows.iter().enumerate() {
        let cells: Vec<TableCell> = (0..headers.len())
            .map(|i| {
                let text = row.get(i).cloned().unwrap_or_default();
                let numeric = numeric_value(&text).is_some();
                let fill = if row_index % 2 == 1 { "F6FBF8" } else { "FFFFFF" };
                TableCell::new()
                    .width(widths[i], WidthType::Dxa)
                    .vertical_align(VAlignType::Center)
                    .shading(Shading::new().fill(fill))
                    .add_paragraph(
                        Paragraph::new()
                            .align(if numeric { AlignmentType::Right } else { AlignmentType::Left })
                            .line_spacing(LineSpacing::new().line(260).before(30).after(30))
                            .add_run(
                                Run::new()
                                    .add_text(&text)
                                    .size(20)
                                    .color("1F2937")
                                    .fonts(docx_body_fonts()),
                            ),
                    )
            })
            .collect();
        table_rows.push(TableRow::new(cells));
    }
    let mut borders = TableBorders::new();
    for position in [
        TableBorderPosition::Top,
        TableBorderPosition::Left,
        TableBorderPosition::Bottom,
        TableBorderPosition::Right,
        TableBorderPosition::InsideH,
        TableBorderPosition::InsideV,
    ] {
        borders = borders.set(TableBorder::new(position).size(4).color("D9E7DF"));
    }
    Table::new(table_rows)
        .width(5000, WidthType::Pct)
        .layout(TableLayoutType::Fixed)
        .set_grid(widths)
        .set_borders(borders)
        .margins(TableCellMargins::new().margin(80, 120, 80, 120))
        .align(TableAlignmentType::Center)
}

fn docx_title_band(title: &str) -> docx_rs::Table {
    use docx_rs::*;
    let generated = chrono::Local::now().format("%Y年%m月%d日").to_string();
    let cell = TableCell::new()
        .width(DOC_WIDTH, WidthType::Dxa)
        .shading(Shading::new().fill("E8F9EF"))
        .add_paragraph(
            Paragraph::new()
                .line_spacing(LineSpacing::new().before(220).after(60))
                .add_run(
                    Run::new()
                        .add_text("核体 - HeTi · 正式交付文档")
                        .size(18)
                        .bold()
                        .color("0B6B3A")
                        .fonts(docx_heading_fonts()),
                ),
        )
        .add_paragraph(
            Paragraph::new()
                .line_spacing(LineSpacing::new().before(40).after(80))
                .add_run(
                    Run::new()
                        .add_text(title)
                        .size(40)
                        .bold()
                        .color("0B3D2A")
                        .fonts(docx_heading_fonts()),
                ),
        )
        .add_paragraph(
            Paragraph::new()
                .line_spacing(LineSpacing::new().after(180))
                .add_run(
                    Run::new()
                        .add_text(format!("生成日期：{generated} · 自动排版"))
                        .size(18)
                        .color("4B7A5E")
                        .fonts(docx_body_fonts()),
                ),
        );
    Table::new(vec![TableRow::new(vec![cell])])
        .width(5000, WidthType::Pct)
        .layout(TableLayoutType::Fixed)
        .set_grid(vec![DOC_WIDTH])
        .set_borders(
            TableBorders::new()
                .set(TableBorder::new(TableBorderPosition::Top).size(4).color("D9E7DF"))
                .set(TableBorder::new(TableBorderPosition::Left).size(4).color("D9E7DF"))
                .set(TableBorder::new(TableBorderPosition::Bottom).size(4).color("D9E7DF"))
                .set(TableBorder::new(TableBorderPosition::Right).size(4).color("D9E7DF")),
        )
        .margins(TableCellMargins::new().margin(160, 240, 160, 240))
}

fn generate_docx(title: &str, blocks: &[Block], artifact_dir: &Path) -> Result<String, String> {
    use docx_rs::*;
    let path = artifact_dir.join(format!("{}.docx", safe_file_name(title)));
    let footer = Footer::new().add_paragraph(
        Paragraph::new()
            .align(AlignmentType::Center)
            .add_run(
                Run::new()
                    .add_text("核体 - HeTi · 自动生成 · 第 ")
                    .size(16)
                    .color("9CA3AF")
                    .fonts(docx_body_fonts()),
            )
            .add_page_num(PageNum::new())
            .add_run(
                Run::new()
                    .add_text(" 页")
                    .size(16)
                    .color("9CA3AF")
                    .fonts(docx_body_fonts()),
            ),
    );
    let mut docx = Docx::new()
        .page_margin(PageMargin {
            top: 1440,
            left: 1440,
            bottom: 1440,
            right: 1440,
            header: 720,
            footer: 720,
            gutter: 0,
        })
        .footer(footer)
        .add_table(docx_title_band(title))
        .add_paragraph(Paragraph::new().line_spacing(LineSpacing::new().after(80)));
    let title_heading = blocks.first().and_then(|block| match block {
        Block::Heading(1, text) if text.trim() == title.trim() => Some(()),
        _ => None,
    });
    for (index, block) in blocks.iter().enumerate() {
        if index == 0 && title_heading.is_some() {
            continue;
        }
        match block {
            Block::Heading(level, text) => {
                docx = docx.add_paragraph(docx_heading(*level, text));
            }
            Block::Bullet(text) => {
                docx = docx.add_paragraph(docx_bullet(text));
            }
            Block::Paragraph(text) => {
                docx = docx.add_paragraph(docx_paragraph(text));
            }
            Block::Table(headers, rows) => {
                docx = docx
                    .add_table(docx_table(headers, rows))
                    .add_paragraph(Paragraph::new().line_spacing(LineSpacing::new().after(100)));
            }
        }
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
        "message": "已按默认专业排版生成 Word 文档",
    })
    .to_string())
}

fn xlsx_err(error: rust_xlsxwriter::XlsxError) -> String {
    format!("生成 XLSX 失败：{error}")
}

fn generate_xlsx(title: &str, blocks: &[Block], artifact_dir: &Path) -> Result<String, String> {
    use rust_xlsxwriter::{Format, FormatAlign, FormatBorder, Workbook};
    let path = artifact_dir.join(format!("{}.xlsx", safe_file_name(title)));
    let mut workbook = Workbook::new();
    let worksheet = workbook.add_worksheet();
    let sheet_name: String = safe_file_name(title).chars().take(31).collect();
    worksheet.set_name(&sheet_name).map_err(xlsx_err)?;

    let max_cols = blocks
        .iter()
        .map(|block| match block {
            Block::Table(headers, rows) => headers
                .len()
                .max(rows.iter().map(|r| r.len()).max().unwrap_or(0))
                .max(1),
            _ => 1,
        })
        .max()
        .unwrap_or(1)
        .clamp(1, 32);
    let last_col = (max_cols - 1) as u16;

    let title_fmt = Format::new()
        .set_bold()
        .set_font_name("微软雅黑")
        .set_font_size(18)
        .set_font_color("FFFFFF")
        .set_background_color("07C160")
        .set_align(FormatAlign::Left)
        .set_align(FormatAlign::VerticalCenter);
    let subtitle_fmt = Format::new()
        .set_font_name("微软雅黑")
        .set_font_size(9)
        .set_font_color("4B7A5E")
        .set_background_color("F3FBF6")
        .set_align(FormatAlign::Left)
        .set_align(FormatAlign::VerticalCenter)
        .set_indent(1);
    let section_fmt = Format::new()
        .set_bold()
        .set_font_name("微软雅黑")
        .set_font_size(11)
        .set_font_color("0B6B3A")
        .set_background_color("E8F9EF")
        .set_border_bottom(FormatBorder::Medium)
        .set_border_bottom_color("07C160")
        .set_align(FormatAlign::Left)
        .set_align(FormatAlign::VerticalCenter)
        .set_indent(1);
    let body_fmt = Format::new()
        .set_font_name("微软雅黑")
        .set_font_size(10)
        .set_font_color("1F2937")
        .set_text_wrap()
        .set_align(FormatAlign::Left)
        .set_align(FormatAlign::VerticalCenter);
    let header_fmt = Format::new()
        .set_bold()
        .set_font_name("微软雅黑")
        .set_font_size(10)
        .set_font_color("FFFFFF")
        .set_background_color("059B4D")
        .set_border(FormatBorder::Thin)
        .set_border_color("D1E7DB")
        .set_text_wrap()
        .set_align(FormatAlign::Center)
        .set_align(FormatAlign::VerticalCenter);
    let table_body_fmt = Format::new()
        .set_font_name("微软雅黑")
        .set_font_size(10)
        .set_font_color("1F2937")
        .set_border(FormatBorder::Thin)
        .set_border_color("E5E7EB")
        .set_text_wrap()
        .set_align(FormatAlign::Left)
        .set_align(FormatAlign::VerticalCenter);
    let table_body_alt_fmt = Format::new()
        .set_font_name("微软雅黑")
        .set_font_size(10)
        .set_font_color("1F2937")
        .set_background_color("F7FBF8")
        .set_border(FormatBorder::Thin)
        .set_border_color("E5E7EB")
        .set_text_wrap()
        .set_align(FormatAlign::Left)
        .set_align(FormatAlign::VerticalCenter);
    let table_num_fmt = Format::new()
        .set_font_name("微软雅黑")
        .set_font_size(10)
        .set_font_color("1F2937")
        .set_border(FormatBorder::Thin)
        .set_border_color("E5E7EB")
        .set_text_wrap()
        .set_align(FormatAlign::Right)
        .set_align(FormatAlign::VerticalCenter);
    let table_alt_num_fmt = Format::new()
        .set_font_name("微软雅黑")
        .set_font_size(10)
        .set_font_color("1F2937")
        .set_background_color("F7FBF8")
        .set_border(FormatBorder::Thin)
        .set_border_color("E5E7EB")
        .set_text_wrap()
        .set_align(FormatAlign::Right)
        .set_align(FormatAlign::VerticalCenter);

    let generated = chrono::Local::now().format("%Y-%m-%d").to_string();
    worksheet
        .merge_range(0, 0, 0, last_col, title, &title_fmt)
        .map_err(xlsx_err)?;
    worksheet.set_row_height(0, 34.0).map_err(xlsx_err)?;
    worksheet
        .merge_range(
            1,
            0,
            1,
            last_col,
            &format!("核体 - HeTi · 自动生成 · {generated}"),
            &subtitle_fmt,
        )
        .map_err(xlsx_err)?;
    worksheet.set_row_height(1, 22.0).map_err(xlsx_err)?;

    let mut row: u32 = 3;
    let mut column_widths = vec![10.0f64; max_cols];
    let mut first_table_header: Option<u32> = None;
    let mut first_table_end: Option<(u32, u16)> = None;

    let title_heading = blocks.first().and_then(|block| match block {
        Block::Heading(1, text) if text.trim() == title.trim() => Some(()),
        _ => None,
    });
    for (index, block) in blocks.iter().enumerate() {
        if index == 0 && title_heading.is_some() {
            continue;
        }
        match block {
            Block::Heading(_, text) => {
                worksheet
                    .merge_range(row, 0, row, last_col, text, &section_fmt)
                    .map_err(xlsx_err)?;
                worksheet.set_row_height(row, 24.0).map_err(xlsx_err)?;
                row += 1;
            }
            Block::Bullet(text) | Block::Paragraph(text) => {
                let value = if matches!(block, Block::Bullet(_)) {
                    format!("• {text}")
                } else {
                    text.clone()
                };
                worksheet
                    .merge_range(row, 0, row, last_col, &value, &body_fmt)
                    .map_err(xlsx_err)?;
                row += 1;
            }
            Block::Table(headers, rows) => {
                let columns = headers
                    .len()
                    .max(rows.iter().map(|r| r.len()).max().unwrap_or(0))
                    .max(1)
                    .min(max_cols);
                let header_row = row;
                for col in 0..columns {
                    let value = headers.get(col).cloned().unwrap_or_default();
                    worksheet
                        .write_string_with_format(row, col as u16, &value, &header_fmt)
                        .map_err(xlsx_err)?;
                    column_widths[col] = column_widths[col]
                        .max((display_units(&value) as f64 * 1.4 + 4.0).clamp(10.0, 34.0));
                }
                worksheet.set_row_height(row, 26.0).map_err(xlsx_err)?;
                row += 1;
                let mut last_row = header_row;
                for (row_index, data_row) in rows.iter().enumerate() {
                    let alternate = row_index % 2 == 1;
                    for col in 0..columns {
                        let value = data_row.get(col).cloned().unwrap_or_default();
                        let numeric = numeric_value(&value);
                        let format = match (alternate, numeric.is_some()) {
                            (false, false) => &table_body_fmt,
                            (true, false) => &table_body_alt_fmt,
                            (false, true) => &table_num_fmt,
                            (true, true) => &table_alt_num_fmt,
                        };
                        if let Some(number) = numeric {
                            worksheet
                                .write_number_with_format(row, col as u16, number, format)
                                .map_err(xlsx_err)?;
                        } else {
                            worksheet
                                .write_string_with_format(row, col as u16, &value, format)
                                .map_err(xlsx_err)?;
                        }
                        column_widths[col] = column_widths[col]
                            .max((display_units(&value) as f64 * 1.3 + 4.0).clamp(10.0, 34.0));
                    }
                    last_row = row;
                    row += 1;
                }
                if first_table_header.is_none() {
                    first_table_header = Some(header_row);
                    first_table_end = Some((last_row, (columns - 1) as u16));
                }
                row += 1;
            }
        }
    }

    let total_width: f64 = column_widths.iter().sum();
    if total_width > 120.0 {
        let scale = 120.0 / total_width;
        for width in &mut column_widths {
            *width = (*width * scale).max(9.0);
        }
    }
    for (index, width) in column_widths.iter().enumerate() {
        worksheet
            .set_column_width(index as u16, *width)
            .map_err(xlsx_err)?;
    }
    if let (Some(header_row), Some((last_row, last_col))) = (first_table_header, first_table_end) {
        let _ = worksheet.set_freeze_panes(header_row + 1, 0);
        let _ = worksheet.autofilter(header_row, 0, last_row, last_col);
    }
    worksheet.set_tab_color("07C160");
    worksheet.set_paper_size(9);
    if max_cols > 5 {
        worksheet.set_landscape();
    }
    let _ = worksheet.set_print_fit_to_pages(1, 0);
    worksheet.set_print_center_horizontally(true);
    worksheet.set_footer("&L核体 - HeTi&C自动生成&R第 &P 页 / &N 页");
    workbook.save(&path).map_err(xlsx_err)?;
    let size = std::fs::metadata(&path).map(|m| m.len()).unwrap_or(0);
    Ok(json!({
        "name": path.file_name().and_then(|n| n.to_str()).unwrap_or("document.xlsx"),
        "path": path.to_string_lossy(),
        "sizeBytes": size,
        "mime": "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "message": "已按默认专业排版生成 Excel 表格",
    })
    .to_string())
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::Value;

    #[test]
    fn generates_styled_docx_and_xlsx() {
        let dir = std::env::temp_dir().join(format!("heti-doc-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let lines = vec![
            "# 2026 年度工作总结".to_string(),
            "2026 年围绕经营目标推进重点工作，整体完成情况良好。".to_string(),
            "## 一、重点工作完成情况".to_string(),
            "- 完成核心产品升级与交付".to_string(),
            "- 建立客户成功与运营协同机制".to_string(),
            "| 指标 | 年度目标 | 实际完成 | 完成率 |".to_string(),
            "|---|---|---|---|".to_string(),
            "| 营业收入（万元） | 1000 | 1200 | 120% |".to_string(),
            "| 新增客户（家） | 20 | 28 | 140% |".to_string(),
            "## 二、下一步计划".to_string(),
            "持续优化产品体验，完善交付标准，提升客户满意度。".to_string(),
        ];
        for format in ["docx", "xlsx"] {
            let raw = generate("2026 年度工作总结", format, &lines, &dir).unwrap();
            let value: Value = serde_json::from_str(&raw).unwrap();
            let path = value["path"].as_str().unwrap();
            let size = std::fs::metadata(path).unwrap().len();
            assert!(size > 4000, "{format} too small: {size}");
            let bytes = std::fs::read(path).unwrap();
            assert!(bytes.starts_with(b"PK"), "{format} is not a zip container");
        }
    }
}
