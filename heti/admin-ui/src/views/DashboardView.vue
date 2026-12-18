<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">平台概览</h1>
        <p class="page-desc">平台运营概览与近期运行态势</p>
      </div>
      <el-button :icon="Refresh" @click="loadAll" :loading="loading">刷新</el-button>
    </div>

    <el-row :gutter="16" class="stat-row">
      <el-col :xs="12" :sm="12" :md="6" v-for="card in statCards" :key="card.key">
        <div class="stat-card" v-loading="loading">
          <div class="stat-icon" :style="{ background: card.soft, color: card.color }">
            <el-icon :size="22"><component :is="card.icon" /></el-icon>
          </div>
          <div class="stat-body">
            <div class="stat-label">{{ card.label }}</div>
            <div class="stat-value">{{ card.value }}</div>
          </div>
        </div>
      </el-col>
    </el-row>

    <el-row :gutter="16" class="chart-row">
      <el-col :xs="24" :sm="24" :md="12" :lg="12">
        <div class="page-card chart-card">
          <div class="card-title">
            <span>近 7 日任务趋势</span>
            <span class="card-sub">按创建日期统计</span>
          </div>
          <div ref="trendRef" class="chart-box" v-loading="loading"></div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :md="6" :lg="6">
        <div class="page-card chart-card">
          <div class="card-title">
            <span>客户端平台分布</span>
            <span class="card-sub">已注册客户端</span>
          </div>
          <div ref="platformRef" class="chart-box chart-box-sm" v-loading="loading"></div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :md="6" :lg="6">
        <div class="page-card chart-card">
          <div class="card-title">
            <span>任务状态分布</span>
            <span class="card-sub">全量任务</span>
          </div>
          <div ref="statusRef" class="chart-box chart-box-sm" v-loading="loading"></div>
        </div>
      </el-col>
    </el-row>

    <div class="page-card">
      <div class="card-title table-title">
        <div>
          <span>最近任务</span>
          <span class="card-sub">最近创建的 5 条任务</span>
        </div>
        <el-button link type="primary" @click="$router.push('/tasks')">查看全部</el-button>
      </div>
      <div v-loading="tasksLoading" class="recent-task-grid">
        <div v-for="task in recentTasks" :key="task.id" class="recent-task-card" @click="$router.push('/tasks')">
          <div class="recent-task-head">
            <span class="recent-task-title">{{ task.title || '未命名任务' }}</span>
            <StatusTag :status="task.status" />
          </div>
          <div class="recent-task-meta">
            <span>智能体客户端：{{ task.deviceName || task.deviceId || '-' }}</span>
            <span>模型：{{ task.model || '-' }}</span>
          </div>
          <div class="recent-task-time">{{ formatDateTime(task.createdAt) }}</div>
        </div>
        <el-empty v-if="!tasksLoading && recentTasks.length === 0" description="暂无任务数据" :image-size="70" />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted, onBeforeUnmount, nextTick, computed } from 'vue'
import * as echarts from 'echarts'
import { Refresh, User, Monitor, List, Promotion, Bell, Connection, Coin, VideoPlay } from '@element-plus/icons-vue'
import { statsApi, tasksApi } from '@/api'
import type { OverviewStats, TaskItem } from '@/api/types'
import { formatDateTime } from '@/utils/format'
import StatusTag from '@/components/StatusTag.vue'

const loading = ref(false)
const tasksLoading = ref(false)
const stats = ref<OverviewStats | null>(null)
const recentTasks = ref<TaskItem[]>([])

const trendRef = ref<HTMLDivElement | null>(null)
const platformRef = ref<HTMLDivElement | null>(null)
const statusRef = ref<HTMLDivElement | null>(null)

let trendChart: echarts.ECharts | null = null
let platformChart: echarts.ECharts | null = null
let statusChart: echarts.ECharts | null = null

const statCards = computed(() => {
  const s = stats.value
  return [
    { key: 'users', label: '用户总数', value: s?.users ?? '-', icon: User, color: '#07C160', soft: 'rgba(7,193,96,0.10)' },
    { key: 'devices', label: '智能体客户端', value: s?.devices ?? '-', icon: Monitor, color: '#2F7DF6', soft: 'rgba(47,125,246,0.10)' },
    { key: 'onlineDevices', label: '在线客户端', value: s?.onlineDevices ?? '-', icon: VideoPlay, color: '#00A870', soft: 'rgba(0,168,112,0.10)' },
    { key: 'tasks', label: '任务总数', value: s?.tasks ?? '-', icon: List, color: '#576B95', soft: 'rgba(87,107,149,0.10)' },
    { key: 'runningTasks', label: '运行中任务', value: s?.runningTasks ?? '-', icon: Promotion, color: '#FF9F0A', soft: 'rgba(255,159,10,0.12)' },
    { key: 'notifications', label: '通知总数', value: s?.notifications ?? '-', icon: Bell, color: '#8E5BE8', soft: 'rgba(142,91,232,0.10)' },
    { key: 'apiConnectors', label: 'API 连接器', value: s?.apiConnectors ?? '-', icon: Connection, color: '#0AA5A5', soft: 'rgba(10,165,165,0.10)' },
    { key: 'dbTemplates', label: '数据库模板', value: s?.dbTemplates ?? '-', icon: Coin, color: '#E07A2F', soft: 'rgba(224,122,47,0.10)' },
  ]
})

function buildLast7Days(): string[] {
  const days: string[] = []
  for (let i = 6; i >= 0; i--) {
    const d = new Date()
    d.setDate(d.getDate() - i)
    const pad = (n: number) => String(n).padStart(2, '0')
    days.push(`${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`)
  }
  return days
}

function renderCharts() {
  const s = stats.value
  const days = buildLast7Days()
  const trendMap = new Map<string, number>()
  ;(s?.taskTrend || []).forEach((t) => trendMap.set(t.date, t.count))
  const trendValues = days.map((d) => trendMap.get(d.slice(5)) ?? 0)

  if (trendRef.value) {
    if (!trendChart) trendChart = echarts.init(trendRef.value)
    trendChart.setOption({
      tooltip: { trigger: 'axis' },
      grid: { left: 36, right: 20, top: 20, bottom: 30 },
      xAxis: {
        type: 'category',
        data: days.map((d) => d.slice(5)),
        axisLine: { lineStyle: { color: '#ddd' } },
        axisLabel: { color: '#888' },
      },
      yAxis: {
        type: 'value',
        minInterval: 1,
        axisLabel: { color: '#888' },
        splitLine: { lineStyle: { color: '#eee' } },
      },
      series: [
        {
          name: '任务数',
          type: 'line',
          smooth: true,
          data: trendValues,
          symbolSize: 7,
          lineStyle: { color: '#07C160', width: 3 },
          itemStyle: { color: '#07C160' },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: 'rgba(7,193,96,0.28)' },
              { offset: 1, color: 'rgba(7,193,96,0.02)' },
            ]),
          },
        },
      ],
    })
  }

  const platformData = (s?.devicePlatform && s.devicePlatform.length > 0)
    ? s.devicePlatform
    : [{ name: '暂无数据', value: 0 }]
  if (platformRef.value) {
    if (!platformChart) platformChart = echarts.init(platformRef.value)
    platformChart.setOption({
      tooltip: { trigger: 'item' },
      legend: { bottom: 0, icon: 'circle', itemWidth: 8, textStyle: { color: '#666', fontSize: 12 } },
      color: ['#07C160', '#2F7DF6', '#FF9F0A', '#8E5BE8', '#FA5151'],
      series: [
        {
          name: '平台',
          type: 'pie',
          radius: ['42%', '68%'],
          center: ['50%', '42%'],
          avoidLabelOverlap: true,
          itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
          label: { show: false },
          data: platformData,
        },
      ],
    })
  }

  const statusNameMap: Record<string, string> = {
    running: '运行中', pending: '排队中', completed: '已完成', failed: '失败', cancelled: '已取消', waiting: '等待审批', stopped: '已停止',
  }
  const rawStatus = (s?.taskStatus && s.taskStatus.length > 0) ? s.taskStatus : [{ name: '暂无数据', value: 0 }]
  const statusData = rawStatus.map((x) => ({ name: statusNameMap[x.name] || x.name, value: x.value }))
  if (statusRef.value) {
    if (!statusChart) statusChart = echarts.init(statusRef.value)
    statusChart.setOption({
      tooltip: { trigger: 'item' },
      legend: { bottom: 0, icon: 'circle', itemWidth: 8, textStyle: { color: '#666', fontSize: 12 } },
      color: ['#07C160', '#FF9F0A', '#8E8E93', '#FA5151', '#576B95', '#B2B2B2'],
      series: [
        {
          name: '状态',
          type: 'pie',
          radius: ['42%', '68%'],
          center: ['50%', '42%'],
          avoidLabelOverlap: true,
          itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
          label: { show: false },
          data: statusData,
        },
      ],
    })
  }
}

function handleResize() {
  trendChart?.resize()
  platformChart?.resize()
  statusChart?.resize()
}

async function loadAll() {
  loading.value = true
  tasksLoading.value = true
  try {
    const [overview, taskPage] = await Promise.all([
      statsApi.overview().catch(() => null),
      tasksApi.list({ page: 1, size: 5 }).catch(() => ({ items: [], total: 0, page: 1, size: 5 })),
    ])
    stats.value = overview
    recentTasks.value = taskPage.items || []
    await nextTick()
    renderCharts()
  } finally {
    loading.value = false
    tasksLoading.value = false
  }
}

onMounted(() => {
  loadAll()
  window.addEventListener('resize', handleResize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  trendChart?.dispose()
  platformChart?.dispose()
  statusChart?.dispose()
})
</script>

<style scoped>
.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 4px;
}
.stat-row {
  margin-bottom: 0;
}
.stat-card {
  background: #fff;
  border: 1px solid var(--border-default);
  border-radius: var(--radius-md);
  padding: 11px 12px;
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
  min-height: 62px;
}
.stat-icon {
  width: 36px;
  height: 36px;
  border-radius: 9px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.stat-label {
  font-size: 13px;
  color: var(--text-secondary);
  margin-bottom: 4px;
}
.stat-value {
  font-size: 21px;
  font-weight: 700;
  color: var(--text-primary);
  line-height: 1.1;
}
.chart-row {
  margin-bottom: 10px;
}
.chart-card {
  height: 100%;
  min-height: 260px;
  margin-bottom: 10px;
}
.card-title {
  display: flex;
  align-items: baseline;
  gap: 10px;
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 8px;
}
.card-sub {
  font-size: 12px;
  color: var(--text-secondary);
  font-weight: 400;
}
.table-title {
  justify-content: space-between;
  align-items: flex-start;
}
.table-title > div {
  display: flex;
  align-items: baseline;
  gap: 10px;
}
.chart-box {
  width: 100%;
  height: 215px;
}
.chart-box-sm {
  height: 215px;
}
.task-title {
  font-weight: 500;
}

.recent-task-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
  gap: 10px;
}
.recent-task-card {
  border: 1px solid var(--border-default);
  border-radius: var(--radius-md);
  padding: 12px 14px;
  cursor: pointer;
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
  background: #fff;
}
.recent-task-card:hover {
  border-color: rgba(7, 193, 96, 0.45);
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.05);
}
.recent-task-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}
.recent-task-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
  line-height: 1.45;
}
.recent-task-meta {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 4px 14px;
  font-size: 12px;
  color: var(--text-secondary);
}
.recent-task-time {
  margin-top: 6px;
  font-size: 11px;
  color: var(--text-tertiary);
}
</style>
