<template>
  <ThresholdEditPage
    v-if="isLoaded"
    :title="isCreate ? `Create New ${noun}` : `Edit ${noun} Details`"
    sectionTitle="Basic Information"
    :saveLabel="isCreate ? `Create ${noun}` : 'Save Changes'"
    :saveDisabled="hasErrors(errors) || isSaving"
    :notFoundMessage="notFoundMessage"
    :back="header.back"
    :crumbs="header.crumbs"
    wide
    @back="goBack"
    @cancel="goBack"
    @save="onSave"
  >
    <ThresholdDefinitionForm
      v-model="definition"
      :kind="kind"
      :errors="errors"
      :dsTypes="store.dsTypes"
    />
    <div class="spacer"></div>
    <div class="spacer"></div>
    <ResourceFilterEditor
      :modelValue="definition.resourceFilters"
      :filterOperator="definition.filterOperator || FilterOperator.Or"
      @update:modelValue="definition.resourceFilters = $event"
      @update:filterOperator="definition.filterOperator = $event"
    />
  </ThresholdEditPage>
</template>

<script setup lang="ts">
import { computed, markRaw, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ResourceFilterEditor from '@/components/ThresholdConfiguration/Group/ResourceFilterEditor.vue'
import ThresholdDefinitionForm from '@/components/ThresholdConfiguration/Group/ThresholdDefinitionForm.vue'
import ThresholdEditPage from '@/components/ThresholdConfiguration/Common/ThresholdEditPage.vue'
import ThresholdHelpText from '@/components/ThresholdConfiguration/Common/ThresholdHelpText.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { providePageHelp } from '@/composables/usePageHelp'
import { THRESHOLD_DEFINITION_HELP } from '@/lib/thresholdHelpText'
import { childEditorHeader, indexFromParam, nameFromParam } from '@/lib/thresholdRoutes'
import {
  FilterOperator,
  ThresholdDefinitionKind,
  hasErrors,
  validateThresholdDefinition
} from '@/lib/thresholdValidator'
import { getDefaultThreshold, useThresholdGroupStore } from '@/stores/thresholdGroupStore'
import type { ThresholdDefinition } from '@/types/thresholdConfig'
import { isPreconditionFailed } from '@/types/validation'

const route = useRoute()
const router = useRouter()
const store = useThresholdGroupStore()
const { report } = useActionFeedback()

const isLoaded = ref(false)
const isSaving = ref(false)
const hasDefinition = ref(false)
// A deep clone of the definition being edited, so Cancel really discards.
const definition = ref<ThresholdDefinition>(getDefaultThreshold())

const groupName = computed(() => nameFromParam(route.params.name))
const kind = computed(() =>
  route.params.kind === ThresholdDefinitionKind.Expression ? ThresholdDefinitionKind.Expression : ThresholdDefinitionKind.Threshold
)
const index = computed(() => indexFromParam(route.params.index))
const isCreate = computed(() => index.value < 0)
const noun = computed(() => (kind.value === ThresholdDefinitionKind.Threshold ? 'Threshold' : 'Expression Threshold'))
const header = computed(() => childEditorHeader('group', groupName.value, isCreate.value))

providePageHelp({ title: 'Thresholds', component: markRaw(ThresholdHelpText), props: { text: THRESHOLD_DEFINITION_HELP }})

const notFoundMessage = computed(() => {
  if (!store.currentGroup) {
    return `No threshold group named '${groupName.value}' exists.`
  }

  if (store.currentGroup.readOnly) {
    return `Threshold group '${groupName.value}' is read only.`
  }

  return hasDefinition.value ? undefined : `No such ${noun.value.toLowerCase()} in '${groupName.value}'.`
})

const errors = computed(() => validateThresholdDefinition(definition.value, kind.value))

onMounted(async () => {
  await store.fetchGroup(groupName.value)

  if (!store.dsTypes.length) {
    await store.fetchMetadata()
  }

  const existing = store.definitionAt(kind.value, isCreate.value ? null : index.value)

  if (existing) {
    definition.value = existing
    hasDefinition.value = true
  }

  isLoaded.value = true
})

// the same place as the header's Back
const goBack = () => {
  router.push(header.value.back.to)
}

const onSave = async () => {
  isSaving.value = true
  const result = await store.saveDefinition(kind.value, isCreate.value ? null : index.value, definition.value)
  isSaving.value = false

  // After a 412 the store has loaded the current group, in which the index may address another definition.
  // Saving the draft again would overwrite that one, so the user reselects from the group page instead.
  if (report(result, 'Threshold saved.') || (!isCreate.value && isPreconditionFailed(result))) {
    goBack()
  }
}
</script>
