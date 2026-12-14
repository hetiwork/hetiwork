# 核体 HeTi 设计令牌（UI 统一规范）

所有端（桌面客户端、管理后台、小程序）必须引用本文件的取值，不得自行发明颜色/圆角/间距。

## 品牌

| 令牌 | 值 | 用途 |
| --- | --- | --- |
| `brand.primary` | `#07C160` | 主按钮、选中态、在线状态、Logo 主色 |
| `brand.primaryHover` | `#06AD56` | 主按钮 hover |
| `brand.primaryPressed` | `#059B4D` | 主按钮 active |
| `brand.primarySoft` | `rgba(7,193,96,.10)` | 浅色高亮底 |
| `brand.onPrimary` | `#FFFFFF` | 主色上的文字 |

## 浅色主题

| 令牌 | 值 |
| --- | --- |
| `bg.app` | `#F5F5F5` |
| `bg.sidebar` | `#EDEDED` |
| `bg.card` | `#FFFFFF` |
| `bg.input` | `#FFFFFF` |
| `text.primary` | `#191919` |
| `text.secondary` | `#888888` |
| `text.tertiary` | `#B2B2B2` |
| `border.default` | `#E5E5E5` |
| `border.strong` | `#D4D4D4` |
| `bubble.user` | `#95EC69` |
| `bubble.assistant` | `#FFFFFF` |

## 深色主题

| 令牌 | 值 |
| --- | --- |
| `bg.app` | `#191919` |
| `bg.sidebar` | `#232323` |
| `bg.card` | `#2A2A2A` |
| `bg.input` | `#2A2A2A` |
| `text.primary` | `#E0E0E0` |
| `text.secondary` | `#888888` |
| `text.tertiary` | `#5C5C5C` |
| `border.default` | `#3A3A3A` |
| `border.strong` | `#4A4A4A` |
| `bubble.user` | `#2E7D4F` |
| `bubble.assistant` | `#2A2A2A` |

## 语义色

| 令牌 | 值 | 用途 |
| --- | --- | --- |
| `status.running` | `#07C160` | 运行中 |
| `status.waiting` | `#FF9F0A` | 等待审批 |
| `status.completed` | `#8E8E93` | 已完成 |
| `status.failed` | `#FA5151` | 失败 |
| `status.cancelled` | `#B2B2B2` | 已取消 |
| `status.pending` | `#576B95` | 待处理 |

## 圆角与间距

| 令牌 | 值 |
| --- | --- |
| `radius.sm` | `6px` |
| `radius.md` | `10px` |
| `radius.lg` | `14px` |
| `radius.bubble` | `8px` |
| `space.xs` | `4px` |
| `space.sm` | `8px` |
| `space.md` | `12px` |
| `space.lg` | `16px` |
| `space.xl` | `24px` |

## 排版

| 令牌 | 值 |
| --- | --- |
| `font.family` | 系统默认（PingFang SC / Microsoft YaHei / Noto Sans CJK SC）+ 回退 |
| `font.mono` | JetBrains Mono / Noto Sans Mono CJK SC + 回退 |
| `fontSize.xs` | `11px` |
| `fontSize.sm` | `12px` |
| `fontSize.base` | `14px` |
| `fontSize.md` | `16px` |
| `fontSize.lg` | `20px` |
| `fontSize.xl` | `24px` |
| `lineHeight.base` | `1.6` |

## 布局

| 令牌 | 值 |
| --- | --- |
| `layout.sidebarWidth` | `300dp` |
| `layout.windowMin` | `1000x680` |
| `layout.adminSidebar` | `220px` |
| `layout.headerHeight` | `56px` |
