<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from "vue";
import { useAppStore } from "../stores/app";
import AppLogo from "../components/AppLogo.vue";
import * as api from "../api";

const store = useAppStore();
const mode = ref<"code" | "password" | "reset">("code");
const form = reactive({ phone: "", code: "", password: "", newPassword: "" });
const loading = ref(false);
const errorText = ref("");
const countdown = ref(0);
const showServerConfig = ref(false);
const serverUrl = ref("");
let timer: number | undefined;

const phoneValid = computed(() => /^1[3-9]\d{9}$/.test(form.phone.trim()));
const canSubmit = computed(() => {
  if (!phoneValid.value || loading.value) return false;
  if (mode.value === "code") return /^\d{6}$/.test(form.code.trim());
  if (mode.value === "password") return form.password.length >= 6;
  return /^\d{6}$/.test(form.code.trim()) && form.newPassword.length >= 6;
});

onMounted(() => {
  serverUrl.value = store.settings?.gatewayUrl ?? "";
  const dark =
    store.settings?.theme === "dark" ||
    (store.settings?.theme !== "light" &&
      window.matchMedia("(prefers-color-scheme: dark)").matches);
  document.documentElement.dataset.theme = dark ? "dark" : "light";
});

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer);
});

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
        <button :class="{ active: mode === 'code' }" @click="mode = 'code'">验证码登录</button>
        <button :class="{ active: mode === 'password' }" @click="mode = 'password'">密码登录</button>
      </div>

      <div class="login-form">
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

        <div class="login-links">
          <a v-if="mode !== 'reset'" @click="mode = 'reset'">忘记密码？</a>
          <a v-else @click="mode = 'code'">返回验证码登录</a>
        </div>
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
