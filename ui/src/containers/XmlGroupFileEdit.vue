<template>
  <div class="xml-group-file-edit">
    <div class="onms-row">
      <div class="onms-col-12">
        <BreadCrumbs :items="breadcrumbs" />
      </div>
    </div>
    <ConfigEditPage
      v-if="isLoaded"
      :title="isCreate ? 'Create New Group File' : `Group File '${groupFileId}'`"
      sectionTitle="Groups"
      :saveLabel="isCreate ? 'Create Group File' : 'Save Changes'"
      :saveDisabled="!!error || isSaving"
      :notFoundMessage="notFoundMessage"
      wide
      @back="goBack"
      @cancel="goBack"
      @save="onSave"
    >
      <FormField
        v-if="isCreate"
        label="Id"
        for="xml-group-file-id"
        required
        :error="idError"
        :info="XML_FIELD_HINTS.groupFileId"
      >
        <OnmsInputText
          inputId="xml-group-file-id"
          data-test="xml-group-file-id"
          :modelValue="draft.id"
          :invalid="!!idError"
          fluid
          @update:modelValue="draft.id = String($event ?? '')"
        />
      </FormField>
      <p v-else class="used-by" data-test="xml-group-file-used-by">
        {{ usedBy.length ? `Imported by ${usedBy.join(', ')}.` : 'Not imported by any collection yet.' }}
      </p>
      <div class="spacer"></div>
      <small v-if="groupsError" class="field-error" role="alert" data-test="xml-group-file-groups-error">{{ groupsError }}</small>
      <XmlGroupListEditor
        v-model="draft.groups"
        idPrefix="xml-group-file"
        :resourceTypes="store.metadata.resourceTypes"
        :attributeTypes="store.metadata.attributeTypes"
      />
    </ConfigEditPage>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import FormField from '@/components/Common/FormField.vue'
import BreadCrumbs from '@/components/Layout/BreadCrumbs.vue'
import ConfigEditPage from '@/components/Common/ConfigEditPage.vue'
import XmlGroupListEditor from '@/components/XmlCollectionConfiguration/XmlGroupListEditor.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { cloneState } from '@/lib/utils'
import { XML_FIELD_HINTS } from '@/lib/xmlCollectionHelpText'
import { GROUP_FILES_TAB_PATH, groupFilePath, nameFromParam, xmlBreadcrumbs } from '@/lib/xmlCollectionRoutes'
import { validateGroupFileId, validateGroups } from '@/lib/xmlCollectionValidator'
import { useMenuStore } from '@/stores/menuStore'
import { getDefaultGroupFile, useXmlCollectionConfigStore } from '@/stores/xmlCollectionConfigStore'
import { isPreconditionFailed } from '@/types/validation'
import type { XmlGroupFile } from '@/types/xmlCollectionConfig'
import { OnmsInputText } from '@opennms/onms-ui'

const GROUP_FILE_ROUTE_NAMES = ['XML Group File Create', 'XML Group File']

const route = useRoute()
const router = useRouter()
const menuStore = useMenuStore()
const store = useXmlCollectionConfigStore()
const { report } = useActionFeedback()

const isLoaded = ref(false)
const isSaving = ref(false)
// Set when loading failed for another reason than a missing group file, e.g. a 500.
const loadFailed = ref(false)
const draft = ref<XmlGroupFile>(getDefaultGroupFile())

const isCreate = computed(() => route.name === 'XML Group File Create')
const groupFileId = computed(() => nameFromParam(route.params.id))

const breadcrumbs = computed(() =>
  xmlBreadcrumbs(menuStore.mainMenu, [
    { label: 'Group files', to: GROUP_FILES_TAB_PATH },
    { label: isCreate.value ? 'New group file' : groupFileId.value }
  ])
)

const notFoundMessage = computed(() => {
  if (isCreate.value || store.currentGroupFile) {
    return undefined
  }
  return loadFailed.value
    ? `Group file '${groupFileId.value}' could not be loaded.`
    : `No group file with id '${groupFileId.value}' exists.`
})

const usedBy = computed(() => store.groupFiles.find(groupFile => groupFile.id === groupFileId.value)?.usedBy ?? [])
const idError = computed(() => (isCreate.value ? validateGroupFileId(draft.value.id, store.groupFileIds) : undefined))
const groupsError = computed(() => validateGroups(draft.value.groups))
const error = computed(() => idError.value || groupsError.value)

const load = async () => {
  isLoaded.value = false
  const [groupFiles, metadata, groupFile] = await Promise.all([
    store.fetchGroupFiles(),
    store.fetchMetadata(),
    isCreate.value ? Promise.resolve(null) : store.fetchGroupFile(groupFileId.value)
  ])
  // A missing group file is the not-found message; other failures are reported.
  loadFailed.value = !!groupFile && !groupFile.success && groupFile.status !== 404
  for (const result of [groupFiles, metadata, groupFile]) {
    if (result && !result.success && result.status !== 404) {
      report(result)
    }
  }

  draft.value = !isCreate.value && store.currentGroupFile ? cloneState(store.currentGroupFile) : getDefaultGroupFile()
  isLoaded.value = true
}

onMounted(load)
// Creating moves on to the page of the new group file, which reuses this component. Leaving the page also
// changes the route before this component is gone, so only react to routes of this page.
watch(() => route.fullPath, () => {
  if (GROUP_FILE_ROUTE_NAMES.includes(String(route.name))) {
    load()
  }
})

const goBack = () => {
  router.push(GROUP_FILES_TAB_PATH)
}

const onSave = async () => {
  const groupFile: XmlGroupFile = { ...draft.value, id: isCreate.value ? draft.value.id.trim() : groupFileId.value }

  isSaving.value = true
  const result = isCreate.value ? await store.createGroupFile(groupFile) : await store.updateGroupFile(groupFile)
  isSaving.value = false

  if (!report(result, isCreate.value ? 'Group file created.' : 'Group file saved.')) {
    // After a 412 the store holds the current version. As on the other edit pages, the stale edit is dropped
    // and the current version shown; this page is the group file's own page, so that happens in place rather
    // than by going back. Other failures keep the edit, so the user can fix it.
    if (isPreconditionFailed(result) && store.currentGroupFile) {
      draft.value = cloneState(store.currentGroupFile)
    }
    return
  }

  if (isCreate.value) {
    router.push(groupFilePath(groupFile.id))
  } else if (store.currentGroupFile) {
    // Carry the new version, so the next save is not refused as stale.
    draft.value = cloneState(store.currentGroupFile)
  }
}
</script>

<style lang="scss" scoped>
.used-by {
  margin: 0;
  color: var(--p-text-muted-color);
}

.field-error {
  display: block;
  margin-bottom: 0.5em;
  font-size: 0.875rem;
  color: var(--p-red-500);
}
</style>
