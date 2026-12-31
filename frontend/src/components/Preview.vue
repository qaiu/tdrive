<script setup>
import NativePlayer from "./NativePlayer.vue";
import { state } from "../services/state";
import { resume, position } from "../services/library";
import { ref, onMounted, onUnmounted } from "vue";
import { mediaType, source, pdfPage } from "../services/preview";
import { format } from "../services/formats";
const { row } = defineProps({ row: Object });
const type = mediaType(row),
  group = format(row)[0],
  src = source(row);
const native = ref(state.engines.mpv && [1, 3].includes(group));
const page = ref(1),
  count = ref(0),
  image = ref(""),
  message = ref("加载中…"),
  text = ref("");
function fail() {
  message.value = "无法预览此文件，可用其他应用打开或下载后查看";
}
async function pdf(n) {
  message.value = "正在渲染…";
  try {
    const result = await pdfPage(row, n, 1400);
    page.value = n;
    count.value = result.count;
    image.value = result.data;
    message.value = "";
  } catch {
    fail();
  }
}
const controller = new AbortController();
onUnmounted(() => controller.abort());
onMounted(async () => {
  if (type === "pdf") return pdf(1);
  if (type === "text") {
    try {
      const resp = await fetch(src, {
        signal: controller.signal,
        headers: { Range: "bytes=0-1048575" },
      });
      if (!resp.ok) throw Error();
      const reader = resp.body.getReader(),
        decoder = new TextDecoder();
      let left = 1048576;
      while (left > 0) {
        const { done, value } = await reader.read();
        if (done) break;
        text.value += decoder.decode(value.slice(0, left), { stream: true });
        left -= value.length;
      }
      reader.cancel();
      text.value += decoder.decode();
      message.value = left <= 0 ? "仅展示前 1 MiB" : "";
    } catch {
      fail();
    }
  }
});
</script>
<template>
  <p v-if="message && !native">{{ message }}</p>
  <NativePlayer v-if="native" :row="row" @fallback="native = false" />
  <template v-else-if="type === 'pdf'">
    <div class="row">
      <button :disabled="page <= 1 || !!message" @click="pdf(page - 1)">
        上一页</button
      >{{ page }} / {{ count
      }}<button :disabled="page >= count || !!message" @click="pdf(page + 1)">
        下一页
      </button>
    </div>
    <img v-if="image" class="paper" :src="image" />
  </template>
  <pre v-else-if="type === 'text'">{{ text }}</pre>
  <img v-else-if="group === 2" :src="src" @load="message = ''" @error="fail" />
  <video
    @loadedmetadata="$event.target.currentTime = resume(row)"
    @timeupdate="
      Math.floor($event.target.currentTime) !== resume(row) &&
      position(row.file_id, $event.target.currentTime)
    "
    @ended="position(row.file_id, 0)"
    v-else-if="group === 1"
    :src="src"
    controls
    autoplay
    @loadeddata="message = ''"
    @error="fail"
  />
  <audio
    v-else
    :src="src"
    controls
    autoplay
    @loadeddata="message = ''"
    @error="fail"
  />
</template>
<style scoped>
img,
video,
audio {
  display: block;
  margin: auto;
  max-width: 100%;
  max-height: 60vh;
}
img.paper {
  max-height: none;
  width: 100%;
}
pre {
  white-space: pre-wrap;
  word-break: break-word;
}
</style>
