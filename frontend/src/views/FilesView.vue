<script setup>
import { computed, ref } from "vue";
import { state as s, go, mobile } from "../services/state";
import { act } from "../services/bridge";
import { groups, format } from "../services/formats";
import FileRow from "../components/FileRow.vue";
import buddy from "../buddy.svg";
const sort = ref(0);
const visible = computed(() => {
  const rows = s.rows.filter(
    (r) =>
      r.name.toLowerCase().includes(s.query.toLowerCase()) &&
      (!s.category || format(r)[0] === s.category),
  );
  if (!s.tab) return rows.slice(0, 6);
  if (sort.value === 1) rows.sort((a, b) => a.name.localeCompare(b.name));
  if (sort.value === 2) rows.sort((a, b) => Number(b.size) - Number(a.size));
  return rows;
});
function select(i) {
  go(1);
  s.category = i;
}
</script>
<template>
  <header>
    <button v-if="s.folder" @click="act('up')">
      <Icon name="arrow-left" />
    </button>
    <h1>{{ s.folder || (s.tab ? "全部文件" : "首页") }}</h1>
    <button v-if="s.folder" @click="act('root')">根目录</button
    ><button title="刷新" @click="act('refresh')">
      <Icon name="refresh" />
    </button>
    <button class="primary" @click="act('upload')">上传文件</button>
  </header>
  <input
    class="search"
    v-model="s.query"
    placeholder="搜索当前目录"
    @focus="s.tab = 1"
  />
  <template v-if="!s.tab">
    <button class="promo" @click="act('invite')">
      <div>
        <strong>WorkBuddy</strong>
        <p>注册后申请腾讯网盘内测</p>
        受邀注册　›
      </div>
      <img :src="buddy" />
    </button>
    <section v-if="mobile" class="row">
      <span
        >目录同步<small>{{ s.sync || "选择手机上的文件夹" }}</small></span
      ><button @click="act('sync')">
        {{ s.sync ? "立即同步" : "选择目录" }}
      </button>
    </section>
    <div class="categories">
      <button
        v-for="(label, i) in groups.slice(1)"
        :key="label"
        @click="select(i + 1)"
      >
        <Icon
          :name="
            [
              'file-video-camera',
              'gallery-round',
              'music-notes',
              'document-text',
              'box',
            ][i]
          "
        />{{ label }}
      </button>
    </div>
  </template>
  <section>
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
    <div v-else class="row tools">
      <select v-model="sort">
        <option v-for="(v, i) in ['更新时间', '名称', '大小']" :value="i">
          {{ v }}
        </option>
      </select>
      <select v-model="s.category">
        <option v-for="(v, i) in groups" :value="i">{{ v }}</option>
      </select>
      <button @click="s.grid = !s.grid">
        {{ s.grid ? "列表" : "网格" }}</button><button @click="act('add')">
        {{ mobile ? "新增" : "新建文件夹" }}
      </button>
    </div>
    <div v-if="s.busy && !s.rows.length">
      <div class="skeleton" v-for="n in 4" />
    </div>
    <div v-else-if="visible.length" :class="{ grid: s.grid && s.tab }">
      <FileRow v-for="r of visible" :key="r.file_id + ':' + r.index" :row="r" />
    </div>
    <p class="empty" v-else>当前目录没有匹配的文件</p>
  </section>
</template>
