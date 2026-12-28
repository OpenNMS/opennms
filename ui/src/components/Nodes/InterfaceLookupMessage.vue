<template>
  <div>
    <OnmsMessage
      :severity="failed ? 'error' : 'warn'"
      :data-test="`${testId}-lookup-message`"
    >
      <strong>{{ heading }}</strong>
      <div>{{ detail }}</div>
    </OnmsMessage>
    <p class="interface-lookup-actions">
      <OnmsButton
        v-if="failed"
        label="Try Again"
        :data-test="`${testId}-retry`"
        @click="emit('retry')"
      />
      <router-link
        v-if="nodeId"
        :to="nodeDetailsRoute(nodeId)"
        :data-test="`${testId}-node-link`"
      >Back to node {{ nodeLabel || nodeId }}</router-link>
    </p>
  </div>
</template>

<script setup lang="ts">
import { OnmsButton, OnmsMessage } from '@opennms/onms-ui'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'

// Why an interface page has no interface to show, with a way on: again after a failure, and
// back to the node when there is one.
withDefaults(defineProps<{
  heading: string
  detail: string
  /** Starts the data-test values, which each page has its own of: 'ip-interface' gives 'ip-interface-retry'. */
  testId: string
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
.interface-lookup-actions {
  display: flex;
  align-items: center;
  gap: 1rem;
  margin-top: 1rem;
}
</style>
