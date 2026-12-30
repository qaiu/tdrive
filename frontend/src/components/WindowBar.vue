<script setup>
import { onMounted, onUnmounted, ref } from "vue";
const maximized = ref(false);
async function reflect() {
  maximized.value = await window.runtime?.WindowIsMaximised();
}
function toggle() {
  window.runtime.WindowToggleMaximise();
}
function minimize() {
  window.runtime.WindowMinimise();
}
function close() {
  window.runtime.Quit();
}
onMounted(() => {
  reflect();
  window.addEventListener("resize", reflect);
});
onUnmounted(() => window.removeEventListener("resize", reflect));
</script>
<template>
  <div class="caption" @dblclick.self="toggle">
    <button title="最小化" @click="minimize">
      <svg viewBox="0 0 16 16"><path d="M2 8h12" /></svg>
    </button>
    <button :title="maximized ? '还原' : '最大化'" @click="toggle">
      <svg viewBox="0 0 16 16">
        <path v-if="maximized" d="M2 5h9v9H2z M5 5V2h9v9h-3" />
        <rect v-else x="2.5" y="2.5" width="11" height="11" rx="1.5" />
      </svg>
    </button>
    <button title="关闭窗口" @click="close">
      <svg viewBox="0 0 16 16"><path d="M2 2l12 12M2 14L14 2" /></svg>
    </button>
  </div>
</template>
<style scoped>
.caption {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  height: 40px;
  display: flex;
  justify-content: flex-end;
  --wails-draggable: drag;
  z-index: 10;
  user-select: none;
}
button {
  background: transparent;
  display: grid;
  place-items: center;
  padding: 0;
  width: 48px;
  border-radius: 0;
  --wails-draggable: no-drag;
}
button:hover {
  background: var(--wash);
}
button:last-child:hover {
  background: #dc3545;
  color: white;
}
svg {
  fill: none;
  stroke: currentColor;
  stroke-width: 1.2;
  width: 14px;
  height: 14px;
  pointer-events: none;
}
</style>
