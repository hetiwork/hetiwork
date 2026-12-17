const { api } = require('../../utils/api');
const auth = require('../../utils/auth');
const { relativeTime, truncate } = require('../../utils/format');
const config = require('../../config');
const app = getApp();

function normalizeList(res) {
  if (!res) return { items: [], total: 0 };
  if (Array.isArray(res)) return { items: res, total: res.length };
  const items = res.items || res.list || res.records || res.data || [];
  const total = res.total != null ? res.total : (res.page && res.page.total != null ? res.page.total : items.length);
  return { items: Array.isArray(items) ? items : [], total: total || 0 };
}

Page({
  data: {
    drawerOpen: false,
    user: null,
    devices: [],
    selectedDeviceId: '',
    tasks: [],
    page: 1,
    size: 20,
    hasMore: true,
    loading: false,
    loadingMore: false,
    statusBarHeight: 20
  },

  onLoad() {
    try {
      const win = wx.getWindowInfo();
      this.setData({ statusBarHeight: win.statusBarHeight || 20 });
    } catch (e) {
      this.setData({ statusBarHeight: 20 });
    }
  },

  onShow() {
    const user = app.getUser();
    this.setData({ user: user });
    if (!auth.isLoggedIn()) {
      wx.redirectTo({ url: '/pages/login/login' });
      return;
    }
    this.loadDevices();
    this.refreshTasks();
    this.startListPolling();
  },

  onHide() {
    this.stopListPolling();
  },

  onUnload() {
    this.stopListPolling();
  },

  startListPolling() {
    this.stopListPolling();
    this._listTimer = setInterval(() => {
      this.refreshTasksSilent();
    }, config.listPollInterval || 8000);
  },

  stopListPolling() {
    if (this._listTimer) {
      clearInterval(this._listTimer);
      this._listTimer = null;
    }
  },

  // 静默同步服务器任务列表：仅在首页第一页且无进行中请求时刷新，避免打断分页浏览
  refreshTasksSilent() {
    if (this.data.loading || this.data.loadingMore || this.data.page !== 1) return;
    const params = { page: 1, size: this.data.size };
    if (this.data.selectedDeviceId) params.deviceId = this.data.selectedDeviceId;
    api.listTasks(params).then((res) => {
      if (this.data.page !== 1) return;
      const { items } = normalizeList(res);
      const mapped = items.map(t => this.mapTask(t));
      mapped.sort((a, b) => {
        const ta = new Date(a.updatedAt || a.createdAt || 0).getTime();
        const tb = new Date(b.updatedAt || b.createdAt || 0).getTime();
        return tb - ta;
      });
      this.setData({ tasks: mapped });
    }).catch(() => {});
  },

  onPullDownRefresh() {
    this.refreshTasks().finally(() => {
      wx.stopPullDownRefresh();
    });
  },

  onReachBottom() {
    this.loadMore();
  },

  onOpenDrawer() {
    this.setData({ drawerOpen: true, user: app.getUser() });
  },
  onCloseDrawer() {
    this.setData({ drawerOpen: false });
  },
  onDrawerNavigate(e) {
    const page = e.detail.page;
    this.setData({ drawerOpen: false });
    const map = {
      'tasks': '/pages/index/index',
      'new-task': '/pages/new-task/new-task',
      'devices': '/pages/devices/devices',
      'notify': '/pages/notify/notify',
      'account': '/pages/account/account',
      'about': '/pages/about/about'
    };
    const url = map[page];
    if (!url) return;
    if (page === 'tasks') {
      this.refreshTasks();
      return;
    }
    wx.navigateTo({ url });
  },
  onLogout() {
    this.setData({ drawerOpen: false });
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
  },

  goNewTask() {
    wx.navigateTo({ url: '/pages/new-task/new-task' });
  },

  onSelectDevice(e) {
    const id = e.currentTarget.dataset.id || '';
    if (id === this.data.selectedDeviceId) return;
    this.setData({ selectedDeviceId: id });
    this.refreshTasks();
  },

  loadDevices() {
    api.listDevices().then((res) => {
      const list = normalizeList(res).items;
      // normalize status/online
      const devices = list.map(d => ({
        id: d.deviceId || d.id || '',
        name: d.name || d.deviceName || '未命名客户端',
        status: d.status || ((d.online || d.isOnline) ? 'online' : 'offline'),
        online: d.online || d.isOnline || d.status === 'online',
        platform: d.platform || '',
        raw: d
      }));
      this.setData({ devices });
      app.globalData.devices = devices;
    }).catch(() => {
      // keep silent on home; user may not be logged in yet
    });
  },

  refreshTasks() {
    if (this.data.loading) return Promise.resolve();
    this.setData({ loading: true, page: 1, hasMore: true });
    return this.fetchTasks(1, false);
  },

  loadMore() {
    if (this.data.loading || this.data.loadingMore || !this.data.hasMore) return;
    const nextPage = this.data.page + 1;
    this.setData({ loadingMore: true });
    this.fetchTasks(nextPage, true);
  },

  fetchTasks(page, append) {
    const params = { page: page, size: this.data.size };
    if (this.data.selectedDeviceId) params.deviceId = this.data.selectedDeviceId;
    return api.listTasks(params).then((res) => {
      const { items, total } = normalizeList(res);
      const mapped = items.map(t => this.mapTask(t));
      // sort by updatedAt desc (home constraint)
      mapped.sort((a, b) => {
        const ta = new Date(a.updatedAt || a.createdAt || 0).getTime();
        const tb = new Date(b.updatedAt || b.createdAt || 0).getTime();
        return tb - ta;
      });
      const merged = append ? this.data.tasks.concat(mapped) : mapped;
      const hasMore = merged.length < total ? true : (items.length >= this.data.size);
      // if API returns no total, rely on page size
      const finalHasMore = total > 0 ? merged.length < total : items.length >= this.data.size;
      this.setData({
        tasks: merged,
        page: page,
        hasMore: finalHasMore,
        loading: false,
        loadingMore: false
      });
    }).catch(() => {
      this.setData({ loading: false, loadingMore: false });
    });
  },

  mapTask(t) {
    const updatedAt = t.updatedAt || t.updated_at || t.createdAt || t.created_at || '';
    return {
      id: t.id || t.taskId || '',
      title: t.title || t.name || '',
      prompt: t.prompt || '',
      status: t.status || 'pending',
      summary: t.summary || t.lastMessage || t.last_message || t.prompt || '',
      deviceName: t.deviceName || t.device_name || (t.device && (t.device.name || t.device.deviceName)) || '',
      model: t.model || t.modelName || '',
      updatedAt: updatedAt,
      displayTime: relativeTime(updatedAt),
      raw: t
    };
  },

  openTask(e) {
    const id = e.currentTarget.dataset.id;
    if (!id) return;
    wx.navigateTo({ url: '/pages/chat/chat?taskId=' + encodeURIComponent(id) });
  }
});
