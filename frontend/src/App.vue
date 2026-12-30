<script setup>
import WindowBar from "./components/WindowBar.vue";
import Preview from "./components/Preview.vue";
import { onMounted } from "vue";
import { state as s, go, mobile } from "./services/state";
import { start, act } from "./services/bridge";
import FilesView from "./views/FilesView.vue";
import TransfersView from "./views/TransfersView.vue";
import SettingsView from "./views/SettingsView.vue";
import cloud from "./cloud.png";
const windows = !mobile && /Win/.test(navigator.platform);
const pages = ["首页", "文件", "传输", "我的"];
const actions = {
  download: "下载到本机",
  rename: "重命名",
  copy: "复制",
  move: "移动",
  delete: "删除",
};
function choose(a) {
  const i = s.dialog.row.index;
  s.dialog = null;
  act(a, i);
}
onMounted(start);
</script>
<template>
  <div :class="{ mobile, windows }">
    <WindowBar v-if="windows" />
    <div v-if="!s.online" class="login">
      <section>
        <img :src="cloud" />
        <h1>T盘</h1>
        <p>腾讯网盘第三方桌面客户端</p>
        <p v-if="s.code">
          请在浏览器核对授权码<br /><strong>{{ s.code }}</strong>
        </p>
        <button class="primary" :disabled="s.busy" @click="act('login')">
          {{ s.busy ? "正在等待授权…" : "使用浏览器授权" }}
        </button>
        <small>{{ s.status || "授权后可管理你的网盘文件" }}</small>
      </section>
    </div>
    <template v-else>
      <nav>
        <strong class="logo"><img draggable="false" :src="cloud" />T盘</strong
        ><button
          v-for="(p, i) in pages"
          :class="{ active: s.tab === i }"
          @click="go(i)"
        >
          <Icon
            :name="
              [
                'home-smile',
                'folder-with-files',
                'transfer-vertical',
                'user-rounded',
              ][i]
            "
          />{{ p }}
        </button>
      </nav>
      <main>
        <aside v-if="s.status">{{ s.status }}</aside>
        <FilesView v-if="s.tab < 2" /><TransfersView
          v-else-if="s.tab === 2"
        /><SettingsView v-else />
      </main>
    </template>
    <div class="veil" v-if="s.dialog" @click.self="s.dialog = null">
      <section :class="{ viewer: s.dialog.type === 'preview' }">
        <button style="float: right" @click="s.dialog = null">关闭</button>
        <template v-if="s.dialog.type === 'preview'"
          ><button @click="choose('download')">下载</button>
          <h3>{{ s.dialog.row.name }}</h3>
          <Preview :row="s.dialog.row"
        /></template>
        <template v-else-if="s.dialog.type === 'about'"
          ><h3>关于 T盘 · 0.6.1</h3>
          <p>
            T盘是独立开发的第三方客户端，基于腾讯网盘接口开发，与腾讯及腾讯网盘官方无隶属或合作关系，未经官方认证或背书。
          </p>
          <p>首页包含 WorkBuddy 推广邀请，内测资格以官方审核为准。</p>
          <small>Solar · 480 Design · CC BY 4.0</small></template
        >
        <template v-else-if="s.dialog.type === 'actions'"
          ><h3>{{ s.dialog.row.name }}</h3>
          <template v-for="(label, a) in actions"
            ><button
              class="line"
              v-if="!(s.dialog.row.folder && a === 'download')"
              @click="choose(a)"
            >
              {{ label }}
            </button></template
          ></template
        >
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
