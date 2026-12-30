const { api } = require('../../utils/api');
const auth = require('../../utils/auth');
const { relativeTime, formatTime, statusLabel } = require('../../utils/format');
const config = require('../../config');

function normalizeList(res) {
  if (!res) return [];
  if (Array.isArray(res)) return res;
  return res.items || res.list || res.records || res.data || [];
}

Page({
  data: {
    taskId: '',
    task: {},
    artifacts: [],
    messages: [],
    showMessages: false,
    loading: false
  },

  onLoad(options) {
    if (!auth.isLoggedIn()) {
      wx.redirectTo({ url: '/pages/login/login' });
      return;
    }
    const taskId = options.id || options.taskId || '';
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
    this.loadTask(false).finally(() => wx.stopPullDownRefresh());
  },

  startPolling() {
    this.stopPolling();
    this._pollTimer = setInterval(() => {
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
      const task = (res && (res.task || res.data || res)) || {};
      const rawArtifacts = normalizeList(task.artifacts || (res && res.artifacts));
      const artifacts = rawArtifacts.map((a, idx) => this.normalizeArtifact(a, idx));
      const showMessages = !!(res && res.showMessages);
      const rawMessages = showMessages && Array.isArray(res.messages) ? res.messages : [];
      const messages = rawMessages.map((m, idx) => this.normalizeMessage(m, idx));
      const statusRaw = task.status || 'Pending';
      const statusKey = String(statusRaw).toLowerCase();
      const createdAt = task.createdAt || task.created_at || '';
      const updatedAt = task.updatedAt || task.updated_at || createdAt;
      const mappedTask = {
        id: task.id || this.data.taskId,
        title: task.title || task.name || '',
        prompt: task.prompt || '',
        summary: task.summary || task.prompt || '',
        status: statusRaw,
        statusText: statusLabel(statusKey),
        canStop: ['running', 'pending', 'waitingapproval', 'waiting'].indexOf(statusKey) >= 0,
        deviceName: task.deviceName || task.device_name || (task.device && (task.device.name || task.device.deviceName)) || '',
        model: task.model || task.modelName || '',
        createdAt: createdAt,
        updatedAt: updatedAt,
        updatedDisplay: relativeTime(updatedAt) || formatTime(updatedAt)
      };
      this.setData({
        task: mappedTask,
        artifacts: artifacts,
        messages: messages,
        showMessages: showMessages,
        loading: false
      });
    }).catch(() => {
      this.setData({ loading: false });
    });
  },

  normalizeMessage(m, idx) {
    const roleRaw = String((m && m.role) || 'assistant').toLowerCase();
    const roleMap = { user: '我', assistant: '智能体', system: '系统' };
    return {
      id: (m && m.id) || ('msg-' + idx),
      role: roleRaw,
      roleLabel: roleMap[roleRaw] || '智能体',
      content: (m && m.content) || '',
      time: formatTime(m && m.createdAt)
    };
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

  onRefresh() {
    this.loadTask(false);
  },

  onCopyId() {
    if (!this.data.taskId) return;
    wx.setClipboardData({ data: this.data.taskId });
  },

  onRenameTask() {
    const current = (this.data.task && (this.data.task.title || this.data.task.prompt)) || '';
    wx.showModal({
      title: '重命名任务',
      editable: true,
      placeholderText: '请输入新的任务名称',
      content: current,
      success: (res) => {
        if (!res.confirm) return;
        const title = String(res.content || '').trim();
        if (!title) {
          wx.showToast({ title: '任务名称不能为空', icon: 'none' });
          return;
        }
        api.renameTask(this.data.taskId, title).then(() => {
          wx.showToast({ title: '已重命名', icon: 'success' });
          this.setData({ 'task.title': title });
          this.loadTask(true);
        }).catch(() => {});
      }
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
  }
});
