const config = require('../../config');

Page({
  data: {
    version: config.version || '1.0.0',
    baseUrl: config.baseUrl || ''
  },

  copyLicense() {
    const text = 'OpenCode is licensed under the MIT License. Copyright (c) OpenCode contributors. Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, subject to the conditions in the MIT License.';
    wx.setClipboardData({ data: text });
  },

  copyBaseUrl() {
    wx.setClipboardData({ data: this.data.baseUrl || '' });
  }
});
