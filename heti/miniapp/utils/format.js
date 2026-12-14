function pad(n) {
  return n < 10 ? '0' + n : '' + n;
}

function formatTime(iso) {
  if (!iso) return '';
  const d = new Date(iso);
  if (isNaN(d.getTime())) return String(iso);
  const now = new Date();
  const sameDay = d.getFullYear() === now.getFullYear() && d.getMonth() === now.getMonth() && d.getDate() === now.getDate();
  const hhmm = pad(d.getHours()) + ':' + pad(d.getMinutes());
  if (sameDay) return hhmm;
  const yesterday = new Date(now.getTime() - 86400000);
  const isYesterday = d.getFullYear() === yesterday.getFullYear() && d.getMonth() === yesterday.getMonth() && d.getDate() === yesterday.getDate();
  if (isYesterday) return '昨天 ' + hhmm;
  if (d.getFullYear() === now.getFullYear()) {
    return (d.getMonth() + 1) + '-' + d.getDate() + ' ' + hhmm;
  }
  return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()) + ' ' + hhmm;
}

function relativeTime(iso) {
  if (!iso) return '';
  const d = new Date(iso);
  if (isNaN(d.getTime())) return String(iso);
  const diff = Date.now() - d.getTime();
  if (diff < 0) return formatTime(iso);
  const sec = Math.floor(diff / 1000);
  if (sec < 60) return '刚刚';
  const min = Math.floor(sec / 60);
  if (min < 60) return min + '分钟前';
  const hr = Math.floor(min / 60);
  if (hr < 24) return hr + '小时前';
  const day = Math.floor(hr / 24);
  if (day < 7) return day + '天前';
  return formatTime(iso);
}

function statusLabel(status) {
  const map = {
    pending: '待处理',
    running: '运行中',
    waiting: '等待确认',
    completed: '已完成',
    failed: '失败',
    cancelled: '已取消'
  };
  return map[status] || status || '未知';
}

function statusColor(status) {
  const map = {
    pending: '#576B95',
    running: '#07C160',
    waiting: '#FF9F0A',
    completed: '#8E8E93',
    failed: '#FA5151',
    cancelled: '#B2B2B2'
  };
  return map[status] || '#8E8E93';
}

function truncate(str, len) {
  if (!str) return '';
  if (str.length <= len) return str;
  return str.slice(0, len) + '...';
}

function fileSize(bytes) {
  if (bytes === undefined || bytes === null || bytes === '') return '';
  const n = Number(bytes);
  if (isNaN(n)) return '';
  if (n < 1024) return n + ' B';
  if (n < 1024 * 1024) return (n / 1024).toFixed(1) + ' KB';
  return (n / 1024 / 1024).toFixed(1) + ' MB';
}

module.exports = {
  formatTime,
  relativeTime,
  statusLabel,
  statusColor,
  truncate,
  fileSize
};
