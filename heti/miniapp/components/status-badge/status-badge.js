Component({
  properties: {
    status: {
      type: String,
      value: ''
    },
    text: {
      type: String,
      value: ''
    }
  },
  data: {
    label: '',
    color: '#8E8E93',
    bg: 'rgba(142,142,147,0.12)'
  },
  observers: {
    'status, text': function(status, text) {
      const map = {
        pending: { label: '待处理', color: '#576B95', bg: 'rgba(87,107,149,0.12)' },
        running: { label: '运行中', color: '#07C160', bg: 'rgba(7,193,96,0.12)' },
        waiting: { label: '等待确认', color: '#FF9F0A', bg: 'rgba(255,159,10,0.12)' },
        completed: { label: '已完成', color: '#8E8E93', bg: 'rgba(142,142,147,0.12)' },
        failed: { label: '失败', color: '#FA5151', bg: 'rgba(250,81,81,0.10)' },
        cancelled: { label: '已取消', color: '#B2B2B2', bg: 'rgba(178,178,178,0.12)' },
        online: { label: '在线', color: '#07C160', bg: 'rgba(7,193,96,0.12)' },
        offline: { label: '离线', color: '#B2B2B2', bg: 'rgba(178,178,178,0.12)' }
      };
      const cfg = map[status] || { label: status || '未知', color: '#8E8E93', bg: 'rgba(142,142,147,0.12)' };
      this.setData({
        label: text || cfg.label,
        color: cfg.color,
        bg: cfg.bg
      });
    }
  }
});
