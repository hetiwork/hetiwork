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
  ok('系统设置', r.status === 200 && r.data.siteName === '核体运营中心')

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
  await new Promise((r) => setTimeout(r, 800))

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
