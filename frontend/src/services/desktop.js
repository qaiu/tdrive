import { state as s, go, update, feedback, applySkin } from "./state";
const api = () => window.go.main.App;
const path = [];
const directory = () => path.at(-1)?.file_id || "";
const media = matchMedia("(prefers-color-scheme: dark)");
let pending = null;
function theme(value) {
  localStorage.setItem("skin", String(value));
  applySkin(value, value === 2 || (!value && media.matches));
}
async function refresh() {
  const rows = await api().List(directory());
  update(rows, path.at(-1)?.name || "", s.mode);
}
export async function initDesktop() {
  theme(Number(localStorage.getItem("skin")) || 0);
  media.addEventListener("change", () => theme(s.skin));
  if (!window.go?.main?.App) {
    feedback("请从桌面应用启动，或使用本地界面预览");
    return;
  }
  await run(async () => {
    s.online = await api().Restore();
    if (s.online) await refresh();
  });
}
async function run(fn) {
  if (s.busy) return;
  feedback("正在处理…", true);
  try {
    await fn();
    feedback("");
  } catch (e) {
    feedback(String(e));
  }
}
async function login() {
  s.code = await api().Login();
  try {
    for (;;) {
      await new Promise((resolve) => setTimeout(resolve, 1200));
      const state = await api().Poll();
      if (state === "wait") continue;
      s.online = true;
      if (state === "session")
        window.alert("系统凭证库不可用，本次登录仅在内存保存");
      return await refresh();
    }
  } finally {
    s.code = "";
  }
}
export function desktop(action, index) {
  if (action === "skin") return theme(index);
  if (action === "invite") return api()?.Invite();
  const row = s.rows[index];
  return run(async () => {
    switch (action) {
      case "login":
        return login();
      case "logout":
        await api().Logout();
        path.length = 0;
        pending = null;
        s.jobs = [];
        update([], "", "");
        s.online = false;
        go(0);
        return;
      case "refresh":
        return refresh();
      case "open":
        if (row.folder) {
          path.push(row);
          try {
            await refresh();
            go(1);
          } catch (e) {
            path.pop();
            throw e;
          }
          return;
        }
      case "actions":
        s.dialog = { type: "actions", row };
        return;
      case "up":
      case "root": {
        const old = path.splice(action === "root" ? 0 : -1);
        try {
          await refresh();
        } catch (e) {
          path.push(...old);
          throw e;
        }
        return;
      }
      case "add":
        s.dialog = { type: "mkdir", value: "" };
        return;
      case "rename": {
        const dot = row.folder ? -1 : row.name.lastIndexOf(".");
        s.dialog = {
          type: "rename",
          row,
          value: dot > 0 ? row.name.slice(0, dot) : row.name,
        };
        return;
      }
      case "submit": {
        const d = s.dialog,
          name = d.value.trim();
        if (!name || /[\\/]/.test(name)) throw Error("请输入有效名称");
        await api().Change(d.type, d.row?.file_id || directory(), name);
        s.dialog = null;
        return refresh();
      }
      case "delete":
        await api().Change("delete", row.file_id, row.name);
        return refresh();
      case "copy":
      case "move":
        pending = { action, row };
        s.mode = action === "copy" ? "复制" : "移动";
        go(1);
        return;
      case "paste":
        if (path.some((r) => r.file_id === pending.row.file_id))
          throw Error("不能放入自身或子目录");
        await api().Change(pending.action, pending.row.file_id, directory());
      case "cancel":
        pending = null;
        s.mode = "";
        return refresh();
      case "download": {
        const job = { kind: 1, name: row.name, state: "传输中" };
        s.kind = 1;
        s.jobs.unshift(job);
        go(2);
        try {
          await api().Download(row.file_id, row.name);
          s.jobs[0].state = "已完成";
        } catch (e) {
          s.jobs[0].state = String(e);
          throw e;
        }
        return;
      }
      case "upload": {
        const names = await api().Upload(directory());
        if (names?.length) {
          s.jobs.unshift(
            ...names.map((name) => ({
              name,
              kind: 0,
              state: name.startsWith("失败 · ") ? "失败" : "已完成",
            })),
          );
          s.kind = 0;
          go(2);
          await refresh();
        }
        return;
      }
    }
  });
}
