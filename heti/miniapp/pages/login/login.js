const { api } = require('../../utils/api');
const auth = require('../../utils/auth');
const app = getApp();

Page({
  data: {
    mode: 'code', // code | password
    smsEnabled: true,
    phone: '',
    code: '',
    password: '',
    countdown: 0,
    loading: false,
    wxLoading: false,
    devCode: '',
    agreed: false
  },

  onShow() {
    if (auth.isLoggedIn()) {
      wx.switchTab ? wx.switchTab({ url: '/pages/index/index' }) : wx.redirectTo({ url: '/pages/index/index' });
      return;
    }
    this.setData({ agreed: auth.hasConsent() });
    this.loadAuthConfig();
    // 已绑定微信且已授权同意：静默登录，无需手机号/验证码（主动退出后不自动登录）
    if (!auth.isLogoutMarked() && auth.hasConsent()) this.trySilentLogin();
  },

  loadAuthConfig() {
    api.authConfig().then((res) => {
      const cfg = (res && (res.data || res)) || {};
      const smsEnabled = cfg.smsEnabled !== false;
      const patch = { smsEnabled };
      if (!smsEnabled) patch.mode = 'password';
      this.setData(patch);
    }).catch(() => {});
  },

  trySilentLogin() {
    if (!auth.hasConsent()) return;
    if (this._wxTried) return;
    this._wxTried = true;
    wx.login({
      success: (res) => {
        if (!res || !res.code) return;
        api.bindWechat({ code: res.code }, { silent: true }).then((result) => {
          const data = (result && (result.data || result)) || {};
          if (!data.token) return;
          app.setSession(data);
          wx.showToast({ title: '微信登录成功', icon: 'success' });
          setTimeout(() => wx.reLaunch({ url: '/pages/index/index' }), 300);
        }).catch(() => {
          // 首次使用（bind_required）或未绑定：留在登录页，走手机号登录
        });
      }
    });
  },

  onUnload() {
    this.clearTimer();
  },

  onConsentChange(e) {
    const values = (e.detail && e.detail.value) || [];
    const agreed = values.indexOf('agree') >= 0;
    if (agreed) {
      auth.setConsent('login');
    } else {
      auth.clearConsent();
    }
    this.setData({ agreed });
  },

  openAgreement(e) {
    const type = (e.currentTarget.dataset.type === 'user') ? 'user' : 'privacy';
    wx.navigateTo({ url: '/pages/agreement/agreement?type=' + type });
  },

  ensureConsent() {
    if (this.data.agreed && auth.hasConsent()) return true;
    wx.showModal({
      title: '请先阅读并同意协议',
      content: '请先阅读《用户服务协议》和《隐私政策》，主动勾选同意后再进行登录或获取验证码。',
      confirmText: '查看协议',
      cancelText: '取消',
      confirmColor: '#07C160',
      success: (res) => {
        if (res.confirm) {
          wx.navigateTo({ url: '/pages/agreement/agreement?type=privacy' });
        }
      }
    });
    return false;
  },

  switchMode(e) {
    const mode = e.currentTarget.dataset.mode;
    if (mode === 'code' && !this.data.smsEnabled) return;
    if (mode) this.setData({ mode, devCode: '' });
  },

  onPhoneInput(e) { this.setData({ phone: (e.detail.value || '').replace(/\s/g, '') }); },
  onCodeInput(e) { this.setData({ code: (e.detail.value || '').replace(/\s/g, '') }); },
  onPasswordInput(e) { this.setData({ password: e.detail.value || '' }); },

  validatePhone() {
    const phone = (this.data.phone || '').trim();
    if (!/^1\d{10}$/.test(phone)) {
      wx.showToast({ title: '请输入正确手机号', icon: 'none' });
      return null;
    }
    return phone;
  },

  onSendCode() {
    if (!this.ensureConsent()) return;
    if (this.data.countdown > 0) return;
    const phone = this.validatePhone();
    if (!phone) return;
    api.sendSms(phone, 'login').then((res) => {
      wx.showToast({ title: '验证码已发送', icon: 'success' });
      const devCode = res && (res.devCode || res.code || res.data && res.data.devCode) || '';
      this.setData({ devCode: devCode });
      // in dev mode, auto-fill for convenience
      if (devCode && !this.data.code) {
        this.setData({ code: String(devCode) });
      }
      this.startCountdown(60);
    }).catch(() => {});
  },

  startCountdown(seconds) {
    this.clearTimer();
    this.setData({ countdown: seconds });
    this._timer = setInterval(() => {
      const next = this.data.countdown - 1;
      if (next <= 0) {
        this.clearTimer();
        this.setData({ countdown: 0 });
      } else {
        this.setData({ countdown: next });
      }
    }, 1000);
  },

  clearTimer() {
    if (this._timer) {
      clearInterval(this._timer);
      this._timer = null;
    }
  },

  handleLoginResult(res) {
    this.setData({ loading: false });
    const result = (res && (res.data || res)) || {};
    if (!result.token && res && res.token) {
      app.setSession(res);
    } else {
      app.setSession(result.token ? result : (res || {}));
    }
    wx.showToast({ title: '登录成功', icon: 'success' });
    setTimeout(() => {
      wx.reLaunch({ url: '/pages/index/index' });
    }, 300);
  },

  loginByPasswordOnly(phone, password) {
    api.login({ phone: phone, password: password }).then((res) => {
      this.handleLoginResult(res);
    }).catch(() => {
      this.setData({ loading: false });
    });
  },

  // 短信通道未启用：账号密码登录同时绑定小程序 OpenID
  loginByPasswordWithOpenid(phone, password) {
    wx.login({
      success: (loginRes) => {
        const wxCode = loginRes && loginRes.code;
        if (!wxCode) {
          this.loginByPasswordOnly(phone, password);
          return;
        }
        api.bindWechat({ code: wxCode, phone: phone, password: password }, { silent: true }).then((res) => {
          this.handleLoginResult(res);
        }).catch(() => {
          // 微信生态关闭或绑定失败时回退到账号密码登录，保证仍可进入小程序
          this.loginByPasswordOnly(phone, password);
        });
      },
      fail: () => {
        this.loginByPasswordOnly(phone, password);
      }
    });
  },

  onLogin() {
    if (!this.ensureConsent()) return;
    const phone = this.validatePhone();
    if (!phone) return;
    const mode = this.data.mode;
    if (mode === 'code') {
      const code = (this.data.code || '').trim();
      if (!code) {
        wx.showToast({ title: '请输入验证码', icon: 'none' });
        return;
      }
      this.setData({ loading: true });
      api.login({ phone: phone, code: code }).then((res) => {
        this.handleLoginResult(res);
      }).catch(() => {
        this.setData({ loading: false });
      });
      return;
    }
    const password = (this.data.password || '').trim();
    if (!password) {
      wx.showToast({ title: '请输入密码', icon: 'none' });
      return;
    }
    this.setData({ loading: true });
    if (!this.data.smsEnabled) {
      this.loginByPasswordWithOpenid(phone, password);
      return;
    }
    api.login({ phone: phone, password: password }).then((res) => {
      this.handleLoginResult(res);
    }).catch(() => {
      this.setData({ loading: false });
    });
  },

  onWechatLogin() {
    if (!this.ensureConsent()) return;
    const phone = (this.data.phone || '').trim();
    // 微信一键登录绑定手机号：优先用已输入的手机号+验证码；未输入则引导填写
    if (!/^1\d{10}$/.test(phone)) {
      wx.showModal({
        title: '绑定手机号',
        content: '首次微信登录需要绑定手机号。请先在上方输入手机号并获取短信验证码，然后再点击“微信一键登录/绑定手机号”。',
        showCancel: false,
        confirmColor: '#07C160'
      });
      return;
    }
    const smsCode = (this.data.code || '').trim();
    if (!smsCode) {
      wx.showModal({
        title: '需要短信验证码',
        content: '首次绑定需要短信验证码。请先点击“获取验证码”，输入后再进行微信绑定登录。',
        showCancel: false,
        confirmColor: '#07C160'
      });
      return;
    }

    this.setData({ wxLoading: true });
    wx.login({
      success: (loginRes) => {
        const wxCode = loginRes.code;
        if (!wxCode) {
          this.setData({ wxLoading: false });
          wx.showToast({ title: '微信登录失败', icon: 'none' });
          return;
        }
        // Call gateway bind-wechat. This works in mock/dev; in real env backend exchanges code.
        api.bindWechat({ code: wxCode, phone: phone, smsCode: smsCode }).then((res) => {
          this.setData({ wxLoading: false });
          const result = (res && (res.data || res)) || {};
          app.setSession(result.token ? result : (res || {}));
          wx.showToast({ title: '登录成功', icon: 'success' });
          setTimeout(() => {
            wx.reLaunch({ url: '/pages/index/index' });
          }, 300);
        }).catch((err) => {
          this.setData({ wxLoading: false });
          // If backend not supporting bind in this env, give a clear message
          const msg = (err && err.message) || '';
          if (msg) return; // api.js already toasted
        });
      },
      fail: () => {
        this.setData({ wxLoading: false });
        wx.showToast({ title: '微信登录不可用', icon: 'none' });
      }
    });
  }
});
