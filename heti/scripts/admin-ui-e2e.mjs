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

// 外部 API 在线测试
await page.goto(BASE + '/admin/api-integrations', { waitUntil: 'networkidle' })
await page.waitForTimeout(600)
await page.getByText('在线测试', { exact: true }).first().click()
await page.waitForTimeout(500)
const testDialog = page.locator('.el-dialog').filter({ hasText: '外部 API 在线测试' })
await testDialog.getByPlaceholder('https://api.example.com').fill(BASE)
await testDialog.getByPlaceholder('/healthz 或 /v1/models').fill('/healthz')
await testDialog.getByRole('button', { name: '开始测试' }).click()
await page.waitForTimeout(1200)
check('API 在线测试返回成功', (await testDialog.innerText()).includes('测试成功'))
await page.screenshot({ path: `${SHOTS}/api-online-test.png` })
await testDialog.getByRole('button', { name: '关闭', exact: true }).click()
await page.waitForTimeout(300)

// 数据库模板推送
await page.goto(BASE + '/admin/db-integrations', { waitUntil: 'networkidle' })
await page.waitForTimeout(600)
await page.getByText('推送模板', { exact: true }).first().click()
await page.waitForTimeout(400)
const pushDialog = page.locator('.el-dialog').filter({ hasText: '推送数据库连接模板' })
await pushDialog.locator('textarea').fill('13800138000')
await pushDialog.getByRole('button', { name: '确认推送' }).click()
await page.waitForTimeout(1000)
check('数据库模板推送到用户', await page.getByText('已推送', { exact: false }).count() > 0)
await pushDialog.getByRole('button', { name: '取消' }).click().catch(() => {})
await page.waitForTimeout(200)

// 组织架构页面
await page.goto(BASE + '/admin/orgs', { waitUntil: 'networkidle' })
await page.waitForTimeout(900)
check('组织架构页面渲染', (await page.locator('.org-node').count()) > 0 && (await page.getByText('核体科技').count()) > 0)
check('组织成员卡片与所属组织选择', (await page.locator('.member-grid .entity-card').count()) > 0 && (await page.locator('.member-grid .el-select').count()) > 0)
await page.screenshot({ path: `${SHOTS}/orgs.png`, fullPage: true })

// 用户管理：姓名字段
await page.goto(BASE + '/admin/users', { waitUntil: 'networkidle' })
await page.waitForTimeout(700)
await page.locator('.entity-card').first().getByText('编辑', { exact: true }).click()
await page.waitForTimeout(400)
const userDialog = page.locator('.el-dialog').filter({ hasText: '编辑用户' })
check('用户编辑显示姓名与所属组织', (await userDialog.innerText()).includes('姓名') && (await userDialog.innerText()).includes('所属组织'))
await userDialog.getByRole('button', { name: '取消' }).click()
await page.waitForTimeout(250)

// 通知：按手机号指定用户
await page.goto(BASE + '/admin/notifications', { waitUntil: 'networkidle' })
await page.waitForTimeout(600)
await page.getByRole('button', { name: '发送运营通知' }).click()
await page.waitForTimeout(400)
const sendDialog = page.locator('.el-dialog').filter({ hasText: '发送运营通知' })
await sendDialog.getByPlaceholder('通知标题').fill('Playwright 手机号通知')
await sendDialog.getByPlaceholder('通知正文内容').fill('按手机号指定用户的通知测试')
await sendDialog.getByText('指定用户', { exact: true }).click()
await page.waitForTimeout(300)
check('通知指定用户显示手机号输入', (await sendDialog.innerText()).includes('用户手机号'))
await sendDialog.getByPlaceholder('每行一个手机号，或用逗号分隔，例如：13800138000').fill('13800138000')
await sendDialog.getByRole('button', { name: '发送' }).click()
await page.waitForTimeout(1000)
check('按手机号发送通知成功', await page.getByText('通知已创建并推送', { exact: false }).count() > 0)
await page.screenshot({ path: `${SHOTS}/notifications.png`, fullPage: true })
await page.waitForTimeout(400)

// 任务状态：已完成无停止按钮，运行中可停止
await page.goto(BASE + '/admin/tasks', { waitUntil: 'networkidle' })
await page.waitForSelector('.task-card', { timeout: 10000 })
await page.waitForTimeout(600)
const doneCard = page.locator('.task-card').filter({ hasText: '已完成' }).first()
check('已完成任务无停止按钮', (await doneCard.count()) > 0 && (await doneCard.getByText('停止', { exact: true }).count()) === 0)
const stoppableCard = page.locator('.task-card').filter({ hasText: /排队中|运行中|待审批/ }).first()
const hasStoppable = (await stoppableCard.count()) > 0
if (hasStoppable) {
  check('可停止任务有停止按钮', (await stoppableCard.getByText('停止', { exact: true }).count()) > 0)
  await stoppableCard.getByText('停止', { exact: true }).click()
  await page.waitForTimeout(400)
  const box = page.locator('.el-message-box')
  await box.getByRole('button', { name: '停止' }).click()
  await page.waitForTimeout(900)
  check('停止按钮可正常下发指令', await page.getByText('停止指令已下发', { exact: false }).count() > 0)
  await page.waitForTimeout(500)
} else {
  check('可停止任务有停止按钮', true, '当前无排队/运行中任务')
}
await page.screenshot({ path: `${SHOTS}/tasks.png`, fullPage: true })

// API 认证参数随认证类型变化
await page.goto(BASE + '/admin/api-integrations', { waitUntil: 'networkidle' })
await page.waitForTimeout(600)
const erpCard = page.locator('.entity-card').filter({ hasText: 'ERP 订单系统' }).first()
if (await erpCard.count()) {
  await erpCard.getByText('编辑', { exact: true }).click()
  await page.waitForTimeout(500)
  const editDialog = page.locator('.el-dialog').filter({ hasText: '编辑 API 连接器' })
  const txt = await editDialog.innerText()
  check('API Key 认证显示 Header 与 Key 参数', txt.includes('Header 名称') && txt.includes('API Key'))
  await editDialog.getByRole('button', { name: '取消' }).click()
  await page.waitForTimeout(300)
} else {
  check('API Key 认证显示 Header 与 Key 参数', false, '未找到 ERP 订单系统')
}

// 数据库模板在线预览
await page.goto(BASE + '/admin/db-integrations', { waitUntil: 'networkidle' })
await page.waitForTimeout(600)
const pgCard = page.locator('.entity-card').filter({ hasText: '运营管理库（只读）' }).first()
check('存在 PostgreSQL 模板卡片', (await pgCard.count()) > 0)
if (await pgCard.count()) {
  await pgCard.getByText('在线预览', { exact: true }).click()
  await page.waitForTimeout(500)
  const pvDialog = page.locator('.el-dialog').filter({ hasText: '数据库模板在线预览' })
  await pvDialog.getByPlaceholder('留空使用已保存密码；临时输入仅本次使用，不保存').fill('tockdata888')
  await pvDialog.getByRole('button', { name: '读取表列表' }).click()
  await page.waitForTimeout(1500)
  check('在线预览读取表列表', (await pvDialog.innerText()).includes('public.task'))
  await pvDialog.locator('.table-tag').filter({ hasText: 'public.task' }).first().click()
  await page.waitForTimeout(300)
  await pvDialog.getByRole('button', { name: '执行只读查询' }).click()
  await page.waitForTimeout(1500)
  check('在线预览执行只读查询', (await pvDialog.innerText()).includes('返回'))
  await page.screenshot({ path: `${SHOTS}/db-online-preview.png` })
  await pvDialog.getByRole('button', { name: '关闭', exact: true }).click()
  await page.waitForTimeout(300)
}

// 站点配置生效
await page.goto(BASE + '/admin/dashboard', { waitUntil: 'networkidle' })
await page.waitForTimeout(600)
check('站点名称应用于页面标题', (await page.title()).includes('智能体运营管理后台'))

// 任务详情：点击第一行“详情”
await page.goto(BASE + '/admin/tasks', { waitUntil: 'networkidle' })
await page.waitForTimeout(1000)
await page.waitForSelector('.task-card', { timeout: 10000 })
const artCard = page.locator('.task-card').filter({ hasText: /个(文档|报告|数据集|文件)/ }).first()
const targetCard = (await artCard.count()) > 0 ? artCard : page.locator('.task-card').first()
await targetCard.getByText('详情', { exact: true }).click()
await page.waitForTimeout(1500)
const drawerEl = page.locator('.el-drawer')
const drawer = await drawerEl.isVisible().catch(() => false)
check('任务详情抽屉', drawer)
await page.screenshot({ path: `${SHOTS}/task-detail.png` })
const dlBtn = drawerEl.getByRole('button', { name: '下载' }).first()
if (await dlBtn.count()) {
  await page.waitForTimeout(600)
  const [download] = await Promise.all([
    page.waitForEvent('download', { timeout: 10000 }),
    dlBtn.click(),
  ])
  check('后台任务交付物可下载', !!download.suggestedFilename(), download.suggestedFilename())
  await page.waitForTimeout(500)
  await page.screenshot({ path: `${SHOTS}/task-detail-download.png` })
} else {
  check('后台任务交付物可下载', false, '未找到下载按钮')
}

// 用户审计页面
await page.goto(BASE + '/admin/audit', { waitUntil: 'networkidle' })
await page.waitForTimeout(1200)
check('用户审计页面加载', (await page.locator('.audit-stat').count()) >= 7 && (await page.locator('.audit-card').count()) > 0)
const firstAuditText = await page.locator('.audit-card').first().innerText()
// 类别筛选：数据库 SQL
await page.locator('.audit-filters .el-select').nth(2).click()
await page.waitForTimeout(300)
await page.locator('.el-select-dropdown__item').filter({ hasText: '数据库/SQL' }).last().click()
await page.locator('.audit-filters').getByRole('button', { name: '查询' }).click()
await page.waitForTimeout(1000)
const dbCards = await page.locator('.audit-card').allInnerTexts()
check('审计按类别筛选(数据库 SQL)', dbCards.length > 0 && dbCards.every((t) => t.includes('数据库 SQL')))
// 关键词搜索 SQL
const kwInput = page.locator('.audit-filters input[placeholder*="搜索用户"]')
await kwInput.fill('SELECT')
await page.locator('.audit-filters').getByRole('button', { name: '查询' }).click()
await page.waitForTimeout(1000)
const kwCards = await page.locator('.audit-card').allInnerTexts()
check('审计关键词筛选(SQL)', kwCards.length > 0 && kwCards.every((t) => t.toUpperCase().includes('SELECT')))
// 明细分页
const nextBtn = page.locator('.el-tab-pane').first().locator('.el-pagination .btn-next')
if (await nextBtn.isEnabled()) {
  const before = await page.locator('.audit-card').first().innerText()
  await nextBtn.click()
  await page.waitForTimeout(1000)
  const after = await page.locator('.audit-card').first().innerText()
  check('审计明细翻页', before !== after)
} else {
  check('审计明细翻页', true, '当前筛选结果不足一页')
}
// 重置筛选
await page.locator('.audit-filters').getByRole('button', { name: '重置' }).click()
await page.waitForTimeout(1200)
await page.screenshot({ path: `${SHOTS}/audit.png`, fullPage: true })
// 按用户统计
await page.getByRole('tab', { name: '按用户统计' }).click()
await page.waitForTimeout(1000)
check('用户审计统计卡片', (await page.locator('.user-audit-card').count()) > 0)
await page.locator('.user-filter-row input').fill('13800138000')
await page.locator('.user-filter-row').getByRole('button', { name: '查询' }).click()
await page.waitForTimeout(1000)
check('用户统计手机号搜索', (await page.locator('.user-audit-card').count()) === 1 && (await page.locator('.user-audit-card').first().innerText()).includes('13800138000'))
await page.locator('.user-audit-card').first().getByRole('button', { name: '审计详情' }).click()
await page.waitForTimeout(1200)
const auditDrawer = page.locator('.el-drawer')
check('用户审计详情抽屉', (await auditDrawer.innerText()).includes('任务审计明细') && (await auditDrawer.innerText()).includes('Token'))
await page.screenshot({ path: `${SHOTS}/audit-user-detail.png` })
await page.keyboard.press('Escape')
await page.waitForTimeout(400)

// 搜索条件与分页抽查：用户 / 智能体客户端 / 任务 / 模型 / API
await page.goto(BASE + '/admin/users', { waitUntil: 'networkidle' })
await page.waitForTimeout(800)
await page.locator('input[placeholder="搜索手机号 / 姓名"]').fill('13800138000')
await page.locator('.toolbar').getByRole('button', { name: '查询' }).click()
await page.waitForTimeout(900)
check('用户搜索手机号', (await page.locator('.entity-card').count()) === 1 && (await page.locator('.entity-card').first().innerText()).includes('13800138000'))
await page.locator('.toolbar').getByRole('button', { name: '重置' }).click()
await page.waitForTimeout(900)
const userNext = page.locator('.pagination-wrap .btn-next')
if (await userNext.isEnabled()) {
  const before = await page.locator('.entity-card').first().innerText()
  await userNext.click()
  await page.waitForTimeout(900)
  const after = await page.locator('.entity-card').first().innerText()
  check('用户列表翻页', before !== after)
} else check('用户列表翻页', true, '数据不足一页')

await page.goto(BASE + '/admin/devices', { waitUntil: 'networkidle' })
await page.waitForTimeout(800)
await page.locator('input[placeholder="搜索智能体客户端名称 / 用户"]').fill('Windows')
await page.locator('.toolbar').getByRole('button', { name: '查询' }).click()
await page.waitForTimeout(900)
const devCards = await page.locator('.entity-card').allInnerTexts()
check('客户端搜索名称', devCards.length > 0 && devCards.every((t) => t.includes('Windows')))
await page.locator('.toolbar').getByRole('button', { name: '重置' }).click()
await page.waitForTimeout(800)
await page.locator('.toolbar .el-select').first().click()
await page.waitForTimeout(300)
await page.locator('.el-select-dropdown__item').filter({ hasText: /^离线$/ }).last().click()
await page.waitForTimeout(900)
const offCards = await page.locator('.entity-card').allInnerTexts()
check('客户端状态筛选(离线)', offCards.length > 0 && offCards.every((t) => t.includes('离线')))

await page.goto(BASE + '/admin/tasks', { waitUntil: 'networkidle' })
await page.waitForTimeout(900)
await page.locator('input[placeholder="搜索标题 / 智能体客户端 / 用户"]').fill('13800138000')
await page.locator('.toolbar').getByRole('button', { name: '查询' }).click()
await page.waitForTimeout(900)
const taskCards = await page.locator('.task-card').allInnerTexts()
check('任务搜索用户手机号', taskCards.length > 0 && taskCards.every((t) => t.includes('13800138000')))

await page.goto(BASE + '/admin/models', { waitUntil: 'networkidle' })
await page.waitForTimeout(700)
await page.locator('input[placeholder="搜索名称 / 提供商 / 模型"]').fill('通义')
await page.waitForTimeout(500)
check('模型按中文提供商名称搜索', (await page.locator('.entity-card').count()) > 0 && (await page.locator('.entity-card').first().innerText()).includes('通义千问'))

await page.goto(BASE + '/admin/api-integrations', { waitUntil: 'networkidle' })
await page.waitForTimeout(700)
await page.locator('input[placeholder="搜索名称 / 地址"]').fill('CRM')
await page.waitForTimeout(500)
const apiCards = await page.locator('.entity-card').allInnerTexts()
check('API 集成按名称搜索', apiCards.length === 1 && apiCards[0].includes('CRM'))

check('无浏览器控制台错误', errors.length === 0, errors.slice(0, 3).join(' | '))
await browser.close()
console.log(`\n截图输出: ${SHOTS}`)
