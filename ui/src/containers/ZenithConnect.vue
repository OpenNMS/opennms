<template>
  <div class="card">
    <router-view />
  </div>
</template>

<script setup lang="ts">
</script>

<style scoped lang="scss">
// each child page pads itself (1.25rem), so the title sits at the standard page inset
.card {
  background: var(--p-content-background);
}
</style>
