<script setup>
import { computed } from "vue";
const props = defineProps({
  value: { type: Number, default: 0 },
  total: { type: Number, default: 0 },
  state: { type: String, default: "" },
  thin: Boolean,
});
const done = computed(() => props.state === "已完成");
const failed = computed(() => /失败|取消/.test(props.state));
const paused = computed(() => props.state === "已暂停");
const indeterminate = computed(
  () =>
    !done.value &&
    !failed.value &&
    (props.state === "处理中" ||
      props.state === "保存中" ||
      !(props.total > 0)),
);
const percent = computed(() => {
  if (done.value) return 100;
  if (!(props.total > 0)) return 0;
  return Math.max(0, Math.min(100, (props.value / props.total) * 100));
});
</script>
<template>
  <div
    class="pbar"
    :class="{ thin, done, failed, paused, indeterminate, waiting: state === '等待中' }"
    role="progressbar"
    :aria-valuenow="indeterminate ? undefined : Math.round(percent)"
    aria-valuemin="0"
    aria-valuemax="100"
  >
    <i :style="{ width: indeterminate && !done ? '100%' : percent + '%' }"></i>
  </div>
</template>
<style scoped>
.pbar {
  position: relative;
  height: 8px;
  border-radius: 999px;
  overflow: hidden;
  background: var(--track, #dfe7f5);
  box-shadow: inset 0 1px 2px #1b3a6b14;
}
.pbar.thin {
  height: 5px;
}
.pbar i {
  position: absolute;
  inset: 0 auto 0 0;
  display: block;
  border-radius: inherit;
  background: linear-gradient(90deg, #5aa2ff, #2f63f0 60%, #6d5cf6);
  box-shadow: 0 0 10px #3b6cf055;
  transition: width 0.45s cubic-bezier(0.22, 0.8, 0.3, 1);
}
.pbar i::after {
  content: "";
  position: absolute;
  inset: 0;
  border-radius: inherit;
  background: linear-gradient(
    100deg,
    transparent 20%,
    #ffffff59 50%,
    transparent 80%
  );
  background-size: 220% 100%;
  animation: shine 1.8s linear infinite;
}
.pbar.done i {
  background: linear-gradient(90deg, #3fd0a4, #14a97e);
  box-shadow: none;
}
.pbar.done i::after,
.pbar.failed i::after,
.pbar.paused i::after,
.pbar.waiting i::after {
  animation: none;
  opacity: 0;
}
.pbar.failed i {
  background: linear-gradient(90deg, #ff9a8b, #ef5466);
  box-shadow: none;
}
.pbar.paused i {
  background: linear-gradient(90deg, #b9c5da, #8d9bb5);
  box-shadow: none;
}
.pbar.indeterminate i {
  width: 40% !important;
  animation: slide 1.4s ease-in-out infinite;
}
.pbar.waiting i {
  width: 0 !important;
}
@keyframes shine {
  from {
    background-position: 120% 0;
  }
  to {
    background-position: -120% 0;
  }
}
@keyframes slide {
  0% {
    transform: translateX(-110%);
  }
  100% {
    transform: translateX(260%);
  }
}
@media (prefers-reduced-motion: reduce) {
  .pbar i,
  .pbar i::after {
    animation: none !important;
    transition: none;
  }
}
</style>
