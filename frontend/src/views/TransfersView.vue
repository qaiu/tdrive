<script setup>
import { state as s, mobile } from "../services/state";
import { act } from "../services/bridge";
import { size } from "../services/formats";
function change(j, action, limit) {
  if (action === "cancel" && !confirm("取消下载并清理临时分片？")) return;
  if (mobile)
    return act(action === "cancel" ? "cancelDownload" : action, j.index);
  act("task", { key: j.key, action, limit });
}
</script>
<template>
  <h1>传输</h1>
  <section>
    <button
      v-for="(n, i) in ['上传', '下载']"
      :class="{ primary: s.kind === i }"
      @click="s.kind = i"
    >
      {{ n }}
    </button>
    <div
      v-if="s.kind === 1 && !mobile && s.jobs.some((j) => j.key)"
      class="summary"
    >
      <strong
        >{{ size(s.jobs.reduce((n, j) => n + (j.speed || 0), 0)) }}/s</strong
      >
      <button @click="change({ key: '*' }, 'pause')">全部暂停</button>
      <button @click="change({ key: '*' }, 'resume')">全部继续</button>
    </div>
    <div class="line" v-for="job in s.jobs.filter((j) => j.kind === s.kind)">
      {{ job.name
      }}<small
        >{{ job.engine ? job.engine + " · " : "" }}{{ job.state }}　{{
          job.bytes ? size(job.bytes) : ""
        }}{{ job.total > 0 ? " / " + size(job.total) : "" }}
        <template v-if="job.state === '传输中' && job.workers">
          · {{ job.workers }} 路 · {{ size(job.speed) }}/s</template
        ></small
      >
      <progress
        v-if="job.state === '传输中'"
        :max="job.total > 0 ? job.total : undefined"
        :value="job.total > 0 ? job.bytes : undefined"
      />
      <div
        class="controls"
        v-if="job.key && !['已完成', '已取消'].includes(job.state)"
      >
        <button
          v-if="['传输中', '等待中'].includes(job.state)"
          @click="change(job, 'pause')"
        >
          暂停
        </button>
        <button v-else @click="change(job, 'resume')">
          {{ job.state === "已暂停" ? "继续" : "重试" }}
        </button>
        <select
          v-if="!mobile && s.engines.aria && !s.builtin"
          aria-label="任务限速"
          :value="job.limit"
          @change="change(job, 'limit', Number($event.target.value))"
        >
          <option :value="0">跟随设置</option>
          <option v-for="n in [1, 2, 5, 10, 20, 50]" :value="n * 1024">
            {{ n }} MiB/s
          </option>
        </select>
        <button @click="change(job, 'cancel')">取消</button>
      </div>
      <button
        v-if="!job.key && job.index != null && job.state.startsWith('失败')"
        @click="act('retry', job.index)"
      >
        重试
      </button>
    </div>
    <p class="empty" v-if="!s.jobs.some((j) => j.kind === s.kind)">
      暂无传输记录
    </p>
  </section>
</template>
<style scoped>
.summary,
.controls {
  display: flex;
  gap: 8px;
  align-items: center;
  flex-wrap: wrap;
  margin-top: 10px;
}
.summary {
  background: var(--wash);
  border-radius: 16px;
  padding: 10px 16px;
  color: var(--blue);
}
.summary strong {
  margin-right: auto;
}
.line + .line {
  border-top: 1px solid var(--bg);
}
.controls button,
.controls select {
  background: var(--bg);
  border-radius: 12px;
  padding: 7px 14px;
  font-size: 14px;
}
</style>
