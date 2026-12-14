const { api } = require('../../utils/api');
const auth = require('../../utils/auth');

const DEFAULTS = {
  taskCompleted: true,
  needApproval: true,
  taskFailed: true,
  deviceOffline: false,
  marketing: false
};

Page({
  data: {
    settings: Object.assign({}, DEFAULTS),
    saving: false,
    loading: false
  },

  onShow() {
    if (!auth.isLoggedIn()) {
      wx.redirectTo({ url: '/pages/login/login' });
      return;
    }
    this.loadSettings();
  },

  loadSettings() {
    this.setData({ loading: true });
    api.getNotificationSettings().then((res) => {
      const server = (res && (res.data || res)) || {};
      // merge with defaults, only keep known keys
      const merged = Object.assign({}, DEFAULTS);
      Object.keys(DEFAULTS).forEach(k => {
        if (server[k] !== undefined && server[k] !== null) {
          merged[k] = !!server[k];
        }
      });
      this.setData({ settings: merged, loading: false });
    }).catch(() => {
      this.setData({ loading: false });
    });
  },

  onToggle(e) {
    const key = e.currentTarget.dataset.key;
    if (!key) return;
    const val = !!e.detail.value;
    const settings = Object.assign({}, this.data.settings);
    settings[key] = val;
    this.setData({ settings });
  },

  onSave() {
    this.setData({ saving: true });
    api.saveNotificationSettings(this.data.settings).then(() => {
      this.setData({ saving: false });
      wx.showToast({ title: '已保存', icon: 'success' });
    }).catch(() => {
      this.setData({ saving: false });
    });
  }
});
