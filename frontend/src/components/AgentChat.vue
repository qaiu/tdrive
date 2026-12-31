<script setup>
import { nextTick, ref } from "vue";
import { mobile } from "../services/state";
import { agentConfig, askAgent } from "../services/agent";
const open = ref(false);
const draft = ref("");
const busy = ref(false);
const list = ref();
const input = ref();
const messages = ref([
  {
    role: "assistant",
    content: "你好，我是 T盘助手。可以帮你查找文件、整理传输任务。当前为示例模式，等待接入真正的 Agent。",
  },
]);
async function scroll() {
  await nextTick();
  list.value?.scrollTo({ top: list.value.scrollHeight, behavior: "smooth" });
}
async function toggle() {
  open.value = !open.value;
  if (open.value) {
    await nextTick();
    input.value?.focus();
    scroll();
  }
}
async function send() {
  const text = draft.value.trim();
  if (!text || busy.value) return;
  messages.value.push({ role: "user", content: text });
  draft.value = "";
  busy.value = true;
  scroll();
  try {
    const reply = await askAgent(
      messages.value.map(({ role, content }) => ({ role, content })),
    );
    messages.value.push({ role: "assistant", content: reply || "（没有回复）" });
  } catch (e) {
    messages.value.push({ role: "assistant", content: "出错了：" + String(e.message || e), error: true });
  } finally {
    busy.value = false;
    scroll();
  }
}
function clear() {
  messages.value = messages.value.slice(0, 1);
}
</script>
<template>
  <div class="agent" :class="{ mobile, open }">
    <transition name="pop">
      <section v-if="open" class="agent-panel" role="dialog" aria-label="T盘助手">
        <header class="agent-head">
          <span class="agent-logo">✦</span>
          <div>
            <strong>T盘助手</strong>
            <small>{{ agentConfig.provider === "echo" ? "示例模式 · 待接入 Agent" : "已连接 " + agentConfig.provider }}</small>
          </div>
          <button title="清空对话" aria-label="清空对话" @click="clear">⌫</button>
          <button title="收起" aria-label="收起助手" @click="open = false">—</button>
        </header>
        <div ref="list" class="agent-list">
          <div
            v-for="(m, i) in messages"
            :key="i"
            class="bubble"
            :class="[m.role, { error: m.error }]"
          >
            {{ m.content }}
          </div>
          <div v-if="busy" class="bubble assistant typing"><i></i><i></i><i></i></div>
        </div>
        <form class="agent-input" @submit.prevent="send">
          <input
            ref="input"
            v-model="draft"
            maxlength="2000"
            placeholder="问问 T盘助手…"
            aria-label="输入消息"
          />
          <button class="send" :disabled="busy || !draft.trim()" aria-label="发送">
            <svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true">
              <path d="M3 11.5 21 3l-8.5 18-2.2-7.3z" fill="currentColor" />
            </svg>
          </button>
        </form>
      </section>
    </transition>
    <button
      class="agent-toggle"
      :aria-expanded="open"
      :title="open ? '收起助手' : 'T盘助手'"
      aria-label="T盘助手"
      @click="toggle"
    >
      <svg v-if="!open" viewBox="0 0 24 24" width="26" height="26" aria-hidden="true">
        <path
          d="M4 6.5A3.5 3.5 0 0 1 7.5 3h9A3.5 3.5 0 0 1 20 6.5v6a3.5 3.5 0 0 1-3.5 3.5H10l-4.5 4v-4A3.5 3.5 0 0 1 4 12.5z"
          fill="currentColor"
        />
        <circle cx="9" cy="9.5" r="1.2" fill="#fff" />
        <circle cx="12.5" cy="9.5" r="1.2" fill="#fff" />
        <circle cx="16" cy="9.5" r="1.2" fill="#fff" />
      </svg>
      <svg v-else viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">
        <path d="M6 6l12 12M18 6 6 18" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" />
      </svg>
    </button>
  </div>
</template>
<style scoped>
.agent {
  position: fixed;
  right: 104px;
  bottom: 30px;
  z-index: 6;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 12px;
}
.agent.mobile {
  right: 88px;
  bottom: calc(var(--bottom-nav, 60px) + 12px);
}
.agent-toggle {
  display: grid;
  place-items: center;
  width: 52px;
  height: 52px;
  padding: 0;
  border-radius: 18px;
  color: #fff;
  border: 0;
  outline: none;
  appearance: none;
  -webkit-appearance: none;
  -webkit-tap-highlight-color: transparent;
  background: linear-gradient(145deg, #8f7bff, #5a45e0);
  box-shadow: 0 7px 18px #4a35c04d;
}
.agent-toggle:hover,
.agent-toggle:focus,
.agent-toggle:active {
  outline: none;
  border: 0;
  background: linear-gradient(145deg, #8f7bff, #5a45e0);
  box-shadow: 0 7px 18px #4a35c04d;
  color: #fff;
}
.agent-panel {
  width: min(360px, calc(100vw - 120px));
  height: min(500px, calc(100vh - 190px));
  display: flex;
  flex-direction: column;
  overflow: hidden;
  border-radius: 22px;
  background: var(--panel);
  border: 1px solid var(--sheen);
  box-shadow: 0 24px 60px #0b1f4a33;
  transform-origin: bottom right;
}
.mobile .agent-panel {
  position: fixed;
  left: 16px;
  right: 16px;
  bottom: calc(var(--bottom-nav, 60px) + 76px);
  width: auto;
  height: min(480px, calc(100vh - 230px));
}
.agent-head {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 12px 12px 16px;
  border-bottom: 1px solid var(--shadow);
  background: linear-gradient(120deg, #6d5cf61a, transparent);
}
.agent-head div {
  flex: 1;
  min-width: 0;
}
.agent-head small {
  margin-top: 2px;
  font-size: 12px;
}
.agent-head button {
  padding: 6px 9px;
  background: transparent;
  color: var(--sub);
}
.agent-logo {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border-radius: 12px;
  color: #fff;
  background: linear-gradient(145deg, #8f7bff, #5a45e0);
}
.agent-list {
  flex: 1;
  overflow-y: auto;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.bubble {
  max-width: 84%;
  padding: 9px 13px;
  border-radius: 16px;
  line-height: 1.5;
  font-size: 14px;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.bubble.assistant {
  align-self: flex-start;
  background: var(--bg);
  border-bottom-left-radius: 6px;
}
.bubble.user {
  align-self: flex-end;
  color: #fff;
  background: linear-gradient(135deg, #538fff, #245de9);
  border-bottom-right-radius: 6px;
}
.bubble.error {
  color: #e65061;
}
.typing {
  display: flex;
  gap: 4px;
}
.typing i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--sub);
  animation: blink 1.2s infinite;
}
.typing i:nth-child(2) {
  animation-delay: 0.2s;
}
.typing i:nth-child(3) {
  animation-delay: 0.4s;
}
@keyframes blink {
  0%,
  80%,
  100% {
    opacity: 0.3;
  }
  40% {
    opacity: 1;
  }
}
.agent-input {
  display: flex;
  gap: 8px;
  padding: 10px 12px 12px;
  border-top: 1px solid var(--shadow);
}
.agent-input input {
  flex: 1;
  margin: 0;
  padding: 10px 14px;
  border-radius: 14px;
  background: var(--bg);
}
.send {
  display: grid;
  place-items: center;
  width: 42px;
  padding: 0;
  border-radius: 14px;
  color: #fff;
  background: linear-gradient(#538fff, #245de9);
}
.send:hover {
  color: #fff;
}
.pop-enter-active,
.pop-leave-active {
  transition:
    transform 0.2s ease,
    opacity 0.2s ease;
}
.pop-enter-from,
.pop-leave-to {
  opacity: 0;
  transform: translateY(12px) scale(0.96);
}
</style>
