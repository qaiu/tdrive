import { createApp } from "vue";
import App from "./App.vue";
import Icon from "./components/Icon.vue";
import "./style.css";
createApp(App).component("Icon", Icon).mount("#app");

// Keep floating buttons and content just above the actual mobile navigation bar.
if (window.Android && window.ResizeObserver) {
  let observed = null;
  const resize = new ResizeObserver(() => updateNav());
  function updateNav() {
    const nav = document.querySelector(".mobile > nav");
    const root = document.querySelector(".mobile");
    if (!nav || !root) return;
    if (observed !== nav) {
      resize.disconnect();
      resize.observe(nav);
      observed = nav;
    }
    root.style.setProperty(
      "--bottom-nav",
      nav.getBoundingClientRect().height + "px",
    );
  }
  const app = document.querySelector("#app");
  const children = new MutationObserver(updateNav);
  function watch() {
    children.disconnect();
    children.observe(app, { childList: true });
    if (app.firstElementChild)
      children.observe(app.firstElementChild, { childList: true });
    updateNav();
  }
  new MutationObserver(watch).observe(app, { childList: true });
  watch();
}
