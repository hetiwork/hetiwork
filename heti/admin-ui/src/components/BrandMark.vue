<template>
  <div class="brand-mark" :class="{ light }">
    <svg class="brand-logo" viewBox="0 0 64 64" xmlns="http://www.w3.org/2000/svg" aria-hidden="true">
      <defs>
        <linearGradient :id="gid" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#07C160"/>
          <stop offset="100%" stop-color="#059B4D"/>
        </linearGradient>
      </defs>
      <rect width="64" height="64" rx="16" :fill="`url(#${gid})`"/>
      <circle cx="32" cy="32" r="11" fill="none" stroke="#fff" stroke-width="3.2"/>
      <circle cx="32" cy="32" r="4" fill="#fff"/>
      <ellipse cx="32" cy="32" rx="20" ry="8.5" fill="none" stroke="rgba(255,255,255,.85)" stroke-width="2.2"/>
      <ellipse cx="32" cy="32" rx="20" ry="8.5" fill="none" stroke="rgba(255,255,255,.85)" stroke-width="2.2" transform="rotate(60 32 32)"/>
      <ellipse cx="32" cy="32" rx="20" ry="8.5" fill="none" stroke="rgba(255,255,255,.85)" stroke-width="2.2" transform="rotate(120 32 32)"/>
    </svg>
    <div class="brand-text" v-if="showText">
      <div class="brand-name">{{ name }}</div>
      <div class="brand-sub" v-if="sub">{{ sub }}</div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
const props = withDefaults(defineProps<{
  showText?: boolean
  sub?: string
  light?: boolean
  name?: string
}>(), {
  showText: true,
  name: '核体 - HeTi',
  sub: '',
  light: false,
})
// unique gradient id to avoid collisions
const gid = computed(() => 'heti-g-' + Math.random().toString(36).slice(2, 8))
</script>

<style scoped>
.brand-mark {
  display: inline-flex;
  align-items: center;
  gap: 12px;
}
.brand-logo {
  width: 40px;
  height: 40px;
  flex: 0 0 auto;
  border-radius: 12px;
  box-shadow: 0 4px 12px rgba(7, 193, 96, 0.25);
}
.brand-name {
  font-size: 18px;
  font-weight: 700;
  color: #191919;
  line-height: 1.2;
  letter-spacing: 0.5px;
}
.brand-sub {
  font-size: 12px;
  color: #888;
  margin-top: 2px;
}
.brand-mark.light .brand-name {
  color: #ffffff;
}
.brand-mark.light .brand-sub {
  color: rgba(255,255,255,0.75);
}
</style>
