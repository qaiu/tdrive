<script setup>
import { state as s } from "../services/state";
import { act } from "../services/bridge";
import { size } from "../services/formats";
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
    <div class="line" v-for="job in s.jobs.filter((j) => j.kind === s.kind)">
      {{ job.name
      }}<small
        >{{ job.state }}　{{ job.bytes ? size(job.bytes) : ""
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
      <button
        v-if="job.index != null && job.state.startsWith('失败')"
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
