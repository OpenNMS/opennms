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
// The card's content height (--file-editor-height, set on the page), less the top bar and its
// divider above the help (3.625rem) and 1.25rem, so the help ends a little above the editor.
.help-bar {
  height: calc(var(--file-editor-height) - 4.875rem);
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
