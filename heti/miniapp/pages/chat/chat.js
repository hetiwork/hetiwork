const { api } = require('../../utils/api');
const auth = require('../../utils/auth');
const { relativeTime, formatTime } = require('../../utils/format');
const config = require('../../config');
const app = getApp();

function normalizeList(res) {
  if (!res) return [];
  if (Array.isArray(res)) return res;
  return res.items || res.list || res.records || res.messages || res.data || [];
}

function parseInline(text) {
  // very small inline parser: **bold** and `code`
  const result = [];
  let s = String(text || '');
  const re = /(\*\*(.+?)\*\*|`([^`]+)`)/g;
  let last = 0;
  let m;
  while ((m = re.exec(s)) !== null) {
    if (m.index > last) {
      result.push({ text: s.slice(last, m.index) });
    }
    if (m[2]) result.push({ text: m[2], bold: true });
    else if (m[3]) result.push({ text: m[3], code: true });
    last = m.index + m[0].length;
  }
  if (last < s.length) result.push({ text: s.slice(last) });
  if (result.length === 0) result.push({ text: s });
  return result;
}

function parseBlocks(content) {
  const text = String(content || '').replace(/\r\n/g, '\n');
  const lines = text.split('\n');
  const blocks = [];
  let i = 0;
  while (i < lines.length) {
    const line = lines[i];
    // fenced code
    if (line.trim().startsWith('```')) {
      i++;
      const codeLines = [];
      while (i < lines.length && !lines[i].trim().startsWith('```')) {
        codeLines.push(lines[i]);
        i++;
      }
      if (i < lines.length) i++; // skip closing ```
      blocks.push({ type: 'code', text: codeLines.join('\n'), idx: blocks.length });
      continue;
    }
    // heading
    const hm = line.match(/^(#{1,3})\s+(.*)$/);
    if (hm) {
      blocks.push({ type: 'heading', text: hm[2], idx: blocks.length });
      i++; continue;
    }
    // list
    const lm = line.match(/^(\s*[-*]|\s*\d+\.)\s+(.*)$/);
    if (lm) {
      blocks.push({ type: 'li', text: lm[2], idx: blocks.length, inlines: parseInline(lm[2]) });
      i++; continue;
    }
    // quote
    const qm = line.match(/^>\s?(.*)$/);
    if (qm) {
      blocks.push({ type: 'quote', text: qm[1], idx: blocks.length, inlines: parseInline(qm[1]) });
      i++; continue;
    }
    // empty line
    if (line.trim() === '') {
      i++; continue;
    }
    // paragraph: merge contiguous plain lines
    const paraLines = [line];
    i++;
    while (i < lines.length) {
      const next = lines[i];
      if (next.trim() === '') break;
      if (next.trim().startsWith('```')) break;
      if (/^(#{1,3})\s+/.test(next)) break;
      if (/^(\s*[-*]|\s*\d+\.)\s+/.test(next)) break;
      if (/^>\s?/.test(next)) break;
      paraLines.push(next);
      i++;
    }
    const paraText = paraLines.join('\n');
    blocks.push({ type: 'p', text: paraText, inlines: parseInline(paraText), idx: blocks.length });
  }
  return blocks;
}

Page({
  data: {
    taskId: '',
    task: {},
    messages: [],
    inputValue: '',
    loading: false,
    sending: false,
    scrollIntoView: '',
    polling: false
  },

  onLoad(options) {
    if (!auth.isLoggedIn()) {
      wx.redirectTo({ url: '/pages/login/login' });
      return;
    }
    const taskId = options.taskId || options.id || '';
    this.setData({ taskId });
    if (!taskId) {
      wx.showToast({ title: '缺少任务ID', icon: 'none' });
      return;
    }
    this.loadTask();
  },

  onShow() {
    this.startPolling();
  },
  onHide() {
    this.stopPolling();
  },
  onUnload() {
    this.stopPolling();
  },

  onPullDownRefresh() {
    this.loadTask().finally(() => wx.stopPullDownRefresh());
  },

  startPolling() {
    this.stopPolling();
    this._pollTimer = setInterval(() => {
      if (!this.data.taskId || this.data.sending) return;
      // poll quietly
      this.loadTask(true);
    }, config.pollInterval || 4000);
  },
  stopPolling() {
    if (this._pollTimer) {
      clearInterval(this._pollTimer);
      this._pollTimer = null;
    }
  },

  loadTask(silent) {
    if (!this.data.taskId) return Promise.resolve();
    if (!silent) this.setData({ loading: true });
    return api.getTask(this.data.taskId).then((res) => {
      const task = res && (res.task || res.data || res) || {};
      const rawMessages = normalizeList(task.messages || res.messages);
      const rawArtifacts = normalizeList(task.artifacts || res.artifacts);
      // merge top-level artifacts into message map if they reference messageId; also keep unattached
      const artifactsByMsg = {};
      const looseArtifacts = [];
      rawArtifacts.forEach((a, idx) => {
        const na = this.normalizeArtifact(a, idx);
        const mid = a.messageId || a.message_id || a.msgId;
        if (mid) {
          artifactsByMsg[mid] = artifactsByMsg[mid] || [];
          artifactsByMsg[mid].push(na);
        } else {
          looseArtifacts.push(na);
        }
      });

      const messages = rawMessages.map((m, idx) => this.normalizeMessage(m, idx, artifactsByMsg));
      // attach loose artifacts to last assistant message if any
      if (looseArtifacts.length > 0 && messages.length > 0) {
        for (let i = messages.length - 1; i >= 0; i--) {
          if (messages[i].role !== 'user') {
            messages[i].artifacts = (messages[i].artifacts || []).concat(looseArtifacts);
            break;
          }
        }
      }

      // mark showTime (simple: show if first or gap > 5min)
      let lastTs = 0;
      messages.forEach(m => {
        const ts = m.createdAt ? new Date(m.createdAt).getTime() : 0;
        m.showTime = !lastTs || (ts && Math.abs(ts - lastTs) > 5 * 60 * 1000);
        if (ts) lastTs = ts;
      });

      const mappedTask = {
        id: task.id || this.data.taskId,
        title: task.title || task.name || '',
        prompt: task.prompt || '',
        status: task.status || 'pending',
        deviceName: task.deviceName || task.device_name || (task.device && (task.device.name || task.device.deviceName)) || '',
        model: task.model || task.modelName || '',
        createdAt: task.createdAt || task.created_at || ''
      };

      this.setData({
        task: mappedTask,
        messages: messages,
        loading: false
      });
      if (!silent) {
        this.scrollToBottom();
      } else {
        // if near bottom-like behavior: auto scroll when new messages arrive
        if (this._lastMsgCount !== messages.length) {
          this.scrollToBottom();
        }
      }
      this._lastMsgCount = messages.length;
    }).catch(() => {
      this.setData({ loading: false });
    });
  },

  normalizeArtifact(a, idx) {
    return {
      id: a.id || ('art-' + idx),
      name: a.name || a.fileName || a.title || '未命名交付物',
      type: a.type || a.kind || '',
      mimeType: a.mimeType || a.mime || '',
      size: a.sizeLabel || a.size || '',
      content: a.content || a.text || a.preview || '',
      url: a.url || a.downloadUrl || '',
      raw: a
    };
  },

  normalizeMessage(m, idx, artifactsByMsg) {
    const roleRaw = (m.role || m.sender || m.type || '').toLowerCase();
    let role = 'assistant';
    if (roleRaw === 'user' || roleRaw === 'human' || roleRaw === 'me') role = 'user';
    if (roleRaw === 'assistant' || roleRaw === 'agent' || roleRaw === 'bot' || roleRaw === 'system') role = 'assistant';
    // detect permission/approval
    const msgType = (m.msgType || m.messageType || m.kind || '').toLowerCase();
    const isPermission = msgType === 'permission' || msgType === 'approval' || msgType === 'confirm' || m.needConfirm === true;
    const content = m.content || m.text || m.message || '';
    const id = m.id || m.messageId || ('msg-' + idx);
    const createdAt = m.createdAt || m.created_at || m.time || '';

    const artifacts = (artifactsByMsg && artifactsByMsg[id]) ? artifactsByMsg[id] : [];
    const inlineArtifacts = normalizeList(m.artifacts || m.files || m.attachments);
    inlineArtifacts.forEach((a, i) => artifacts.push(this.normalizeArtifact(a, i + 100)));

    return {
      id: id,
      role: role,
      kind: isPermission ? 'permission' : 'message',
      content: content,
      blocks: (!isPermission && role !== 'user') ? parseBlocks(content) : (role === 'user' ? [{ type: 'p', text: content, inlines: parseInline(content), idx: 0 }] : []),
      artifacts: artifacts,
      createdAt: createdAt,
      displayTime: formatTime(createdAt),
      senderName: m.senderName || m.agentName || (role === 'user' ? '我' : 'HeTi 智能体'),
      permissionDetail: m.permissionDetail || m.detail || m.action || '',
      resolved: !!(m.resolved || m.decision || m.actionResult),
      resolvedAction: m.decision || m.actionResult || '',
      raw: m
    };
  },

  scrollToBottom() {
    // use scroll-into-view
    setTimeout(() => {
      this.setData({ scrollIntoView: 'bottom-anchor' });
    }, 100);
  },

  onInput(e) {
    this.setData({ inputValue: e.detail.value || '' });
  },

  onSend() {
    const content = (this.data.inputValue || '').trim();
    if (!content || this.data.sending) return;
    this.doSend(content);
  },

  doSend(content) {
    if (!this.data.taskId) return;
    this.setData({ sending: true });
    // optimistic append
    const tempId = 'tmp-' + Date.now();
    const now = new Date().toISOString();
    const tempMsg = {
      id: tempId,
      role: 'user',
      kind: 'message',
      content: content,
      blocks: [{ type: 'p', text: content, inlines: parseInline(content), idx: 0 }],
      artifacts: [],
      createdAt: now,
      displayTime: formatTime(now),
      senderName: '我',
      showTime: true,
      pending: true
    };
    this.setData({
      messages: this.data.messages.concat([tempMsg]),
      inputValue: ''
    });
    this.scrollToBottom();

    api.sendTaskMessage(this.data.taskId, content).then(() => {
      this.setData({ sending: false });
      // refresh to get server-side message
      this.loadTask(true);
    }).catch((err) => {
      this.setData({ sending: false });
      // mark message failed
      const msgs = this.data.messages.map(m => {
        if (m.id === tempId) return Object.assign({}, m, { failed: true, pending: false });
        return m;
      });
      this.setData({ messages: msgs });
    });
  },

  onQuickCmd(e) {
    const cmd = e.currentTarget.dataset.cmd;
    if (!cmd) return;
    if (cmd === '停止') {
      this.onStopTask();
      return;
    }
    if (cmd === '查看状态') {
      this.showStatus();
      return;
    }
    // "继续"
    this.doSend(cmd);
  },

  showStatus() {
    const t = this.data.task || {};
    const lines = [
      '状态：' + (t.status || '未知'),
      '任务：' + (t.title || t.prompt || '-'),
      '客户端：' + (t.deviceName || '未指定'),
      '模型：' + (t.model || '默认')
    ];
    wx.showModal({
      title: '任务状态',
      content: lines.join('\n'),
      showCancel: false,
      confirmText: '知道了',
      confirmColor: '#07C160'
    });
  },

  onStopTask() {
    if (!this.data.taskId) return;
    wx.showModal({
      title: '停止任务',
      content: '确定要停止当前任务吗？',
      confirmColor: '#FA5151',
      success: (res) => {
        if (!res.confirm) return;
        api.stopTask(this.data.taskId).then(() => {
          wx.showToast({ title: '已发送停止指令', icon: 'success' });
          this.loadTask(true);
        }).catch(() => {});
      }
    });
  },

  onRefresh() {
    this.loadTask(false);
  },

  onRenameTask() {
    const current = (this.data.task && (this.data.task.title || this.data.task.prompt)) || ''
    wx.showModal({
      title: '重命名任务',
      editable: true,
      placeholderText: '请输入新的任务名称',
      content: current,
      success: (res) => {
        if (!res.confirm) return
        const title = String(res.content || '').trim()
        if (!title) {
          wx.showToast({ title: '任务名称不能为空', icon: 'none' })
          return
        }
        api.renameTask(this.data.taskId, title).then(() => {
          wx.showToast({ title: '已重命名', icon: 'success' })
          this.setData({ 'task.title': title })
          this.loadTask(false)
        }).catch(() => {})
      }
    })
  },

  onViewArtifacts() {
    const task = this.data.task || {}
    const artifacts = task.artifacts || []
    if (!artifacts.length) {
      wx.showToast({ title: '当前任务暂无交付物', icon: 'none' })
      return
    }
    const lines = artifacts.map((a, i) => `${i + 1}. ${a.name || '未命名交付物'}${a.summary ? '（' + a.summary + '）' : ''}`)
    wx.showModal({
      title: `交付物（${artifacts.length}）`,
      content: lines.join('\n') + '\n\n文本类交付物可在消息卡片中在线查看，文件类交付物请在电脑端查看。',
      showCancel: false,
      confirmText: '知道了'
    })
  },

  onCopyTaskId() {
    if (!this.data.taskId) return;
    wx.setClipboardData({ data: this.data.taskId });
  },

  onPermissionAction(e) {
    const id = e.currentTarget.dataset.id;
    const action = e.currentTarget.dataset.action;
    if (!id || !action) return;
    // Local resolution + send message to agent as confirmation.
    // The gateway API does not define a dedicated permission endpoint; we send a structured message.
    const text = action === 'allow' ? '允许执行该操作' : '拒绝执行该操作';
    const msgs = this.data.messages.map(m => {
      if (m.id === id) {
        return Object.assign({}, m, { resolved: true, resolvedAction: action });
      }
      return m;
    });
    this.setData({ messages: msgs });

    // also notify backend/agent by message
    if (this.data.taskId) {
      api.sendTaskMessage(this.data.taskId, '[' + (action === 'allow' ? '允许' : '拒绝') + '] ' + text).then(() => {
        this.loadTask(true);
      }).catch(() => {
        // keep local state; server may not support
      });
    }
  }
});
