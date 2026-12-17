const config = require('../config');
const auth = require('./auth');

function joinUrl(path) {
  if (!path) return config.baseUrl;
  if (/^https?:\/\//i.test(path)) return path;
  const base = (config.baseUrl || '').replace(/\/+$/, '');
  const p = path.startsWith('/') ? path : '/' + path;
  return base + p;
}

function request(options) {
  const {
    url,
    method = 'GET',
    data,
    header = {},
    authRequired = true,
    silent = false
  } = options || {};

  const token = auth.getToken();
  if (authRequired && !token) {
    wx.redirectTo({ url: '/pages/login/login' });
    return Promise.reject({ statusCode: 401, message: '未登录' });
  }

  const finalHeader = Object.assign({ 'Content-Type': 'application/json' }, header);
  if (token) {
    finalHeader.Authorization = 'Bearer ' + token;
  }

  return new Promise((resolve, reject) => {
    wx.request({
      url: joinUrl(url),
      method: method.toUpperCase(),
      data: data,
      header: finalHeader,
      timeout: 15000,
      success(res) {
        const status = res.statusCode;
        const body = res.data;
        if (status >= 200 && status < 300) {
          resolve(body);
          return;
        }
        if (status === 401) {
          auth.clearSession();
          if (!silent) {
            wx.showToast({ title: '登录已失效', icon: 'none' });
          }
          setTimeout(() => {
            wx.redirectTo({ url: '/pages/login/login' });
          }, 300);
          reject({ statusCode: status, message: '未登录', data: body });
          return;
        }
        const msg = (body && (body.message || body.error || body.msg)) || ('请求失败(' + status + ')');
        if (!silent) {
          wx.showToast({ title: String(msg).slice(0, 20), icon: 'none' });
        }
        reject({ statusCode: status, message: msg, data: body });
      },
      fail(err) {
        const msg = (err && err.errMsg) || '网络错误';
        if (!silent) {
          wx.showToast({ title: '网络连接失败', icon: 'none' });
        }
        reject({ statusCode: 0, message: msg, error: err });
      }
    });
  });
}

const api = {
  // Auth
  sendSms(phone, purpose) {
    return request({ url: '/api/mobile/auth/sms/send', method: 'POST', data: { phone, purpose: purpose || 'login' }, authRequired: false });
  },
  login(data) {
    return request({ url: '/api/mobile/auth/login', method: 'POST', data, authRequired: false });
  },
  bindWechat(data, options) {
    return request(Object.assign({ url: '/api/mobile/auth/bind-wechat', method: 'POST', data, authRequired: false }, options || {}));
  },
  me() {
    return request({ url: '/api/mobile/auth/me', method: 'GET' });
  },

  // Devices
  listDevices() {
    return request({ url: '/api/mobile/devices', method: 'GET' });
  },
  updateDevice(id, data) {
    return request({ url: '/api/mobile/devices/' + id, method: 'PUT', data });
  },

  // Tasks
  listTasks(params) {
    params = params || {};
    const q = [];
    if (params.deviceId) q.push('deviceId=' + encodeURIComponent(params.deviceId));
    if (params.page) q.push('page=' + encodeURIComponent(params.page));
    if (params.size) q.push('size=' + encodeURIComponent(params.size));
    const qs = q.length ? ('?' + q.join('&')) : '';
    return request({ url: '/api/mobile/tasks' + qs, method: 'GET' });
  },
  createTask(data) {
    return request({ url: '/api/mobile/tasks', method: 'POST', data });
  },
  getTask(id) {
    return request({ url: '/api/mobile/tasks/' + id, method: 'GET' });
  },
  sendTaskMessage(id, content, attachments) {
    const payload = { content: content || '' };
    if (attachments && attachments.length) payload.attachments = attachments;
    return request({ url: '/api/mobile/tasks/' + id + '/messages', method: 'POST', data: payload });
  },
  stopTask(id) {
    return request({ url: '/api/mobile/tasks/' + id + '/stop', method: 'POST', data: {} });
  },
  approveTask(id, permissionId, allow) {
    return request({ url: '/api/mobile/tasks/' + id + '/approval', method: 'POST', data: { permissionId: permissionId, allow: !!allow } });
  },
  renameTask(id, title) {
    return request({ url: '/api/mobile/tasks/' + id + '/rename', method: 'POST', data: { title } });
  },

  // Models
  listModels() {
    return request({ url: '/api/mobile/models', method: 'GET' });
  },

  // Notifications
  getNotificationSettings() {
    return request({ url: '/api/mobile/notifications/settings', method: 'GET' });
  },
  saveNotificationSettings(data) {
    return request({ url: '/api/mobile/notifications/settings', method: 'PUT', data });
  }
};

module.exports = { request, api, joinUrl };
