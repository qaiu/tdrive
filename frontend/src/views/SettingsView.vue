<script setup>
import { state as s, mobile } from "../services/state";
import { lib, setAuto } from "../services/library";
import { act } from "../services/bridge";
</script>
<template>
  <div class="profile">
    <h1>我的</h1>
    <section class="identity">
      <i><Icon name="user-rounded" /></i>
      <div>
        <h3>{{ s.nick || "腾讯网盘" }}</h3>
        <small
          >{{ s.account || "设备已授权" }}　{{
            s.device === "Win32" ? "Windows" : s.device
          }}</small
        >
      </div>
    </section>
    <section>
      <h3>外观</h3>
      <div class="row themes">
        <button
          v-for="(n, i) of ['跟随系统', '浅色', '深色']"
          :class="{ primary: i === s.skin }"
          @click="act('skin', i)"
        >
          {{ n }}
        </button>
      </div>
    </section>
    <section class="directories">
      <h3>文件与同步</h3>
      <button v-if="mobile" class="line" @click="act('scan')">
        扫一扫 · 登录电脑
      </button>
      <label class="auto"
        ><input
          type="checkbox"
          :disabled="!s.sync"
          :checked="!!lib.auto && lib.auto === s.sync"
          @change="setAuto($event.target.checked)"
        />
        自动备份至网盘根目录</label
      >
      <small
        >选择同步目录（如相机相册），开启后应用在前台每 15
        分钟单向上传。按同名同大小跳过，不删除云端文件。</small
      >
      <button class="line" @click="act('selectSync')">
        同步目录　{{ s.sync || "选择文件夹" }}</button
      ><button class="line" @click="act('selectDown')">
        下载目录　{{ s.down || "每次询问" }}</button
      ><button @click="act('resetDirs')">重置目录</button>
    </section>
    <section v-if="!mobile" class="downloadSettings">
      <h3>下载偏好</h3>
      <label
        >单文件下载线程<select
          v-model.number="s.threads"
          @change="act('options')"
          :disabled="s.busy"
        >
          <option v-for="n in [1, 2, 4, 8, 16]" :value="n">{{ n }} 路</option>
        </select></label
      >
      <label
        >分段失败重试<select
          v-model.number="s.retries"
          @change="act('options')"
          :disabled="s.busy"
        >
          <option v-for="n in [0, 1, 2, 3, 4, 5]" :value="n">{{ n }} 次</option>
        </select></label
      >
      <label
        >每次下载前询问保存位置<input
          type="checkbox"
          v-model="s.ask"
          @change="act('options')"
          :disabled="s.busy"
      /></label>
      <small
        >大文件按需并行下载，服务器不支持时自动使用单路。重名文件自动编号。</small
      >
    </section>
    <section>
      <button class="line" @click="s.dialog = { type: 'about' }">
        关于 T盘　›
      </button>
    </section>
    <button class="line danger" @click="act('logout')">退出登录</button>
  </div>
</template>
