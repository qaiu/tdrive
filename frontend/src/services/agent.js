// Agent chat backend abstraction.
//
// A provider receives the conversation and returns the assistant reply:
//   provider.send(messages, { signal }) -> Promise<string>
// where messages is [{ role: "user" | "assistant", content }].
//
// TODO(agent): plug the real agent in here. Either register a provider with
// setAgentProvider(), or set agentConfig.provider = "http" and
// agentConfig.endpoint to a service that accepts POST {messages} and answers
// {reply}. Until then the built-in echo provider answers locally.
import { reactive } from "vue";

export const agentConfig = reactive({
  provider: "echo",
  endpoint: "",
  headers: {},
});

const echoProvider = {
  name: "echo",
  async send(messages) {
    const last = [...messages].reverse().find((m) => m.role === "user");
    await new Promise((r) => setTimeout(r, 350));
    // TODO(agent): stub reply only.
    return "（示例回复）已收到：" + (last?.content || "") + "\nAgent 接入尚未完成，这里之后会连接真正的助手。";
  },
};

const httpProvider = {
  name: "http",
  async send(messages, { signal } = {}) {
    if (!agentConfig.endpoint) throw Error("未配置 Agent 接口地址");
    const r = await fetch(agentConfig.endpoint, {
      method: "POST",
      headers: { "Content-Type": "application/json", ...agentConfig.headers },
      body: JSON.stringify({ messages }),
      signal,
    });
    if (!r.ok) throw Error("Agent 请求失败 HTTP " + r.status);
    const data = await r.json();
    return String(data.reply ?? data.content ?? data.message ?? "");
  },
};

const providers = { echo: echoProvider, http: httpProvider };

export function setAgentProvider(name, provider) {
  if (provider) providers[name] = provider;
  agentConfig.provider = name;
}

export function agentProvider() {
  return providers[agentConfig.provider] || echoProvider;
}

export async function askAgent(messages, options) {
  return agentProvider().send(messages, options || {});
}
