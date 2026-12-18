<template>
  <OnmsMessageDialog
    :visible="visible"
    :title="title"
    maxWidth="46em"
    maxHeight="34em"
    data-test="threshold-help-dialog"
    @close="emit('close')"
  >
    <template #content>
      <ThresholdHelpText :text="text" />
    </template>
  </OnmsMessageDialog>
</template>

<script setup lang="ts">
import { OnmsMessageDialog } from '@opennms/onms-ui'
import ThresholdHelpText from './ThresholdHelpText.vue'

defineProps<{
  visible: boolean
  title: string
  text: string
}>()

const emit = defineEmits<{
  close: []
}>()
</script>
