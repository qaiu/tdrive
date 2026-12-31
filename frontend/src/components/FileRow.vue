<script setup>
import { ref, computed, watch, onMounted, onUnmounted } from "vue";
import { thumbnail } from "../services/preview";
import {
  extraThumb,
  lib,
  mark,
  openItem,
  menu,
  has,
} from "../services/library";
import { act } from "../services/bridge";
import { state as s, mobile } from "../services/state";
import { format, size } from "../services/formats";
const props = defineProps({ row: Object });
const type = computed(() => format(props.row));
const date = computed(() => {
  const n = Number(props.row.modify_time);
  return n ? new Date(n < 1e11 ? n * 1000 : n).toLocaleDateString("zh-CN") : "";
});
const el = ref();
let observer;
function observeRow() {
  observer?.disconnect();
  if (props.row.cover || ![1, 2, 4].includes(type.value[0])) return;
  observer = new IntersectionObserver((entries) => {
    if (entries.some((e) => e.isIntersecting)) {
      observer.disconnect();
      if (mobile) {
        if (props.row.index != null) act("thumb", props.row.index);
        else if (!props.row.offline) extraThumb(props.row);
      } else thumbnail(props.row, () => el.value?.isConnected);
    }
  });
  observer.observe(el.value);
}
onMounted(observeRow);
watch(() => props.row, observeRow, { flush: "post" });
onUnmounted(() => observer?.disconnect());
</script>
<template>
  <div class="file" ref="el" @contextmenu.prevent="menu(row)">
    <input
      class="check"
      type="checkbox"
      v-if="lib.selecting"
      :checked="has(lib.selected, row)"
      @change="mark(row)"
    />
    <button class="entry" @click="openItem(row)">
      <img v-if="row.cover" :src="row.cover" class="tile" />
      <i v-else class="tile" :style="{ background: type[2] }"
        ><Icon :name="type[1]"
      /></i>
      <span :title="row.name"
        >{{ has(lib.stars, row) ? "★ " : "" }}{{ row.name
        }}<small v-if="mobile || s.grid || row.path"
          >{{
            row.path ? "/" + row.path.map((d) => d.name).join("/") + " · " : ""
          }}{{ date }}　{{ row.folder ? "文件夹" : size(row.size) }}</small
        ></span
      >
    </button>
    <template v-if="!mobile && (!s.grid || !s.tab) && s.view !== '相册'">
      <small class="bytes">{{ row.folder ? "—" : size(row.size) }}</small><small
        class="date"
        >{{ date }}</small
      >
    </template>
    <button
      v-if="!lib.selecting"
      class="more"
      aria-label="文件操作"
      @click="menu(row)"
    >
      •••
    </button>
  </div>
</template>
