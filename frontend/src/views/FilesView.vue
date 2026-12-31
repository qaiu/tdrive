<script setup>
import { computed, ref, watch } from "vue";
import { state as s, go, mobile } from "../services/state";
import { act } from "../services/bridge";
import { groups, format } from "../services/formats";
import {
  lib,
  openItem,
  section,
  collection,
  scan,
  stopScan,
  paste,
  downloads,
  plan,
  resume,
} from "../services/library";
import { thumbnail } from "../services/preview";
import { extraThumb } from "../services/library";
import cloud from "../cloud.png";
import AddMenu from "../components/AddMenu.vue";
import FileRow from "../components/FileRow.vue";
import buddy from "../buddy.svg";
const sort = ref(0),
  limit = ref(80);
const indexed = computed(() =>
  ["全盘", "相册", "大文件", "疑似重复"].includes(s.view),
);
const video = computed(() => lib.recent.find((r) => format(r)[0] === 1));
watch(
  () => !s.tab && video.value,
  (r) => {
    if (r && !r.cover) {
      if (mobile) extraThumb(r);
      else thumbnail(r, () => video.value === r);
    }
  },
  { immediate: true },
);
const usual = computed(() =>
  lib.stars
    .concat(lib.recent)
    .filter(
      (r, i, rows) =>
        r.folder && rows.findIndex((x) => x.file_id === r.file_id) === i,
    )
    .slice(0, 4),
);
const visible = computed(() => {
  const q = s.query.trim().toLowerCase();
  const rows = collection().filter(
    (r) =>
      r.name.toLowerCase().includes(q) &&
      (!s.category || format(r)[0] === s.category),
  );
  if (!s.tab) return rows.slice(0, 6);
  if (sort.value === 1) rows.sort((a, b) => a.name.localeCompare(b.name));
  if (sort.value === 2) rows.sort((a, b) => Number(b.size) - Number(a.size));
  return rows;
});
watch(
  () => [s.view, s.query, s.category, s.folder, s.tab],
  () => {
    limit.value = 80;
    lib.selected = [];
    lib.selecting = false;
  },
);
function back() {
  if (s.view) go(1);
  else act("up");
}
function day(r) {
  const t = Number(r?.modify_time);
  return t
    ? new Date(t < 1e11 ? t * 1000 : t).toLocaleDateString()
    : "日期未知";
}
function search() {
  const q = s.query;
  section("全盘");
  s.query = q;
}
</script>
<template>
  <header>
    <button v-if="s.folder || s.view" @click="back">
      <Icon name="arrow-left" />
    </button>
    <h1>
      <img v-if="mobile && !s.tab && !s.folder" :src="cloud" width="40" />
      {{ s.view || s.folder || (s.tab ? "全部文件" : mobile ? "T盘" : "首页") }}
    </h1>
    <button v-if="s.folder && !s.view" @click="act('root')">根目录</button>
    <button
      v-if="mobile"
      title="扫一扫"
      aria-label="扫一扫"
      @click="act('scan')"
    >
      <Icon name="scanner" />
    </button>
    <button
      v-if="!s.view || indexed"
      title="刷新"
      @click="indexed ? scan() : act('refresh')"
    >
      <Icon name="refresh" />
    </button>
    <template v-if="!mobile && !s.view"
      ><button @click="act('mkdir')">
        <Icon name="folder-plus" /> 新建文件夹</button
      ><button class="primary" @click="act('upload')">
        <Icon name="upload" /> 上传
      </button></template
    >
  </header>
  <div class="row query">
    <input
      class="search"
      v-model="s.query"
      :placeholder="s.view ? '搜索' + s.view : '搜索当前目录'"
      @focus="s.tab = 1"
      @keyup.enter="search"
    /><button v-if="s.view !== '全盘'" @click="search">搜全盘</button>
  </div>
  <template v-if="!s.tab">
    <div class="categories">
      <button
        v-for="(n, i) in [1, 2, 4, 3, 6]"
        @click="
          go(1);
          s.category = n;
        "
      >
        <Icon
          :name="
            [
              'file-video-camera',
              'gallery-round',
              'document-text',
              'music-notes',
              'file-zip',
            ][i]
          "
        />{{ groups[n] }}
      </button>
    </div>
    <button v-if="video" class="continue" @click="openItem(video)">
      <img v-if="video.cover" :src="video.cover" /><Icon
        v-else
        name="file-video-camera"
      /><span
        >继续观看 · {{ video.name
        }}<small
          >上次播放至 {{ Math.floor(resume(video) / 60) }} 分
          {{ resume(video) % 60 }} 秒</small
        ></span
      >▶
    </button>
    <div class="row sync">
      <span
        >目录同步<small>{{ s.sync || "选择本地文件夹" }}</small></span
      ><button @click="act('sync')">
        {{ s.sync ? "立即同步" : "选择目录" }}
      </button>
    </div>
  </template>
  <div class="lenses" v-if="!s.view && (mobile || s.tab)">
    <button
      v-for="v in mobile
        ? ['最近', '星标', '相册', '离线', '大文件', '疑似重复']
        : ['大文件', '疑似重复']"
      @click="section(v)"
    >
      {{ v }}
    </button>
  </div>
  <div
    v-if="usual.length && !s.view && !s.folder && !s.query && !s.category"
    class="usual"
  >
    <button v-for="r in usual" @click="openItem(r)">
      <Icon name="folder" />{{ r.name }}
    </button>
  </div>
  <section class="library">
    <div v-if="lib.batch" class="row tools">
      <button @click="lib.batch = null">取消</button
      ><button class="primary" :disabled="!!s.view || s.busy" @click="paste">
        {{ lib.batch.op === "move" ? "移动" : "复制" }}
        {{ lib.batch.rows.length }} 项到当前目录
      </button>
    </div>
    <div v-if="s.mode" class="row">
      <button @click="act('cancel')">取消</button
      ><button class="primary" @click="act('paste')">
        {{ s.mode }}到当前目录
      </button>
    </div>
    <div v-if="!s.tab" class="row">
      <h3>最近更新</h3>
      <button @click="go(1)">全部文件 ›</button>
    </div>
    <div v-else-if="!lib.selecting" class="row tools">
      <select v-model="sort">
        <option
          v-for="(v, i) in [indexed ? '默认排序' : '更新时间', '名称', '大小']"
          :value="i"
        >
          {{ v }}
        </option>
      </select>
      <select v-model="s.category">
        <option v-for="(v, i) in groups" :value="i">{{ v }}</option>
      </select>
      <button @click="s.grid = !s.grid">{{ s.grid ? "列表" : "网格" }}</button>
      <button
        v-if="!lib.batch && s.view !== '离线'"
        @click="lib.selecting = true"
      >
        多选
      </button>
    </div>
    <div v-else class="row tools">
      <button
        @click="
          lib.selecting = false;
          lib.selected = [];
        "
      >
        取消
      </button>
      <button
        @click="
          lib.selected =
            lib.selected.length === visible.length ? [] : visible.slice()
        "
      >
        全选 {{ lib.selected.length }}
      </button>
      <button
        :disabled="s.busy || !lib.selected.length"
        @click="plan('copy', lib.selected)"
      >
        复制
      </button>
      <button
        :disabled="s.busy || !lib.selected.length"
        @click="plan('move', lib.selected)"
      >
        移动
      </button>
      <button
        :disabled="
          s.busy || !lib.selected.length || lib.selected.some((r) => r.folder)
        "
        @click="downloads"
      >
        下载
      </button>
    </div>
    <small v-if="s.view === '疑似重复'"
      >按文件名和大小匹配，请核对所在目录后再清理。</small
    >
    <small v-if="s.view === '大文件'"
      >按大小排列，显示 100 MB 及以上文件。</small
    >
    <small v-if="s.view === '离线'"
      >本机缓存 · 点击文件预览，更多操作可移除副本。</small
    >
    <div class="row" v-if="indexed">
      <small
        >{{ lib.scanning ? "扫描中" : lib.indexed ? "扫描完成" : "部分结果" }} ·
        {{ visible.length }} 项</small
      ><button v-if="lib.scanning" @click="stopScan">停止</button>
    </div>
    <div v-if="(s.busy || lib.scanning) && !visible.length">
      <div class="skeleton" v-for="n in 4" />
    </div>
    <div
      v-else-if="visible.length"
      :class="{
        grid: s.grid && s.tab && s.view !== '相册',
        album: s.view === '相册',
      }"
    >
      <template
        v-for="(r, i) in visible.slice(0, limit)"
        :key="s.view + ':' + r.file_id"
      >
        <h3 v-if="s.view === '相册' && (!i || day(r) !== day(visible[i - 1]))">
          {{ day(r) }}
        </h3>
        <FileRow :row="r" />
      </template>
      <button v-if="limit < visible.length" @click="limit += 80">
        显示更多
      </button>
    </div>
    <p v-else class="empty">暂无匹配的文件</p>
  </section>
  <button v-if="!s.tab" class="promo" @click="act('invite')">
    <strong>WorkBuddy</strong> 注册后申请网盘内测<img :src="buddy" />
  </button>
  <AddMenu v-if="!s.view && !lib.selecting" />
</template>
