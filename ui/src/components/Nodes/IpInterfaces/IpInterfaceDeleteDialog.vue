<template>
  <OnmsConfirmationDialog
    :visible="visible"
    title="Delete Interface"
    actionButtonText="Delete"
    data-test="ip-interface-delete-confirm"
    @ok="emit('ok')"
    @cancel="emit('cancel')"
  >
    <template #content>
      <p>
        Are you sure you want to delete interface {{ ipAddress }} from node {{ nodeLabel }}? This
        permanently deletes it and cannot be undone.
      </p>
      <p v-if="lastInterface === 'yes'">This is the node's last interface, so the node will be deleted too.</p>
      <p v-else-if="lastInterface === 'unknown'">
        The node's interfaces could not be counted. If this is its last interface, the node will be
        deleted too.
      </p>
    </template>
  </OnmsConfirmationDialog>
</template>

<script setup lang="ts">
import { OnmsConfirmationDialog } from '@opennms/onms-ui'

// Asked before Admin → Delete, as the legacy page's doDelete() confirm() was. Provisiond deletes a
// node left with no interfaces, so the last one says so, and so does one whose node's interfaces
// could not be counted.
defineProps<{
  visible: boolean
  ipAddress: string
  nodeLabel: string
  /** Whether it is the node's last interface: 'unknown' when they could not be counted. */
  lastInterface: 'yes' | 'no' | 'unknown'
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
