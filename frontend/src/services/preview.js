import { format } from "./formats";
export function mediaType(row) {
  if (row.folder) return "";
  const ext = row.name.split(".").pop().toLowerCase();
  if (["pdf", "png", "webp", "gif", "webm", "wav", "ogg"].includes(ext))
    return ext;
  if (
    [
      "txt",
      "md",
      "json",
      "log",
      "csv",
      "js",
      "java",
      "py",
      "sql",
      "go",
      "xml",
      "ts",
      "yaml",
    ].includes(ext)
  )
    return "text";
  return ["", "video", "image", "audio"][format(row)[0]] || "";
}
export const source = (row) =>
  "/media?" +
  new URLSearchParams({
    id: row.file_id,
    type: mediaType(row),
    offline: row.offline ? "1" : "0",
  });
export async function pdfPage(row, page, width) {
  if (import.meta.env.MODE === "android") return;
  const { getDocument, GlobalWorkerOptions } =
    await import("pdfjs-dist/legacy/build/pdf.mjs");
  const { default: worker } =
    await import("pdfjs-dist/legacy/build/pdf.worker.min.mjs?url");
  GlobalWorkerOptions.workerSrc = worker;
  const task = getDocument({
    url: source(row),
    isEvalSupported: false,
    disableAutoFetch: true,
    disableStream: true,
  });
  try {
    const pdf = await task.promise;
    const sheet = await pdf.getPage(page);
    const natural = sheet.getViewport({ scale: 1 });
    const viewport = sheet.getViewport({
      scale: Math.min(width / natural.width, 2600 / natural.height),
    });
    const canvas = document.createElement("canvas");
    canvas.width = viewport.width;
    canvas.height = viewport.height;
    await sheet.render({ canvas, viewport }).promise;
    return { data: canvas.toDataURL("image/jpeg", 0.9), count: pdf.numPages };
  } finally {
    await task.destroy();
  }
}
const queue = [];
let running = 0;
function pump() {
  while (running < 3 && queue.length) {
    const job = queue.shift();
    running++;
    job()
      .catch(() => {})
      .finally(() => {
        running--;
        pump();
      });
  }
}
export function thumbnail(row, visible) {
  const type = mediaType(row);
  if (!type || type === "text" || format(row)[0] === 3) return;
  queue.push(async () => {
    if (!visible() || row.cover) return;
    if (type === "pdf") {
      if (row.size <= 16 * 1024 * 1024)
        row.cover = (await pdfPage(row, 1, 200)).data;
      return;
    }
    const video = format(row)[0] === 1;
    if (!video && row.size > 16 * 1024 * 1024) return;
    const el = document.createElement(video ? "video" : "img");
    try {
      await new Promise((resolve, reject) => {
        const timer = setTimeout(reject, 15000);
        const finish = () => {
          clearTimeout(timer);
          resolve();
        };
        el.onerror = () => {
          clearTimeout(timer);
          reject();
        };
        if (video) {
          el.muted = true;
          el.preload = "auto";
          el.onloadeddata = finish;
        } else el.onload = finish;
        el.src = source(row);
      });
      if (!visible()) return;
      const canvas = document.createElement("canvas");
      const w = el.videoWidth || el.width,
        h = el.videoHeight || el.height;
      const scale = Math.min(220 / w, 220 / h, 1);
      canvas.width = w * scale;
      canvas.height = h * scale;
      canvas.getContext("2d").drawImage(el, 0, 0, canvas.width, canvas.height);
      row.cover = canvas.toDataURL("image/jpeg", 0.85);
    } finally {
      el.removeAttribute("src");
      if (video) el.load();
    }
  });
  pump();
}
