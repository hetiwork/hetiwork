const config = require('./config');
const auth = require('./utils/auth');

App({
  globalData: {
    config: config,
    user: null,
    devices: [],
    drawerOpen: false
  },

  onLaunch() {
    this.globalData.user = auth.getUser();
  },

  getUser() {
    const u = auth.getUser();
    this.globalData.user = u;
    return u;
  },

  setSession(result) {
    auth.setSession(result);
    this.globalData.user = result ? result.user : null;
  },

  logout() {
    auth.clearSession();
    this.globalData.user = null;
    this.globalData.devices = [];
  },

  isLoggedIn() {
    return auth.isLoggedIn();
  }
});
