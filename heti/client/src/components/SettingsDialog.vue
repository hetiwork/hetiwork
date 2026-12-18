<script setup lang="ts">
import { computed, ref } from "vue";
import { useAppStore } from "../stores/app";
import * as api from "../api";
import type { CapabilitiesStatus } from "../types";

const emit = defineEmits<{ (e: "close"): void }>();
const store = useAppStore();

type Tab = "general" | "models" | "databases" | "apis" | "capabilities";
const tab = ref<Tab>("general");
const busy = ref(false);
const testResults = ref<Record<string, string>>({});

const theme = ref(store.settings?.theme ?? "system");
const gatewayUrl = ref(store.settings?.gatewayUrl ?? "");
const screenshotShortcut = ref(store.settings?.screenshotShortcut ?? "CommandOrControl+Shift+A");
const defaultPresetId = ref(store.settings?.defaultPresetId ?? "");
const capabilities = ref<CapabilitiesStatus | null>(null);

const tabs: Array<{ id: Tab; label: string }> = [
  { id: "general", label: "通用" },
  { id: "models", label: "模型" },
  { id: "databases", label: "数据库" },
  { id: "apis", label: "API" },
  { id: "capabilities", label: "能力服务" },
];

const dbCount = computed(() => store.settings?.dbConnections.length ?? 0);
const apiCount = computed(() => store.settings?.apiConnectors.length ?? 0);

async function applyTheme(value: string) {
  theme.value = value;
  await store.setTheme(value);
}

async function saveGateway() {
  busy.value = true;
  try {
    await store.setGatewayUrl(gatewayUrl.value.trim());
    store.showToast("网关地址已保存，重新登录后生效");
  } finally {
    busy.value = false;
  }
}

async function saveScreenshotShortcut() {
  busy.value = true;
  try {
    await store.setScreenshotShortcut(screenshotShortcut.value.trim());
    store.showToast(screenshotShortcut.value.trim() ? "截图快捷键已保存" : "已禁用截图快捷键");
  } catch (e) {
    store.showToast(`保存失败：${String(e)}`);
  } finally {
    busy.value = false;
  }
}

async function testPreset(presetId: string) {
  busy.value = true;
  try {
    testResults.value[presetId] = await api.testModelPreset(presetId);
  } catch (e) {
    testResults.value[presetId] = `失败：${String(e)}`;
  } finally {
    busy.value = false;
  }
}

async function testDb(connectionId: string) {
  busy.value = true;
  try {
    testResults.value[connectionId] = await api.testDbConnection(connectionId);
  } catch (e) {
    testResults.value[connectionId] = `失败：${String(e)}`;
  } finally {
    busy.value = false;
  }
}

async function testApi(connectorId: string, endpointId: string) {
  busy.value = true;
  try {
    testResults.value[`${connectorId}/${endpointId}`] = await api.testApiConnector(
      connectorId,
      endpointId
    );
  } catch (e) {
    testResults.value[`${connectorId}/${endpointId}`] = `失败：${String(e)}`;
  } finally {
    busy.value = false;
  }
}

async function loadCapabilities() {
  if (tab.value === "capabilities" && !capabilities.value) {
    try {
      capabilities.value = await api.getCapabilitiesStatus();
    } catch (e) {
      store.showToast(`能力服务未启动：${String(e)}`);
    }
  }
}

async function setDefaultPreset(presetId: string) {
  defaultPresetId.value = presetId;
  await api.setDefaultPreset(presetId);
  if (store.settings) store.settings.defaultPresetId = presetId;
}
</script>

<template>
  <div class="heti-dialog-mask" @click.self="emit('close')">
    <div class="heti-dialog settings-dialog">
      <div class="heti-dialog-title">系统设置</div>
      <div class="settings-tabs">
        <button
          v-for="t in tabs"
          :key="t.id"
          :class="{ active: tab === t.id }"
          @click="tab = t.id; loadCapabilities()"
        >
          {{ t.label }}
        </button>
      </div>

      <div class="heti-dialog-body">
        <!-- 通用 -->
        <div v-if="tab === 'general'" class="form">
          <div class="form-row">
            <label>外观</label>
            <div class="segment">
              <button :class="{ on: theme === 'system' }" @click="applyTheme('system')">跟随系统</button>
              <button :class="{ on: theme === 'light' }" @click="applyTheme('light')">浅色</button>
              <button :class="{ on: theme === 'dark' }" @click="applyTheme('dark')">深色</button>
            </div>
          </div>
          <div class="form-row">
            <label>网关地址</label>
            <div class="row-inline">
              <input v-model="gatewayUrl" placeholder="https://gateway.example.com" />
              <button class="btn btn-plain" :disabled="busy" @click="saveGateway">保存</button>
            </div>
          </div>
          <div class="form-row">
            <label>截图快捷键</label>
            <div class="row-inline">
              <input v-model="screenshotShortcut" placeholder="CommandOrControl+Shift+A" />
              <button class="btn btn-plain" :disabled="busy" @click="saveScreenshotShortcut">保存</button>
            </div>
          </div>
          <div class="field-hint">用于全局截图并作为附件；留空表示禁用。示例：CommandOrControl+Shift+A（macOS 为 ⌘⇧A）。</div>
          <div class="form-row">
            <label>设备 ID</label>
            <code class="device-id">{{ store.settings?.deviceId }}</code>
          </div>
        </div>

        <!-- 模型 -->
        <div v-else-if="tab === 'models'" class="form">
          <div v-if="!store.settings?.modelPresets.length" class="empty-hint">
            暂无模型预设，请先在服务端（网关集成管理）配置模型连接
          </div>
          <div v-for="p in store.settings?.modelPresets ?? []" :key="p.id" class="preset-card">
            <div class="preset-head">
              <div class="preset-name">
                {{ p.displayName }}
                <span v-if="!p.enabled" class="preset-off">已停用</span>
                <span v-if="p.id === defaultPresetId" class="preset-default">默认</span>
              </div>
              <div class="preset-actions">
                <button v-if="p.id !== defaultPresetId" class="mini-btn" @click="setDefaultPreset(p.id)">
                  设为默认
                </button>
                <button class="mini-btn" :disabled="busy" @click="testPreset(p.id)">测试</button>
              </div>
            </div>
            <div class="preset-meta">
              {{ p.defaultModel }} · {{ p.baseUrl }}
              <span v-if="!p.hasApiKey" class="preset-warn">未配置密钥</span>
            </div>
            <div v-if="testResults[p.id]" class="test-result">{{ testResults[p.id] }}</div>
          </div>
        </div>

        <!-- 数据库 -->
        <div v-else-if="tab === 'databases'" class="form">
          <div v-if="!dbCount" class="empty-hint">
            暂无数据库连接，请先在服务端（网关集成管理）配置；数据库默认只读
          </div>
          <div v-for="c in store.settings?.dbConnections ?? []" :key="c.id" class="preset-card">
            <div class="preset-head">
              <div class="preset-name">
                {{ c.name }}
                <span class="preset-db-type">{{ c.dbType }}</span>
                <span v-if="c.readOnly" class="preset-default">只读</span>
                <span v-else class="preset-warn">可写</span>
              </div>
              <div class="preset-actions">
                <button class="mini-btn" :disabled="busy" @click="testDb(c.id)">测试</button>
              </div>
            </div>
            <div class="preset-meta">{{ c.host }}:{{ c.port }} / {{ c.database }}</div>
            <div v-if="testResults[c.id]" class="test-result">{{ testResults[c.id] }}</div>
          </div>
        </div>

        <!-- API -->
        <div v-else-if="tab === 'apis'" class="form">
          <div v-if="!apiCount" class="empty-hint">暂无 API 连接器，请先在服务端配置</div>
          <div v-for="c in store.settings?.apiConnectors ?? []" :key="c.id" class="preset-card">
            <div class="preset-head">
              <div class="preset-name">{{ c.name }} <span class="preset-db-type">{{ c.authType }}</span></div>
            </div>
            <div class="preset-meta">{{ c.baseUrl }}</div>
            <template v-for="ep in c.endpoints" :key="ep.id">
              <div class="endpoint-row">
                <span class="endpoint-method">{{ ep.method }}</span>
                <span class="endpoint-path">{{ ep.path }}</span>
                <button class="mini-btn" :disabled="busy" @click="testApi(c.id, ep.id)">测试</button>
              </div>
              <div v-if="testResults[`${c.id}/${ep.id}`]" class="test-result">
                {{ testResults[`${c.id}/${ep.id}`] }}
              </div>
            </template>
          </div>
        </div>

        <!-- 能力服务 -->
        <div v-else class="form">
          <div v-if="!capabilities" class="empty-hint">能力服务未运行</div>
          <template v-else>
            <div class="form-row">
              <label>本地监听</label>
              <code class="device-id">127.0.0.1:{{ capabilities.port }}</code>
            </div>
            <div class="form-row">
              <label>访问令牌</label>
              <code class="device-id">{{ capabilities.token }}</code>
            </div>
            <div class="form-row column">
              <label>已注册 MCP 工具</label>
              <div class="tool-chips">
                <span v-for="t in capabilities.tools" :key="t" class="tool-chip">{{ t }}</span>
              </div>
            </div>
          </template>
        </div>
      </div>

      <div class="heti-dialog-footer">
        <button class="btn btn-primary" @click="emit('close')">完成</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.settings-dialog {
  min-width: 520px;
  width: 560px;
}
.settings-tabs {
  display: flex;
  gap: 4px;
  padding: 12px 20px 0;
  border-bottom: 1px solid var(--border);
}
.settings-tabs button {
  padding: 8px 14px;
  font-size: 13px;
  color: var(--text-sub);
  border-bottom: 2px solid transparent;
  border-radius: 6px 6px 0 0;
}
.settings-tabs button.active {
  color: var(--brand);
  border-bottom-color: var(--brand);
}
.form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.form-row {
  display: flex;
  align-items: center;
  gap: 12px;
}
.form-row.column {
  align-items: flex-start;
  flex-direction: column;
  gap: 8px;
}
.form-row label {
  width: 72px;
  flex-shrink: 0;
  color: var(--text-sub);
  font-size: 13px;
}
.row-inline {
  display: flex;
  gap: 8px;
  flex: 1;
}
.row-inline input {
  flex: 1;
}
.segment {
  display: flex;
  border: 1px solid var(--border);
  border-radius: 8px;
  overflow: hidden;
}
.segment button {
  padding: 7px 14px;
  font-size: 13px;
  color: var(--text-sub);
}
.segment button.on {
  background: var(--brand);
  color: #fff;
}
.device-id {
  font-family: "SF Mono", Menlo, Consolas, monospace;
  font-size: 12px;
  color: var(--text-sub);
  user-select: text;
  word-break: break-all;
}
.empty-hint {
  color: var(--text-sub);
  font-size: 13px;
  line-height: 1.8;
  padding: 12px 0;
}
.preset-card {
  border: 1px solid var(--border);
  border-radius: 10px;
  padding: 10px 12px;
}
.preset-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.preset-name {
  font-size: 14px;
  font-weight: 500;
  display: flex;
  align-items: center;
  gap: 6px;
}
.preset-off {
  font-size: 11px;
  color: var(--text-sub);
  border: 1px solid var(--border);
  border-radius: 4px;
  padding: 1px 5px;
}
.preset-default {
  font-size: 11px;
  color: var(--brand);
  background: var(--brand-soft);
  border-radius: 4px;
  padding: 1px 5px;
}
.preset-warn {
  font-size: 11px;
  color: var(--warning);
  background: rgba(255, 159, 10, 0.12);
  border-radius: 4px;
  padding: 1px 5px;
}
.preset-db-type {
  font-size: 11px;
  text-transform: uppercase;
  color: var(--text-sub);
  border: 1px solid var(--border);
  border-radius: 4px;
  padding: 1px 5px;
}
.preset-actions {
  display: flex;
  gap: 6px;
}
.mini-btn {
  font-size: 12px;
  padding: 4px 10px;
  border: 1px solid var(--border);
  border-radius: 6px;
  color: var(--text-sub);
}
.mini-btn:hover:not(:disabled) {
  color: var(--brand);
  border-color: var(--brand);
}
.preset-meta {
  margin-top: 6px;
  font-size: 12px;
  color: var(--text-sub);
  user-select: text;
}
.test-result {
  margin-top: 8px;
  font-size: 12px;
  color: var(--brand);
  user-select: text;
  word-break: break-all;
}
.endpoint-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
  font-size: 12.5px;
}
.endpoint-method {
  font-family: "SF Mono", Menlo, Consolas, monospace;
  font-size: 11px;
  color: var(--user-avatar);
  width: 48px;
  flex-shrink: 0;
}
.endpoint-path {
  flex: 1;
  color: var(--text-sub);
  user-select: text;
}
.tool-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.tool-chip {
  font-family: "SF Mono", Menlo, Consolas, monospace;
  font-size: 11.5px;
  background: var(--hover);
  border: 1px solid var(--border);
  border-radius: 6px;
  padding: 3px 8px;
  user-select: text;
}
</style>
