export const groups = [
  "全部",
  "视频",
  "图片",
  "音频",
  "文档",
  "安装包",
  "压缩包",
];
const types = [
  [
    1,
    "file-video-camera",
    "#7958ec",
    "mp4 mkv avi webm m4v mov 3gp flv wmv mpg mpeg rmvb m3u8 m2ts hevc h265 x265 vob mts",
  ],
  [
    2,
    "gallery-round",
    "#10ad94",
    "png jpeg jpg webp gif heic heif bmp avif svg tif tiff raw psd ai apng dng sketch fig",
  ],
  [
    3,
    "music-notes",
    "#ed518c",
    "wav ogg mp3 m4a aac opus flac wma ape alac aiff dts ac3 eac3 truehd",
  ],
  [4, "document-text", "#ea525b", "pdf"],
  [4, "file-spreadsheet", "#0da77a", "xlsx xls csv et tsv xlsm ods"],
  [4, "presentation-graph", "#f37e35", "ppt pptx pptm odp dps"],
  [
    4,
    "document-text",
    "#4179f3",
    "txt doc docx rtf md log docm ini srt cfg odt wps markdown epub mobi azw azw3 cbz tex ass",
  ],
  [
    5,
    "box",
    "#76b431",
    "apk apks aab xapk exe msi pkg dmg deb rpm appimage ipa",
  ],
  [6, "file-zip", "#de9530", "zip rar 7z jar tar bz2 gz zst xz tgz war"],
  [
    7,
    "file-code",
    "#5665d7",
    "go java js py vue xml css kt json html ts jsx tsx cpp c h cs php rb swift scss sql db yaml yml toml sqlite sh bat ps1 cmd rs",
  ],
];
export function format(row) {
  if (row.folder) return [0, "folder", "#f5b037"];
  const ext = row.name.split(".").at(-1).toLowerCase();
  return (
    types.find((t) => t[3].split(" ").includes(ext)) || [7, "file", "#7d92af"]
  );
}
export function size(n) {
  if (!n) return "0 B";
  const i = Math.min(4, Math.max(0, Math.floor(Math.log(n) / Math.log(1024))));
  return (
    (n / 1024 ** i).toFixed(i ? 1 : 0) + " " + ["B", "KB", "MB", "GB", "TB"][i]
  );
}
