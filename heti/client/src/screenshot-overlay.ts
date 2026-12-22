// 截图框选浮层：由 Rust 创建的全屏透明置顶窗口加载（screenshot.html）
// 只在页面上做框选交互，最终裁剪与附件事务全部交给 Rust 命令完成
import { invoke } from "@tauri-apps/api/core";

declare global {
  interface Window {
    // 由 Rust 侧 initialization_script 注入的当前任务 id
    __HETI_SHOT_TASK_ID__?: string;
  }
}

const dim = document.getElementById("dim") as HTMLDivElement;
const sel = document.getElementById("sel") as HTMLDivElement;
const sizeTag = document.getElementById("size") as HTMLDivElement;
const hint = document.getElementById("hint") as HTMLDivElement;

const taskId = window.__HETI_SHOT_TASK_ID__ ?? "";
const MIN_SIDE = 4; // 小于该边长（CSS 像素）视为误触，不提交

let startX = 0;
let startY = 0;
let dragging = false;
let finished = false;

function cancel(): void {
  if (finished) return;
  finished = true;
  void invoke("cancel_screenshot_overlay").catch(() => {
    /* 窗口已被关闭，忽略 */
  });
}

function onDown(e: MouseEvent): void {
  if (finished || e.button !== 0) return;
  dragging = true;
  startX = e.clientX;
  startY = e.clientY;
  dim.style.display = "none";
  sel.style.display = "block";
  sel.style.left = `${startX}px`;
  sel.style.top = `${startY}px`;
  sel.style.width = "0px";
  sel.style.height = "0px";
  hint.style.display = "none";
}

function onMove(e: MouseEvent): void {
  if (!dragging || finished) return;
  const x = Math.min(startX, e.clientX);
  const y = Math.min(startY, e.clientY);
  const w = Math.abs(e.clientX - startX);
  const h = Math.abs(e.clientY - startY);
  sel.style.left = `${x}px`;
  sel.style.top = `${y}px`;
  sel.style.width = `${w}px`;
  sel.style.height = `${h}px`;
  sizeTag.style.display = "block";
  sizeTag.textContent = `${Math.round(w)} × ${Math.round(h)}`;
  // 尺寸标签跟随选区右下角，空间不够时翻到左上
  const tagLeft = Math.min(x + w - 70, window.innerWidth - 80);
  const tagTop = y + h + 6 > window.innerHeight - 28 ? y - 26 : y + h + 6;
  sizeTag.style.left = `${Math.max(4, tagLeft)}px`;
  sizeTag.style.top = `${Math.max(4, tagTop)}px`;
}

function onUp(e: MouseEvent): void {
  if (!dragging || finished) return;
  dragging = false;
  const x = Math.min(startX, e.clientX);
  const y = Math.min(startY, e.clientY);
  const w = Math.abs(e.clientX - startX);
  const h = Math.abs(e.clientY - startY);
  if (w < MIN_SIDE || h < MIN_SIDE) {
    // 误触：恢复初始状态，允许重新框选
    dim.style.display = "block";
    sel.style.display = "none";
    sizeTag.style.display = "none";
    hint.style.display = "block";
    return;
  }
  finished = true;
  // 坐标均为 CSS 像素，由 Rust 侧乘以缩放比例换算成物理像素
  void invoke("capture_screenshot_region", {
    taskId,
    x,
    y,
    width: w,
    height: h,
  }).catch(() => {
    cancel();
  });
}

function onKey(e: KeyboardEvent): void {
  if (e.key === "Escape") {
    e.preventDefault();
    cancel();
  }
}

document.addEventListener("mousedown", onDown);
document.addEventListener("mousemove", onMove);
document.addEventListener("mouseup", onUp);
document.addEventListener("contextmenu", (e) => {
  e.preventDefault();
  cancel();
});
window.addEventListener("keydown", onKey);
const readyAt = Date.now();
window.addEventListener("blur", () => {
  // 浮层失去焦点（例如用户切到别的窗口）时取消，避免遮罩一直挂着；
  // 刚打开时的焦点切换不算，忽略最初 800ms
  if (!dragging && Date.now() - readyAt > 800) cancel();
});
