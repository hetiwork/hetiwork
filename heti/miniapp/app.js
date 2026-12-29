const config = require('./config');
const auth = require('./utils/auth');
const { api } = require('./utils/api');

App({
  globalData: {
    config: config,
    user: null,
    devices: [],
    drawerOpen: false
  },

  onLaunch(options) {
    this.globalData.user = auth.getUser();
    this._launchOptions = options || {};
    // 已绑定微信且用户已阅读并同意协议：启动即静默登录（服务号模板消息跳转小程序时无需再次登录）
    if (!auth.isLoggedIn() && !auth.isLogoutMarked() && auth.hasConsent()) {
      this.silentLogin();
    }
  },

  silentLogin() {
    if (!auth.hasConsent()) return;
    if (this._silentTried) return;
    this._silentTried = true;
    wx.login({
      success: (res) => {
        if (!res || !res.code) return;
        api.bindWechat({ code: res.code }, { silent: true }).then((result) => {
          const data = (result && (result.data || result)) || {};
          if (!data.token) return;
          this.setSession(data);
          // 保留模板消息/扫码进入的目标页面
          const opt = this._launchOptions || {};
          const path = opt.path || '';
          if (path && path.indexOf('pages/login') === -1 && path.indexOf('pages/about') === -1) {
            const query = opt.query || {};
            const qs = Object.keys(query)
              .map((k) => encodeURIComponent(k) + '=' + encodeURIComponent(query[k]))
              .join('&');
            wx.reLaunch({ url: '/' + path + (qs ? '?' + qs : '') });
          }
        }).catch(() => {});
      }
    });
  },

  getUser() {
    const u = auth.getUser();
    this.globalData.user = u;
    return u;
  },

  setSession(result) {
    auth.setSession(result);
    auth.clearLogoutMark();
    this.globalData.user = result ? result.user : null;
  },

  logout() {
    auth.clearSession();
    auth.markLogout();
    this.globalData.user = null;
    this.globalData.devices = [];
  },

  isLoggedIn() {
    return auth.isLoggedIn();
  }
});
