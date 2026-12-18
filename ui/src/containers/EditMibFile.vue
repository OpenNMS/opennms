<template>
  <div class="edit-mib-file-container">
    <PageHeader
      :title="fileName ? `Edit ${fileName}` : 'Edit MIB File'"
      :back="{ label: 'SNMP MIB Compiler', to: { name: 'MIB Compiler' } }"
    >
      <template #controls>
        <OnmsButton
          label="Save"
          :disabled="isLoading || !isModified"
          data-test="save-button"
          @click="save"
        />
        <OnmsButton
          label="Cancel"
          variant="outlined"
          data-test="cancel-button"
          @click="goBack"
        />
      </template>
    </PageHeader>
    <div class="editor-container">
      <VAceEditor
        v-model:value="content"
        lang="text"
        :theme="theme"
        style="height: 100%"
        :printMargin="false"
        @init="onEditorInit"
      />
    </div>
  </div>
</template>

<script lang="ts" setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import usePageTitle from '@/composables/usePageTitle'
import { OnmsButton } from '@opennms/onms-ui'
import { VAceEditor } from 'vue3-ace-editor'
import 'ace-builds/src-noconflict/mode-text'
import 'ace-builds/src-noconflict/theme-xcode'
import 'ace-builds/src-noconflict/theme-dracula'
import PageHeader from '@/components/Layout/PageHeader.vue'
import useSnackbar from '@/composables/useSnackbar'
import { getGeneralErrorMessage } from '@/components/MibCompiler/mibFilesValidator'
import { getMibFileContent, updatePendingMibFile } from '@/services/mibCompilerService'
import { useAppStore } from '@/stores/appStore'

const route = useRoute()
const router = useRouter()
const appStore = useAppStore()
const snackbar = useSnackbar()

const fileName = computed(() => String(route.query.name ?? ''))
// Set once the file has loaded; a file that fails to load has no name in the title.
const loadedName = ref<string | null>(null)
usePageTitle(loadedName)
const content = ref('')
const originalContent = ref('')
const isLoading = ref(false)

const isModified = computed(() => content.value !== originalContent.value)
const theme = computed(() => (appStore.theme === 'open-dark' ? 'dracula' : 'xcode'))

const onEditorInit = (editor: { setFontSize: (size: number) => void }) => {
  editor.setFontSize(14)
}

const goBack = () => {
  router.push({ name: 'MIB Compiler' })
}

const save = async () => {
  isLoading.value = true
  try {
    await updatePendingMibFile(fileName.value, content.value)
    snackbar.showSnackBar({ msg: `'${fileName.value}' saved successfully.` })
    originalContent.value = content.value
    goBack()
  } catch (error: unknown) {
    snackbar.showSnackBar({ msg: getGeneralErrorMessage(error, `Failed to save '${fileName.value}'.`), error: true })
  } finally {
    isLoading.value = false
  }
}

onMounted(async () => {
  if (!fileName.value) {
    goBack()
    return
  }
  isLoading.value = true
  try {
    const text = await getMibFileContent('pending', fileName.value)
    content.value = text
    originalContent.value = text
    loadedName.value = fileName.value
  } catch (error: unknown) {
    snackbar.showSnackBar({ msg: getGeneralErrorMessage(error, `Failed to load '${fileName.value}'.`), error: true })
    goBack()
  } finally {
    isLoading.value = false
  }
})
</script>

<style lang="scss" scoped>
.edit-mib-file-container {
  padding: 1.25rem;

  // fills the rest of the screen: the app header and footer, the page header with its Back bar
  // (--onms-page-header-bar-height, plus 0.25rem because the Save/Cancel buttons are 2.25rem, taller
  // than the 2rem title line) and the page's 1.25rem padding above and below (2.5rem)
  .editor-container {
    height: calc(100vh - var(--onms-header-height, 3.75rem) - var(--onms-footer-height, 41px) - var(--onms-page-header-bar-height, 5.0625rem) - 0.25rem - 2.5rem);
    border: 1px solid var(--p-content-border-color);
  }
}
</style>
