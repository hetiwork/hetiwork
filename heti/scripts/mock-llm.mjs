#!/usr/bin/env node
/**
 * 本地 OpenAI 兼容 Mock 模型（仅用于验证 OpenCode 多轮处理与流式回传，不用于生产）。
 *
 * 行为：
 *  - 第 1 轮：返回一个工具调用（优先 bash/shell），让 OpenCode 真正执行本地工具；
 *  - 第 2 轮：收到工具结果后，流式返回最终中文答复。
 * 用法：node scripts/mock-llm.mjs [port]
 */
import http from 'node:http'
import fs from 'node:fs'

const PORT = Number(process.argv[2] || 18999)
const LOG = '/tmp/heti-mock-llm.log'
const CHUNK_DELAY = Number(process.env.MOCK_CHUNK_DELAY_MS || 20)
const log = (line) => fs.appendFileSync(LOG, `[${new Date().toISOString()}] ${line}\n`)

const server = http.createServer((req, res) => {
  let body = ''
  req.on('data', (c) => { body += c })
  req.on('end', () => {
    if (req.method === 'GET' && req.url.startsWith('/v1/models')) {
      res.writeHead(200, { 'Content-Type': 'application/json' })
      res.end(JSON.stringify({
        object: 'list',
        data: [{ id: 'mock-model', object: 'model', created: Math.floor(Date.now() / 1000), owned_by: 'heti' }],
      }))
      return
    }
    if (req.method !== 'POST' || !req.url.startsWith('/v1/chat/completions')) {
      res.writeHead(404, { 'Content-Type': 'application/json' })
      res.end('{"error":{"message":"not found"}}')
      return
    }
    let payload = {}
    try { payload = JSON.parse(body || '{}') } catch { /* ignore */ }
    const messages = Array.isArray(payload.messages) ? payload.messages : []
    const toolMessages = messages.filter((m) => m.role === 'tool' || m.role === 'function')
    const tools = Array.isArray(payload.tools) ? payload.tools : []
    const toolNames = tools.map((t) => t.function?.name).filter(Boolean)
    const lastUser = [...messages].reverse().find((m) => m.role === 'user')
    const userText = typeof lastUser?.content === 'string'
      ? lastUser.content
      : Array.isArray(lastUser?.content) ? lastUser.content.map((p) => p.text || '').join(' ') : ''
    log(`round=${toolMessages.length + 1} stream=${!!payload.stream} tools=[${toolNames.join(',')}] user=${userText.slice(0, 80)}`)

    const model = payload.model || 'mock-model'
    const id = `chatcmpl-${Date.now()}`
    const created = Math.floor(Date.now() / 1000)

    // 第 2 轮及以上：流式返回最终答复
    if (toolMessages.length > 0) {
      const toolResult = String(toolMessages[toolMessages.length - 1].content || '').slice(0, 120)
      const answer = [
        `已由 OpenCode 完成多轮处理并返回结果（工具返回：${toolResult.trim() || 'ok'}）。`,
        '',
        '**处理步骤**',
        '1. 读取用户指令并构造本地工具调用；',
        '2. OpenCode 执行工具并回传结果；',
        '3. 汇总工具结果后以流式方式回复。',
        '',
        '任务已完成，可继续追问。',
      ].join('\n')
      if (payload.stream) {
        res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache', Connection: 'keep-alive' })
        const chunks = answer.match(/[\s\S]{1,12}/g) || []
        let i = 0
        const send = (delta, finish = null) => {
          const data = JSON.stringify({
            id, object: 'chat.completion.chunk', created, model,
            choices: [{ index: 0, delta, finish_reason: finish }],
          })
          res.write(`data: ${data}\n\n`)
        }
        send({ role: 'assistant', content: '' })
        const timer = setInterval(() => {
          if (i < chunks.length) {
            send({ content: chunks[i++] })
          } else {
            clearInterval(timer)
            send({}, 'stop')
            res.write('data: [DONE]\n\n')
            res.end()
          }
        }, CHUNK_DELAY)
      } else {
        res.writeHead(200, { 'Content-Type': 'application/json' })
        res.end(JSON.stringify({
          id, object: 'chat.completion', created, model,
          choices: [{ index: 0, message: { role: 'assistant', content: answer }, finish_reason: 'stop' }],
          usage: { prompt_tokens: 100, completion_tokens: 60, total_tokens: 160 },
        }))
      }
      return
    }

    // 第 1 轮：返回一个工具调用（可按提示词触发本地能力 MCP 工具）
    const names = new Set(toolNames)
    const findTool = (suffix) => toolNames.find((n) => n === suffix || n.endsWith('_' + suffix) || n.includes(suffix))
    let toolName = ['bash', 'shell'].find((n) => names.has(n)) || toolNames[0]
    let toolArgs = toolName === 'bash' || toolName === 'shell'
      ? JSON.stringify({ command: 'echo heti-tool-ok', description: '打印验证标记' })
      : JSON.stringify({ query: 'heti' })
    if (userText.includes('生成文档')) {
      const n = findTool('heti_document_generate')
      if (n) {
        toolName = n
        toolArgs = JSON.stringify({
          title: '核体MCP能力测试',
          format: 'docx',
          lines: ['# 核体 HeTi MCP 文档生成测试', '本文件由本地能力服务生成并交付。', '| 项目 | 结果 |', '| --- | --- |', '| 文档解析 | 正常 |', '| 图片生成 | 正常 |'],
        })
      }
    } else if (userText.includes('生成图片')) {
      const n = findTool('heti_image_generate')
      if (n) {
        toolName = n
        toolArgs = JSON.stringify({ prompt: '核体 HeTi 企业级智能体工作台能力测试图片', width: 900, height: 520, outputName: 'heti-capability-test.png' })
      }
    } else if (userText.includes('数据库连接')) {
      const n = findTool('heti_db_list_connections')
      if (n) { toolName = n; toolArgs = '{}' }
    } else if (userText.includes('外部API')) {
      const n = findTool('heti_api_list')
      if (n) { toolName = n; toolArgs = '{}' }
    }
    if (!toolName) {
      // 没有工具时直接流式文本回复
      const answer = '已收到指令：' + userText.slice(0, 60) + '。这是多轮流式回复。'
      if (payload.stream) {
        res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache' })
        for (const part of answer.match(/[\s\S]{1,10}/g) || []) {
          res.write(`data: ${JSON.stringify({ id, object: 'chat.completion.chunk', created, model, choices: [{ index: 0, delta: { content: part }, finish_reason: null }] })}\n\n`)
        }
        res.write(`data: ${JSON.stringify({ id, object: 'chat.completion.chunk', created, model, choices: [{ index: 0, delta: {}, finish_reason: 'stop' }] })}\n\n`)
        res.write('data: [DONE]\n\n')
        res.end()
      } else {
        res.writeHead(200, { 'Content-Type': 'application/json' })
        res.end(JSON.stringify({ id, object: 'chat.completion', created, model, choices: [{ index: 0, message: { role: 'assistant', content: answer }, finish_reason: 'stop' }] }))
      }
      return
    }
    const toolCall = { index: 0, id: 'call_heti_1', type: 'function', function: { name: toolName, arguments: toolArgs } }
    if (payload.stream) {
      res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache' })
      res.write(`data: ${JSON.stringify({ id, object: 'chat.completion.chunk', created, model, choices: [{ index: 0, delta: { role: 'assistant', content: null, tool_calls: [toolCall] }, finish_reason: null }] })}\n\n`)
      res.write(`data: ${JSON.stringify({ id, object: 'chat.completion.chunk', created, model, choices: [{ index: 0, delta: {}, finish_reason: 'tool_calls' }] })}\n\n`)
      res.write('data: [DONE]\n\n')
      res.end()
    } else {
      res.writeHead(200, { 'Content-Type': 'application/json' })
      res.end(JSON.stringify({
        id, object: 'chat.completion', created, model,
        choices: [{ index: 0, message: { role: 'assistant', content: null, tool_calls: [toolCall] }, finish_reason: 'tool_calls' }],
      }))
    }
  })
})
server.listen(PORT, '127.0.0.1', () => log(`mock-llm listening ${PORT}`))
