import { reactive } from "vue";
import { state as s, mobile, go } from "./state";
import { format } from "./formats";
import { mediaType } from "./preview";
import { act } from "./bridge";

export const lib = reactive({
  scope: "",
  path: [],
  stars: [],
  recent: [],
  saved: [],
  items: [],
  scanning: false,
  indexed: false,
  selected: [],
  batch: null,
  auto: "",
  last: 0,
  positions: {},
  selecting: false,
});
const api = () => window.go.main.App;
const directory = () => lib.path.at(-1)?.file_id || "";
const key = () => "tdrive.v1." + lib.scope;
const stored = ["stars", "recent", "saved", "auto", "positions", "last"];
function persist() {
  if (!lib.scope) return;
  try {
    localStorage.setItem(
      key(),
      JSON.stringify(Object.fromEntries(stored.map((k) => [k, lib[k]]))),
    );
  } catch {
    s.status = "本地存储不足，无法保存记录";
  }
}
let version = 0;
export function scope(id, path = []) {
  lib.path = path.map(({ name, file_id }) => ({ name, file_id }));
  if (lib.scope === id) return;
  version++;
  Object.assign(lib, {
    scope: id,
    stars: [],
    recent: [],
    saved: [],
    items: [],
    scanning: false,
    indexed: false,
    selected: [],
    batch: null,
    auto: "",
    last: 0,
    positions: {},
    selecting: false,
  });
  try {
    const data = JSON.parse(localStorage.getItem(key()) || "{}");
    for (const k of stored) if (data[k] != null) lib[k] = data[k];
  } catch {}
}
const meta = (r) => ({
  name: r.name,
  file_id: r.file_id,
  folder: r.folder,
  size: Number(r.size) || 0,
  modify_time: r.modify_time,
  path: r.path || lib.path.slice(),
  file_type: r.file_type,
});
export const has = (rows, r) => rows.some((x) => x.file_id === r.file_id);
function without(rows, r) {
  return rows.filter((x) => x.file_id !== r.file_id);
}
export function toggleStar(r) {
  lib.stars = has(lib.stars, r)
    ? without(lib.stars, r)
    : [meta(r), ...lib.stars];
  persist();
}
export function mark(r) {
  lib.selected = has(lib.selected, r)
    ? without(lib.selected, r)
    : [...lib.selected, r];
}
export function position(id, t) {
  if (!id || !Number.isFinite(t)) return;
  lib.positions["v" + id] = Math.floor(t);
  persist();
}
export function resume(r) {
  return lib.positions["v" + r.file_id] || 0;
}
const pending = new Map();
let seq = 0;
function android(q) {
  return new Promise((resolve, reject) => {
    const id = ++seq;
    pending.set(id, { resolve, reject });
    try {
      window.Android.library(id, JSON.stringify(q));
    } catch (e) {
      pending.delete(id);
      reject(e);
    }
  });
}
function browse(op, r, path) {
  window.Android.browse(
    JSON.stringify({
      op,
      row: r
        ? { ...meta(r), resume: resume(r), offline: !!r.offline }
        : undefined,
      path,
    }),
  );
}
export function extraThumb(row) {
  browse("thumb", row);
}
if (mobile)
  Object.assign(window, {
    libraryResult(id, { error, result }) {
      const p = pending.get(id);
      if (!p) return;
      pending.delete(id);
      if (error) p.reject(Error(error));
      else p.resolve(result);
    },
    libraryPath: scope,
    libraryDeleted: deleted,
    playPosition: position,
    catalogThumb(id, data) {
      for (const rows of [lib.items, lib.recent, lib.stars, lib.saved]) {
        const r = rows.find((x) => x.file_id === id);
        if (r) r.cover = "data:image/jpeg;base64," + data;
      }
    },
  });
export function jump(path) {
  go(1);
  if (mobile) browse("jump", null, path);
  else act("jump", path);
}
export function openItem(r) {
  if (lib.selecting) {
    mark(r);
    return;
  }
  if (!r.offline) {
    lib.recent = [meta(r), ...without(lib.recent, r)].slice(0, 80);
    persist();
  }
  if (r.folder)
    return jump([...meta(r).path, { file_id: r.file_id, name: r.name }]);
  if (/\.zip$/i.test(r.name)) return archive(r);
  if (mobile) return browse("open", r);
  if (mediaType(r)) {
    s.dialog = { type: "preview", row: r };
    return;
  }
  return openExternal(r);
}
let externalOpening = false;
export async function openExternal(r) {
  if (mobile) return browse("external", r);
  if (externalOpening) {
    s.status = "正在准备另一个文件，请稍候";
    return;
  }
  externalOpening = true;
  const message = "正在准备文件 · " + r.name;
  s.status = message;
  try {
    await api().OpenExternal(
      r.file_id,
      r.name,
      Number(r.size) || 0,
      String(r.modify_time ?? ""),
    );
    if (s.status === message) s.status = "";
  } catch (e) {
    s.status = "打开失败 · " + String(e);
  } finally {
    externalOpening = false;
  }
}
export function deleted(id) {
  for (const k of ["items", "stars", "recent"])
    lib[k] = lib[k].filter((x) => x.file_id !== id);
  lib.indexed = false;
  persist();
}
export function menu(r) {
  if (lib.selecting) {
    mark(r);
    return;
  }
  s.dialog = { type: "actions", row: r };
}
export function action(a, r) {
  s.dialog = null;
  if (a === "external") return openExternal(r);
  if (a === "preview") return openItem(r);
  if (a === "delete" && mobile) return browse("delete", r);
  if (a === "delete") return act("delete", r);
  if (a === "star") return toggleStar(r);
  if (a === "cache") return cache(r);
  if (a === "locate") return jump(meta(r).path);
  if (a === "native") return act("actions", r.index);
  if (a === "download" && mobile) return browse("download", r);
  if (a === "download") return act("download", r);
  if (a === "move" || a === "copy") return plan(a, [r]);
  return act(a, r.index);
}
export function stopScan() {
  version++;
  lib.scanning = false;
}
export async function scan() {
  if (lib.scanning) return;
  const id = ++version,
    queue = [[]],
    seen = new Set();
  s.status = "";
  lib.scanning = true;
  lib.indexed = false;
  lib.items = [];
  try {
    for (let i = 0; i < queue.length; i++) {
      const path = queue[i],
        folder = path.at(-1)?.file_id || "";
      if (seen.has(folder)) continue;
      seen.add(folder);
      if (seen.size > 3000 || lib.items.length >= 50000)
        throw Error("已达本次扫描上限，显示部分结果");
      const rows = mobile
        ? await android({ op: "list", id: folder })
        : await api().List(folder);
      if (version !== id) return;
      for (const r of rows) {
        r.folder = !Number(r.file_type);
        if (r.folder)
          queue.push([...path, { file_id: r.file_id, name: r.name }]);
        lib.items.push({ ...meta(r), path });
      }
    }
    lib.indexed = true;
  } catch (e) {
    s.status = "扫描中断 · " + String(e);
  } finally {
    if (version === id) lib.scanning = false;
  }
}
export function section(name) {
  go(1);
  s.view = name;
  lib.selecting = false;
  lib.selected = [];
  if (
    ["全盘", "相册", "大文件", "疑似重复"].includes(name) &&
    !lib.indexed &&
    !lib.scanning
  )
    scan();
}
export function collection() {
  switch (s.view) {
    case "星标":
      return lib.stars;
    case "最近":
      return lib.recent;
    case "离线":
      return lib.saved;
    case "全盘":
      return lib.items;
    case "相册":
      return lib.items
        .filter((r) => format(r)[0] === 2)
        .sort((a, b) => b.modify_time - a.modify_time);
    case "大文件":
      return lib.items
        .filter((r) => !r.folder && r.size >= 100 * 1024 * 1024)
        .sort((a, b) => b.size - a.size);
    case "疑似重复": {
      const rows = lib.items.filter((r) => !r.folder);
      const key = (r) => r.name.toLowerCase() + "|" + r.size;
      const counts = new Map();
      for (const r of rows) counts.set(key(r), (counts.get(key(r)) || 0) + 1);
      return rows
        .filter((r) => counts.get(key(r)) > 1)
        .sort((a, b) => key(a).localeCompare(key(b)));
    }
    default:
      return s.rows;
  }
}
export function plan(op, rows) {
  lib.batch = { op, rows: rows.map(meta) };
  lib.selected = [];
  lib.selecting = false;
  go(1);
}
export async function perform(fn, msg) {
  if (s.busy) return;
  s.busy = true;
  s.status = msg;
  try {
    await fn();
    s.status = "";
  } catch (e) {
    s.status = String(e);
  } finally {
    s.busy = false;
  }
}
export async function paste() {
  const dest = directory(),
    { op, rows } = lib.batch;
  const failed = [];
  await perform(async () => {
    for (const row of rows) {
      try {
        if (
          lib.path.some((d) => d.file_id === row.file_id) ||
          (dest === (row.path.at(-1)?.file_id || "") && op === "move")
        )
          throw Error();
        if (mobile) await android({ op, id: row.file_id, dest });
        else await api().Change(op, row.file_id, dest);
      } catch {
        failed.push(row);
      }
    }
    lib.batch = failed.length ? { op, rows: failed } : null;
    lib.indexed = false;
  }, "正在批量处理…");
  await act("refresh");
  if (failed.length) s.status = failed.length + " 项失败，检查目标目录后重试";
}
export async function downloads() {
  const rows = lib.selected.filter((r) => !r.folder);
  if (mobile && !s.down) {
    s.status = "请先在「我的」选择下载目录";
    return;
  }
  const owner = lib.scope;
  for (const r of rows) {
    if (lib.scope !== owner || !s.online) break;
    await action("download", r);
  }
  lib.selected = [];
  lib.selecting = false;
}
async function offline(r, remove) {
  const id = r.file_id,
    size = Number(r.size) || 0;
  if (mobile) {
    if (!(await android({ op: "cache", id, size, remove })))
      throw Error("移除失败");
  } else await api().SaveOffline(id, size, remove);
  lib.saved = without(lib.saved, r);
  if (!remove) lib.saved.unshift({ ...meta(r), offline: true });
  persist();
}
function cache(r) {
  const remove = has(lib.saved, r);
  if (remove) {
    s.dialog = { type: "forget", row: r };
    return;
  }
  return perform(() => offline(r, false), "正在缓存到本机…");
}
export function forget(r) {
  s.dialog = null;
  return perform(() => offline(r, true), "正在移除本机副本…");
}
function zip(r, index) {
  const id = r.file_id,
    dest = directory();
  return mobile
    ? android({ op: "archive", id, index, dest })
    : api().Archive(id, index, dest);
}
export function archive(r) {
  if (!has(lib.saved, r)) {
    s.dialog = { type: "zipAsk", row: r };
    return;
  }
  return readZip(r);
}
export function readZip(r) {
  s.dialog = null;
  return perform(async () => {
    if (!has(lib.saved, r)) await offline(r, false);
    s.dialog = { type: "zip", row: r, entries: await zip(r, -1) };
  }, "读取 ZIP 目录…");
}
export async function extract(r, index) {
  s.dialog = null;
  let ok = false;
  await perform(async () => {
    await zip(r, index);
    ok = true;
  }, "正在解压到云端当前目录…");
  if (ok) {
    go(1);
    act("refresh");
  }
}
export function setAuto(on) {
  lib.auto = on ? s.sync : "";
  lib.last = Date.now();
  persist();
}
setInterval(async () => {
  if (
    !lib.auto ||
    lib.auto !== s.sync ||
    !s.online ||
    s.busy ||
    s.dialog ||
    lib.scanning ||
    Date.now() - lib.last < 900000 ||
    document.hidden
  )
    return;
  lib.last = Date.now();
  persist();
  if (mobile) act("backup");
  else
    await perform(async () => {
      const result = await api().AutoBackup();
      if (result?.some((n) => n.startsWith("失败")))
        throw Error("部分备份失败");
    }, "正在自动备份…");
}, 30000);
