<template>
  <Search />
  <div class="sidebar-relative-container">
    <div class="file-tools">
     <OnmsIconButton
        v-if="changedFilesOnly"
        class="btn"
        aria-label="Click to show all files."
        tooltip="Click to show all files."
        :icon="FilterAlt"
        :icon-size="'2em'"
        @click="getFiles(false)"
      />

      <OnmsIconButton
        v-if="!changedFilesOnly"
        class="btn unfiltered"
        aria-label="Click to show modified files only."
        tooltip="Click to show modified files only."
        :icon="FilterAlt"
        :icon-size="'2em'"
        @click="getFiles(true)"
      />

      <OnmsIconButton
        class="btn"
        :disabled="!selectedFileName"
        aria-label="Scroll to selected file."
        tooltip="Scroll to selected file."
        :icon="SupportCenter"
        :icon-size="'2em'"
        @click="scrollToSelectedFile"
      />
    </div>
    <div class="file-sidebar">
      <ul>
        <FileTreeItem class="pointer" :item="treeData" />
      </ul>
    </div>
  </div>
</template>

<script lang="ts" setup>
import { computed, ref } from 'vue'
import { OnmsIconButton } from '@opennms/onms-ui'
import FilterAlt from '@opennms/onms-ui/icons/action/FilterAlt.vue'
import SupportCenter from '@opennms/onms-ui/icons/action/SupportCenter.vue'
import { useFileEditorStore } from '@/stores/fileEditorStore'
import FileTreeItem from './FileTreeItem.vue'
import Search from './Search.vue'

const fileEditorStore = useFileEditorStore()
const changedFilesOnly = ref(false)
const treeData = computed(() => fileEditorStore.filesInFolders)
const selectedFileName = computed(() => fileEditorStore.selectedFileName)

const getFiles = (changedOnly: boolean) => {
  fileEditorStore.setChangedFilesOnly(changedOnly)
  fileEditorStore.getFileNames()

  changedFilesOnly.value = changedOnly
}

const scrollToSelectedFile = () => {
  const selected = document.getElementById('selected')

  if (selected) {
    selected.scrollIntoView({ behavior: 'smooth', block: 'center' })
  }
}
</script>

<style lang="scss" scoped>
.sidebar-relative-container {
  position: relative;

  // Sized against the viewport. Below the masthead this page stacks its header
  // (--onms-page-header-height) and its 1.25rem padding above and below (2.5rem), which together
  // replaced a 51px breadcrumb row; 10.0625rem (161px) is the rest of the old 212px allowance,
  // unchanged, so the page keeps the height it had.
  .file-sidebar {
    overflow-y: scroll;
    overflow-x: hidden;
    height: calc(100vh - var(--onms-page-header-height, 3rem) - 2.5rem - 10.0625rem);
    word-break: break-all;
    border: 1px solid var(--p-content-border-color);

    ul {
      padding-left: 0px;
      margin-top: 5px;
    }
  }

  .file-tools {
    position: sticky;
    width: 100%;
    height: 2.8em;
    background: var(--p-datatable-header-cell-background);

    .btn {
      margin: 0px;
      float: right;
      height: 2em !important;
      width: 2.8em !important;
      min-width: 2.8em !important;
      margin-top: 2px;

      &.unfiltered {
        color: var(--p-text-muted-color);
      }
    }
  }
}
</style>
