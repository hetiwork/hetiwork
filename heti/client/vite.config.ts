import { defineConfig } from "vite";
import vue from "@vitejs/plugin-vue";

export default defineConfig({
  plugins: [vue()],
  clearScreen: false,
  server: {
    port: 1420,
    strictPort: true,
  },
  envPrefix: ["VITE_", "TAURI_"],
  build: {
    target: "es2021",
    minify: "esbuild",
    sourcemap: false,
    rollupOptions: {
      // 多页入口：主界面 + 截图框选浮层（由 Rust 创建独立窗口加载）
      input: {
        main: "index.html",
        screenshot: "screenshot.html",
      },
    },
  },
});
