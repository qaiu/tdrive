<script setup>
import { state as s, mobile } from "../services/state";
import { lib, setAuto } from "../services/library";
import { act } from "../services/bridge";
import { ref, watch } from "vue";
const broken = ref(false);
watch(
  () => s.avatar,
  () => (broken.value = false),
);
</script>
<template>
  <div class="profile">
    <h1>我的</h1>
    <section class="identity">
      <img
        v-if="s.avatar && !broken"
        class="avatar"
        :src="s.avatar"
        alt=""
        referrerpolicy="no-referrer"
        @error="broken = true"
      />
      <i v-else><Icon name="user-rounded" /></i>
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
    <section class="downloadSettings">
      <h3>下载偏好</h3>
      <label
        >下载引擎<select
          v-model="s.builtin"
          :disabled="s.busy || !s.engines.aria"
          @change="
            mobile ? act('useBuiltin', Number(s.builtin)) : act('engine')
          "
        >
          <option :value="false">
            {{ s.engines.aria ? "aria2 优先" : "内置分段" }}
          </option>
          <option v-if="s.engines.aria" :value="true">内置分段</option>
        </select></label
      >
      <template v-if="!mobile">
        <label
          >同时下载<select
            v-model.number="s.concurrent"
            @change="act('engine')"
          >
            <option v-for="n in 6" :value="n">{{ n }} 个文件</option>
          </select></label
        >
        <label v-if="!s.builtin && s.engines.aria"
          >限速预算<select v-model.number="s.rate" @change="act('engine')">
            <option :value="0">不限速</option>
            <option v-for="n in [1, 2, 5, 10, 20, 50, 100]" :value="n * 1024">
              {{ n }} MiB/s
            </option>
          </select></label
        >
        <small v-if="s.rate"
          >按最大并发数平均分配，单任务最高
          {{
            Math.floor(s.rate / s.concurrent)
          }}
          KiB/s。下次启动任务时生效。</small
        >
      </template>
      <label v-if="!mobile || (s.engines.aria && !s.builtin)"
        >单文件下载线程<select
          v-model.number="s.threads"
          @change="mobile ? act('threads', s.threads) : act('options')"
          :disabled="s.busy"
        >
          <option v-for="n in [1, 2, 4, 8, 16]" :value="n">{{ n }} 路</option>
        </select></label
      >
      <label v-if="!mobile"
        >分段失败重试<select
          v-model.number="s.retries"
          @change="act('options')"
          :disabled="s.busy"
        >
          <option v-for="n in [0, 1, 2, 3, 4, 5]" :value="n">{{ n }} 次</option>
        </select></label
      >
      <label v-if="!mobile"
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
