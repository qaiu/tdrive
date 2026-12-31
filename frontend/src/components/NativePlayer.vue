<script setup>
import { ref, onMounted, onUnmounted } from "vue";
import { position, resume } from "../services/library";
const { row } = defineProps({ row: Object });
const emit = defineEmits(["fallback"]);
const api = window.go.main.App,
  id = crypto.randomUUID?.() || String(Date.now());
const status = ref(null),
  hint = ref("正在启动独立播放窗口…"),
  stereo = ref(true);
let off,
  disposed = false;
const send = (key, value = 0) => api.PlayerControl(id, key, Number(value));
const time = (n) =>
  [Math.floor(n / 3600), Math.floor(n / 60) % 60, Math.floor(n) % 60]
    .map((x) => String(x).padStart(2, "0"))
    .join(":");
function store() {
  const p = status.value;
  if (p?.time > 0)
    position(
      row.file_id,
      p.duration > 0 && p.duration - p.time < 1 ? 0 : p.time,
    );
}
onMounted(async () => {
  off = window.runtime.EventsOn("player", (session, data) => {
    if (session !== id || disposed) return;
    if (data.closed) {
      store();
      hint.value = data.error || "播放已结束";
      status.value = null;
      return;
    }
    status.value = data;
    hint.value = data.warning;
    if (Math.abs(resume(row) - data.time) >= 5) store();
  });
  try {
    await api.PlayMedia(id, row.file_id, row.name, !!row.offline, resume(row));
    if (disposed) send("quit");
  } catch {
    hint.value = "无法启动 libmpv，请检查网络和播放器组件";
  }
});
onUnmounted(() => {
  disposed = true;
  off?.();
  store();
  send("quit");
});
</script>
<template>
  <div class="console">
    <header>
      libmpv
      <small v-if="status">{{
        [status.codec, status.audio, status.channels]
          .filter(Boolean)
          .join(" · ")
      }}</small>
    </header>
    <p v-if="hint">{{ hint }}</p>
    <template v-if="status">
      <div class="seek">
        {{ time(status.time)
        }}<input
          aria-label="播放进度"
          type="range"
          :max="status.duration"
          :value="status.time"
          @change="send('seek', $event.target.value)"
        />{{ time(status.duration) }}
      </div>
      <div class="row">
        <button class="primary" @click="send('pause')">
          {{ status.paused ? "继续" : "暂停" }}
        </button>
        <button @click="send('fullscreen')">全屏</button>
        <select
          aria-label="倍速"
          :value="status.speed"
          @change="send('speed', $event.target.value)"
        >
          <option v-for="n in [0.5, 0.75, 1, 1.25, 1.5, 2, 3]" :value="n">
            {{ n }}×
          </option>
        </select>
        音量
        <input
          aria-label="音量"
          type="range"
          max="100"
          :value="status.volume"
          @input="send('volume', $event.target.value)"
        />
      </div>
      <label v-for="kind in ['audio', 'sub']"
        >{{ kind === "audio" ? "音轨" : "字幕" }}
        <select
          :value="kind === 'audio' ? status.aid : status.sid"
          @change="send(kind === 'audio' ? 'aid' : 'sid', $event.target.value)"
        >
          <option v-if="kind === 'sub'" :value="0">关闭</option>
          <option
            v-for="t in status.tracks.filter((t) => t.type === kind)"
            :value="t.id"
          >
            {{
              [t.id, t.lang, t.title, t.codec, t.channels]
                .filter(Boolean)
                .join(" · ")
            }}
          </option>
        </select></label
      >
      <label
        ><input
          type="checkbox"
          v-model="stereo"
          @change="send('stereo', stereo)"
        />
        双声道混音</label
      >
      <button @click="send('software')">切换到软件解码</button>
    </template>
    <button @click="emit('fallback')">使用系统预览</button>
  </div>
</template>
<style scoped>
.console {
  padding: 22px;
  border-radius: 20px;
  background: linear-gradient(140deg, var(--wash), var(--bg));
  box-shadow: inset 0 1px 2px #7587a420;
}
header {
  font-weight: 700;
  color: var(--blue);
}
.row,
.seek,
label {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 16px 0;
  flex-wrap: wrap;
}
.seek {
  font-size: 13px;
  font-variant-numeric: tabular-nums;
}
.seek input {
  flex: 1;
  min-width: 80px;
}
input {
  accent-color: var(--blue);
}
select {
  max-width: 78%;
  background: var(--panel);
}
</style>
