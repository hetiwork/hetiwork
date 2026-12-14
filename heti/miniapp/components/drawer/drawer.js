const auth = require('../../utils/auth');

Component({
  properties: {
    open: {
      type: Boolean,
      value: false
    },
    user: {
      type: Object,
      value: null
    },
    active: {
      type: String,
      value: 'tasks'
    }
  },

  data: {
    maskedPhone: ''
  },

  observers: {
    'user': function(user) {
      const phone = user && (user.phone || user.mobile || '');
      this.setData({ maskedPhone: auth.maskPhone(phone) });
    }
  },

  methods: {
    onMaskTap() {
      this.triggerEvent('close');
    },
    noop() {},
    go(e) {
      const page = e.currentTarget.dataset.page;
      this.triggerEvent('navigate', { page });
    },
    onLogout() {
      this.triggerEvent('logout');
    }
  }
});
