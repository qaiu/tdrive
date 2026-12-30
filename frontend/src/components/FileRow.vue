<script setup>
import { ref, computed, watch, onMounted, onUnmounted } from "vue";
import { thumbnail } from "../services/preview";
import { act } from "../services/bridge";
import { mobile } from "../services/state";
import { format, size } from "../services/formats";
const props = defineProps({ row: Object });
const type = computed(() => format(props.row));
const date = computed(() => {
  const n = Number(props.row.modify_time);
  return n ? new Date(n < 1e11 ? n * 1000 : n).toLocaleDateString() : "";
});
const el = ref();
let observer;
function observeRow() {
  observer?.disconnect();
  if (props.row.cover || ![1, 2, 4].includes(type.value[0])) return;
  observer = new IntersectionObserver((entries) => {
    if (entries.some((e) => e.isIntersecting)) {
      observer.disconnect();
      if (mobile) act("thumb", props.row.index);
      else thumbnail(props.row, () => el.value?.isConnected);
    }
  });
  observer.observe(el.value);
}
onMounted(observeRow);
if (!mobile) watch(() => props.row, observeRow, { flush: "post" });
onUnmounted(() => observer?.disconnect());
</script>
<template>
  <div class="file" ref="el" @contextmenu.prevent="act('actions', row.index)">
    <button class="entry" @click="act('open', row.index)">
      <img v-if="row.cover" :src="row.cover" class="tile" />
      <i v-else class="tile" :style="{ background: type[2] }"
        ><Icon :name="type[1]"
      /></i>
      <span :title="row.name"
        >{{ row.name
        }}<small
          >{{ date }}　{{ row.folder ? "文件夹" : size(row.size) }}</small
        ></span
      >
    </button>
    <button
      class="more"
      aria-label="文件操作"
      @click="act('actions', row.index)"
    >
      •••
    </button>
  </div>
</template>
