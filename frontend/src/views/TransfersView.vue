<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from "vue";
import { state as s, mobile } from "../services/state";
import { act } from "../services/bridge";
import { size, format } from "../services/formats";
import ProgressBar from "../components/ProgressBar.vue";
// Tab order follows the mockup: 下载, 上传, 备份. Job kind 0 = upload, 1 = download.
const tab = ref(s.kind === 1 ? 0 : 1);
watch(
  () => s.kind,
  (k) => (tab.value = k === 1 ? 0 : 1),
);
function pick(i) {
  tab.value = i;
  if (i < 2) s.kind = i === 0 ? 1 : 0;
}
const tabs = computed(() =>
  mobile ? ["下载", "上传", "备份"] : ["下载", "上传"],
);
const active = ["传输中", "等待中", "处理中", "保存中"];
const kindJobs = computed(() =>
  tab.value === 2
    ? s.jobs.filter((j) => j.kind === 0 && j.backup)
    : s.jobs.filter(
        (j) => j.kind === (tab.value === 0 ? 1 : 0) && !(tab.value === 1 && j.backup),
      ),
);
const running = computed(() => kindJobs.value.filter((j) => active.includes(j.state) || j.state === "已暂停"));
const finished = computed(() => kindJobs.value.filter((j) => !active.includes(j.state) && j.state !== "已暂停"));
const totalSpeed = computed(() =>
  kindJobs.value.reduce((n, j) => n + (j.state === "传输中" ? j.speed || 0 : 0), 0),
);
const connections = computed(() =>
  kindJobs.value.reduce(
    (n, j) => n + (j.state === "传输中" ? j.workers || 0 : 0),
    0,
  ),
);
const engine = computed(
  () =>
    kindJobs.value.find((j) => j.state === "传输中" && j.engine)?.engine || "",
);

// Speed history for the sparkline, sampled from real job speeds.
const samples = ref(Array(40).fill(0));
let last = 0;
watch(
  () => s.jobs.map((j) => (j.speed || 0) + j.state).join(),
  () => {
    const now = Date.now();
    if (now - last < 700) return;
    last = now;
    const v = s.jobs.reduce((n, j) => n + (j.state === "传输中" ? j.speed || 0 : 0), 0);
    samples.value = [...samples.value.slice(1), v];
  },
);
let ticker;
onMounted(() => {
  ticker = setInterval(() => {
    const v = s.jobs.reduce((n, j) => n + (j.state === "传输中" ? j.speed || 0 : 0), 0);
    samples.value = [...samples.value.slice(1), v];
  }, 1000);
});
onUnmounted(() => clearInterval(ticker));
const spark = computed(() => {
  const max = Math.max(1, ...samples.value);
  const pts = samples.value.map((v, i) => [i * (300 / (samples.value.length - 1)), 56 - (v / max) * 48]);
  const line = pts.map(([x, y], i) => (i ? "L" : "M") + x.toFixed(1) + " " + y.toFixed(1)).join(" ");
  return { line, area: line + " L300 60 L0 60 Z" };
});

function change(j, action, limit) {
  if (
    action === "cancel" &&
    !confirm(j.kind === 0 ? "取消上传？" : "取消下载并清理临时分片？")
  )
    return;
  if (mobile)
    return act(action === "cancel" ? "cancelDownload" : action, j.index);
  return act("task", { key: j.key, action, limit, upload: j.kind === 0 });
}
function percent(j) {
  if (j.state === "已完成") return 100;
  if (!(j.total > 0)) return 0;
  return Math.min(100, Math.floor(((j.bytes || 0) / j.total) * 100));
}
function eta(j) {
  if (j.state !== "传输中" || !(j.speed > 0) || !(j.total > 0)) return "";
  const sec = Math.max(0, Math.round((j.total - (j.bytes || 0)) / j.speed));
  if (sec < 60) return "剩余 " + sec + " 秒";
  if (sec < 3600)
    return "剩余 " + Math.floor(sec / 60) + " 分 " + (sec % 60) + " 秒";
  return (
    "剩余 " +
    Math.floor(sec / 3600) +
    " 小时 " +
    Math.floor((sec % 3600) / 60) +
    " 分"
  );
}
function detail(j) {
  const parts = [];
  if (j.total > 0 || j.bytes) parts.push((j.bytes ? size(j.bytes) : "0 B") + (j.total > 0 ? " / " + size(j.total) : ""));
  if (j.state === "传输中" && j.speed > 0) parts.push(size(j.speed) + "/s");
  const e = eta(j);
  if (e) parts.push(e);
  if (j.state === "传输中" && j.workers > 1) parts.push(j.workers + " 连接");
  return parts.join(" · ");
}
function label(j) {
  if (j.state === "处理中") return j.kind === 0 ? "处理中 · 正在确认上传" : "处理中";
  return j.state;
}
const icon = (j) => format({ name: j.name || "", folder: false });
const transferControls = (j) =>
  !!j.key &&
  !["已完成", "已取消"].includes(j.state) &&
  !(j.kind === 0 && j.state === "处理中") &&
  !(mobile && j.state === "保存中");
const canPauseAll = computed(() =>
  running.value.some((j) => j.key && ["传输中", "等待中"].includes(j.state)),
);
const canResumeAll = computed(() =>
  running.value.some((j) => j.key && j.state === "已暂停"),
);
async function changeAll(action) {
  if (mobile) {
    const wanted = action === "pause" ? ["传输中", "等待中"] : ["已暂停"];
    for (const j of running.value.filter(
      (j) => j.key && wanted.includes(j.state),
    ))
      await change(j, action);
    return;
  }
  await act("task", { key: "*", action, upload: tab.value !== 0 });
}
async function clearDone() {
  if (!mobile && tab.value === 1 && window.go?.main?.App?.ClearUploads) {
    await window.go.main.App.ClearUploads();
    s.jobs = s.jobs.filter(
      (j) =>
        !(
          j.kind === 0 &&
          j.key?.startsWith("u") &&
          ["已完成", "失败", "已取消"].includes(j.state)
        ),
    );
  }
  s.jobs = s.jobs.filter((j) => !finished.value.includes(j));
}
</script>
<template>
  <div class="transfers">
    <h1 v-if="!mobile">传输列表</h1>
    <h1 v-else class="mtitle">传输</h1>
    <div class="tabs" role="tablist">
      <button
        v-for="(n, i) in tabs"
        :key="n"
        role="tab"
        :aria-selected="tab === i"
        :class="{ on: tab === i }"
        @click="pick(i)"
      >
        {{ n }}
        <small v-if="i < 2 && s.jobs.filter((j) => j.kind === (i === 0 ? 1 : 0) && active.includes(j.state)).length">{{
          s.jobs.filter((j) => j.kind === (i === 0 ? 1 : 0) && active.includes(j.state)).length
        }}</small>
      </button>
    </div>

    <section class="speed-card">
      <div class="speed-text">
        <strong>{{ size(totalSpeed) }}<em>/s</em></strong>
        <small>
          <template v-if="tab === 0">{{ engine || "下载" }}{{ connections ? " · " + connections + " 连接" : "" }}</template>
          <template v-else-if="tab === 1">上传 · {{ running.filter((j) => j.state === "传输中").length }} 个任务进行中</template>
          <template v-else>备份</template>
        </small>
      </div>
      <svg class="spark" viewBox="0 0 300 60" preserveAspectRatio="none" aria-hidden="true">
        <defs>
          <linearGradient id="sparkfill" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stop-color="#4d86ff" stop-opacity="0.35" />
            <stop offset="1" stop-color="#4d86ff" stop-opacity="0" />
          </linearGradient>
        </defs>
        <path :d="spark.area" fill="url(#sparkfill)" />
        <path :d="spark.line" fill="none" stroke="#3d74f5" stroke-width="2.5" stroke-linejoin="round" stroke-linecap="round" />
      </svg>
    </section>

    <section class="group" v-if="running.length">
      <div class="group-head">
        <h3>{{ tab === 0 ? "下载中" : tab === 1 ? "上传中" : "备份中" }} <small>{{ running.length }}</small></h3>
        <span class="group-actions">
          <button v-if="canPauseAll" @click="changeAll('pause')">
            全部暂停
          </button>
          <button v-if="canResumeAll" @click="changeAll('resume')">
            全部继续
          </button>
        </span>
      </div>
      <div class="job" v-for="job in running" :key="(job.key || '') + ':' + (job.index ?? '') + ':' + job.name">
        <i class="tile job-icon" :style="{ background: icon(job)[2] }"><Icon :name="icon(job)[1]" /></i>
        <div class="job-main">
          <div class="job-line">
            <span class="job-name" :title="job.name">{{ job.name }}</span>
            <span class="job-pct" v-if="job.total > 0 && job.state !== '处理中'">{{ percent(job) }}%</span>
            <span class="job-pct" v-else-if="job.state === '处理中'">处理中</span>
          </div>
          <ProgressBar :value="job.bytes || 0" :total="job.total || 0" :state="job.state" />
          <div class="job-line sub">
            <small>{{ label(job) }}<template v-if="detail(job)"> · {{ detail(job) }}</template></small>
          </div>
          <small
            v-if="
              job.note &&
              job.kind === 0 &&
              (job.state === '已暂停' || job.note.endsWith('已从头重新上传'))
            "
            >{{ job.note }}</small
          >
        </div>
        <div class="job-ctl" v-if="transferControls(job)">
          <button
            v-if="['传输中', '等待中'].includes(job.state)"
            class="round"
            title="暂停"
            aria-label="暂停"
            @click="change(job, 'pause')"
          >
            <Icon name="pause" />
          </button>
          <button v-else class="round" :title="job.state === '已暂停' ? '继续' : '重试'" @click="change(job, 'resume')">
            <Icon name="play" />
          </button>
          <button class="round ghost" title="取消" aria-label="取消" @click="change(job, 'cancel')">
            <Icon name="close-circle" />
          </button>
          <select
            v-if="job.kind === 1 && !mobile && s.engines.aria && !s.builtin"
            aria-label="任务限速"
            :value="job.limit"
            @change="change(job, 'limit', Number($event.target.value))"
          >
            <option :value="0">跟随设置</option>
            <option v-for="n in [1, 2, 5, 10, 20, 50]" :value="n * 1024">{{ n }} MiB/s</option>
          </select>
        </div>
      </div>
    </section>

    <section class="group" v-if="finished.length">
      <div class="group-head">
        <h3>已完成 <small>{{ finished.length }}</small></h3>
        <button class="link" @click="clearDone">清除记录</button>
      </div>
      <div class="job" v-for="job in finished" :key="(job.key || '') + ':' + (job.index ?? '') + ':' + job.name">
        <i class="tile job-icon" :style="{ background: icon(job)[2] }"><Icon :name="icon(job)[1]" /></i>
        <div class="job-main">
          <div class="job-line">
            <span class="job-name" :title="job.name">{{ job.name }}</span>
          </div>
          <small
            >{{
              job.state.startsWith("失败") || job.state === "已取消"
                ? job.state
                : job.kind === 1
                  ? "已下载到本地"
                  : "已上传"
            }}{{
              job.total > 0
                ? " · " + size(job.total)
                : job.bytes
                  ? " · " + size(job.bytes)
                  : ""
            }}<template v-if="job.error"> · {{ job.error }}</template></small
          >
          <ProgressBar
            v-if="job.state.startsWith('失败')"
            thin
            :value="job.bytes || 0"
            :total="job.total || 0"
            :state="job.state"
          />
        </div>
        <button
          v-if="mobile && job.index != null && job.state.startsWith('失败')"
          @click="act('retry', job.index)"
        >
          重试
        </button>
        <span v-else-if="job.state === '已完成'" class="check" aria-label="已完成">
          <svg viewBox="0 0 24 24" width="16" height="16"><path d="M5 12.5l4.5 4.5L19 7.5" fill="none" stroke="#fff" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" /></svg>
        </span>
        <span v-else class="check bad">!</span>
      </div>
    </section>
    <p class="empty" v-if="!kindJobs.length">{{ tab === 2 ? "暂无备份记录" : "暂无传输记录" }}</p>
  </div>
</template>
<style scoped>
.transfers {
  max-width: 1100px;
}
.mtitle {
  text-align: center;
}
.tabs {
  display: flex;
  gap: 6px;
  padding: 5px;
  border-radius: 16px;
  background: var(--surface);
  box-shadow: inset 0 1px 3px var(--shadow);
  margin: 6px 0 16px;
}
.tabs button {
  flex: 1;
  background: transparent;
  color: var(--sub);
  border-radius: 12px;
  font-weight: 600;
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 6px;
}
.tabs button.on {
  color: #fff;
  background: linear-gradient(#538fff, #245de9);
  box-shadow: 0 5px 12px #1668ef38;
}
.tabs small {
  margin: 0;
  font-size: 11px;
  padding: 0 6px;
  border-radius: 999px;
  background: #ffffff40;
  color: inherit;
}
.speed-card {
  display: flex;
  align-items: center;
  gap: 18px;
  padding: 18px 22px;
  margin: 0 0 16px;
  overflow: hidden;
}
.speed-text {
  flex: none;
}
.speed-text strong {
  font-size: 32px;
  letter-spacing: -0.5px;
  color: var(--text);
}
.speed-text em {
  font-style: normal;
  font-size: 16px;
  margin-left: 3px;
  color: var(--sub);
}
.speed-text small {
  margin-top: 4px;
}
.spark {
  flex: 1;
  height: 60px;
  min-width: 0;
}
.group {
  padding: 8px 18px 6px;
}
.group-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 0 2px;
}
.group-head h3 {
  margin: 0;
  font-size: 16px;
}
.group-head h3 small {
  display: inline;
  margin-left: 4px;
}
.group-actions {
  display: flex;
  gap: 6px;
}
.group-head button {
  background: transparent;
  color: var(--blue);
  font-size: 14px;
  padding: 6px 10px;
}
.job {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 12px 0;
}
.job + .job {
  border-top: 1px solid var(--shadow);
}
.job-icon {
  width: 46px;
  height: 46px;
}
.job-main {
  flex: 1;
  min-width: 0;
}
.job-line {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  align-items: baseline;
}
.job-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 500;
}
.job-pct {
  font-variant-numeric: tabular-nums;
  color: var(--blue);
  font-size: 13px;
  flex: none;
}
.job-main :deep(.pbar) {
  margin: 8px 0 2px;
}
.job-line.sub small {
  margin-top: 4px;
  font-variant-numeric: tabular-nums;
}
.job-ctl {
  display: flex;
  gap: 6px;
  align-items: center;
  flex: none;
}
.round {
  width: 38px;
  height: 38px;
  padding: 0;
  display: grid;
  place-items: center;
  border-radius: 50%;
  color: var(--blue);
  background: var(--wash);
}
.round svg {
  width: 18px;
  height: 18px;
}
.round.ghost {
  background: transparent;
  color: var(--sub);
}
.job-ctl select {
  background: var(--bg);
  font-size: 13px;
  padding: 7px 8px;
}
.check {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  background: linear-gradient(135deg, #3fd0a4, #14a97e);
  color: #fff;
  flex: none;
}
.check.bad {
  background: linear-gradient(135deg, #ff9a8b, #ef5466);
  font-weight: 700;
}
.mobile .speed-text strong {
  font-size: 26px;
}
.mobile .group {
  padding: 6px 12px;
}
.mobile .job {
  gap: 10px;
}
</style>
