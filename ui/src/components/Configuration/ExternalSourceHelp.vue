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
  <PageHelpDialog
    v-model:visible="visible"
    :page-title="label"
    :page="entry"
    :width="topic ? 'min(32rem, 95vw)' : undefined"
  />
</template>

<script setup lang="ts">
import { computed, markRaw, ref } from 'vue'

import { OnmsIconButton } from '@opennms/onms-ui'
import InfoIcon from '@opennms/onms-ui/icons/action/Info.vue'
import PageHelpDialog from '@/components/Layout/PageHelpDialog.vue'
import type { PageHelpEntry } from '@/types'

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

// what the help is about: the dialog heads itself "About <subject>"
const subject = computed(() => {
  if (!topic.value) {
    return 'external sources'
  }
  return topic.value.title === RequisitionTypes.RequisitionPlugin
    ? 'requisition plugins'
    : `${topic.value.title} requisitions`
})

const label = computed(() => `About ${subject.value}`)

// shown in the page help dialog, so it looks like the page's own help
const entry = computed<PageHelpEntry>(() => ({
  title: subject.value,
  component: markRaw(ExternalRequisitionsHelp),
  props: { topic: topic.value }
}))
</script>
