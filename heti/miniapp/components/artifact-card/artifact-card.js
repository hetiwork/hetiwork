Component({
  properties: {
    artifact: {
      type: Object,
      value: {}
    }
  },
  data: {
    isText: false,
    kindLabel: '交付物',
    showPreview: false
  },
  observers: {
    'artifact': function(artifact) {
      const a = artifact || {};
      const type = (a.type || a.kind || '').toLowerCase();
      const mime = (a.mimeType || a.mime || '').toLowerCase();
      const name = (a.name || a.fileName || a.title || '').toLowerCase();
      const textExt = ['.txt', '.md', '.markdown', '.json', '.yaml', '.yml', '.csv', '.log', '.xml', '.html', '.js', '.ts', '.py', '.java', '.kt'];
      const isText = type === 'text' || type === 'markdown' || type === 'md' || mime.indexOf('text') === 0 || mime.indexOf('json') >= 0 || textExt.some(ext => name.endsWith(ext));
      let kindLabel = '文件';
      if (isText) kindLabel = '文本';
      else if (type === 'image' || mime.indexOf('image') === 0) kindLabel = '图片';
      else if (type === 'link' || type === 'url') kindLabel = '链接';
      this.setData({ isText, kindLabel });
    }
  },
  methods: {
    onPreview() {
      const a = this.data.artifact || {};
      if (this.data.isText) {
        const content = a.content || a.text || a.preview || '';
        if (content) {
          this.setData({ showPreview: !this.data.showPreview });
          return;
        }
      }
      wx.showModal({
        title: '请在电脑端查看',
        content: '该交付物类型暂不支持在小程序内预览，请到电脑端智能体客户端查看完整内容。',
        showCancel: false,
        confirmText: '知道了',
        confirmColor: '#07C160'
      });
    },
    copyContent() {
      const a = this.data.artifact || {};
      const content = a.content || a.text || a.preview || a.url || '';
      if (!content) {
        wx.showToast({ title: '无可复制内容', icon: 'none' });
        return;
      }
      wx.setClipboardData({ data: String(content) });
    }
  }
});
