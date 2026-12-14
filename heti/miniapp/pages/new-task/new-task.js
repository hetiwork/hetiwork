const { api } = require('../../utils/api');
const auth = require('../../utils/auth');

function normalizeList(res) {
  if (!res) return [];
  if (Array.isArray(res)) return res;
  return res.items || res.list || res.records || res.data || [];
}

Page({
  data: {
    title: '',
    prompt: '',
    devices: [],
    models: [],
    selectedDeviceId: '',
    selectedDevice: null,
    selectedModelId: '',
    selectedModel: null,
    showDevicePicker: false,
    showModelPicker: false,
    loadingDevices: false,
    submitting: false
  },

  onShow() {
    if (!auth.isLoggedIn()) {
      wx.redirectTo({ url: '/pages/login/login' });
      return;
    }
    this.loadDevices();
    this.loadModels();
  },

  onPromptInput(e) { this.setData({ prompt: e.detail.value || '' }); },
  onTitleInput(e) { this.setData({ title: e.detail.value || '' }); },

  loadDevices() {
    this.setData({ loadingDevices: true });
    api.listDevices().then((res) => {
      const list = normalizeList(res).map(d => ({
        id: d.id || d.deviceId || '',
        name: d.name || d.deviceName || '未命名客户端',
        platform: d.platform || '',
        online: d.online || d.isOnline || d.status === 'online',
        status: d.status || ((d.online || d.isOnline) ? 'online' : 'offline'),
        raw: d
      }));
      let selectedDevice = null;
      let selectedDeviceId = this.data.selectedDeviceId;
      if (selectedDeviceId) {
        selectedDevice = list.find(x => x.id === selectedDeviceId) || null;
      }
      // auto-select first online device if none selected
      if (!selectedDevice) {
        selectedDevice = list.find(x => x.online) || list[0] || null;
        selectedDeviceId = selectedDevice ? selectedDevice.id : '';
      }
      this.setData({ devices: list, selectedDevice, selectedDeviceId, loadingDevices: false });
    }).catch(() => {
      this.setData({ loadingDevices: false });
    });
  },

  loadModels() {
    api.listModels().then((res) => {
      const list = normalizeList(res).map(m => ({
        id: m.id || m.model || m.defaultModel || '',
        label: m.name || m.label || m.defaultModel || m.id || '模型',
        provider: m.provider || '',
        defaultModel: m.defaultModel || m.model || '',
        raw: m
      })).filter(m => m.id);
      let selectedModel = null;
      let selectedModelId = this.data.selectedModelId;
      if (selectedModelId) {
        selectedModel = list.find(x => x.id === selectedModelId) || null;
      }
      this.setData({ models: list, selectedModel, selectedModelId });
    }).catch(() => {
      // models are optional
    });
  },

  openDevicePicker() { this.setData({ showDevicePicker: true }); },
  closeDevicePicker() { this.setData({ showDevicePicker: false }); },
  openModelPicker() { this.setData({ showModelPicker: true }); },
  closeModelPicker() { this.setData({ showModelPicker: false }); },
  noop() {},

  onPickDevice(e) {
    const id = e.currentTarget.dataset.id;
    const device = this.data.devices.find(d => d.id === id) || null;
    this.setData({ selectedDeviceId: id, selectedDevice: device, showDevicePicker: false });
  },

  onPickModel(e) {
    const id = e.currentTarget.dataset.id || '';
    const model = this.data.models.find(m => m.id === id) || null;
    this.setData({ selectedModelId: id, selectedModel: model, showModelPicker: false });
  },

  onSubmit() {
    const prompt = (this.data.prompt || '').trim();
    if (!prompt) {
      wx.showToast({ title: '请输入任务描述', icon: 'none' });
      return;
    }
    if (!this.data.selectedDeviceId) {
      wx.showToast({ title: '请选择智能体客户端', icon: 'none' });
      return;
    }
    const title = (this.data.title || '').trim() || prompt.slice(0, 30);
    const payload = {
      title: title,
      prompt: prompt,
      deviceId: this.data.selectedDeviceId
    };
    if (this.data.selectedModel && this.data.selectedModel.defaultModel) {
      payload.model = this.data.selectedModel.defaultModel;
    } else if (this.data.selectedModel && this.data.selectedModel.id) {
      payload.model = this.data.selectedModel.id;
    }

    this.setData({ submitting: true });
    api.createTask(payload).then((res) => {
      this.setData({ submitting: false });
      wx.showToast({ title: '任务已创建', icon: 'success' });
      const task = res && (res.task || res.data || res) || {};
      const taskId = task.id || task.taskId || res.id;
      setTimeout(() => {
        if (taskId) {
          wx.redirectTo({ url: '/pages/chat/chat?taskId=' + encodeURIComponent(taskId) });
        } else {
          wx.navigateBack();
        }
      }, 400);
    }).catch(() => {
      this.setData({ submitting: false });
    });
  }
});
