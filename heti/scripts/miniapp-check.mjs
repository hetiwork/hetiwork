#!/usr/bin/env node
// 小程序静态校验：页面四件套、无 TabBar、JS 语法、API 方法存在、WXML 事件绑定、Logo 引用、样式完整性
import fs from 'node:fs'
import path from 'node:path'
import { execFileSync } from 'node:child_process'

const ROOT = path.resolve(path.dirname(new URL(import.meta.url).pathname), '../miniapp')
const errors = []
const ok = (name, cond, extra = '') => { console.log(`${cond ? 'PASS' : 'FAIL'}  ${name}${extra ? ' ' + extra : ''}`); if (!cond) errors.push(name) }

const appJson = JSON.parse(fs.readFileSync(path.join(ROOT, 'app.json'), 'utf8'))
ok('无底部 TabBar', !appJson.tabBar)
for (const p of appJson.pages) {
  const four = ['.js', '.json', '.wxml', '.wxss'].every((ext) => fs.existsSync(path.join(ROOT, p + ext)))
  ok(`页面四件套 ${p}`, four)
}
// JS 语法与 API 调用存在性
const apiSrc = fs.readFileSync(path.join(ROOT, 'utils/api.js'), 'utf8')
const apiMethods = new Set([...apiSrc.matchAll(/^\s{2}(\w+)\(/gm)].map((m) => m[1]))
const jsFiles = []
const walk = (dir) => fs.readdirSync(dir).forEach((f) => {
  const fp = path.join(dir, f)
  if (fs.statSync(fp).isDirectory()) walk(fp)
  else if (f.endsWith('.js')) jsFiles.push(fp)
})
walk(ROOT)
for (const f of jsFiles) {
  try { execFileSync(process.execPath, ['--check', f], { stdio: 'pipe' }); ok(`JS 语法 ${path.relative(ROOT, f)}`, true) }
  catch (e) { ok(`JS 语法 ${path.relative(ROOT, f)}`, false, String(e.stderr || e).slice(0, 120)) }
  const src = fs.readFileSync(f, 'utf8')
  for (const m of src.matchAll(/\bapi\.(\w+)\(/g)) {
    if (!apiMethods.has(m[1])) ok(`API 方法 ${m[1]} 存在于 ${path.relative(ROOT, f)}`, false)
  }
}
ok('API 方法全部存在', errors.every((e) => !e.startsWith('API 方法')))
// WXML 事件绑定与 JS 方法
const wxmlFiles = jsFiles.map((f) => f.replace(/\.js$/, '.wxml')).filter((f) => fs.existsSync(f))
for (const w of wxmlFiles) {
  const js = fs.readFileSync(w.replace(/\.wxml$/, '.js'), 'utf8')
  const handlers = [...new Set([...fs.readFileSync(w, 'utf8').matchAll(/bind:?[a-z]+="(\w+)"/g)].map((m) => m[1]))]
  const missing = handlers.filter((h) => !new RegExp(`\\b${h}\\s*\\(`).test(js) && !new RegExp(`\\b${h}\\s*[:,]`).test(js))
  if (missing.length) ok(`事件绑定 ${path.relative(ROOT, w)}`, false, missing.join(','))
}
ok('WXML 事件处理函数全部存在', errors.every((e) => !e.startsWith('事件绑定')))
// Logo 资源与引用
ok('Logo 图片存在', fs.existsSync(path.join(ROOT, 'images/logo.png')))
for (const f of ['pages/index/index.wxml', 'pages/login/login.wxml', 'pages/about/about.wxml', 'components/drawer/drawer.wxml']) {
  ok(`Logo 引用 ${f}`, fs.readFileSync(path.join(ROOT, f), 'utf8').includes('/images/logo.png'))
}
ok('加载更多 loading 动画', fs.readFileSync(path.join(ROOT, 'pages/index/index.wxml'), 'utf8').includes('spinner') && fs.readFileSync(path.join(ROOT, 'app.wxss'), 'utf8').includes('@keyframes heti-spin'))
ok('按压反馈样式', fs.readFileSync(path.join(ROOT, 'app.wxss'), 'utf8').includes(':active'))
// 关键 PRD 功能关键字
const chatWxml = fs.readFileSync(path.join(ROOT, 'pages/chat/chat.wxml'), 'utf8')
// 聊天页按设计精简：不再提供快捷指令/重命名/查看交付物按钮，改为输入框左侧上传
ok('聊天页已移除快捷指令', !chatWxml.includes('quick-cmds') && !chatWxml.includes('quick-cmd'))
ok('聊天页已移除任务操作按钮', !chatWxml.includes('onRenameTask') && !chatWxml.includes('onViewArtifacts') && !chatWxml.includes('onRefresh'))
ok('聊天页输入框左侧上传按钮', chatWxml.includes('onUpload') && chatWxml.includes('attach-btn'))
ok('仅手机号登录（无邮箱）', !fs.readFileSync(path.join(ROOT, 'pages/login/login.wxml'), 'utf8').includes('邮箱') || fs.readFileSync(path.join(ROOT, 'pages/login/login.wxml'), 'utf8').includes('不提供邮箱登录'))

console.log(`\n小程序校验：${errors.length === 0 ? '全部通过' : '失败 ' + errors.length + ' 项'}`)
if (errors.length) process.exit(1)
