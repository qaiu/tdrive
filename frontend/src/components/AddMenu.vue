<script setup>
import { nextTick, ref } from "vue";
import { state as s } from "../services/state";
import { act } from "../services/bridge";

const trigger = ref();
const first = ref();

async function toggle() {
  s.addOpen = !s.addOpen;
  await nextTick();
  (s.addOpen ? first : trigger).value?.focus({ preventScroll: true });
}

function select(action) {
  s.addOpen = false;
  act(action);
}
</script>

<template>
  <div class="add-space" @keydown.esc.stop="s.addOpen && toggle()">
    <div v-if="s.addOpen" class="dismiss" @click="toggle"></div>
    <div
      class="add-anchor"
      @focusout="
        !$event.currentTarget.contains($event.relatedTarget) &&
        $event.relatedTarget &&
        (s.addOpen = false)
      "
    >
      <div v-if="s.addOpen" class="choices" id="add-choices">
        <button ref="first" @click="select('mkdir')">
          <Icon name="folder-plus" />新建文件夹
        </button>
        <button @click="select('folderUpload')">
          <Icon name="folder-up" />上传文件夹
        </button>
        <button @click="select('upload')">
          <Icon name="upload" />上传文件
        </button>
      </div>
      <button
        ref="trigger"
        class="add-button"
        :aria-expanded="s.addOpen"
        :aria-label="s.addOpen ? '关闭新增菜单' : '新增'"
        aria-controls="add-choices"
        :disabled="s.busy"
        @click="toggle"
      >
        <svg width="30" height="30" viewBox="0 0 24 24" aria-hidden="true">
          <path
            d="M4 12h16M12 4v16"
            stroke="currentColor"
            stroke-width="2"
            stroke-linecap="round"
          />
        </svg>
      </button>
    </div>
  </div>
</template>

<style scoped>
.add-space {
  height: 66px;
}
.dismiss {
  position: fixed;
  inset: 0;
  background: #091e401a;
  z-index: 3;
}
.add-anchor {
  position: fixed;
  right: 32px;
  bottom: 30px;
  z-index: 4;
}
.mobile .add-anchor {
  right: 20px;
  bottom: calc(88px + env(safe-area-inset-bottom, 0px));
}
.add-button {
  display: grid;
  place-items: center;
  padding: 0;
  width: 56px;
  height: 56px;
  color: white;
  border-radius: 20px;
  background: linear-gradient(145deg, #588cff, #284ee6);
  box-shadow:
    0 7px 18px #244dd64d,
    inset 0 1px 1px #ffffff59;
}
.add-button:hover {
  filter: brightness(1.08);
}
.add-button svg {
  transition: transform 0.18s ease;
}
.add-button[aria-expanded="true"] svg {
  transform: rotate(45deg);
}
.choices {
  position: absolute;
  bottom: calc(100% + 14px);
  right: 0;
  background: var(--panel);
  padding: 7px;
  border-radius: 20px;
  box-shadow: 0 12px 44px #07193930;
}
.choices button {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 168px;
  min-height: 50px;
}
.choices svg {
  color: var(--blue);
}
</style>
