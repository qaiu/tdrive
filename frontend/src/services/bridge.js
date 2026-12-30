import { mobile } from "./state";
import { desktop, initDesktop } from "./desktop";
import { bindAndroid } from "./android";
export const start = () => (mobile ? bindAndroid() : initDesktop());
export function act(action, index = -1) {
  if (mobile) return window.Android.act(action, index);
  return desktop(action, index);
}
