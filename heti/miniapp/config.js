/**
 * 全局配置
 *
 * baseUrl 默认指向本机网关，方便开发者工具调试。
 * 真机调试/正式发布时，必须改为手机可访问的局域网 IP 或公网 HTTPS 地址，
 * 并在微信小程序后台「开发管理 -> 开发设置 -> 服务器域名」中配置 request 合法域名。
 * 小程序不得直连电脑 OpenCode，只能通过本网关 API。
 */
const config = {
  baseUrl: 'http://192.168.1.101:18080/',
  appName: '核体 - HeTi',
  version: '1.0.0',
  // 轮询任务消息的间隔（毫秒）
  pollInterval: 4000,
  // 首页任务列表的静默刷新间隔（毫秒）
  listPollInterval: 8000
};

module.exports = config;
