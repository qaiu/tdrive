<script setup>
import { state as s, mobile } from "../services/state";
import { act } from "../services/bridge";
</script>
<template>
  <h1>我的</h1>
  <section>
    <h3>{{ s.nick || "腾讯网盘" }}</h3>
    <small>{{ s.account || "设备已授权" }}　{{ s.device }}</small>
  </section>
  <section>
    <h3>外观</h3>
    <div class="row">
      <button
        v-for="(n, i) of ['跟随系统', '浅色', '深色']"
        :class="{ primary: i === s.skin }"
        @click="act('skin', i)"
      >
        {{ n }}
      </button>
    </div>
  </section>
  <section v-if="mobile">
    <h3>文件与同步</h3>
    <button class="line" @click="act('selectSync')">
      同步目录　{{ s.sync || "选择文件夹" }}</button
    ><button class="line" @click="act('selectDown')">
      下载目录　{{ s.down || "每次询问" }}</button
    ><button @click="act('resetDirs')">重置目录</button>
  </section>
  <section>
    <button class="line" @click="s.dialog = { type: 'about' }">
      关于 T盘　›
    </button>
  </section>
  <button class="line danger" @click="act('logout')">退出登录</button>
</template>
