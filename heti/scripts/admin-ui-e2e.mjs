import { chromium } from 'playwright'
import fs from 'node:fs'

const BASE = process.env.BASE || 'http://127.0.0.1:18080'
const SHOTS = process.env.SHOTS || '/home/workspace/heti/docs/screenshots'
fs.mkdirSync(SHOTS, { recursive: true })

const errors = []
const browser = await chromium.launch()
const page = await browser.newPage({ viewport: { width: 1440, height: 900 } })
page.on('console', (msg) => { if (msg.type() === 'error') errors.push(msg.text()) })
page.on('pageerror', (err) => errors.push(String(err)))

function check(name, cond, extra = '') {
  console.log(`${cond ? 'PASS' : 'FAIL'}  ${name}${extra ? ' ' + extra : ''}`)
  if (!cond) process.exitCode = 1
}

await page.goto(`${BASE}/admin/login`, { waitUntil: 'networkidle' })
check('登录页加载', await page.locator('input[placeholder="管理员账号"]').count() === 1)
check('登录页无演示账号提示', await page.getByText('演示账号', { exact: false }).count() === 0)
check('品牌为智能体运营管理后台', (await page.content()).includes('智能体运营管理后台'))
await page.screenshot({ path: `${SHOTS}/admin-login.png` })

await page.fill('input[placeholder="管理员账号"]', 'admin')
await page.fill('input[placeholder="密码"]', 'admin123')
await page.locator('.login-btn').click()
await page.waitForURL(/\/admin\/(dashboard)?$/, { timeout: 15000 })
await page.waitForTimeout(1500)
check('登录成功进入仪表盘', page.url().includes('/admin/dashboard') || page.url().endsWith('/admin/'))
check('仪表盘指标卡', await page.getByText('用户总数').count() > 0)
check('仪表盘使用客户端术语', await page.getByText('在线客户端').count() > 0 && await page.getByText('客户端平台分布').count() > 0)
check('最近任务为卡片布局', await page.locator('.recent-task-card').count() > 0)
await page.screenshot({ path: `${SHOTS}/admin-dashboard.png`, fullPage: true })

const routes = [
  ['/admin/users', '用户管理'],
  ['/admin/devices', '智能体客户端'],
  ['/admin/tasks', '任务管理'],
  ['/admin/notifications', '通知管理'],
  ['/admin/models', '模型预设'],
  ['/admin/api-integrations', 'API 集成'],
  ['/admin/db-integrations', '数据库集成'],
  ['/admin/settings', '系统设置'],
]
for (const [path, text] of routes) {
  await page.goto(BASE + path, { waitUntil: 'networkidle' })
  await page.waitForTimeout(800)
  const visible = await page.getByText(text, { exact: false }).first().isVisible().catch(() => false)
  check(`${text} 页面渲染`, visible)
  const bodyText = await page.locator('.page').innerText()
  check(`${text} 页面无“设备”旧术语`, !bodyText.includes('设备'))
  if (!path.includes('settings')) {
    check(`${text} 使用卡片布局`, await page.locator('.entity-card').count() > 0)
  }
  await page.screenshot({ path: `${SHOTS}/${path.split('/').pop()}.png`, fullPage: true })
}

// 任务详情：点击第一行“详情”
await page.goto(BASE + '/admin/tasks', { waitUntil: 'networkidle' })
await page.waitForTimeout(1000)
await page.waitForSelector('.task-card', { timeout: 10000 })
const detailBtn = page.getByText('详情', { exact: true }).first()
if (await detailBtn.count()) {
  await detailBtn.click()
  await page.waitForTimeout(1500)
  const drawer = await page.locator('.el-drawer').isVisible().catch(() => false)
  check('任务详情抽屉', drawer)
  await page.screenshot({ path: `${SHOTS}/task-detail.png` })
} else {
  check('任务详情抽屉', false, '未找到详情按钮')
}

check('无浏览器控制台错误', errors.length === 0, errors.slice(0, 3).join(' | '))
await browser.close()
console.log(`\n截图输出: ${SHOTS}`)
