<!--
Licensed to The OpenNMS Group, Inc (TOG) under one or more
contributor license agreements.  See the LICENSE.md file
distributed with this work for additional information
regarding copyright ownership.

TOG licenses this file to You under the GNU Affero General
Public License Version 3 (the "License") or (at your option)
any later version.  You may not use this file except in
compliance with the License.  You may obtain a copy of the
License at:

     https://www.gnu.org/licenses/agpl-3.0.txt

Unless required by applicable law or agreed to in writing,
software distributed under the License is distributed on an
"AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
either express or implied.  See the License for the specific
language governing permissions and limitations under the
License.
-->

<!--
  A flow graph inside a graph collection: the selection of the Flow Graphs page stored with
  the entry, drawn over the window the collection gives it. The cell shows the chart only; the
  summary table is on the Flow Graphs page, which the cell header links to. One cell makes one
  request to the flow API.
-->
<template>
  <div class="gc-flow" data-test="gc-flow">
    <!-- This element has the width of the chart, without the padding of the cell, and is mounted in all states. -->
    <div ref="widthSource"></div>
    <p v-if="!decoded" class="gc-flow__error" role="note" data-test="gc-flow-error">
      The stored flow graph selection could not be read.
    </p>
    <FlowSankeyChart
      v-else-if="isPaths"
      :canvasId="canvasId"
      :data="sankeyData"
      :swapped="decoded.state.swapSides"
      :maxHeight="MAX_PATHS_HEIGHT"
      :loading="summaryLoading"
      :error="summaryError"
    />
    <FlowSeriesChart
      v-else
      :canvasId="canvasId"
      :data="rateData"
      :loading="seriesLoading"
      :error="seriesError"
      :ariaLabel="`Throughput by ${view.entry} in bits per second`"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import FlowSankeyChart from '@/components/FlowGraphs/FlowSankeyChart.vue'
import FlowSeriesChart from '@/components/FlowGraphs/FlowSeriesChart.vue'
import useFlowSeries from '@/composables/useFlowSeries'
import { ALL_INTERFACES, FLOW_VIEWS, toSankeyData } from '@/lib/flowGraphs'
import { getFlowSummary } from '@/services/flowService'
import { FlowQuery, FlowSankeyData, FlowSummaryResponse } from '@/types/flow'
import { decodeFlowState } from './flowCollectionState'

// The diagram of the page grows with the number of hosts. In a collection, a cell that is much
// higher than the cells beside it makes the row uneven, so the height has a limit here.
const MAX_PATHS_HEIGHT = 520

const props = defineProps<{
  /** The stored selection: the query string of the Flow Graphs page address with the node. */
  flowState: string
  /** The database id of the node, as the server found it for this view. */
  nodeId: number
  /** The window, in epoch milliseconds. */
  start: number
  end: number
  /** Unique within the page. */
  canvasId: string
}>()

const decoded = computed(() => decodeFlowState(props.flowState))

const view = computed(() => {
  return FLOW_VIEWS.find(v => v.id === decoded.value?.state.view) ?? FLOW_VIEWS[0]
})
const isPaths = computed(() => {
  return view.value.id === 'paths'
})

const widthSource = ref<HTMLElement | null>(null)
const { rateData, seriesLoading, seriesError, loadSeries } = useFlowSeries(widthSource)

const summaryPayload = ref<FlowSummaryResponse | null>(null)
const summaryLoading = ref(false)
const summaryError = ref('')
const sankeyData = computed<FlowSankeyData | null>(() =>
  summaryPayload.value ? toSankeyData(summaryPayload.value, decoded.value?.state.swapSides ?? false) : null)

// Only the answer to the newest load is used.
let summarySequence = 0

const loadSummary = async (query: FlowQuery) => {
  const sequence = ++summarySequence

  summaryLoading.value = true
  const result = await getFlowSummary(view.value.dimension, query)

  if (sequence !== summarySequence) {
    return
  }

  summaryPayload.value = result.success ? result.payload ?? null : null
  summaryError.value = result.success ? '' : result.message
  summaryLoading.value = false
}

const draw = () => {
  const state = decoded.value?.state

  if (!state) {
    return
  }

  const query: FlowQuery = {
    exporterNode: props.nodeId,
    ifIndex: state.ifIndex === ALL_INTERFACES ? undefined : state.ifIndex,
    start: props.start,
    end: props.end,
    dscp: state.dscp,
    topN: state.topN,
    includeOther: state.includeOther
  }

  // The diagram is made from the summary. It shows the total of "Other" as a note, so it asks
  // for that row, as the page does.
  if (isPaths.value) {
    loadSummary({ ...query, includeOther: true })
  } else {
    loadSeries(view.value.dimension, query)
  }
}

// One load for each cell. The grid key has the selection, the node and the window, so the grid
// makes a new cell when one of them changes, and the props of a mounted cell stay the same.
onMounted(draw)

onBeforeUnmount(() => {
  summarySequence++
})
</script>

<style scoped lang="scss">
.gc-flow {
  min-width: 0;
  padding: 0.5rem 0.75rem;
}

.gc-flow__error {
  padding: 1rem 0.25rem;
  color: var(--p-text-muted-color);
}
</style>
