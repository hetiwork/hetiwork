#!/usr/bin/env node
/**
 * 核体 HeTi 端到端冒烟测试
 * 覆盖：管理员登录 → 统计/用户/任务/通知 → 短信登录 → 设备注册 →
 *       WebSocket 长连接 → 小程序新建任务 → 设备执行上报 → 交付物/通知落库。
 * 用法: BASE=http://127.0.0.1:18080 node scripts/e2e.mjs
 */
const BASE = process.env.BASE || 'http://127.0.0.1:18080'
let passed = 0
const failures = []

function ok(name, cond, detail = '') {
  if (cond) {
    passed++
    console.log(`  PASS  ${name}`)
  } else {
    failures.push(`${name} ${detail}`)
    console.log(`  FAIL  ${name} ${detail}`)
  }
}

async function api(path, { method = 'GET', token, body } = {}) {
  const res = await fetch(BASE + path, {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: 'Bearer ' + token } : {})
    },
    body: body ? JSON.stringify(body) : undefined
  })
  const text = await res.text()
  let data = null
  try { data = text ? JSON.parse(text) : null } catch { data = text }
  return { status: res.status, data }
}

function attachQueue(ws) {
  const queue = []
  const waiters = []
  ws.addEventListener('message', (ev) => {
    const msg = JSON.parse(ev.data)
    const idx = waiters.findIndex((w) => w.predicate(msg))
    if (idx >= 0) {
      const w = waiters.splice(idx, 1)[0]
      clearTimeout(w.timer)
      w.resolve(msg)
    } else {
      queue.push(msg)
    }
  })
  return (predicate, timeout = 8000) => new Promise((resolve, reject) => {
    const hit = queue.findIndex(predicate)
    if (hit >= 0) return resolve(queue.splice(hit, 1)[0])
    const w = { predicate, resolve }
    w.timer = setTimeout(() => {
      const i = waiters.indexOf(w)
      if (i >= 0) waiters.splice(i, 1)
      reject(new Error('WebSocket 消息等待超时'))
    }, timeout)
    waiters.push(w)
  })
}

async function main() {
  console.log(`\n[1] 健康检查与后台登录 (${BASE})`)
  let r = await api('/healthz')
  ok('healthz', r.status === 200 && r.data?.status === 'ok')

  r = await api('/api/admin/auth/login', { method: 'POST', body: { username: 'admin', password: 'admin123' } })
  const adminToken = r.data?.token
  ok('管理员登录', r.status === 200 && !!adminToken, JSON.stringify(r.data).slice(0, 120))

  r = await api('/api/admin/auth/me', { token: adminToken })
  ok('管理员信息', r.status === 200 && r.data?.username === 'admin')

  r = await api('/api/admin/stats/overview', { token: adminToken })
  ok('仪表盘统计', r.status === 200 && r.data.users >= 5 && r.data.taskTrend.length === 7,
    JSON.stringify(r.data).slice(0, 160))

  r = await api('/api/admin/users?page=1&size=5', { token: adminToken })
  ok('用户分页', r.status === 200 && r.data.items.length > 0 && r.data.total >= 5)

  r = await api('/api/admin/tasks?page=1&size=5', { token: adminToken })
  ok('任务分页', r.status === 200 && r.data.items.length > 0)
  const seededTaskId = r.data.items[0].id

  r = await api(`/api/admin/tasks/${seededTaskId}`, { token: adminToken })
  ok('任务详情', r.status === 200 && r.data.id === seededTaskId && Array.isArray(r.data.messages))

  r = await api('/api/admin/devices?page=1&size=10', { token: adminToken })
  ok('设备分页', r.status === 200 && r.data.items.length >= 4)

  r = await api('/api/admin/model-presets', { token: adminToken })
  ok('模型预设', r.status === 200 && r.data.length >= 8)

  r = await api('/api/admin/db-templates', { token: adminToken })
  ok('数据库模板', r.status === 200 && r.data.length >= 3)

  r = await api('/api/admin/settings', { token: adminToken })
  ok('系统设置', r.status === 200 && !!r.data.siteName && !!r.data.gatewayBaseUrl)

  console.log('\n[2] 手机号验证码登录')
  const phone = '139' + String(Date.now()).slice(-8)
  r = await api('/api/mobile/auth/sms/send', { method: 'POST', body: { phone } })
  ok('发送验证码（开发模式）', r.status === 200 && r.data.devCode === '123456')

  r = await api('/api/mobile/auth/login', { method: 'POST', body: { phone, code: '123456' } })
  const mobileToken = r.data?.token
  ok('验证码登录', r.status === 200 && !!mobileToken)

  r = await api('/api/mobile/auth/me', { token: mobileToken })
  ok('移动端用户信息', r.status === 200 && r.data.phone === phone)

  console.log('\n[3] 设备注册 + WebSocket 长连接')
  const deviceId = 'E2E-DEV-' + Date.now()
  r = await api('/api/gateway/devices/register', {
    method: 'POST', token: mobileToken,
    body: { deviceId, deviceName: 'E2E 测试机', platform: 'linux-x64', appVersion: '1.0.0' }
  })
  ok('设备注册', r.status === 200 && !!r.data.deviceToken && r.data.wsUrl.includes('ws/device'))
  const wsUrl = r.data.wsUrl

  ok('Node 内置 WebSocket 可用', typeof WebSocket !== 'undefined')
  const ws = new WebSocket(wsUrl)
  await new Promise((resolve, reject) => {
    ws.addEventListener('open', resolve, { once: true })
    ws.addEventListener('error', () => reject(new Error('WS 连接失败')), { once: true })
    setTimeout(() => reject(new Error('WS 连接超时')), 8000)
  })
  const waitFor = attachQueue(ws)
  const hello = await waitFor((m) => m.type === 'hello')
  ok('WebSocket 握手 hello', hello.heartbeatSeconds === 30)

  r = await api('/api/mobile/devices', { token: mobileToken })
  const e2eDevice = r.data.find((d) => d.deviceId === deviceId)
  ok('设备在线状态', r.status === 200 && e2eDevice?.status === 'online')

  console.log('\n[4] 小程序新建任务 → 网关下发')
  r = await api('/api/mobile/tasks', {
    method: 'POST', token: mobileToken,
    body: { title: 'E2E 自动测试任务', prompt: '请生成一份测试报告', deviceId, model: 'deepseek-chat' }
  })
  ok('新建任务', r.status === 200 && r.data.status === 'Running' && !!r.data.id)
  const taskId = r.data.id

  const cmd = await waitFor((m) => m.type === 'command' && m.command?.action === 'task.create')
  ok('设备收到 task.create 指令', cmd.command.taskId === taskId && cmd.command.prompt.includes('测试报告'))

  console.log('\n[5] 设备执行事件上报')
  ws.send(JSON.stringify({ type: 'task.status', taskId, status: 'Running' }))
  ws.send(JSON.stringify({ type: 'message', taskId, role: 'assistant', content: '正在生成测试报告…' }))
  ws.send(JSON.stringify({
    type: 'artifact', taskId,
    artifacts: [
      { name: 'e2e-report.docx', type: 'OfficeDocument', summary: '12 页测试报告' },
      { name: 'e2e-data.csv', type: 'Dataset', summary: '320 行数据' }
    ]
  }))
  ws.send(JSON.stringify({ type: 'task.status', taskId, status: 'Completed' }))
  await new Promise((r) => setTimeout(r, 1600))

  r = await api(`/api/mobile/tasks/${taskId}`, { token: mobileToken })
  ok('任务状态完成', r.status === 200 && r.data.task.status === 'Completed')
  ok('消息已落库', r.data.messages.some((m) => m.content.includes('测试报告') && m.role === 'assistant'))
  ok('交付物标签', (r.data.task.artifactTags || []).includes('1 个文档') && (r.data.task.artifactTags || []).includes('1 个数据集'),
    JSON.stringify(r.data.task.artifactTags))

  r = await api(`/api/mobile/tasks/${taskId}/messages`, {
    method: 'POST', token: mobileToken, body: { content: '已完成，看一下产物' }
  })
  ok('完成后发消息被拒绝', r.status === 400)

  r = await api('/api/admin/notifications?page=1&size=20', { token: adminToken })
  ok('任务完成通知', r.status === 200 && r.data.items.some((n) => n.title.includes('E2E 自动测试任务') && n.type === 'task_done'))

  console.log('\n[6] 离线指令队列')
  ws.close()
  await new Promise((r) => setTimeout(r, 400))
  const device2 = 'E2E-OFF-' + Date.now()
  r = await api('/api/gateway/devices/register', {
    method: 'POST', token: mobileToken,
    body: { deviceId: device2, deviceName: '离线测试机', platform: 'windows', appVersion: '1.0.0' }
  })
  ok('注册离线设备', r.status === 200)
  r = await api('/api/mobile/tasks', {
    method: 'POST', token: mobileToken,
    body: { title: '离线排队任务', prompt: '设备离线时创建', deviceId: device2 }
  })
  ok('离线任务进入 Pending', r.status === 200 && r.data.status === 'Pending')

  console.log('\n[7] 后台在线能力：外部 API 测试 / 数据库模板推送')
  r = await api('/api/admin/api-connectors/test', {
    method: 'POST', token: adminToken,
    body: { baseUrl: BASE, authType: 'none', method: 'GET', path: '/healthz', authConfig: '', body: '' }
  })
  ok('外部 API 在线测试', r.status === 200 && r.data.success === true && r.data.status === 200 && String(r.data.bodyPreview).includes('ok'),
    JSON.stringify(r.data).slice(0, 160))

  r = await api('/api/admin/api-connectors/test', {
    method: 'POST', token: adminToken,
    body: { baseUrl: 'http://127.0.0.1:1', authType: 'none', method: 'GET', path: '/' }
  })
  ok('外部 API 测试失败可感知', r.status === 200 && r.data.success === false)

  r = await api('/api/admin/db-templates', { token: adminToken })
  const tplId = r.data?.[0]?.id
  r = await api(`/api/admin/db-templates/${tplId}/push`, {
    method: 'POST', token: adminToken, body: { phones: '13800138000' }
  })
  ok('数据库模板推送', r.status === 200 && r.data.count === 1, JSON.stringify(r.data).slice(0, 120))

  r = await api('/api/admin/notifications?page=1&size=20', { token: adminToken })
  ok('推送生成通知记录', r.status === 200 && r.data.items.some((n) => String(n.title).includes('数据库连接模板')))

  console.log('\n[8] 第三轮：状态筛选/停止/公开配置/数据库在线预览')
  r = await api('/api/public/config')
  ok('公开站点配置', r.status === 200 && !!r.data.siteName && !!r.data.gatewayBaseUrl)

  r = await api('/api/admin/tasks?page=1&size=50&status=completed', { token: adminToken })
  ok('任务状态筛选（已完成）', r.status === 200 && r.data.items.length > 0 && r.data.items.every((t) => t.status === 'Completed'),
    JSON.stringify(r.data.items.slice(0, 2).map((t) => t.status)))
  let runningTask = (await api('/api/admin/tasks?page=1&size=50&status=running', { token: adminToken })).data.items[0]
  if (!runningTask) runningTask = (await api('/api/admin/tasks?page=1&size=50&status=pending', { token: adminToken })).data.items[0]
  ok('存在可停止的任务', !!runningTask && ['Running', 'Pending', 'WaitingApproval'].includes(runningTask.status))
  if (runningTask) {
    r = await api(`/api/admin/tasks/${runningTask.id}/stop`, { method: 'POST', token: adminToken })
    ok('停止可处理任务', r.status === 200)
  }

  const tpls = await api('/api/admin/db-templates', { token: adminToken })
  const pgTpl = tpls.data.find((x) => x.name === '运营管理库（只读）')
  ok('存在可在线预览的 PostgreSQL 模板', !!pgTpl)
  if (pgTpl) {
    r = await api(`/api/admin/db-templates/${pgTpl.id}/preview`, {
      method: 'POST', token: adminToken, body: { password: 'tockdata888', sql: '' }
    })
    ok('数据库模板在线预览：读取表列表', r.status === 200 && r.data.success === true && r.data.tables.some((t) => t.name === 'task'),
      JSON.stringify(r.data).slice(0, 120))
    r = await api(`/api/admin/db-templates/${pgTpl.id}/preview`, {
      method: 'POST', token: adminToken, body: { password: 'tockdata888', sql: 'SELECT COUNT(*) AS c FROM task' }
    })
    ok('数据库模板在线预览：只读查询', r.status === 200 && r.data.success === true && r.data.rowCount === 1 && r.data.columns[0] === 'c')
    r = await api(`/api/admin/db-templates/${pgTpl.id}/preview`, {
      method: 'POST', token: adminToken, body: { password: 'tockdata888', sql: 'DELETE FROM task' }
    })
    ok('数据库在线预览拒绝写操作', r.status === 400)
  }

  console.log('\n[9] 第四轮：组织树/用户归属/密钥保存与下发/手机号通知')
  // 组织树 CRUD 与用户归属
  r = await api('/api/admin/orgs/tree', { token: adminToken })
  ok('组织树读取', r.status === 200 && Array.isArray(r.data) && r.data.length > 0)
  const rootOrg = r.data[0]
  const rootSave = await api(`/api/admin/orgs/${rootOrg.id}`, { method: 'PUT', token: adminToken, body: { name: rootOrg.name, parentId: null, sortOrder: rootOrg.sortOrder || 0 } })
  ok('编辑根组织保存成功', rootSave.status === 200)
  r = await api('/api/admin/orgs', { method: 'POST', token: adminToken, body: { name: 'E2E 测试部', parentId: rootOrg.id, sortOrder: 99 } })
  ok('新增组织', r.status === 200 && !!r.data.id)
  const newOrgId = r.data?.id
  r = await api(`/api/admin/orgs/${newOrgId}`, { method: 'PUT', token: adminToken, body: { name: 'E2E 测试中心' } })
  ok('修改组织', r.status === 200)
  r = await api('/api/admin/orgs/tree', { token: adminToken })
  const orgAll = JSON.stringify(r.data)
  ok('组织树包含新组织与用户数', orgAll.includes('E2E 测试中心'))
  r = await api('/api/admin/users?page=1&size=5', { token: adminToken })
  const anyUser = r.data.items[0]
  r = await api(`/api/admin/users/${anyUser.id}`, { method: 'PUT', token: adminToken, body: { orgId: newOrgId, name: '张三丰' } })
  ok('用户归属组织与姓名修改', r.status === 200)
  r = await api(`/api/admin/users/${anyUser.id}`, { token: adminToken })
  ok('用户详情返回组织与姓名', r.status === 200 && r.data.user?.orgId === newOrgId && r.data.user?.orgName === 'E2E 测试中心' && r.data.user?.name === '张三丰')
  r = await api(`/api/admin/orgs/${newOrgId}`, { method: 'DELETE', token: adminToken })
  ok('删除组织并解除成员归属', r.status === 200)
  r = await api(`/api/admin/users/${anyUser.id}`, { token: adminToken })
  ok('删除组织后用户为未分配', r.status === 200 && r.data.user?.orgId == null)

  // 密钥保存与客户端下发
  const stamp = Date.now()
  r = await api('/api/admin/model-presets', { method: 'POST', token: adminToken, body: { provider: 'deepseek', name: 'E2E密钥预设' + stamp, baseUrl: 'https://api.deepseek.com/v1', defaultModel: 'deepseek-chat', apiKey: 'sk-e2e-secret-' + stamp, enabled: true } })
  ok('新增模型预设(含密钥)', r.status === 200)
  r = await api('/api/admin/model-presets', { token: adminToken })
  const createdModel = r.data.find((m) => m.name === 'E2E密钥预设' + stamp)
  ok('模型列表仅返回掩码', !!createdModel && createdModel.apiKey.includes('****') && !createdModel.apiKey.includes('sk-e2e-secret') && createdModel.hasApiKey === true)

  r = await api('/api/admin/api-connectors', { method: 'POST', token: adminToken, body: { name: 'E2E连接器' + stamp, baseUrl: BASE, authType: 'bearer', authConfig: JSON.stringify({ token: 'tok-e2e-' + stamp }), endpoints: JSON.stringify(['GET /healthz']), enabled: true } })
  ok('新增 API 集成(含密钥)', r.status === 200)

  const tpls2 = await api('/api/admin/db-templates', { token: adminToken })
  const pgTpl2 = tpls2.data.find((x) => x.name === '运营管理库（只读）')
  r = await api(`/api/admin/db-templates/${pgTpl2.id}`, { method: 'PUT', token: adminToken, body: { password: 'tockdata888' } })
  ok('数据库模板保存密码', r.status === 200)
  r = await api('/api/admin/db-templates', { token: adminToken })
  const pgTpl3 = r.data.find((x) => x.id === pgTpl2.id)
  ok('数据库模板列表不返回明文密码', pgTpl3.hasPassword === true && pgTpl3.password === undefined && pgTpl3.passwordMask.includes('****'))
  r = await api(`/api/admin/db-templates/${pgTpl2.id}/preview`, { method: 'POST', token: adminToken, body: { password: '', sql: 'SELECT 1 AS ok' } })
  ok('数据库在线预览可使用已保存密码', r.status === 200 && r.data.success === true && r.data.rowCount === 1)

  r = await api('/api/mobile/integrations', { token: mobileToken })
  ok('客户端同步接口鉴权', r.status === 200 && Array.isArray(r.data.models) && Array.isArray(r.data.apiConnectors) && Array.isArray(r.data.dbTemplates))
  const syncModels = r.data.models.find((m) => m.name === 'E2E密钥预设' + stamp)
  ok('模型密钥下发客户端', !!syncModels && syncModels.apiKey === 'sk-e2e-secret-' + stamp)
  const syncConn = r.data.apiConnectors.find((c) => c.name === 'E2E连接器' + stamp)
  ok('API 认证配置下发客户端', !!syncConn && syncConn.authConfig.includes('tok-e2e-' + stamp))
  const syncDb = r.data.dbTemplates.find((d) => d.id === pgTpl2.id)
  ok('数据库密码下发客户端', !!syncDb && syncDb.password === 'tockdata888')
  r = await api('/api/mobile/integrations')
  ok('未登录不能同步密钥', r.status === 401)

  // 按手机号发送运营通知
  r = await api('/api/admin/notifications', { method: 'POST', token: adminToken, body: { title: 'E2E 按手机号通知', content: '测试按手机号发送运营通知', scope: 'specific', phones: [phone] } })
  ok('按手机号发送运营通知', r.status === 200 && r.data.count === 1)
  r = await api('/api/admin/notifications?page=1&size=20', { token: adminToken })
  ok('手机号通知落库', r.data.items.some((n) => n.title === 'E2E 按手机号通知' && n.userPhone === phone))
  r = await api('/api/admin/notifications', { method: 'POST', token: adminToken, body: { title: '无匹配', content: 'x', scope: 'specific', phones: ['19900000000'] } })
  ok('手机号无匹配时拒绝', r.status === 400)

  console.log('\n[10] 交付物下载 / 小程序任务重命名')
  r = await api('/api/admin/tasks?page=1&size=50', { token: adminToken })
  const artTask = r.data.items.find((t) => (t.artifacts || []).length > 0)
  ok('存在带交付物的任务', !!artTask)
  if (artTask) {
    r = await api(`/api/admin/tasks/${artTask.id}`, { token: adminToken })
    const idx = (r.data.artifacts || []).findIndex((a) => a.name)
    ok('任务详情包含可下载交付物', idx >= 0)
    const res = await fetch(`${BASE}/api/admin/tasks/${artTask.id}/artifacts/${idx}/download`, { headers: { Authorization: 'Bearer ' + adminToken } })
    const buf = await res.arrayBuffer()
    ok('后台下载交付物文件', res.status === 200 && buf.byteLength > 50 && (res.headers.get('content-disposition') || '').includes('attachment'),
      `status=${res.status} size=${buf.byteLength}`)
  }
  r = await api(`/api/mobile/tasks/${taskId}/rename`, { method: 'POST', token: mobileToken, body: { title: 'E2E 自动测试任务-重命名' } })
  ok('小程序任务重命名', r.status === 200)
  r = await api(`/api/mobile/tasks/${taskId}`, { token: mobileToken })
  ok('重命名后标题生效', r.status === 200 && r.data.task.title === 'E2E 自动测试任务-重命名')

  console.log('\n[11] 用户审计 / 搜索条件与分页校验')
  const nowTs = Date.now()
  const from7d = nowTs - 7 * 24 * 3600 * 1000
  r = await api(`/api/admin/audit/overview?from=${from7d}&to=${nowTs}`, { token: adminToken })
  ok('审计总览统计', r.status === 200 && r.data.totalEvents > 0 && r.data.users > 0 && r.data.totalTokens > 0 && r.data.llmCalls > 0 && r.data.apiCalls > 0 && r.data.dbQueries > 0 && r.data.artifacts > 0)

  r = await api(`/api/admin/audit/meta`, { token: adminToken })
  ok('审计筛选项', r.status === 200 && r.data.users.length > 0 && r.data.devices.length > 0 && r.data.categories.length >= 10)

  // 明细：类别过滤、分页、关键词
  r = await api(`/api/admin/audit/details?from=${from7d}&to=${nowTs}&category=llm&page=1&size=5`, { token: adminToken })
  ok('审计明细类别过滤(大模型)', r.status === 200 && r.data.items.length > 0 && r.data.items.every((e) => e.category === 'llm' && e.totalTokens > 0))
  ok('审计明细分页信息', r.data.total > 5 && r.data.page === 1 && r.data.size === 5)
  const firstAuditId = r.data.items[0]?.id
  const p2 = await api(`/api/admin/audit/details?from=${from7d}&to=${nowTs}&category=llm&page=2&size=5`, { token: adminToken })
  ok('审计明细翻页', p2.status === 200 && p2.data.page === 2 && p2.data.items.length > 0 && p2.data.items[0].id !== firstAuditId)

  r = await api(`/api/admin/audit/details?from=${from7d}&to=${nowTs}&category=db&keyword=${encodeURIComponent('SELECT')}&page=1&size=10`, { token: adminToken })
  ok('审计明细关键词过滤(SQL)', r.status === 200 && r.data.items.length > 0 && r.data.items.every((e) => e.category === 'db' && (String(e.detail || '') + String(e.target || '')).toUpperCase().includes('SELECT')))

  // 按用户统计与分页、关键词
  r = await api(`/api/admin/audit/users?from=${from7d}&to=${nowTs}&page=1&size=3`, { token: adminToken })
  ok('用户审计统计列表', r.status === 200 && r.data.items.length === 3 && r.data.total > 3 && r.data.items.some((u) => u.totalTokens > 0 && u.events > 0))
  const statsAll = await api(`/api/admin/audit/users?from=${from7d}&to=${nowTs}&page=1&size=50`, { token: adminToken })
  const firstUserStat = statsAll.data.items.find((u) => u.phone === '13800138000') || statsAll.data.items.find((u) => u.llmCalls > 0 && u.tasks > 0) || r.data.items[0]
  const up2 = await api(`/api/admin/audit/users?from=${from7d}&to=${nowTs}&page=2&size=3`, { token: adminToken })
  ok('用户审计统计翻页', up2.status === 200 && up2.data.page === 2 && up2.data.items.length > 0 && up2.data.items[0]?.userId !== r.data.items[0].userId)
  r = await api(`/api/admin/audit/users?from=${from7d}&to=${nowTs}&keyword=${firstUserStat.phone}&page=1&size=10`, { token: adminToken })
  ok('用户审计统计关键词过滤(手机号)', r.status === 200 && r.data.items.length === 1 && r.data.items[0].phone === firstUserStat.phone)

  // 单用户审计详情
  r = await api(`/api/admin/audit/users/${firstUserStat.userId}?from=${from7d}&to=${nowTs}`, { token: adminToken })
  ok('单用户审计详情', r.status === 200 && r.data.user?.id === firstUserStat.userId && r.data.summary?.totalTokens >= 0 && r.data.devices.length > 0 && r.data.tasks.length > 0)
  const auditTask = (r.data.tasks || []).find((t) => (t.llmCalls || []).length > 0)
  ok('单用户任务含指令/模型/Token明细', !!auditTask && auditTask.instructions.length > 0 && auditTask.llmCalls[0].totalTokens > 0)

  // 客户端上报审计事件（查看/下载/API/DB/文件）
  const me = await api('/api/mobile/auth/me', { token: mobileToken })
  r = await api('/api/mobile/audit/events', { method: 'POST', token: mobileToken, body: { events: [
    { category: 'view', action: '在线查看交付物', target: 'E2E-view-report.docx', detail: '移动端在线查看', taskId },
    { category: 'download', action: '下载交付物', target: 'E2E-view-report.docx', detail: '移动端下载', taskId },
    { category: 'api', action: '调用外部 API', target: 'CRM 系统 · GET /customers/1', detail: 'HTTP 200', durationMs: 88 },
    { category: 'db', action: '执行 SQL 查询', target: '运营库 · postgresql', detail: 'SELECT count(*) FROM orders', durationMs: 42 },
    { category: 'file', action: '上传文件', target: 'e2e-upload.xlsx', detail: '大小 42KB' },
    { category: 'llm', action: '调用大模型', target: 'deepseek-chat', detail: '模型调用完成', model: 'deepseek-chat', promptTokens: 1200, completionTokens: 300, totalTokens: 1500, durationMs: 900 }
  ] } })
  ok('客户端上报审计事件', r.status === 200 && r.data.count === 6)
  r = await api(`/api/admin/audit/details?from=${from7d}&to=${Date.now() + 5000}&userId=${me.data.id}&category=download&keyword=E2E-view-report&page=1&size=10`, { token: adminToken })
  ok('上报事件可按用户/类别/关键词检索', r.status === 200 && r.data.items.length === 1 && r.data.items[0].target === 'E2E-view-report.docx')
  r = await api('/api/mobile/audit/events', { method: 'POST', body: { events: [{ category: 'view', action: 'x' }] } })
  ok('审计上报需要登录', r.status === 401)

  // 搜索条件与分页验证：智能体客户端状态、任务关键词(客户端/用户)、用户筛选
  r = await api('/api/admin/devices?page=1&size=50&status=offline', { token: adminToken })
  ok('客户端在线状态筛选(离线)', r.status === 200 && r.data.items.length > 0 && r.data.items.every((d) => d.status === 'offline'))
  r = await api('/api/admin/devices?page=1&size=2&status=offline', { token: adminToken })
  const d1 = r.data.items[0]?.id
  const d2 = await api('/api/admin/devices?page=2&size=2&status=offline', { token: adminToken })
  ok('客户端列表筛选后分页', r.data.total > 2 && d2.data.items.length > 0 && d2.data.items[0].id !== d1)

  r = await api(`/api/admin/tasks?page=1&size=50&keyword=${encodeURIComponent('Windows 工作站')}`, { token: adminToken })
  ok('任务关键词按智能体客户端搜索', r.status === 200 && r.data.items.length > 0 && r.data.items.every((t) => String(t.deviceName || '').includes('Windows') || String(t.title + t.prompt).includes('Windows 工作站')))
  r = await api(`/api/admin/tasks?page=1&size=50&keyword=13800138000`, { token: adminToken })
  ok('任务关键词按用户手机号搜索', r.status === 200 && r.data.items.length > 0 && r.data.items.every((t) => t.userPhone === '13800138000' || String(t.title + t.prompt + t.deviceName).includes('13800138000')))
  r = await api(`/api/admin/tasks?page=1&size=3&status=completed`, { token: adminToken })
  const t1 = r.data.items[0]?.id
  const t2 = await api(`/api/admin/tasks?page=2&size=3&status=completed`, { token: adminToken })
  ok('任务筛选后分页', r.data.items.length === 3 && r.data.items.every((t) => t.status === 'Completed') && r.data.total > 3 && t2.data.items.length > 0 && t2.data.items[0].id !== t1)

  r = await api(`/api/admin/users?page=1&size=50&keyword=13800138000`, { token: adminToken })
  ok('用户按手机号搜索', r.status === 200 && r.data.items.length === 1 && r.data.items[0].phone === '13800138000')
  r = await api(`/api/admin/users?page=1&size=50&status=disabled`, { token: adminToken })
  ok('用户按状态筛选', r.status === 200 && r.data.items.length > 0 && r.data.items.every((u) => u.status === 'disabled'))

  // 小程序任务列表：设备过滤 + 分页
  r = await api('/api/mobile/tasks?page=1&size=2', { token: mobileToken })
  ok('小程序任务列表分页', r.status === 200 && r.data.items.length === 2 && r.data.total >= 2)
  if (r.data.total > 2) {
    const mp2 = await api('/api/mobile/tasks?page=2&size=2', { token: mobileToken })
    ok('小程序任务列表翻页', mp2.status === 200 && mp2.data.items[0].id !== r.data.items[0].id)
  }
  r = await api('/api/mobile/tasks?page=1&size=20&deviceId=E2E-DEV-0', { token: mobileToken })
  ok('小程序任务按客户端过滤返回空', r.status === 200 && r.data.items.length === 0)

  console.log('\n[12] 客户端密码登录：短信重置密码并用密码登录')
  const pwdPhone = '13800138000'
  r = await api('/api/mobile/auth/sms/send', { method: 'POST', body: { phone: pwdPhone, purpose: 'reset' } })
  ok('发送重置密码验证码', r.status === 200 && r.data.devCode === '123456', JSON.stringify(r.data).slice(0, 100))
  r = await api('/api/mobile/auth/password/reset', { method: 'POST', body: { phone: pwdPhone, code: '123456', newPassword: 'HeTi@123456' } })
  ok('设置新登录密码', r.status === 200, JSON.stringify(r.data).slice(0, 100))
  r = await api('/api/mobile/auth/login', { method: 'POST', body: { phone: pwdPhone, password: 'HeTi@123456' } })
  ok('使用密码登录成功', r.status === 200 && !!r.data.token)
  r = await api('/api/mobile/auth/login', { method: 'POST', body: { phone: pwdPhone, password: 'wrong-password' } })
  ok('错误密码登录被拒绝', r.status === 401)
  r = await api('/api/mobile/auth/password/reset', { method: 'POST', body: { phone: pwdPhone, code: '000000', newPassword: 'Another@123' } })
  ok('错误验证码重置密码被拒绝', r.status === 400)

  console.log('\n[13] Mock 验证码登录（无需先获取验证码）')
  const mockPhone = '137' + String(Date.now()).slice(-8)
  r = await api('/api/mobile/auth/login', { method: 'POST', body: { phone: mockPhone, code: '123456' } })
  ok('Mock 通用验证码 123456 直接登录', r.status === 200 && !!r.data.token)
  r = await api('/api/mobile/auth/login', { method: 'POST', body: { phone: mockPhone, code: '654321' } })
  ok('Mock 错误验证码被拒绝', r.status === 400)
  r = await api('/api/mobile/auth/sms/send', { method: 'POST', body: { phone: mockPhone, purpose: 'login' } })
  ok('Mock 发送验证码返回 123456 与冷却时间', r.status === 200 && r.data.devCode === '123456' && r.data.cooldownSeconds === 60)

  console.log('\n[14] 设备真实数据同步（任务/消息/交付物文件）')
  const syncDeviceId = 'E2E-SYNC-' + Date.now()
  r = await api('/api/gateway/devices/register', {
    method: 'POST', token: mobileToken,
    body: { deviceId: syncDeviceId, deviceName: '同步测试客户端', platform: 'linux-x64', appVersion: '1.0.0' }
  })
  const syncDeviceToken = r.data?.deviceToken
  ok('同步测试客户端注册', r.status === 200 && !!syncDeviceToken)
  const syncTaskId = 'ses_e2e_sync_' + Date.now()
  const syncNow = Date.now()
  r = await api('/api/gateway/tasks/sync', { method: 'POST', body: { id: syncTaskId, title: 'x', status: 'Running' } })
  ok('设备同步接口需要设备令牌', r.status === 401)
  r = await api('/api/gateway/tasks/sync', {
    method: 'POST', token: syncDeviceToken,
    body: { id: syncTaskId, title: '设备同步验证任务', prompt: '验证同步', status: 'Running', model: 'mockai/mock-model', artifacts: [], createdAt: syncNow, updatedAt: syncNow }
  })
  ok('设备同步任务元数据', r.status === 200 && r.data.id === syncTaskId && r.data.status === 'Running')
  r = await api(`/api/gateway/tasks/${syncTaskId}/messages/sync`, {
    method: 'POST', token: syncDeviceToken,
    body: { messages: [
      { id: 'msg_sync_user_1', role: 'user', content: '请生成文档', createdAt: syncNow },
      { id: 'msg_sync_assistant_1', role: 'assistant', content: '已完成文档生成', createdAt: syncNow + 1000 }
    ] }
  })
  ok('设备同步消息快照', r.status === 200 && r.data.count === 2)
  const syncArtifactText = '设备真实交付物内容'
  const syncArtifactBytes = Buffer.from(syncArtifactText, 'utf8')
  r = await api(`/api/gateway/tasks/${syncTaskId}/artifacts/upload`, {
    method: 'POST', token: syncDeviceToken,
    body: { name: '同步验证.txt', mime: 'text/plain', contentBase64: syncArtifactBytes.toString('base64') }
  })
  ok('设备上传真实交付物文件', r.status === 200 && r.data.sizeBytes === syncArtifactBytes.length)
  r = await api('/api/gateway/tasks/sync', {
    method: 'POST', token: syncDeviceToken,
    body: {
      id: syncTaskId, title: '设备同步验证任务', prompt: '验证同步', status: 'Completed', model: 'mockai/mock-model',
      artifacts: [{ name: '同步验证.txt', type: 'File', summary: '设备上传', mime: 'text/plain', sizeBytes: syncArtifactBytes.length, createdAt: syncNow }],
      createdAt: syncNow, updatedAt: syncNow + 2000
    }
  })
  ok('设备同步完成状态与交付物', r.status === 200 && r.data.status === 'Completed')
  r = await api(`/api/admin/tasks/${syncTaskId}`, { token: adminToken })
  ok('后台可见设备同步任务详情', r.status === 200 && r.data.status === 'Completed' && r.data.messages.length === 2 && r.data.artifacts.length === 1)
  r = await api(`/api/admin/tasks/${syncTaskId}/artifacts/0/download`, { token: adminToken })
  ok('后台可下载设备上传交付物', r.status === 200 && r.data === syncArtifactText)
  r = await api(`/api/gateway/tasks/${syncTaskId}`, { method: 'DELETE', token: syncDeviceToken })
  ok('设备删除同步任务', r.status === 200)
  r = await api(`/api/admin/tasks/${syncTaskId}`, { token: adminToken })
  ok('后台任务与设备删除同步', r.status === 404)

  // 清理本次测试创建的模型预设与外部 API 连接器，避免污染客户端同步配置
  try {
    if (createdModel) await api(`/api/admin/model-presets/${createdModel.id}`, { method: 'DELETE', token: adminToken })
    const connsEnd = await api('/api/admin/api-connectors', { token: adminToken })
    const e2eConn = connsEnd.data?.find?.((c) => c.name === 'E2E连接器' + stamp)
    if (e2eConn) await api(`/api/admin/api-connectors/${e2eConn.id}`, { method: 'DELETE', token: adminToken })
  } catch (_) { /* 清理失败不影响测试结果 */ }

  console.log(`\n===== E2E 结果: ${passed} 通过, ${failures.length} 失败 =====`)
  if (failures.length) {
    console.log(failures.map((f) => ' - ' + f).join('\n'))
    process.exit(1)
  }
}

main().catch((e) => {
  console.error('E2E 异常:', e)
  process.exit(1)
})
