import { state as s, go, update, feedback, applySkin } from "./state";
import { mediaType } from "./preview";
import { scope, lib, deleted } from "./library";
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
  scope(lib.scope, path);
  update(rows, path.at(-1)?.name || "", s.mode);
}

let reading = false;
let readingUploads = false;
const nativeUploads = () => !!api().Uploads;
async function syncUploads() {
  if (!s.online || !nativeUploads() || readingUploads) return;
  readingUploads = true;
  const owner = lib.scope;
  try {
    const jobs = await api().Uploads();
    if (s.online && lib.scope === owner) mergeUploads(jobs);
  } finally {
    readingUploads = false;
  }
}
function mergeUploads(jobs) {
  const before = s.jobs.filter((j) => j.kind === 0 && j.native);
  const wasActive = before.some((j) => !done(j));
  s.jobs = [
    ...s.jobs.filter((j) => j.kind === 1),
    ...jobs.map((j) => ({ ...j, kind: 0, native: true })),
    ...s.jobs.filter((j) => j.kind !== 1 && !j.native),
  ];
  // Refresh the folder listing once a batch of uploads has finished.
  if (wasActive && jobs.length && jobs.every(done)) refresh().catch(() => {});
}
const done = (j) =>
  j.state === "已完成" || j.state === "失败" || j.state === "已取消";
async function loadUser() {
  if (!api().UserInfo) return;
  try {
    const u = await api().UserInfo();
    if (!u) return;
    if (u.nick) s.nick = u.nick;
    s.avatar = u.avatar || "";
    if (u.uid) s.account = "•••• " + String(u.uid).slice(-4);
  } catch {
    // Keep the fallback name and default avatar.
  }
}
async function syncDownloads() {
  if (!s.online || !api().Downloads || reading) return;
  reading = true;
  const owner = lib.scope;
  try {
    const jobs = await api().Downloads();
    if (s.online && lib.scope === owner)
      s.jobs = [
        ...jobs.map((j) => ({ ...j, kind: 1 })),
        ...s.jobs.filter((j) => j.kind !== 1),
      ];
  } finally {
    reading = false;
  }
}
export async function initDesktop() {
  window.runtime?.OnFileDrop?.((x, y, files) => {
    if (s.online && s.tab < 2 && !s.dialog && !s.busy) desktop("drop", files);
  }, false);
  theme(Number(localStorage.getItem("skin")) || 0);
  media.addEventListener("change", () => theme(s.skin));
  if (!window.go?.main?.App) {
    feedback("请从桌面应用启动，或使用本地界面预览");
    return;
  }
  s.engines = (await api().Engines?.()) || {};
  window.runtime?.EventsOn?.("uploads", (jobs) => {
    if (s.online && Array.isArray(jobs)) mergeUploads(jobs);
  });
  setInterval(() => {
    if (s.tab === 2 || s.jobs.some((j) => j.kind === 1 && j.state === "传输中"))
      syncDownloads().catch(() => {});
    if (
      nativeUploads() &&
      (s.tab === 2 || s.jobs.some((j) => j.kind === 0 && j.native && !done(j)))
    )
      syncUploads().catch(() => {});
  }, 800);
  await run(async () => {
    s.online = await api().Restore();
    if (s.online) {
      scope((await api().Scope?.()) || "");
      Object.assign(s, await api().Folders());
      await syncDownloads();
      await syncUploads();
      loadUser();
      await refresh();
    }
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
export async function finishLogin(result) {
  s.online = true;
  scope((await api().Scope?.()) || "");
  Object.assign(s, await api().Folders());
  await syncDownloads();
  loadUser();
  if (result === "session")
    window.alert("系统凭证库不可用，本次登录仅在内存保存");
  return run(refresh);
}
async function uploadAction(action, index) {
  const call =
    action === "folderUpload"
      ? api().FolderUpload(directory())
      : action === "drop"
        ? api().UploadDrop(directory(), index)
        : api().Upload(directory());
  // The Go side records each file as an upload job and reports bytes sent,
  // so the transfer list shows progress while this call is pending.
  s.kind = 0;
  const watch = setInterval(() => syncUploads().catch(() => {}), 400);
  try {
    const names = await call;
    if (names?.length) go(2);
  } finally {
    clearInterval(watch);
    await syncUploads().catch(() => {});
  }
  return refresh();
}
export async function controlUpload(key, action) {
  await api().ChangeUpload(key, action);
  await syncUploads();
}
export function desktop(action, index) {
  if (action === "skin") return theme(index);
  // Transfer controls must remain available while other work is in progress.
  if (action === "task") {
    return (async () => {
      try {
        if (index.upload) await controlUpload(index.key, index.action);
        else {
          await api().ChangeDownload(index.key, index.action, index.limit || 0);
          await syncDownloads();
        }
      } catch (e) {
        feedback(String(e));
      }
    })();
  }
  if (action === "invite") return api()?.Invite();
  const row =
    (action === "download" || action === "delete") && typeof index === "object"
      ? index
      : s.rows[index];
  if (
    nativeUploads() &&
    ["upload", "drop", "folderUpload"].includes(action)
  ) {
    // Uploads show their own progress in the transfer list; no global
    // "正在处理…" state while bytes are being sent.
    return uploadAction(action, index).catch((e) => feedback(String(e)));
  }
  return run(async () => {
    switch (action) {
      case "options":
        Object.assign(
          s,
          await api().DownloadOptions(s.threads, s.retries, s.ask),
        );
        return;
      case "selectSync":
      case "selectDown":
      case "resetDirs":
        Object.assign(s, await api().ChooseFolder(action));
        return;
      case "sync": {
        if (!s.sync) {
          Object.assign(s, await api().ChooseFolder("selectSync"));
          return;
        }
        feedback("正在扫描并同步文件…", true);
        const names = await api().SyncFolder(
          directory(),
          "/" + path.map((r) => r.name).join("/"),
        );
        if (names === null) return;
        if (!names.length) {
          window.alert("没有需要同步的新文件");
          return;
        }
        s.jobs.unshift(
          ...names.map((name) => ({
            name,
            kind: 0,
            state: name.startsWith("失败 · ") ? "失败" : "已完成",
          })),
        );
        s.kind = 0;
        go(2);
        return refresh();
      }

      case "jump": {
        const old = path.splice(0, path.length, ...index);
        try {
          await refresh();
        } catch (e) {
          path.splice(0, path.length, ...old);
          throw e;
        }
        return;
      }
      case "logout":
        await api().Logout();
        scope("");
        s.nick = "";
        s.avatar = "";
        s.account = "";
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
        if (mediaType(row)) {
          s.dialog = { type: "preview", row };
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
      case "mkdir":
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
        deleted(row.file_id);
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

      case "engine":
        Object.assign(
          s,
          await api().EngineOptions(
            s.concurrent,
            s.builtin ? 0 : s.rate,
            s.builtin,
          ),
        );
        return;

      case "download":
        await api().Download(row.file_id, row.name, Number(row.size) || 0);
        s.kind = 1;
        go(2);
        return syncDownloads();
      case "folderUpload":
      case "drop":
      case "upload": {
        const names =
          action === "folderUpload"
            ? await api().FolderUpload(directory())
            : action === "drop"
              ? await api().UploadDrop(directory(), index)
              : await api().Upload(directory());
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
