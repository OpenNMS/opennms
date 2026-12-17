<template>
  <div class="help-bar">
    <OnmsIcon :icon="Close" @click="triggerHelp" class="pointer" />
    <div class="snippets" v-html="snippets"></div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { useFileEditorStore } from '@/stores/fileEditorStore'
import { OnmsIcon } from '@opennms/onms-ui'
import Close from '@opennms/onms-ui/icons/navigation/Cancel.vue'

const fileEditorStore = useFileEditorStore()
const snippets = computed(() => fileEditorStore.snippets)
const triggerHelp = () => fileEditorStore.setIsHelpOpen(false)
</script>

<style lang="scss" scoped>
// Sized against the viewport. Below the masthead this page stacks its header
// (--onms-page-header-height) and its 1.25rem padding above and below (2.5rem), which together
// replaced a 51px breadcrumb row; 9.3125rem (149px) is the rest of the old 200px allowance,
// unchanged, so the page keeps the height it had.
.help-bar {
  height: calc(100vh - var(--onms-page-header-height, 3rem) - 2.5rem - 9.3125rem);
  border: 1px solid var(--p-content-border-color);
  padding: 10px;
  overflow: auto;
  .onms-icon {
    position: absolute;
    right: 35px;
    color: var(--p-text-color)
  }
  .snippets {
    padding: 15px;
    color: var(--p-text-color);
  }
}
</style>
