<template>
  <div class="ip-interface-lookup">
    <OnmsMessage
      :severity="failed ? 'error' : 'warn'"
      data-test="ip-interface-lookup-message"
    >
      <strong>{{ heading }}</strong>
      <div>{{ detail }}</div>
    </OnmsMessage>
    <p class="ip-interface-lookup-actions">
      <OnmsButton
        v-if="failed"
        label="Try Again"
        data-test="ip-interface-retry"
        @click="emit('retry')"
      />
      <router-link
        v-if="nodeId"
        :to="nodeDetailsRoute(nodeId)"
        data-test="ip-interface-node-link"
      >Back to node {{ nodeLabel || nodeId }}</router-link>
    </p>
  </div>
</template>

<script setup lang="ts">
import { OnmsButton, OnmsMessage } from '@opennms/onms-ui'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'

// Why the IP Interface page has no interface to show, with a way on: again after a failure, and
// back to the node when there is one.
withDefaults(defineProps<{
  heading: string
  detail: string
  /** A failure worth retrying, rather than an answer. */
  failed?: boolean
  nodeId?: string
  nodeLabel?: string
}>(), {
  failed: false,
  nodeId: undefined,
  nodeLabel: undefined
})

const emit = defineEmits<{ retry: [] }>()
</script>

<style lang="scss" scoped>
.ip-interface-lookup-actions {
  display: flex;
  align-items: center;
  gap: 1rem;
  margin-top: 1rem;
}
</style>
