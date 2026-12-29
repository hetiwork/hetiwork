const TOKEN_KEY = 'heti_token';
const REFRESH_KEY = 'heti_refresh_token';
const USER_KEY = 'heti_user';
const LOGOUT_KEY = 'heti_logout_marked';
const CONSENT_KEY = 'heti_consent';
const CONSENT_VERSION = '1.0.0';

function getToken() {
  return wx.getStorageSync(TOKEN_KEY) || '';
}

function setToken(token) {
  wx.setStorageSync(TOKEN_KEY, token || '');
}

function getRefreshToken() {
  return wx.getStorageSync(REFRESH_KEY) || '';
}

function setRefreshToken(token) {
  wx.setStorageSync(REFRESH_KEY, token || '');
}

function getUser() {
  return wx.getStorageSync(USER_KEY) || null;
}

function setUser(user) {
  if (user) {
    wx.setStorageSync(USER_KEY, user);
  } else {
    wx.removeStorageSync(USER_KEY);
  }
}

function setSession(result) {
  if (!result) return;
  if (result.token) setToken(result.token);
  if (result.refreshToken) setRefreshToken(result.refreshToken);
  if (result.user) setUser(result.user);
}

function clearSession() {
  wx.removeStorageSync(TOKEN_KEY);
  wx.removeStorageSync(REFRESH_KEY);
  wx.removeStorageSync(USER_KEY);
}

// 用户主动退出后，本次不再自动静默登录（再次手动登录或重新绑定后解除）
function markLogout() {
  wx.setStorageSync(LOGOUT_KEY, 1);
}

function clearLogoutMark() {
  wx.removeStorageSync(LOGOUT_KEY);
}

function isLogoutMarked() {
  return !!wx.getStorageSync(LOGOUT_KEY);
}

// 用户主动阅读并勾选《用户服务协议》《隐私政策》后记录的授权同意
function getConsent() {
  try {
    const value = wx.getStorageSync(CONSENT_KEY);
    return value && typeof value === 'object' ? value : null;
  } catch (e) {
    return null;
  }
}

function hasConsent() {
  const consent = getConsent();
  return !!(consent && consent.agreed === true && consent.version === CONSENT_VERSION);
}

function setConsent(type) {
  wx.setStorageSync(CONSENT_KEY, {
    agreed: true,
    version: CONSENT_VERSION,
    agreedAt: Date.now(),
    scene: type || 'login'
  });
}

function clearConsent() {
  wx.removeStorageSync(CONSENT_KEY);
}

function isLoggedIn() {
  return !!getToken();
}

function requireLogin() {
  if (!isLoggedIn()) {
    wx.redirectTo({ url: '/pages/login/login' });
    return false;
  }
  return true;
}

function maskPhone(phone) {
  if (!phone || phone.length < 7) return phone || '';
  return phone.slice(0, 3) + '****' + phone.slice(-4);
}

module.exports = {
  getToken,
  setToken,
  getRefreshToken,
  setRefreshToken,
  getUser,
  setUser,
  setSession,
  clearSession,
  markLogout,
  clearLogoutMark,
  isLogoutMarked,
  getConsent,
  hasConsent,
  setConsent,
  clearConsent,
  isLoggedIn,
  requireLogin,
  maskPhone
};
