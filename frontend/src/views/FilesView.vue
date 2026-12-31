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
  jump,
} from "../services/library";
import { thumbnail } from "../services/preview";
import { extraThumb } from "../services/library";
import cloud from "../cloud.png";
import AddMenu from "../components/AddMenu.vue";
import FileRow from "../components/FileRow.vue";
import buddy from "../buddy.svg";
const activeJobs = computed(() =>
  s.jobs.filter((j) => ["传输中", "等待中", "处理中", "保存中"].includes(j.state)).length,
);
const sortKey = ref("time"),
  sortDir = ref(-1);
function sortBy(key) {
  if (sortKey.value === key) sortDir.value = -sortDir.value;
  else {
    sortKey.value = key;
    sortDir.value = key === "name" ? 1 : -1;
  }
}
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
  if (!mobile) {
    const dir = sortDir.value;
    const key = sortKey.value;
    rows.sort((a, b) => {
      if (a.folder !== b.folder) return a.folder ? -1 : 1;
      if (key === "name") return dir * a.name.localeCompare(b.name, "zh-CN");
      if (key === "size") return dir * (Number(a.size || 0) - Number(b.size || 0));
      return dir * (Number(a.modify_time || 0) - Number(b.modify_time || 0));
    });
    return rows;
  }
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
function clock(t) {
  const p = (v) => String(v).padStart(2, "0");
  t = Math.max(0, Math.floor(t || 0));
  return t >= 3600
    ? `${Math.floor(t / 3600)}:${p(Math.floor((t % 3600) / 60))}:${p(t % 60)}`
    : `${p(Math.floor(t / 60))}:${p(t % 60)}`;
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
    <button v-if="mobile && (s.folder || s.view)" @click="back">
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
      v-if="mobile && !s.tab && !s.folder && !s.view"
      class="bell"
      title="传输"
      aria-label="传输"
      @click="go(2)"
    >
      <Icon name="bell" /><i v-if="activeJobs" class="bell-dot"></i>
    </button>
    <button
      v-if="(!s.view || indexed) && !(mobile && !s.tab && !s.folder)"
      title="刷新"
      @click="indexed ? scan() : act('refresh')"
    >
      <Icon name="refresh" />
    </button>
    <template v-if="!mobile && !s.view"
      ><button class="primary upload-btn" @click="act('upload')">
        <Icon name="upload" /> 上传</button
      ><button class="soft" @click="act('mkdir')">
        <Icon name="folder-plus" /> 新建文件夹</button
      ></template
    >
  </header>
  <nav v-if="!mobile && s.folder && !s.view" class="crumbs" aria-label="路径">
    <button @click="act('root')">全部文件</button>
    <template v-for="(d, i) in lib.path" :key="d.file_id">
      <span>›</span>
      <button v-if="i < lib.path.length - 1" @click="jump(lib.path.slice(0, i + 1))">{{ d.name }}</button>
      <b v-else>{{ d.name }}</b>
    </template>
  </nav>
  <div class="row query" v-if="mobile">
    <input
      class="search"
      v-model="s.query"
      :placeholder="s.view ? '搜索' + s.view : '搜索当前目录'"
      @focus="s.tab = 1"
      @keyup.enter="search"
    /><button v-if="s.view !== '全盘'" @click="search">搜全盘</button>
  </div>
  <div v-if="s.view === '回收站'" class="trash-note">
    <Icon name="trash-bin-trash" />
    <h3>回收站</h3>
    <p>当前版本还没有接入网盘回收站接口，删除的文件无法在这里查看或还原。</p>
  </div>
  <template v-else-if="!s.tab">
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
      /><span class="continue-text"
        ><b>继续观看</b>{{ video.name
        }}<small
          >已看 {{ clock(resume(video)) }}</small
        ></span
      ><i class="continue-play" aria-hidden="true">▶</i>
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
  <template
    v-if="usual.length && !s.view && !s.folder && !s.query && !s.category && (s.tab || !mobile)"
  >
    <h3 class="usual-title">常用文件夹</h3>
    <div class="usual">
      <button v-for="(r, i) in usual" :key="r.file_id" :class="'tone' + i" @click="openItem(r)">
        <span class="folder3d" aria-hidden="true"><i></i><b></b></span>{{ r.name }}
      </button>
    </div>
  </template>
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
      <span v-if="!mobile" class="viewtoggle" role="group" aria-label="视图">
        <button :class="{ on: s.grid }" title="网格" aria-label="网格视图" @click="s.grid = true"><Icon name="grid-2" /></button>
        <button :class="{ on: !s.grid }" title="列表" aria-label="列表视图" @click="s.grid = false"><Icon name="list" /></button>
      </span>
      <button v-else @click="s.grid = !s.grid">{{ s.grid ? "列表" : "网格" }}</button>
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
      v-if="!mobile && visible.length && !(s.grid && s.tab) && s.view !== '相册' && s.view !== '回收站'"
      class="cols"
    >
      <button class="c-name" @click="sortBy('name')">名称 <i v-if="sortKey === 'name'">{{ sortDir > 0 ? "↑" : "↓" }}</i></button>
      <button class="c-size" @click="sortBy('size')">大小 <i v-if="sortKey === 'size'">{{ sortDir > 0 ? "↑" : "↓" }}</i></button>
      <button class="c-date" @click="sortBy('time')">修改时间 <i v-if="sortKey === 'time'">{{ sortDir > 0 ? "↑" : "↓" }}</i></button>
      <span class="c-more"></span>
    </div>
    <div
      v-if="visible.length && s.view !== '回收站'"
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
    <p v-else-if="s.view !== '回收站'" class="empty">暂无匹配的文件</p>
  </section>
  <button v-if="!s.tab" class="promo" @click="act('invite')">
    <strong>WorkBuddy</strong> 注册后申请网盘内测<img :src="buddy" />
  </button>
  <AddMenu v-if="!s.view && !lib.selecting" />
</template>
