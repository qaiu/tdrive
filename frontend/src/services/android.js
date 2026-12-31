import { state as s, go, update, feedback, applySkin } from "./state";
export function bindAndroid() {
  Object.defineProperty(window, "kind", {
    configurable: true,
    get: () => s.kind,
    set: (k) => (s.kind = k),
  });
  Object.assign(window, {
    go,
    update,
    feedback,
    applySkin,
    identity(nick, account, device, avatar = "") {
      Object.assign(s, { nick, account, device, avatar });
    },
    settings(sync, down, threads = 4, aria = false, builtin = false) {
      Object.assign(s, { sync, down, threads, engines: { aria }, builtin });
    },
    transfer(jobs) {
      s.jobs = jobs;
    },
    receiveThumb(i, data) {
      if (s.rows[i]) s.rows[i].cover = "data:image/jpeg;base64," + data;
    },
    back() {
      if (s.addOpen) {
        s.addOpen = false;
        return;
      }
      if (s.dialog) {
        s.dialog = null;
        return;
      }
      if (s.view || s.query || s.category) return go(s.tab);
      if (s.tab === 1 && (s.folder || s.mode))
        return window.Android.act("up", -1);
      if (s.tab) return go(0);
      window.Android.act("exit", -1);
    },
  });
}
