<template>
  <NodeDetailsPanel title="Availability">
    <template #actions>
      <TimeControls
        label="Range:"
        :initial-label="initialRangeLabel"
        data-test="availability-range"
        @update-time="onUpdateTime"
      />
    </template>

    <NodeAvailabilityBody
      subject="interface"
      :model="model"
      :ticks="ticks"
      :timeline="timeline"
      :range-label="rangeLabel"
      :base-href="baseHref"
      :node-id="nodeId"
      :show-spinner="showSpinner"
      :is-fetching="isFetching"
      :load-failed="loadFailed"
      :has-loaded="hasLoaded"
      :total-interfaces="totalInterfaces"
    />
  </NodeDetailsPanel>
</template>

<script setup lang="ts">
import NodeDetailsPanel from '@/components/Nodes/NodeDetailsPanel.vue'
import NodeAvailabilityBody from '@/components/Nodes/NodeAvailabilityBody.vue'
import TimeControls from '@/components/Common/TimeControls.vue'
import { useNodeAvailability } from '@/components/Nodes/hooks/useNodeAvailability'

// One interface's availability: the node's roster and timeline cut to that interface on the
// server. A single row, so no paging and nothing left out; the range is shared with Node Details
// through the node store, as the node panels share it.
const props = defineProps<{
  nodeId: string
  ipAddress: string
  baseHref: string
}>()

const {
  model,
  ticks,
  initialRangeLabel,
  rangeLabel,
  onUpdateTime,
  isFetching,
  showSpinner,
  loadFailed,
  hasLoaded,
  totalInterfaces,
  timeline
} = useNodeAvailability(() => props.nodeId, { limit: 1, offset: 0 }, () => props.ipAddress)
</script>
