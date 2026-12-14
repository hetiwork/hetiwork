# 核体 HeTi 品牌规范（Brand Guidelines）

> 版本：v1.0  
> 日期：2026-12-14  
> 适用范围：HeTi / 核体 产品、管理端、小程序、运营物料与对外传播  
> 资产目录：`brand/`

---

## 1. 品牌标识

### 1.1 Logo 构成
- **图形标（Mark）**：抽象“核”意象，由中心核点 + 三层轨道环 + 轨道节点组成，表达“核验/核心/聚合”的产品气质。
- **字标（Wordmark）**：上方中文「核体」，下方英文「HeTi」。
- **组合方式**：正方形圆角底容器内，上部图形标、下部字标，垂直居中排布。

### 1.2 版本
| 文件 | 用途 |
|---|---|
| `logo.svg` | 浅色底主版（矢量，首选） |
| `logo-dark.svg` | 深色底反白版（矢量） |
| `logo-mark.svg` | 仅图形标，浅色底（头像/小尺寸图标） |
| `logo-mark-dark.svg` | 仅图形标，深色底 |
| `logo-canvas.html` | Canvas 参数化绘制稿，可浏览器打开预览与导出 PNG/SVG |

---

## 2. 色彩

### 2.1 主色
| 名称 | 色值 | RGB | 用途 |
|---|---:|---:|---|
| 品牌绿 Brand Green | `#07C160` | 7, 193, 96 | 主品牌色、图形标、按钮、强调 |
| 品牌绿（深） | `#06AD56` | 6, 173, 86 | 按压态/深色场景可选辅助 |

### 2.2 中性色
| 名称 | 色值 | 用途 |
|---|---:|---|
| 墨黑 Ink | `#1A1A1A` | 浅底主字 |
| 次级灰 Sub | `#4A4A4A` | 浅底英文/次级信息 |
| 浅底白 | `#FFFFFF` | 浅底背景 |
| 深底 | `#141A17` | 深底背景（带微绿调的深色） |
| 深底字 | `#F2F5F3` | 深底主字 |
| 深底次级字 | `#B7C2BC` | 深底英文/次级信息 |
| 深底描边 | `#2A332E` | 深底容器描边（可选） |

### 2.3 使用规则
- 品牌绿为图形标唯一主色，不做渐变彩虹处理。
- 浅色底版本默认白底 + 绿标 + 墨黑字；深色底版本默认深底 + 绿标 + 浅色字。
- 正文/界面中品牌绿大面积使用时需保证文字对比度（白字 on #07C160 需注意小号字可读性，关键正文优先用墨黑）。

---

## 3. 字体

### 3.1 字标字体
- **中文「核体」**：`Noto Sans CJK SC`（思源黑体简体）/ `Source Han Sans SC`，字重 Bold（700）。
- **英文「HeTi」**：`Noto Sans` / `Helvetica Neue` / Arial，字重 Medium（500）。
- **回退栈（Web/SVG）**：`'Noto Sans CJK SC', 'Noto Sans SC', 'Source Han Sans SC', 'PingFang SC', 'Microsoft YaHei', sans-serif`。

### 3.2 系统/界面字体建议
- 中文界面：`PingFang SC`（macOS/iOS）、`Microsoft YaHei`（Windows）、`Noto Sans CJK SC`（Linux/Android/服务端渲染）。
- 数字/英文：系统 sans-serif 或 `Inter`/`Helvetica Neue`。

### 3.3 字形要求
- 所有导出物料中的中文必须真实渲染，**不得出现方框/豆腐块/占位字形**。
- 服务端渲染（Node/@resvg/resvg-js）必须显式加载 Noto Sans CJK 字体文件。

---

## 4. 尺寸、留白与最小尺寸

### 4.1 容器与圆角
- Logo 容器为正方形。
- 圆角半径 = 边长 × **22%**（与 iOS/通用圆角方形视觉一致，512px 时约 112px）。

### 4.2 安全留白
- 图形与字标整体距容器边缘的最小安全边距：边长 × **12%**。
- 图形标单独使用时，四周留白不少于标记直径的 **20%**。

### 4.3 最小尺寸
| 场景 | 最小尺寸 | 说明 |
|---|---:|---|
| 完整 Logo（含字标） | 32 × 32 px（屏幕）/ 8 mm（印刷） | 小于此尺寸中文易糊，改用仅图形标 |
| 仅图形标 | 16 × 16 px（屏幕）/ 4 mm（印刷） | favicon/小图标场景 |
| 小程序头像 | 512 × 512 px | 使用完整 Logo 或图形标均可 |

---

## 5. 禁用示例（Don'ts）

- ❌ 不要拉伸、压扁、旋转 Logo。
- ❌ 不要更改品牌绿为其他颜色（单色场景除外，需整体单色）。
- ❌ 不要在低对比度背景上使用（如绿底上放绿标、杂乱图片上无底直接放字）。
- ❌ 不要给图形标添加阴影、描边渐变、3D 效果等装饰。
- ❌ 不要替换字标字体为宋体/艺术字/手写体。
- ❌ 不要改变“图形在上、中文在中、英文在下”的排布关系。
- ❌ 不要裁切安全留白导致标识贴边。
- ❌ 不要在 Logo 内叠加其他文字或徽章。

---

## 6. 各端使用映射

| 场景 | 推荐资产 | 尺寸/格式 | 备注 |
|---|---|---:|---|
| 管理端浏览器 favicon | `exports/favicon.ico`（含 16/32/48）或 `admin-ui/public/favicon.ico` | 16/32/48 ICO | 已同步到 `admin-ui/public/favicon.ico` |
| 管理端侧栏/登录页 Logo | `logo.svg` / `admin-ui/public/logo.svg` | SVG 矢量 | 浅色背景用主版，深色侧栏用 `logo-dark.svg` |
| iOS 桌面/书签 | `exports/apple-touch-icon-180.png` | 180×180 PNG | |
| 小程序头像 | `exports/miniapp-avatar-512.png` | 512×512 PNG | 正方形圆角底，直接可用 |
| 启动画面/启动图占位 | `exports/splash-1024x1024.png` | 1024×1024 PNG | 可按实际启动图尺寸居中嵌入 |
| 通用 PNG（浅底） | `exports/logo-light-{1024,512,256,128,64,32}.png` | 对应尺寸 | |
| 通用 PNG（深底） | `exports/logo-dark-{1024,512,256,128,64,32}.png` | 对应尺寸 | |
| 社交/IM 头像 | `exports/logo-light-512.png` 或 `logo-mark.svg` | 512 PNG / SVG | 平台会自动裁圆时优先用图形标版 |
| 文档/演示 | `logo.svg` | SVG | 矢量优先 |
| 单色/水印 | 基于 `logo-mark.svg` 改填充色 | SVG | 仅限单色场景 |

---

## 7. 导出清单（exports/）

```
brand/exports/
├── logo-light-1024.png
├── logo-light-512.png
├── logo-light-256.png
├── logo-light-128.png
├── logo-light-64.png
├── logo-light-32.png
├── logo-dark-1024.png
├── logo-dark-512.png
├── logo-dark-256.png
├── logo-dark-128.png
├── logo-dark-64.png
├── logo-dark-32.png
├── favicon.ico              (16/32/48)
├── apple-touch-icon-180.png
├── admin-favicon.png
├── miniapp-avatar-512.png
└── splash-1024x1024.png
```

---

## 8. 复现与生成

- **预览/手工导出**：浏览器打开 `brand/logo-canvas.html`（Canvas 实时绘制）。
- **批量生成**：在 `brand/` 目录执行：
  ```bash
  npm install
  node generate.mjs
  ```
- **依赖**：`@resvg/resvg-js`（SVG→PNG 渲染）、`pngjs`（校验读取）。字体使用系统已安装的 `Noto Sans CJK SC`。
- **校验**：`node verify.mjs`（检查尺寸、PNG 签名、非空白、品牌绿像素、深浅底分布）。

---

## 9. 资源归属
HeTi / 核体 品牌标识与本目录下导出物为项目内部资产，使用需遵循本规范。
