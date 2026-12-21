<template>
  <div class="file-editor-page">
    <PageHeader title="File Editor" />
    <div class="card">
      <TopBar v-if="isHelpOpen" />

      <div class="onms-row">
        <transition name="fade">
          <div class="onms-col-3" v-if="!isHelpOpen">
            <FileSidebar />
          </div>
        </transition>

        <div :class="`onms-col-${isHelpOpen ? 8 : 9}`">
          <Editor />
        </div>

        <transition name="fade">
          <div class="onms-col-4" v-if="isHelpOpen">
            <Help />
          </div>
        </transition>

        <OnmsButton
          v-if="!isHelpOpen && snippets"
          class="help-btn"
          variant="text"
          @click="triggerHelp">
          Help
        </OnmsButton>
      </div>
    </div>
  </div>
  <OnmsConfirmationDialog
    :visible="Boolean(fileEditorStore.fileToDelete)"
    title="Delete confirmation"
    action-button-text="Confirm"
    @cancel="fileEditorStore.setFileToDelete(null)"
    @ok="fileEditorStore.deleteFile(fileEditorStore.fileToDelete?.fullPath || '')"
  >
    <template #content>
      <p>Delete {{ fileEditorStore.fileToDelete?.name }}?</p>
    </template>
  </OnmsConfirmationDialog>
</template>

<script setup lang="ts">
import { computed, markRaw, onMounted } from 'vue'

import { OnmsButton, OnmsConfirmationDialog } from '@opennms/onms-ui'
import Editor from '@/components/FileEditor/Editor.vue'
import FileEditorAbout from '@/components/FileEditor/FileEditorAbout.vue'
import FileSidebar from '@/components/FileEditor/FileSidebar.vue'
import Help from '@/components/FileEditor/Help.vue'
import TopBar from '@/components/FileEditor/TopBar.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import { providePageHelp } from '@/composables/usePageHelp'
import { useFileEditorStore } from '@/stores/fileEditorStore'

const fileEditorStore = useFileEditorStore()

providePageHelp({ title: 'File Editor', component: markRaw(FileEditorAbout) })

const isHelpOpen = computed(() => fileEditorStore.isHelpOpen)
const snippets = computed(() => fileEditorStore.snippets)
const triggerHelp = () => fileEditorStore.setIsHelpOpen(true)

onMounted(() => {
  fileEditorStore.getFileNames()
  fileEditorStore.getFileExtensions()
})
</script>

<style scoped lang="scss">
@import '@/styles/onms-typography';
@import '@/styles/onms-elevation';

.file-editor-page {
  padding: 1.25rem;
  // The height the app shell leaves for the card's content, which the editor, the file list and the
  // help size themselves from, or the page pushes the footer past the bottom of the window: the
  // masthead (--onms-header-height) off the top, the footer band (--onms-footer-height) off the
  // bottom, then this page's header (--onms-page-header-height, which PageHeader measures and sets
  // on this element), the page's 1.25rem of padding above and below (2.5rem) and the card's 15px of
  // padding above and below (1.875rem).
  --file-editor-height: calc(100vh - var(--onms-header-height, 3.75rem) - var(--onms-footer-height, 41px) - var(--onms-page-header-height, 3rem) - 2.5rem - 1.875rem);
}

.card {
  @include onms-elevation(2);
  background: var(--p-content-background);
  padding: 15px;
  position: relative;
}
.help-btn {
  position: absolute;
  right: 30px;
  top: 0px;
}
.fade-enter-active {
  transition: opacity 0.7s ease;
}

.fade-enter-from {
  opacity: 0;
}
</style>
