const { api } = require('../../utils/api');
const auth = require('../../utils/auth');

function normalizeList(res) {
  if (!res) return [];
  if (Array.isArray(res)) return res;
  return res.items || res.list || res.records || res.data || [];
}

Page({
  data: {
    devices: [],
    loading: false,
    showRename: false,
    renameId: '',
    renameValue: ''
  },

  onShow() {
    if (!auth.isLoggedIn()) {
      wx.redirectTo({ url: '/pages/login/login' });
      return;
    }
    this.loadDevices();
  },

  onPullDownRefresh() {
    this.loadDevices().finally(() => wx.stopPullDownRefresh());
  },

  loadDevices() {
    this.setData({ loading: true });
    return api.listDevices().then((res) => {
      const list = normalizeList(res).map(d => ({
        id: d.id || d.deviceId || '',
        name: d.name || d.deviceName || '未命名客户端',
        platform: d.platform || '',
        appVersion: d.appVersion || d.app_version || '',
        online: d.online || d.isOnline || d.status === 'online',
        status: d.status || ((d.online || d.isOnline) ? 'online' : 'offline'),
        raw: d
      }));
      this.setData({ devices: list, loading: false });
    }).catch(() => {
      this.setData({ loading: false });
    });
  },

  onRename(e) {
    const id = e.currentTarget.dataset.id;
    const name = e.currentTarget.dataset.name || '';
    this.setData({ showRename: true, renameId: id, renameValue: name });
  },

  closeRename() {
    this.setData({ showRename: false, renameId: '', renameValue: '' });
  },

  onRenameInput(e) {
    this.setData({ renameValue: e.detail.value || '' });
  },

  confirmRename() {
    const name = (this.data.renameValue || '').trim();
    if (!name) {
      wx.showToast({ title: '请输入名称', icon: 'none' });
      return;
    }
    const id = this.data.renameId;
    if (!id) return;
    api.updateDevice(id, { name }).then(() => {
      wx.showToast({ title: '已保存', icon: 'success' });
      const devices = this.data.devices.map(d => d.id === id ? Object.assign({}, d, { name }) : d);
      this.setData({ devices, showRename: false, renameId: '', renameValue: '' });
    }).catch(() => {});
  },

  noop() {}
});
