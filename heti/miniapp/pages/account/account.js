const auth = require('../../utils/auth');
const { api } = require('../../utils/api');
const config = require('../../config');
const app = getApp();

Page({
  data: {
    user: null,
    maskedPhone: '',
    wechatBound: false,
    wechatEnabled: true
  },

  onShow() {
    if (!auth.isLoggedIn()) {
      wx.redirectTo({ url: '/pages/login/login' });
      return;
    }
    this.refreshUser();
    api.authConfig().then((res) => {
      const cfg = (res && (res.data || res)) || {};
      this.setData({ wechatEnabled: cfg.wechatEnabled !== false });
    }).catch(() => {});
  },

  refreshUser() {
    const local = app.getUser() || auth.getUser();
    this.setData({
      user: local || {},
      maskedPhone: auth.maskPhone(local && (local.phone || local.mobile))
    });
    // try to refresh from server
    api.me().then((res) => {
      const u = (res && (res.user || res.data && res.data.user)) || (res && res.id ? res : null);
      if (u) {
        const current = auth.getUser() || {};
        const merged = Object.assign({}, current, u);
        auth.setUser(merged);
        app.globalData.user = merged;
        this.setData({
          user: merged,
          maskedPhone: auth.maskPhone(merged.phone || merged.mobile),
          wechatBound: !!merged.wechatBound
        });
      } else if (res && (res.phone || res.nickname || res.id)) {
        const current = auth.getUser() || {};
        const merged = Object.assign({}, current, res);
        auth.setUser(merged);
        app.globalData.user = merged;
        this.setData({
          user: merged,
          maskedPhone: auth.maskPhone(merged.phone || merged.mobile),
          wechatBound: !!merged.wechatBound
        });
      }
    }).catch(() => {});
  },

  onWechatBind() {
    if (!this.data.wechatEnabled) {
      wx.showToast({ title: '微信生态当前已关闭', icon: 'none' });
      return;
    }
    if (this.data.wechatBound) {
      wx.showModal({
        title: '微信通知已绑定',
        content: '任务完成、执行失败或需要审批时，会通过「核体 - HeTi」服务号推送通知；点击通知可直接进入对应任务。',
        showCancel: false,
        confirmColor: '#07C160'
      });
      return;
    }
    const bindUrl = (config.baseUrl || '').replace(/\/+$/, '') + '/wechat/oauth';
    wx.showModal({
      title: '绑定微信通知',
      content: '关注「核体 - HeTi」服务号，点击菜单「绑定账号」，或在微信中打开绑定链接完成手机号绑定。',
      confirmText: '复制链接',
      confirmColor: '#07C160',
      success: (res) => {
        if (!res.confirm) return;
        wx.setClipboardData({
          data: bindUrl,
          success: () => wx.showToast({ title: '链接已复制', icon: 'success' })
        });
      }
    });
  },

  onResetPassword() {
    wx.showModal({
      title: '重置密码',
      content: '当前版本请在登录页使用“验证码登录”后，通过后续版本的密码设置功能完成修改；如需帮助请联系管理员。',
      showCancel: false,
      confirmColor: '#07C160'
    });
  },

  onRebindPhone() {
    wx.showModal({
      title: '更换手机号',
      content: '为保障账号安全，更换手机号需进行双重验证。该功能可在后续版本或管理端协助下完成。',
      showCancel: false,
      confirmColor: '#07C160'
    });
  },

  onLogout() {
    wx.showModal({
      title: '退出登录',
      content: '确定要退出当前账号吗？',
      confirmColor: '#07C160',
      success: (res) => {
        if (res.confirm) {
          app.logout();
          wx.reLaunch({ url: '/pages/login/login' });
        }
      }
    });
  }
});
