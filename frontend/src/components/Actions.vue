<script setup>
import { state as s, mobile } from "../services/state";
import {
  lib,
  has,
  action,
  forget,
  readZip,
  extract,
} from "../services/library";
import { size } from "../services/formats";
import { computed } from "vue";
import { mediaType } from "../services/preview";
const d = computed(() => s.dialog),
  r = computed(() => d.value.row);
const previewable = computed(() => {
  if (r.value.folder) return false;
  const ext = r.value.name.split(".").pop().toLowerCase();
  return (
    !!mediaType(r.value) ||
    (mobile &&
      "docx xlsx pptx odt ods odp html yml ini srt kt cpp c h css"
        .split(" ")
        .includes(ext))
  );
});
</script>
<template>
  <h3>{{ r.name }}</h3>
  <template v-if="d.type === 'actions'">
    <button class="line" @click="action('star', r)">
      {{ has(lib.stars, r) ? "取消星标" : "添加星标" }}
    </button>
    <button class="line" v-if="r.path" @click="action('locate', r)">
      打开所在目录
    </button>
    <template v-if="!r.folder">
      <button class="line" v-if="previewable" @click="action('preview', r)">
        {{ mobile ? "在应用内打开" : "应用内预览" }}
      </button>
      <button class="line" @click="action('external', r)">
        用其他应用打开
      </button>
      <button class="line" @click="action('cache', r)">
        {{ has(lib.saved, r) ? "移除离线副本" : "缓存到本机" }}
      </button>
      <button class="line" @click="action('download', r)">下载到本机</button>
    </template>
    <template v-if="!r.offline">
      <button class="line" @click="action('copy', r)">复制</button>
      <button class="line" @click="action('move', r)">移动</button>
      <button
        class="line danger"
        v-if="r.index == null && !r.folder"
        @click="action('delete', r)"
      >
        从云端删除…
      </button>
      <template v-if="r.index != null">
        <button class="line" v-if="mobile" @click="action('native', r)">
          重命名与删除…
        </button>
        <template v-else>
          <button class="line" @click="action('rename', r)">重命名</button>
          <button class="line danger" @click="action('delete', r)">删除</button>
        </template></template
      ></template
    ></template
  >
  <template v-else-if="d.type === 'forget'"
    ><p>只移除本机缓存，保留云端文件。</p>
    <button @click="forget(r)">确认移除</button></template
  >
  <template v-else-if="d.type === 'zipAsk'"
    ><p>将 ZIP 缓存到本机后查看目录。需要 {{ size(r.size) }} 空间。</p>
    <button class="primary" @click="readZip(r)">缓存并打开</button>
    <button class="line" @click="action('external', r)">
      用其他应用打开
    </button></template
  >
  <template v-else>
    <small>解压单个文件到云端「{{ s.folder || "根目录" }}」，上限 128 MB</small>
    <p v-if="!d.entries.length">没有可解压文件</p>
    <div v-for="item in d.entries" class="line">
      {{ item.name }} · {{ size(item.size) }}
      <button :disabled="item.size > 134217728" @click="extract(r, item.index)">
        解压到网盘
      </button>
    </div>
  </template>
</template>
