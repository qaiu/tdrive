<script setup>
import { ref, onUnmounted } from "vue";
import { state as s } from "../services/state";
import { finishLogin } from "../services/desktop";
import cloud from "../cloud.png";
const modes = ["微信 / 浏览器扫码", "T盘 APP 扫码"];
const mode = ref(0),
  img = ref(""),
  pin = ref(""),
  status = ref(""),
  busy = ref(false),
  remaining = ref(0);
let epoch = 0,
  clock;
function clear() {
  clearInterval(clock);
  img.value = pin.value = "";
  remaining.value = 0;
}
async function stop() {
  epoch++;
  clear();
  status.value = "";
  await window.go?.main.App.CancelLogin();
  busy.value = false;
}
onUnmounted(() => {
  epoch++;
  clear();
});
async function begin(n, browser = false) {
  if (busy.value) return;
  busy.value = true;
  const id = ++epoch;
  clear();
  mode.value = n;
  status.value = "正在获取授权码…";
  try {
    const api = window.go.main.App;
    const info = n ? await api.PairStart() : await api.Login(browser);
    const qr = await import("qrcode");
    if (epoch !== id) return;
    img.value = await qr.default.toDataURL(info.qr, { width: 270, margin: 3 });
    pin.value = info.code;
    const end = Date.now() + info.ttl * 1000;
    remaining.value = info.ttl;
    clock = setInterval(
      () =>
        (remaining.value = Math.max(0, Math.ceil((end - Date.now()) / 1000))),
      1000,
    );
    status.value = n
      ? "手机首页扫码，输入本机确认码"
      : "请在腾讯授权页核对授权码";
    while (epoch === id && Date.now() < end) {
      await new Promise((r) => setTimeout(r, 1800));
      if (epoch !== id) return;
      const result = await (n ? api.PairPoll() : api.Poll());
      if (epoch !== id) return;
      if (result === "wait") continue;
      clear();
      return await finishLogin(result);
    }
    throw Error("二维码已过期");
  } catch (e) {
    if (id === epoch) {
      status.value = String(e);
      clear();
    }
  } finally {
    if (id === epoch) busy.value = false;
  }
}
</script>
<template>
  <div class="login">
    <section>
      <img :src="cloud" />
      <h1>T盘</h1>
      <div class="row">
        <button
          v-for="(title, i) in modes"
          :class="{ active: mode === i }"
          @click="
            async () => {
              if (busy) await stop();
              await begin(i);
            }
          "
        >
          {{ title }}
        </button>
      </div>
      <img v-if="img" class="qr" :src="img" alt="登录二维码" />
      <button v-if="!busy" class="primary" @click="begin(mode)">
        获取二维码
      </button>
      <p v-if="pin">
        <strong>{{ pin }}</strong> · {{ remaining }} 秒
      </p>
      <small>{{ status || s.status || "授权后可管理你的腾讯网盘文件" }}</small>
      <small v-if="mode"
        >与手机共享同一份读写凭证，仅在可信电脑使用。中转服务仅接收密文。</small
      >
      <button v-if="busy" @click="stop">取消登录</button>
      <button v-else @click="begin(0, true)">在本机浏览器授权</button>
    </section>
  </div>
</template>
<style scoped>
.login section {
  width: 450px;
  max-width: 95vw;
}
.login img {
  width: 56px;
}
.login .qr {
  width: 216px;
  display: block;
  margin: 14px auto;
  border-radius: 18px;
}
.login button {
  margin: 10px 0;
}
</style>
