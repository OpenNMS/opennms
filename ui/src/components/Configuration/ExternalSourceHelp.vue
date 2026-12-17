<template>
  <OnmsIconButton
    :icon="InfoIcon"
    iconSize="1rem"
    class="onms-local-help"
    :tooltip="label"
    :aria-label="label"
    data-test="external-source-help"
    @click="visible = true"
  />
  <OnmsDialog
    :visible="visible"
    modal
    :header="label"
    :width="topic ? 'min(32rem, 95vw)' : 'min(47.5rem, 95vw)'"
    data-test="external-source-help-dialog"
    @update:visible="(value: boolean) => (visible = value)"
  >
    <div class="external-source-help">
      <ExternalRequisitionsHelp :topic="topic" />
    </div>
  </OnmsDialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import { OnmsDialog, OnmsIconButton } from '@opennms/onms-ui'
import InfoIcon from '@opennms/onms-ui/icons/action/Info.vue'

import ExternalRequisitionsHelp from './ExternalRequisitionsHelp.vue'
import { externalSourceHelpTopic } from './copy/externalSourceHelp'
import { RequisitionTypes } from './copy/requisitionTypes'

// Local help for the requisition form's External Source field: the selected source's help, or
// every source while none is selected. The page's toolstrip help is behind the drawer's backdrop.
const props = defineProps<{
  type: string
  subType?: string
}>()

const visible = ref(false)

const topic = computed(() => externalSourceHelpTopic(props.type, props.subType))

const label = computed(() => {
  if (!topic.value) {
    return 'About external sources'
  }
  return topic.value.title === RequisitionTypes.RequisitionPlugin
    ? 'About requisition plugins'
    : `About ${topic.value.title} requisitions`
})
</script>

<style scoped lang="scss">
// the same look as the page help dialog's content
.external-source-help {
  display: flex;
  gap: 2.5rem;
  flex-wrap: wrap;

  :deep(.help-section) {
    flex: 1;
    min-width: 20rem;
  }

  :deep(.section-title) {
    font-size: 1rem;
    font-weight: 600;
    margin-bottom: 0.5rem;
  }

  :deep(p) {
    margin: 0 0 0.75rem 0;
    font-size: 0.9rem;
    line-height: 1.5;
  }
}
</style>
