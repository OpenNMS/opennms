<template>
  <OnmsInputText
    class="new-input"
    ref="input"
    aria-label="New file name"
    placeholder="New file name"
    @blur="addNewFile"
    @keyup.enter="addNewFile"
    v-model="newFileName"
  />
</template>

<script setup lang="ts">
import { OnmsInputText } from '@opennms/onms-ui'
import { useFileEditorStore } from '@/stores/fileEditorStore'
import { getExtensionFromFilenameSafely } from '@/lib/fileEditor'
import { IFile } from '@/types/fileEditor'
import { PropType, computed, onMounted, ref } from 'vue'

const fileEditorStore = useFileEditorStore()
const input = ref()
const newFileName = ref('')
const allowedFileExtensions = computed(() => fileEditorStore.allowedFileExtensions)
const fileNames = computed(() => fileEditorStore.fileNames)

const props = defineProps({
  item: {
    required: true,
    type: Object as PropType<IFile>
  }
})

const { item } = props

const addNewFile = () => {
  if (!item.isEditing) {
    return
  }

  item.isEditing = false

  if (!newFileName.value) {
    item.isHidden = true
    return
  }

  // check if file extension allowed
  const extension = getExtensionFromFilenameSafely(newFileName.value)

  if (!allowedFileExtensions.value.includes(extension)) {
    fileEditorStore.addLog({ success: false, msg: `File not added: ( ${newFileName.value} ) has an unsupported file extension.` })
    fileEditorStore.addLog({ success: false, msg: `File extensions include: ${allowedFileExtensions.value}` })
    fileEditorStore.setIsConsoleOpen(true)
    item.isHidden = true

    return
  }

  const fullPath = `${item.fullPath ? item.fullPath + '/' + newFileName.value : newFileName.value}`

  // check if it is a duplicated file name
  if (fileNames.value.includes(fullPath)) {
    fileEditorStore.addLog({ success: false, msg: 'File not added: Duplicate file names are not allowed.' })
    fileEditorStore.setIsConsoleOpen(true)
    item.isHidden = true

    return
  }

  // save to list of unsaved files, used when deleting before save
  fileEditorStore.addFileToUnsavedFilesList(fullPath)

  // set this new file as selected
  fileEditorStore.setSelectedFileName(fullPath)

  // clear editor contents
  fileEditorStore.clearEditor()

  // update store with new file
  fileEditorStore.saveNewFileToState(fullPath)

  // update the search input with the new file name
  fileEditorStore.setSearchValue(newFileName.value)
}

onMounted(() => input.value?.$el?.focus())
</script>

<style lang="scss" scoped>
// InputText's root element is the <input>, so .new-input targets it directly
.new-input {
  width: 100%;
  height: 2rem;
}
</style>
