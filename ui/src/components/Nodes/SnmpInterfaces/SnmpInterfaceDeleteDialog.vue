<template>
  <OnmsConfirmationDialog
    :visible="visible"
    title="Delete SNMP Interface"
    actionButtonText="Delete"
    data-test="snmp-interface-delete-confirm"
    @ok="emit('ok')"
    @cancel="emit('cancel')"
  >
    <template #content>
      <p>Are you sure you want to delete SNMP interface {{ name }} from node {{ nodeLabel }}?</p>
      <p>
        Its IP interfaces are kept, without their link to this SNMP interface. The SNMP interface
        comes back at the next rescan if the device still reports it.
      </p>
    </template>
  </OnmsConfirmationDialog>
</template>

<script setup lang="ts">
import { OnmsConfirmationDialog } from '@opennms/onms-ui'

// Asked before Admin → Delete.
defineProps<{
  visible: boolean
  /** The interface as the page's heading names it. */
  name: string
  nodeLabel: string
}>()

const emit = defineEmits<{
  ok: []
  cancel: []
}>()
</script>

<style lang="scss" scoped>
p {
  margin: 0 0 0.75rem;

  &:last-child {
    margin-bottom: 0;
  }
}
</style>
