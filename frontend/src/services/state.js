import { reactive } from "vue";
export const mobile = !!window.Android;
export const state = reactive({
  online: mobile,
  tab: 0,
  view: "",
  rows: [],
  folder: "",
  mode: "",
  busy: false,
  status: "",
  skin: 0,
  jobs: [],
  kind: 0,
  nick: "",
  avatar: "",
  account: "",
  device: navigator.platform,
  down: "",
  threads: 4,
  concurrent: 3,
  rate: 0,
  builtin: false,
  engines: {},
  retries: 2,
  ask: false,
  sync: "",
  query: "",
  category: 0,
  grid: false,
  code: "",
  dialog: null,
  addOpen: false,
});
export function go(tab) {
  state.addOpen = false;
  state.tab = tab;
  state.view = "";
  state.query = "";
  state.category = 0;
  document.querySelector("main")?.scrollTo(0, 0);
  window.scrollTo(0, 0);
}
export function update(rows, folder, mode) {
  state.rows = rows.map((r, index) => ({
    ...r,
    index,
    folder: !Number(r.file_type),
  }));
  state.folder = folder;
  state.mode = mode;
  if (mode) go(1);
}
export function feedback(status, busy = false) {
  Object.assign(state, { status, busy });
}
export function applySkin(skin, dark) {
  state.skin = skin;
  document.documentElement.classList.toggle("dark", dark);
}
