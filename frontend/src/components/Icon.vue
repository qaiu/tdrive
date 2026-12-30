<script setup>
defineProps({ name: String });
// SVG paths are bundled from the Solar package, never from file metadata.
const icons = __ICONS__;
</script>
<template>
  <svg
    width="24"
    height="24"
    viewBox="0 0 24 24"
    aria-hidden="true"
    v-html="icons[name]"
  />
</template>
