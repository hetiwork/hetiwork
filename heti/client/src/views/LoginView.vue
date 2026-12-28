<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from "vue";
import QRCode from "qrcode";
import { useAppStore } from "../stores/app";
import AppLogo from "../components/AppLogo.vue";
import * as api from "../api";

const store = useAppStore();
type LoginMode = "code" | "password" | "reset" | "wechat";
const mode = ref<LoginMode>("code");
const form = reactive({ phone: "", code: "", password: "", newPassword: "" });
const loading = ref(false);
const errorText = ref("");
const countdown = ref(0);
const showServerConfig = ref(false);
const serverUrl = ref("");
let timer: number | undefined;

const smsEnabled = ref(true);
const wechatChecking = ref(true);
const wechatEnabled = ref(false);
const qrStateId = ref("");
const qrImage = ref("");
const qrStatus = ref<"idle" | "loading" | "pending" | "need_bind" | "expired" | "error">("idle");
const qrError = ref("");
const bindTicket = ref("");
const bindForm = reactive({ phone: "", code: "" });
const bindCountdown = ref(0);
const bindLoading = ref(false);
let pollTimer: number | undefined;
let bindTimer: number | undefined;
let pollBusy = false;

const phoneValid = computed(() => /^1[3-9]\d{9}$/.test(form.phone.trim()));
const canSubmit = computed(() => {
  if (mode.value === "wechat") return false;
  if (!phoneValid.value || loading.value) return false;
  if (mode.value === "code") return /^\d{6}$/.test(form.code.trim());
  if (mode.value === "password") return form.password.length >= 6;
  return /^\d{6}$/.test(form.code.trim()) && form.newPassword.length >= 6;
});
const bindPhoneValid = computed(() => /^1[3-9]\d{9}$/.test(bindForm.phone.trim()));
const canBind = computed(
  () =>
    !bindLoading.value &&
    bindPhoneValid.value &&
    /^\d{6}$/.test(bindForm.code.trim()) &&
    bindTicket.value.length > 0
);

onMounted(() => {
  serverUrl.value = store.settings?.gatewayUrl ?? "";
  const dark =
    store.settings?.theme === "dark" ||
    (store.settings?.theme !== "light" &&
      window.matchMedia("(prefers-color-scheme: dark)").matches);
  document.documentElement.dataset.theme = dark ? "dark" : "light";
  void loadAuthConfig();
});

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer);
  if (bindTimer) window.clearInterval(bindTimer);
  stopWechatPolling();
});

async function loadAuthConfig() {
  wechatChecking.value = true;
  qrError.value = "";
  try {
    const config = await api.getAuthConfig();
    smsEnabled.value = config.smsEnabled !== false;
    wechatEnabled.value = !!config.wechatQrEnabled;
  } catch {
    smsEnabled.value = true;
    wechatEnabled.value = false;
  } finally {
    wechatChecking.value = false;
    if (!smsEnabled.value && (mode.value === "code" || mode.value === "reset")) {
      mode.value = "password";
      errorText.value = "";
    }
    if (!wechatEnabled.value && mode.value === "wechat") {
      stopWechatPolling();
      mode.value = smsEnabled.value ? "code" : "password";
    } else if (wechatEnabled.value && mode.value === "wechat" && qrStatus.value === "idle") {
      void startWechatQr();
    }
  }
}

function stopWechatPolling() {
  if (pollTimer) {
    window.clearInterval(pollTimer);
    pollTimer = undefined;
  }
}

function selectMode(next: LoginMode) {
  if (mode.value === "wechat" && next !== "wechat") {
    stopWechatPolling();
  }
  mode.value = next;
  errorText.value = "";
  if (next === "wechat") {
    if (wechatEnabled.value) void startWechatQr();
  }
}

async function startWechatQr() {
  stopWechatPolling();
  qrStatus.value = "loading";
  qrError.value = "";
  qrImage.value = "";
  qrStateId.value = "";
  bindTicket.value = "";
  bindForm.phone = "";
  bindForm.code = "";
  try {
    const started = await api.wechatQrStart();
    qrStateId.value = started.state;
    qrImage.value = await QRCode.toDataURL(started.qrUrl, {
      width: 220,
      margin: 1,
      color: { dark: "#191919", light: "#FFFFFF" },
    });
    qrStatus.value = "pending";
    pollTimer = window.setInterval(() => {
      void pollWechatQr();
    }, 2000);
  } catch (e) {
    qrStatus.value = "error";
    qrError.value = String(e);
  }
}

async function pollWechatQr() {
  if (!qrStateId.value || pollBusy) return;
  pollBusy = true;
  try {
    const result = await api.wechatQrPoll(qrStateId.value);
    if (result.status === "pending") return;
    if (result.status === "need_bind") {
      bindTicket.value = result.bindTicket || "";
      qrStatus.value = "need_bind";
      stopWechatPolling();
      return;
    }
    if (result.status === "authorized") {
      stopWechatPolling();
      if (result.session) {
        await store.loginWithSession(result.session);
      } else {
        qrStatus.value = "error";
        qrError.value = "登录状态异常，请刷新二维码";
      }
      return;
    }
    stopWechatPolling();
    qrStatus.value = result.status === "expired" ? "expired" : "error";
    if (result.status !== "expired") qrError.value = "未知的登录状态，请刷新二维码";
  } catch (e) {
    stopWechatPolling();
    qrStatus.value = "error";
    qrError.value = String(e);
  } finally {
    pollBusy = false;
  }
}

async function sendBindCode() {
  if (!bindPhoneValid.value || bindCountdown.value > 0) return;
  qrError.value = "";
  try {
    const result = await api.sendSmsCode(bindForm.phone.trim(), "bind");
    if (result.devCode) bindForm.code = result.devCode;
    bindCountdown.value = result.cooldownSeconds || 60;
    bindTimer = window.setInterval(() => {
      bindCountdown.value -= 1;
      if (bindCountdown.value <= 0 && bindTimer) {
        window.clearInterval(bindTimer);
        bindTimer = undefined;
      }
    }, 1000);
    store.showToast(result.message);
  } catch (e) {
    qrError.value = String(e);
  }
}

async function submitBind() {
  if (!canBind.value) return;
  bindLoading.value = true;
  qrError.value = "";
  try {
    const session = await api.wechatQrBind(
      qrStateId.value,
      bindTicket.value,
      bindForm.phone.trim(),
      bindForm.code.trim()
    );
    await store.loginWithSession(session);
  } catch (e) {
    qrError.value = String(e);
  } finally {
    bindLoading.value = false;
  }
}

async function sendCode() {
  if (!phoneValid.value || countdown.value > 0) return;
  errorText.value = "";
  try {
    const result = await api.sendSmsCode(form.phone.trim(), "login");
    if (result.devCode) form.code = result.devCode;
    countdown.value = result.cooldownSeconds || 60;
    timer = window.setInterval(() => {
      countdown.value -= 1;
      if (countdown.value <= 0 && timer) {
        window.clearInterval(timer);
        timer = undefined;
      }
    }, 1000);
    store.showToast(result.message);
  } catch (e) {
    errorText.value = String(e);
  }
}

async function submit() {
  if (!canSubmit.value) return;
  loading.value = true;
  errorText.value = "";
  try {
    if (mode.value === "code") {
      await store.loginWithCode(form.phone.trim(), form.code.trim());
    } else if (mode.value === "password") {
      await store.loginWithPassword(form.phone.trim(), form.password);
    } else {
      await api.resetPassword(form.phone.trim(), form.code.trim(), form.newPassword);
      store.showToast("密码已重置，请使用新密码登录");
      mode.value = "password";
      form.password = "";
    }
  } catch (e) {
    errorText.value = String(e);
  } finally {
    loading.value = false;
  }
}

async function saveServer() {
  await store.setGatewayUrl(serverUrl.value.trim());
  showServerConfig.value = false;
  store.showToast("服务器地址已保存");
}
</script>

<template>
  <div class="login-wrap">
    <div class="login-card">
      <AppLogo :size="72" />
      <div class="login-title">核体 - HeTi</div>
      <div class="login-sub">企业级智能体工作台</div>

      <div class="login-tabs">
        <button v-if="smsEnabled" :class="{ active: mode === 'code' }" @click="selectMode('code')">验证码登录</button>
        <button :class="{ active: mode === 'password' }" @click="selectMode('password')">密码登录</button>
        <button v-if="wechatEnabled" :class="{ active: mode === 'wechat' }" @click="selectMode('wechat')">微信扫码</button>
      </div>

      <div v-if="mode !== 'wechat'" class="login-form">
        <input v-model="form.phone" placeholder="手机号" maxlength="11" inputmode="numeric" />
        <div v-if="mode === 'code' || mode === 'reset'" class="code-row">
          <input v-model="form.code" placeholder="短信验证码" maxlength="6" inputmode="numeric" />
          <button class="btn btn-plain code-btn" :disabled="!phoneValid || countdown > 0" @click="sendCode">
            {{ countdown > 0 ? `${countdown}s` : "获取验证码" }}
          </button>
        </div>
        <input v-if="mode === 'password'" v-model="form.password" type="password" placeholder="密码" @keyup.enter="submit" />
        <template v-if="mode === 'reset'">
          <input v-model="form.newPassword" type="password" placeholder="新密码（至少 6 位）" />
        </template>

        <div v-if="errorText" class="login-error">{{ errorText }}</div>

        <button class="btn btn-primary login-btn" :disabled="!canSubmit" @click="submit">
          <template v-if="loading">请稍候…</template>
          <template v-else-if="mode === 'reset'">重置密码</template>
          <template v-else>登 录</template>
        </button>

        <div v-if="smsEnabled" class="login-links">
          <a v-if="mode !== 'reset'" @click="selectMode('reset')">忘记密码？</a>
          <a v-else @click="selectMode('code')">返回验证码登录</a>
        </div>
        <div v-else class="login-links">
          <span>忘记密码请联系管理员重置</span>
        </div>
      </div>

      <div v-else class="wechat-panel">
        <div v-if="wechatChecking" class="qr-state">
          <div class="qr-state-icon">…</div>
          <div class="qr-state-title">正在检查微信登录配置</div>
        </div>

        <div v-else-if="!wechatEnabled" class="qr-state">
          <div class="qr-state-icon">!</div>
          <div class="qr-state-title">微信扫码登录未启用</div>
          <div class="qr-state-desc">请管理员在后台「系统设置 → 微信生态配置」中填写微信开放平台网站应用 AppID / Secret，并启用扫码登录。</div>
          <button class="btn btn-plain" @click="loadAuthConfig">重新检测</button>
        </div>

        <template v-else-if="qrStatus === 'need_bind'">
          <div class="bind-title">首次微信登录</div>
          <div class="bind-sub">请绑定手机号，账号将与微信小程序、服务号自动打通</div>
          <div class="login-form bind-form">
            <input v-model="bindForm.phone" placeholder="手机号" maxlength="11" inputmode="numeric" />
            <div class="code-row">
              <input v-model="bindForm.code" placeholder="短信验证码" maxlength="6" inputmode="numeric" />
              <button
                class="btn btn-plain code-btn"
                :disabled="!bindPhoneValid || bindCountdown > 0"
                @click="sendBindCode"
              >
                {{ bindCountdown > 0 ? `${bindCountdown}s` : "获取验证码" }}
              </button>
            </div>
            <div v-if="qrError" class="login-error">{{ qrError }}</div>
            <button class="btn btn-primary login-btn" :disabled="!canBind" @click="submitBind">
              <template v-if="bindLoading">绑定中…</template>
              <template v-else>绑定并登录</template>
            </button>
            <div class="login-links"><a @click="startWechatQr">重新扫码</a></div>
          </div>
        </template>

        <template v-else>
          <div class="qr-box" :class="{ 'qr-box-muted': qrStatus === 'expired' || qrStatus === 'error' }">
            <img
              v-if="qrImage && qrStatus !== 'expired' && qrStatus !== 'error'"
              :src="qrImage"
              alt="微信扫码登录二维码"
            />
            <div v-else class="qr-placeholder">
              <template v-if="qrStatus === 'loading'">正在生成二维码…</template>
              <template v-else-if="qrStatus === 'expired'">二维码已过期</template>
              <template v-else>二维码暂不可用</template>
            </div>
          </div>
          <div class="qr-tip">{{ qrStatus === "expired" ? "请刷新二维码后重新扫码" : "请使用微信扫一扫登录" }}</div>
          <div class="qr-sub">扫码后请在微信中确认；首次登录需绑定手机号</div>
          <div v-if="qrError" class="qr-error">{{ qrError }}</div>
          <button class="btn btn-plain" @click="startWechatQr">刷新二维码</button>
        </template>
      </div>
    </div>

    <button class="server-btn" title="服务器地址" @click="showServerConfig = true">⚙</button>

    <div v-if="showServerConfig" class="heti-dialog-mask" @click.self="showServerConfig = false">
      <div class="heti-dialog">
        <div class="heti-dialog-title">服务器地址</div>
        <div class="heti-dialog-body">
          <input v-model="serverUrl" placeholder="http://127.0.0.1:8080" style="width: 100%" />
        </div>
        <div class="heti-dialog-footer">
          <button class="btn btn-plain" @click="showServerConfig = false">取消</button>
          <button class="btn btn-primary" @click="saveServer">保存</button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.login-wrap {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  position: relative;
}
.login-card {
  width: 360px;
  background: var(--card);
  border-radius: 16px;
  padding: 40px 36px 28px;
  display: flex;
  flex-direction: column;
  align-items: center;
  box-shadow: 0 8px 30px rgba(0, 0, 0, 0.08);
}
.login-title {
  font-size: 22px;
  font-weight: 600;
  margin-top: 12px;
  letter-spacing: 0.5px;
}
.login-sub {
  color: var(--text-sub);
  font-size: 13px;
  margin: 4px 0 22px;
}
.login-tabs {
  display: flex;
  gap: 4px;
  background: var(--hover);
  border-radius: 8px;
  padding: 3px;
  width: 100%;
  margin-bottom: 18px;
}
.login-tabs button {
  flex: 1;
  padding: 7px 0;
  border-radius: 6px;
  font-size: 13px;
  color: var(--text-sub);
}
.login-tabs button.active {
  background: var(--card);
  color: var(--text);
  font-weight: 500;
}
.login-form {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.code-row {
  display: flex;
  gap: 8px;
}
.code-row input {
  flex: 1;
}
.code-btn {
  white-space: nowrap;
  padding: 8px 12px;
  font-size: 13px;
}
.login-error {
  color: var(--danger);
  font-size: 12px;
}
.login-btn {
  width: 100%;
  padding: 10px 0;
  font-size: 15px;
  margin-top: 4px;
}
.login-links {
  display: flex;
  justify-content: center;
  font-size: 13px;
  color: var(--text-sub);
}
.login-links a {
  cursor: pointer;
  color: var(--brand);
}
.wechat-panel {
  width: 100%;
  min-height: 300px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
}
.qr-state {
  width: 100%;
  padding: 10px 4px 4px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  text-align: center;
}
.qr-state-icon {
  width: 46px;
  height: 46px;
  border-radius: 50%;
  background: var(--brand-soft);
  color: var(--brand);
  display: grid;
  place-items: center;
  font-size: 20px;
  font-weight: 700;
}
.qr-state-title {
  font-size: 15px;
  font-weight: 600;
}
.qr-state-desc {
  font-size: 12.5px;
  color: var(--text-sub);
  line-height: 1.65;
}
.qr-box {
  width: 210px;
  height: 210px;
  padding: 10px;
  background: #fff;
  border: 1px solid var(--border);
  border-radius: 12px;
  display: grid;
  place-items: center;
}
.qr-box img {
  width: 100%;
  height: 100%;
  display: block;
}
.qr-box-muted {
  opacity: 0.65;
}
.qr-placeholder {
  color: var(--text-sub);
  font-size: 13px;
  text-align: center;
  padding: 0 12px;
}
.qr-tip {
  font-size: 14px;
  font-weight: 600;
  margin-top: 2px;
}
.qr-sub {
  font-size: 12px;
  color: var(--text-sub);
  text-align: center;
}
.qr-error {
  font-size: 12px;
  color: var(--danger);
  line-height: 1.5;
  text-align: center;
}
.bind-title {
  font-size: 16px;
  font-weight: 600;
}
.bind-sub {
  font-size: 12.5px;
  color: var(--text-sub);
  text-align: center;
  margin-bottom: 2px;
}
.bind-form {
  width: 100%;
}
.server-btn {
  position: absolute;
  top: 18px;
  right: 20px;
  width: 34px;
  height: 34px;
  border-radius: 8px;
  color: var(--text-sub);
  font-size: 16px;
}
.server-btn:hover {
  background: var(--hover);
}
</style>
