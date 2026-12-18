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

var HEITI_SELF_INTRO = '我是核体 - HeTi，是企业内部自主可控的智能体平台。';

var POSITIONING_RULES = [
  [/而不是编程或代码助手/g, '专注于日常办公事务'],
  [/不是编程或代码助手/g, '专注于日常办公事务'],
  [/而不是代码助手/g, '专注于日常办公事务'],
  [/不是代码助手/g, '专注于日常办公事务'],
  [/而非代码助手/g, '专注于日常办公事务'],
  [/而不是编程助手/g, '专注于日常办公事务'],
  [/不是编程助手/g, '专注于日常办公事务'],
  [/而非编程助手/g, '专注于日常办公事务'],
  [/源代码/g, '内容'],
  [/开源编程智能体/g, '单位内部智能体平台'],
  [/编程智能体/g, '内部智能体平台'],
  [/编程助手/g, '日常工作助理'],
  [/代码助手/g, '日常工作助理'],
  [/软件工程任务/g, '日常办公任务'],
  [/软件工程/g, '日常办公'],
  [/CLI\s*助手/gi, '日常工作助理'],
  [/CLI\s*工具/gi, '客户端工具'],
  [/CLI\s*界面/gi, '操作界面'],
  [/命令行界面/g, '操作界面'],
  [/命令行工具/g, '客户端工具'],
  [/命令行/g, '操作界面'],
  [/终端界面/g, '操作界面'],
  [/终端应用/g, '客户端'],
  [/终端工具/g, '客户端工具'],
  [/终端命令/g, '操作指令'],
  [/TUI/gi, '操作界面'],
  [/deepseek-flash/gi, '本地私有化模型'],
  [/deepseek/gi, '本地私有化模型']
];

function brandify(text) {
  if (!text) return text;
  var out = String(text).replace(/我是\s*[*_`]*\s*opencode[^。]{0,240}。/i, HEITI_SELF_INTRO);
  // 代码块外：品牌替换 + 定位相关措辞过滤
  var segments = out.split(/(```[\s\S]*?```)/g);
  for (var i = 0; i < segments.length; i++) {
    if (i % 2 === 1) continue;
    var seg = segments[i].replace(/opencode/gi, '核体 - HeTi').replace(/核体HeTi/g, '核体 - HeTi').replace(/核体 HeTi/g, '核体 - HeTi');
    for (var j = 0; j < POSITIONING_RULES.length; j++) {
      seg = seg.replace(POSITIONING_RULES[j][0], POSITIONING_RULES[j][1]);
    }
    segments[i] = seg;
  }
  out = segments.join('');
  out = out.replace(/npm install -g 核体 - HeTi/gi, '请联系单位管理员获取安装包');
  return out.replace(/npm install/gi, '请联系单位管理员获取安装包');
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
    polling: false,
    pendingAttach: null,
    keyboardHeight: 0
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
    this.bindKeyboardListener();
  },

  bindKeyboardListener() {
    if (!wx.onKeyboardHeightChange) return;
    this._keyboardListener = (res) => {
      const height = res && typeof res.height === 'number' ? res.height : 0;
      this.setData({ keyboardHeight: Math.max(0, height) });
      if (height > 0) setTimeout(() => this.scrollToBottom(), 60);
    };
    wx.onKeyboardHeightChange(this._keyboardListener);
  },

  onShow() {
    this.startPolling();
  },
  onHide() {
    this.stopPolling();
  },
  onUnload() {
    this.stopPolling();
    if (this._keyboardListener && wx.offKeyboardHeightChange) {
      wx.offKeyboardHeightChange(this._keyboardListener);
      this._keyboardListener = null;
    }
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

      const statusRaw = task.status || 'Pending';
      const statusKey = String(statusRaw).toLowerCase();
      const mappedTask = {
        id: task.id || this.data.taskId,
        title: task.title || task.name || '',
        prompt: task.prompt || '',
        status: statusRaw,
        canStop: statusKey === 'running' || statusKey === 'pending' || statusKey === 'waitingapproval' || statusKey === 'waiting',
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
    // detect permission/approval（服务端 tools_json 同步的授权卡片）
    const tools = (m.tools && typeof m.tools === 'object') ? m.tools : {};
    const msgType = (m.msgType || m.messageType || m.kind || tools.type || '').toLowerCase();
    const isPermission = msgType === 'permission' || msgType === 'approval' || msgType === 'confirm' || m.needConfirm === true;
    const permissionStatus = String(tools.status || '').toLowerCase();
    const rawContent = (isPermission && tools.title) ? tools.title : (m.content || m.text || m.message || '');
    const content = role === 'user' ? rawContent : brandify(rawContent);
    const id = m.id || m.messageId || ('msg-' + idx);
    const createdAt = m.createdAt || m.created_at || m.time || '';

    const artifacts = (artifactsByMsg && artifactsByMsg[id]) ? artifactsByMsg[id] : [];
    const inlineArtifacts = normalizeList(m.artifacts || m.files || m.attachments);
    inlineArtifacts.forEach((a, i) => artifacts.push(this.normalizeArtifact(a, i + 100)));

    const permissionResolved = isPermission && permissionStatus && permissionStatus !== 'pending';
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
      permissionId: tools.permissionId || m.permissionId || '',
      permissionDetail: tools.detail || m.permissionDetail || m.detail || m.action || '',
      resolved: !!(permissionResolved || m.resolved || m.decision || m.actionResult),
      resolvedAction: permissionResolved ? (permissionStatus === 'denied' ? 'deny' : 'allow') : (m.decision || m.actionResult || ''),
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

  onKeyboardHeightChange(e) {
    const height = e && e.detail ? Number(e.detail.height || 0) : 0;
    this.setData({ keyboardHeight: Math.max(0, height) });
    if (height > 0) this.scrollToBottom();
  },

  onSend() {
    const content = (this.data.inputValue || '').trim();
    const attach = this.data.pendingAttach;
    if ((!content && !attach) || this.data.sending) return;
    this.doSend(content, attach);
  },

  doSend(content, attach) {
    if (!this.data.taskId) return;
    this.setData({ sending: true });
    const display = content || ('📎 ' + (attach ? attach.name : '附件'));
    // optimistic append
    const tempId = 'tmp-' + Date.now();
    const now = new Date().toISOString();
    const tempMsg = {
      id: tempId,
      role: 'user',
      kind: 'message',
      content: display,
      blocks: [{ type: 'p', text: display, inlines: parseInline(display), idx: 0 }],
      artifacts: [],
      createdAt: now,
      displayTime: formatTime(now),
      senderName: '我',
      showTime: true,
      pending: true
    };
    this.setData({
      messages: this.data.messages.concat([tempMsg]),
      inputValue: '',
      pendingAttach: null
    });
    this.scrollToBottom();

    const attachments = attach ? [{ name: attach.name, mime: attach.mime, data: attach.data }] : null;
    api.sendTaskMessage(this.data.taskId, content, attachments).then(() => {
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

  // 上传附件（图片/文档），随下一条消息发送
  onUpload() {
    if (!this.data.taskId) return;
    wx.showActionSheet({
      itemList: ['从相册选择图片', '拍照', '选择微信聊天文件'],
      success: (res) => {
        if (res.tapIndex === 0) this.pickImage('album');
        else if (res.tapIndex === 1) this.pickImage('camera');
        else this.pickChatFile();
      }
    });
  },

  pickImage(sourceType) {
    wx.chooseMedia({
      count: 1,
      mediaType: ['image'],
      sourceType: [sourceType],
      sizeType: ['compressed'],
      success: (res) => {
        const item = (res.tempFiles && res.tempFiles[0]) || null;
        if (!item) return;
        const path = item.tempFilePath || '';
        const rawExt = (path.split('.').pop() || 'jpg').toLowerCase();
        const ext = rawExt.length <= 5 ? rawExt : 'jpg';
        this.stageFile({
          path,
          size: item.size || 0,
          name: 'image_' + Date.now() + '.' + ext
        });
      }
    });
  },

  pickChatFile() {
    wx.chooseMessageFile({
      count: 1,
      type: 'all',
      success: (res) => {
        const file = (res.tempFiles && res.tempFiles[0]) || null;
        if (file) this.stageFile(file);
      }
    });
  },

  stageFile(file) {
    const max = 4 * 1024 * 1024;
    if (!file.path) return;
    if (file.size > max) {
      wx.showToast({ title: '附件不能超过 4MB', icon: 'none' });
      return;
    }
    const name = file.name || ('attachment_' + Date.now());
    const ext = (name.split('.').pop() || '').toLowerCase();
    const mimeMap = {
      png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', gif: 'image/gif', webp: 'image/webp',
      pdf: 'application/pdf', doc: 'application/msword',
      docx: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
      xls: 'application/vnd.ms-excel',
      xlsx: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      ppt: 'application/vnd.ms-powerpoint',
      pptx: 'application/vnd.openxmlformats-officedocument.presentationml.presentation',
      txt: 'text/plain', md: 'text/markdown', csv: 'text/csv', json: 'application/json',
      zip: 'application/zip'
    };
    const mime = mimeMap[ext] || 'application/octet-stream';
    try {
      wx.getFileSystemManager().readFile({
        filePath: file.path,
        encoding: 'base64',
        success: (r) => {
          this.setData({ pendingAttach: { name: name, mime: mime, size: file.size, data: r.data } });
        },
        fail: () => wx.showToast({ title: '读取文件失败', icon: 'none' })
      });
    } catch (e) {
      wx.showToast({ title: '读取文件失败', icon: 'none' });
    }
  },

  removeAttach() {
    this.setData({ pendingAttach: null });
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
    const msg = this.data.messages.find(m => m.id === id) || {};
    const permissionId = msg.permissionId || '';
    if (!permissionId) {
      wx.showToast({ title: '授权信息缺失', icon: 'none' });
      return;
    }
    const msgs = this.data.messages.map(m => {
      if (m.id === id) {
        return Object.assign({}, m, { resolved: true, resolvedAction: action });
      }
      return m;
    });
    this.setData({ messages: msgs });

    api.approveTask(this.data.taskId, permissionId, action === 'allow').then(() => {
      wx.showToast({ title: action === 'allow' ? '已允许' : '已拒绝', icon: 'success' });
      this.loadTask(true);
    }).catch(() => {
      // 失败时回滚卡片状态，等待下一次轮询刷新
      this.loadTask(true);
    });
  }
});
