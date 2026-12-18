<script setup lang="ts">
withDefaults(
  defineProps<{ variant?: "mark" | "full"; size?: number }>(),
  { variant: "mark", size: 32 }
);
</script>

<template>
  <img
    v-if="variant === 'full'"
    class="app-logo full"
    :style="{ width: `${size}px` }"
    src="../assets/logo.svg"
    alt="核体 - HeTi"
  />
  <svg
    v-else
    class="app-logo"
    :width="size"
    :height="size"
    viewBox="0 0 64 64"
    aria-label="核体 - HeTi"
  >
    <defs>
      <linearGradient id="heti-logo-lg" x1="0" y1="0" x2="1" y2="1">
        <stop offset="0%" stop-color="#07C160" />
        <stop offset="100%" stop-color="#059B4D" />
      </linearGradient>
    </defs>
    <rect width="64" height="64" rx="16" fill="url(#heti-logo-lg)" />
    <circle cx="32" cy="32" r="11" fill="none" stroke="#fff" stroke-width="3.2" />
    <circle cx="32" cy="32" r="4" fill="#fff" />
    <ellipse cx="32" cy="32" rx="20" ry="8.5" fill="none" stroke="rgba(255,255,255,.85)" stroke-width="2.2" />
    <ellipse cx="32" cy="32" rx="20" ry="8.5" fill="none" stroke="rgba(255,255,255,.85)" stroke-width="2.2" transform="rotate(60 32 32)" />
    <ellipse cx="32" cy="32" rx="20" ry="8.5" fill="none" stroke="rgba(255,255,255,.85)" stroke-width="2.2" transform="rotate(120 32 32)" />
  </svg>
</template>

<style scoped>
.app-logo {
  display: block;
  flex-shrink: 0;
}
.app-logo.full {
  height: auto;
}
</style>
