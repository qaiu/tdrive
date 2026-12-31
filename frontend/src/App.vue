<script setup>
import Actions from "./components/Actions.vue";
import { action, section, lib, jump } from "./services/library";
import Login from "./components/Login.vue";
import WindowBar from "./components/WindowBar.vue";
import Preview from "./components/Preview.vue";
import AgentChat from "./components/AgentChat.vue";
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from "vue";
import { state as s, go, mobile } from "./services/state";
import { start, act } from "./services/bridge";
import FilesView from "./views/FilesView.vue";
import TransfersView from "./views/TransfersView.vue";
import SettingsView from "./views/SettingsView.vue";
import cloud from "./cloud.png";
const windows = !mobile && /Win/.test(navigator.platform);
const mac = !mobile && /Mac/.test(navigator.platform);
onMounted(start);

const activeJobs = computed(
  () =>
    s.jobs.filter((j) => ["传输中", "等待中", "处理中", "保存中"].includes(j.state))
      .length,
);
const nav = computed(() => [
  { label: "首页", icon: "home-smile", on: s.tab === 0 && !s.view, run: () => go(0) },
  { label: "全部文件", icon: "folder-with-files", on: s.tab === 1 && !s.view, run: () => go(1) },
  { label: "最近使用", icon: "clock-circle", on: s.view === "最近", run: () => section("最近") },
  { label: "星标", icon: "star", on: s.view === "星标", run: () => section("星标") },
  { divider: true },
  { label: "传输列表", icon: "transfer-vertical", on: s.tab === 2, run: () => go(2), badge: activeJobs.value },
  { label: "同步备份", icon: "refresh-circle", on: s.view === "同步备份", run: () => go(3) },
  { label: "回收站", icon: "trash-bin-trash", on: s.view === "回收站", run: () => section("回收站") },
]);
const mobilePages = [
  ["首页", "home-smile"],
  ["文件", "folder-with-files"],
  ["传输", "transfer-vertical"],
  ["我的", "user-rounded"],
];

// Back / forward history across tabs, views and folders.
const history = [];
let cursor = -1;
let replaying = false;
const canBack = ref(false),
  canForward = ref(false);
const snapshot = () => ({
  tab: s.tab,
  view: s.view,
  path: lib.path.map((p) => ({ ...p })),
});
const same = (a, b) =>
  a.tab === b.tab &&
  a.view === b.view &&
  a.path.map((p) => p.file_id).join("/") === b.path.map((p) => p.file_id).join("/");
watch(
  () => [s.tab, s.view, lib.path.map((p) => p.file_id).join("/"), s.online],
  () => {
    if (!s.online) {
      history.length = 0;
      cursor = -1;
    } else if (!replaying) {
      const snap = snapshot();
      if (cursor < 0 || !same(history[cursor], snap)) {
        history.splice(cursor + 1);
        history.push(snap);
        if (history.length > 60) history.shift();
        cursor = history.length - 1;
      }
    }
    replaying = false;
    canBack.value = cursor > 0;
    canForward.value = cursor >= 0 && cursor < history.length - 1;
  },
  { immediate: true },
);
async function travel(step) {
  const target = history[cursor + step];
  if (!target) return;
  cursor += step;
  replaying = true;
  const here = lib.path.map((p) => p.file_id).join("/");
  const there = target.path.map((p) => p.file_id).join("/");
  if (here !== there) jump(target.path);
  s.tab = target.tab;
  await nextTick();
  s.view = target.view;
  canBack.value = cursor > 0;
  canForward.value = cursor < history.length - 1;
}

const searchBox = ref();
function hotkey(e) {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") {
    e.preventDefault();
    searchBox.value?.focus();
    searchBox.value?.select();
  }
}
onMounted(() => window.addEventListener("keydown", hotkey));
onUnmounted(() => window.removeEventListener("keydown", hotkey));
function searchAll() {
  const q = s.query;
  section("全盘");
  s.query = q;
}
const avatarBroken = ref(false);
watch(
  () => s.avatar,
  () => (avatarBroken.value = false),
);
</script>
<template>
  <div :class="{ mobile, windows, mac, desktop: !mobile }">
    <WindowBar v-if="windows" />
    <Login v-if="!s.online" />
    <template v-else>
      <nav v-if="!mobile">
        <strong class="logo"><img draggable="false" :src="cloud" />T盘</strong>
        <template v-for="(item, i) in nav" :key="i">
          <hr v-if="item.divider" class="nav-divider" />
          <button
            v-else
            :class="{ active: item.on }"
            @click="
              lib.selecting = false;
              lib.selected = [];
              item.run();
            "
          >
            <Icon :name="item.icon" />{{ item.label }}
            <span v-if="item.badge" class="badge">{{ item.badge > 99 ? "99+" : item.badge }}</span>
          </button>
        </template>
        <div class="nav-user">
          <button class="who" title="我的" @click="go(3)" :class="{ active: s.tab === 3 && !s.view }">
            <img
              v-if="s.avatar && !avatarBroken"
              :src="s.avatar"
              alt=""
              referrerpolicy="no-referrer"
              @error="avatarBroken = true"
            />
            <i v-else class="avatar-fallback"><Icon name="user-rounded" /></i>
            <span>{{ s.nick || "腾讯网盘" }}</span>
          </button>
          <button class="gear" title="设置" aria-label="设置" @click="go(3)">
            <Icon name="settings" />
          </button>
        </div>
      </nav>
      <nav v-else>
        <button
          v-for="([p, icon], i) in mobilePages"
          :class="{ active: s.tab === i && !s.view }"
          @click="
            lib.selecting = false;
            lib.selected = [];
            go(i);
          "
        >
          <Icon :name="icon" />{{ p }}
        </button>
      </nav>
      <main>
        <div v-if="!mobile" class="topbar">
          <div class="navbtns">
            <button title="后退" aria-label="后退" :disabled="!canBack" @click="travel(-1)">
              <Icon name="arrow-left" />
            </button>
            <button title="前进" aria-label="前进" :disabled="!canForward" @click="travel(1)">
              <Icon name="arrow-right" />
            </button>
          </div>
          <label class="topsearch">
            <Icon name="magnifer" />
            <input
              ref="searchBox"
              v-model="s.query"
              placeholder="搜索网盘文件"
              @focus="s.tab === 0 && (s.tab = 1)"
              @keyup.enter="searchAll"
            />
            <kbd>{{ mac ? "⌘" : "Ctrl" }} K</kbd>
          </label>
          <div class="topspace"></div>
        </div>
        <aside v-if="s.status" class="status" :class="{ busy: s.busy }">
          <i v-if="s.busy" class="spinner"></i>{{ s.status }}
        </aside>
        <FilesView v-if="s.tab < 2 || s.view === '回收站'" /><TransfersView
          v-else-if="s.tab === 2"
        /><SettingsView v-else />
      </main>
      <AgentChat />
    </template>
    <div class="veil" v-if="s.dialog" @click.self="s.dialog = null">
      <section :class="{ viewer: s.dialog.type === 'preview' }">
        <button style="float: right" @click="s.dialog = null">关闭</button>
        <template v-if="s.dialog.type === 'preview'"
          ><button @click="action('download', s.dialog.row)">下载</button>
          <button @click="action('external', s.dialog.row)">
            用其他应用打开
          </button>
          <h3>{{ s.dialog.row.name }}</h3>
          <Preview :row="s.dialog.row"
        /></template>
        <template v-else-if="s.dialog.type === 'about'"
          ><h3>关于 T盘 · 0.9.1</h3>
          <p>
            T盘是独立开发的第三方客户端，基于腾讯网盘接口开发，与腾讯及腾讯网盘官方无隶属或合作关系，未经官方认证或背书。
          </p>
          <p>首页包含 WorkBuddy 推广邀请，内测资格以官方审核为准。</p>
          <small>Solar · 480 Design · CC BY 4.0</small></template
        >
        <Actions
          v-else-if="
            ['actions', 'forget', 'zipAsk', 'zip'].includes(s.dialog.type)
          "
        />
        <form v-else @submit.prevent="act('submit')">
          <h3>{{ s.dialog.type === "rename" ? "重命名" : "新建文件夹" }}</h3>
          <input autofocus v-model="s.dialog.value" required /><button
            class="primary"
          >
            确定</button
          ><small>{{ s.status }}</small>
        </form>
      </section>
    </div>
  </div>
</template>
