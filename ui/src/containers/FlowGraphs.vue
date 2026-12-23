<template>
  <div class="flow-graphs">
    <PageHeader
      :title="title"
      :crumbs="crumbs"
    />
    <TableCard>
      <div class="content">
        <div class="toolbar">
          <TimeControls
            :key="timeControlsKey"
            label="Time Range:"
            :initialLabel="timeLabel(state.time)"
            class="time-controls"
            @updateTime="onTimeUpdate"
          />
          <FormField
            label="Node"
            for="flow-node"
            class="field field-node"
          >
            <OnmsSelect
              inputId="flow-node"
              :modelValue="selectedNode"
              :options="nodeOptions"
              optionLabel="label"
              optionValue="value"
              placeholder="Select a node"
              filter
              fluid
              data-test="flow-node"
              @update:modelValue="onNodeUpdate"
            />
          </FormField>
          <FormField
            label="Interface"
            for="flow-interface"
            class="field field-interface"
          >
            <OnmsSelect
              inputId="flow-interface"
              :modelValue="state.ifIndex"
              :options="interfaceOptions"
              optionLabel="label"
              optionValue="value"
              fluid
              data-test="flow-interface"
              @update:modelValue="(value) => state.ifIndex = value as number"
            />
          </FormField>
          <FormField
            label="Visualization"
            for="flow-view"
            class="field field-view"
          >
            <OnmsSelect
              inputId="flow-view"
              :modelValue="state.view"
              :options="FLOW_VIEWS"
              optionLabel="label"
              optionValue="id"
              fluid
              data-test="flow-view"
              @update:modelValue="onViewUpdate"
            />
          </FormField>
          <FormField
            v-if="ranked"
            label="Top"
            for="flow-top-n"
            class="field field-narrow"
          >
            <OnmsSelect
              inputId="flow-top-n"
              :modelValue="state.topN"
              :options="TOP_N_OPTIONS"
              fluid
              data-test="flow-top-n"
              @update:modelValue="(value) => state.topN = value as number"
            />
          </FormField>
          <FormField
            label="DSCP"
            for="flow-dscp"
            class="field"
          >
            <OnmsMultiSelect
              inputId="flow-dscp"
              :modelValue="selectedDscpOptions"
              :options="dscpOptions"
              optionLabel="label"
              dataKey="value"
              placeholder="All"
              :maxSelectedLabels="2"
              fluid
              data-test="flow-dscp"
              @update:modelValue="onDscpUpdate"
            />
          </FormField>
          <FormField
            v-if="hasIncludeOther(state.view)"
            label="Include Other"
            for="flow-include-other"
            class="field field-toggle"
          >
            <OnmsToggleSwitch
              inputId="flow-include-other"
              :modelValue="state.includeOther"
              data-test="flow-include-other"
              @update:modelValue="(value) => state.includeOther = value"
            />
          </FormField>
          <FormField
            v-if="isPaths"
            label="Swap Sides"
            for="flow-swap-sides"
            class="field field-toggle"
          >
            <OnmsToggleSwitch
              inputId="flow-swap-sides"
              :modelValue="state.swapSides"
              data-test="flow-swap-sides"
              @update:modelValue="(value) => state.swapSides = value"
            />
          </FormField>
          <div class="actions">
            <OnmsIconButton
              v-if="canAddToCollection"
              variant="outlined"
              :icon="Dashboard"
              iconSize="1rem"
              tooltip="Add this graph to a graph collection"
              tooltipPosition="left"
              aria-label="Add this graph to a graph collection"
              :disabled="!collectionGraph"
              data-test="flow-add-to-collection"
              @click="addToCollectionOpen = true"
            />
            <OnmsIconButton
              variant="outlined"
              :icon="Cycle"
              iconSize="1rem"
              tooltip="Refresh"
              tooltipPosition="left"
              aria-label="Refresh"
              data-test="flow-refresh"
              @click="refresh"
            />
          </div>
        </div>

        <p
          v-if="exporterNote"
          class="note"
          data-test="flow-exporter-note"
        >{{ exporterNote }}</p>
        <p
          v-if="canAddToCollection && nodeNote"
          class="note"
          role="status"
          data-test="flow-node-note"
        >{{ nodeNote }}</p>

        <!-- The width of the title is the width of the chart, and the title is always mounted. -->
        <h2
          ref="chartWidthSource"
          class="subtitle1 chart-title"
        >{{ chartTitle }}</h2>
        <FlowSankeyChart
          v-if="isPaths"
          :data="sankeyData"
          :swapped="state.swapSides"
          :loading="summaryLoading"
          :error="summaryError"
        />
        <FlowSeriesChart
          v-else
          :data="rateData"
          :loading="seriesLoading"
          :error="seriesError"
          :ariaLabel="`Throughput by ${view.entry} in bits per second`"
        />

        <FlowSummaryTable
          class="summary"
          :title="`Data Usage by ${dimensionLabel}${topSuffix}`"
          :table="summaryTable"
          :loading="summaryLoading"
          :error="summaryError"
          :fileStem="`flows-node-${id}-${view.dimension}`"
        />
      </div>
    </TableCard>

    <AddToGraphCollectionDialog
      v-if="collectionGraph"
      :visible="addToCollectionOpen"
      :graph="collectionGraph"
      :details="collectionDetails"
      @update:visible="(value: boolean) => addToCollectionOpen = value"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { OnmsIconButton, OnmsMultiSelect, OnmsSelect, OnmsToggleSwitch } from '@opennms/onms-ui'
import Cycle from '@opennms/onms-ui/icons/action/Cycle.vue'
import Dashboard from '@opennms/onms-ui/icons/action/Dashboard.vue'

import FormField from '@/components/Common/FormField.vue'
import TableCard from '@/components/Common/TableCard.vue'
import TimeControls from '@/components/Common/TimeControls.vue'
import FlowSankeyChart from '@/components/FlowGraphs/FlowSankeyChart.vue'
import FlowSeriesChart from '@/components/FlowGraphs/FlowSeriesChart.vue'
import FlowSummaryTable from '@/components/FlowGraphs/FlowSummaryTable.vue'
import AddToGraphCollectionDialog from '@/components/GraphCollections/AddToGraphCollectionDialog.vue'
import { flowNodeCriteria, flowStateFrom } from '@/components/GraphCollections/flowCollectionState'
import PageHeader from '@/components/Layout/PageHeader.vue'
import useFlowSeries from '@/composables/useFlowSeries'
import usePageTitle from '@/composables/usePageTitle'
import useRole from '@/composables/useRole'
import {
  ALL_INTERFACES,
  decodeFlowGraphsState,
  defaultIncludeOther,
  dscpLabel,
  encodeFlowGraphsState,
  FLOW_VIEWS,
  flowChartTitle,
  FlowGraphsState,
  FlowRouteQuery,
  hasIncludeOther,
  hasTopN,
  resolveFlowWindow,
  timeLabel,
  TOP_N_OPTIONS,
  toSankeyData,
  toSummaryTable
} from '@/lib/flowGraphs'
import { getFlowDscpValues, getFlowExporter, getFlowExporters, getFlowSummary } from '@/services/flowService'
import { lookupNodeById } from '@/services/nodeService'
import { PageCrumb, StartEndTime } from '@/types'
import { GraphCollectionGraph } from '@/types/graphCollection'
import {
  FlowInterface,
  FlowExporterNode,
  FlowQuery,
  FlowSankeyData,
  FlowSummaryResponse,
  FlowSummaryTable as FlowSummaryTableData,
  FlowView
} from '@/types/flow'

/**
 * Flow graphs for one node: throughput over time and total data usage, by application,
 * conversation, host or DSCP value, for one interface or for all of them. One more view shows
 * the top conversations as a Sankey diagram (host, application, host). The data comes from
 * the flow REST API (/rest/flows). The selection is kept in the route query, so the address of
 * the page can be bookmarked or shared.
 */
const props = defineProps<{
  /** The database id of the node. Not set when the page is opened from the menu. */
  id?: string
}>()

const route = useRoute()
const router = useRouter()

const state = reactive<FlowGraphsState>(decodeFlowGraphsState(route.query as FlowRouteQuery))

// TimeControls owns its label after it is mounted. A new key mounts it again when the time comes
// from the address and not from the control.
const timeControlsKey = ref(0)

const view = computed(() => {
  return FLOW_VIEWS.find(v => v.id === state.view) ?? FLOW_VIEWS[0]
})
const ranked = computed(() => {
  return hasTopN(state.view)
})
const isPaths = computed(() => {
  return state.view === 'paths'
})

// The paths view shows the conversations, so its table is the table of the Conversations view.
const dimensionLabel = computed(() => {
  return FLOW_VIEWS.find(v => v.id === view.value.dimension)?.label ?? view.value.label
})
const topSuffix = computed(() => {
  return ranked.value ? ` (Top ${state.topN})` : ''
})

const chartTitle = computed(() => {
  return flowChartTitle(state.view, state.topN)
})

// ---- node ----

const nodeLabel = ref('')
// The node as a graph collection entry stores it. Not set until the node is loaded.
const nodeCriteria = ref('')

// Why the graph cannot be added to a collection: the entry stores the node, so it needs the node.
const nodeNote = ref('')

const loadNode = async () => {
  nodeLabel.value = ''
  nodeCriteria.value = ''
  nodeNote.value = ''
  const id = props.id

  if (!id) {
    return
  }

  const result = await lookupNodeById(id)

  if (id !== props.id) {
    return
  }

  const node = result.success ? result.payload : null

  if (node) {
    nodeLabel.value = node.label ?? ''
    nodeCriteria.value = flowNodeCriteria({ id, foreignSource: node.foreignSource, foreignId: node.foreignId })
  } else {
    nodeNote.value = result.success ?
      `Node ${id} was not found. This graph cannot be added to a graph collection.` :
      'The node could not be loaded. This graph cannot be added to a graph collection. Reload the page to try again.'
  }
}

usePageTitle(() => nodeLabel.value || null)

// The same title with and without a node: the node is in the selector and in the trail.
const title = 'Flow Graphs'

const crumbs = computed<PageCrumb[]>(() => {
  return props.id ?
    [
      { label: 'Nodes', to: '/nodes' },
      { label: nodeLabel.value || 'Node Details', to: `/node/${props.id}` },
      { label: 'Flow Graphs' }
    ] :
    [{ label: 'Flow Graphs' }]
})

// The nodes that have flows, for the node selector.
const exporters = ref<FlowExporterNode[]>([])
const exportersLoaded = ref(false)
const exportersError = ref('')

const selectedNode = computed(() => {
  return props.id ? Number(props.id) : undefined
})

const nodeOptions = computed(() => {
  const options = exporters.value
    .map(node => ({ label: node.label || `Node ${node.id}`, value: node.id }))
    .sort((a, b) => a.label.localeCompare(b.label, undefined, { numeric: true }) || a.value - b.value)

  // Two nodes can have one label, and the selector must tell them apart.
  const counts = new Map<string, number>()
  options.forEach(o => counts.set(o.label, (counts.get(o.label) ?? 0) + 1))
  options.forEach((o) => {
    if ((counts.get(o.label) ?? 0) > 1) {
      o.label = `${o.label} (ID: ${o.value})`
    }
  })

  // The node of the address is kept when the list does not have it (it has no flows, or the
  // list did not load), so the control shows what the page queries.
  const selected = selectedNode.value

  if (selected !== undefined && !options.some(o => o.value === selected)) {
    options.unshift({ label: nodeLabel.value || `Node ${selected}`, value: selected })
  }

  return options
})

const nodeRoute = (id: number, query: FlowRouteQuery) => ({ path: `/flowgraphs/${id}`, query })

// The interfaces are those of one node, so the interface filter is not kept for the new node.
// The state is read back from the new address, as for any navigation.
const onNodeUpdate = (value: unknown) => {
  if (typeof value === 'number' && value !== selectedNode.value) {
    router.push(nodeRoute(value, encodeFlowGraphsState({ ...state, ifIndex: ALL_INTERFACES })))
  }
}

const loadExporters = async () => {
  const result = await getFlowExporters()

  exporters.value = result.success ? (result.payload ?? []) : []
  exportersError.value = result.success ? '' : result.message
  exportersLoaded.value = true

  // Opened without a node (from the menu): go to the first node of the list, as the node
  // variable of the Flow Deep Dive dashboard does. This is not a step in the history.
  if (!props.id && nodeOptions.value.length) {
    router.replace(nodeRoute(nodeOptions.value[0].value, route.query as FlowRouteQuery))
  }
}

// ---- interfaces and DSCP values ----

const interfaces = ref<FlowInterface[]>([])
const exporterLoaded = ref(false)
const exporterError = ref('')

const interfaceOptions = computed(() => {
  const options = [
    { label: 'All interfaces', value: ALL_INTERFACES },
    ...interfaces.value.map(i => ({ label: `${i.name || i.descr || 'ifIndex'} (${i.index})`, value: i.index }))
  ]

  // An interface from the address that the exporter does not list is kept, so the control shows
  // what the page queries.
  if (!options.some(o => o.value === state.ifIndex)) {
    options.push({ label: `ifIndex ${state.ifIndex}`, value: state.ifIndex })
  }

  return options
})

const exporterNote = computed(() => {
  if (exportersError.value) {
    return exportersError.value
  }

  if (!props.id) {
    return exportersLoaded.value && !exporters.value.length ? 'No node has flows.' : ''
  }

  if (exporterError.value) {
    return exporterError.value
  }

  return exporterLoaded.value && !interfaces.value.length ? 'No interface of this node has flows.' : ''
})

const loadExporter = async () => {
  exporterLoaded.value = false
  const id = props.id

  if (!id) {
    interfaces.value = []
    return
  }

  const result = await getFlowExporter(id)

  if (id !== props.id) {
    return
  }

  interfaces.value = result.success ?
    [...(result.payload?.interface ?? [])].sort((a, b) => a.index - b.index) :
    []
  exporterError.value = result.success ? '' : result.message
  exporterLoaded.value = true
}

const dscpValues = ref<number[]>([])

// The selected values stay in the list when the interface or the time range no longer has them:
// the filter is still applied, and the user must be able to see it and remove it.
const dscpOptions = computed(() =>
  [...new Set([...dscpValues.value, ...state.dscp])]
    .sort((a, b) => a - b)
    .map(value => ({ label: dscpLabel(value), value })))

const selectedDscpOptions = computed(() => {
  return dscpOptions.value.filter(o => state.dscp.includes(o.value))
})

const onDscpUpdate = (selected: unknown[]) => {
  state.dscp = (selected as { value: number }[]).map(o => o.value)
}

// ---- data ----

// The step of a series comes from the width of the chart. The chart itself is not mounted in
// the paths view, and a load starts before the DOM changes, so the width is read from an element
// that is always there and has the same width.
const chartWidthSource = ref<HTMLElement | null>(null)
const { rateData, seriesLoading, seriesError, loadSeries, cancelSeries } = useFlowSeries(chartWidthSource)

// The diagram is made from the summary and the side choice, so a swap does not need a new load.
const summaryPayload = ref<FlowSummaryResponse | null>(null)
const sankeyData = computed<FlowSankeyData | null>(() =>
  summaryPayload.value ? toSankeyData(summaryPayload.value, state.swapSides) : null)
const summaryTable = ref<FlowSummaryTableData | null>(null)
const summaryLoading = ref(false)
const summaryError = ref('')

// Only the answers to the newest load are used.
let loadSequence = 0

const load = async () => {
  const sequence = ++loadSequence
  const isCurrent = () => sequence === loadSequence

  // No node yet: there is nothing to ask for, and nothing of another node to show.
  if (!props.id) {
    cancelSeries()
    rateData.value = null
    summaryTable.value = null
    summaryPayload.value = null
    summaryLoading.value = false
    return
  }

  const { dimension } = view.value
  const paths = isPaths.value
  const { start, end } = resolveFlowWindow(state.time)
  const scope = {
    exporterNode: props.id,
    ifIndex: state.ifIndex === ALL_INTERFACES ? undefined : state.ifIndex,
    start,
    end
  }
  const query: FlowQuery = {
    ...scope,
    dscp: state.dscp,
    topN: state.topN,
    includeOther: state.includeOther
  }
  // As in the Flow Deep Dive dashboard, "Include Other" is for the chart only, and a table has
  // no "Other" row. The paths view shows the total of "Other" as a note, so it asks for the row
  // and keeps it out of the table.
  const summaryQuery: FlowQuery = { ...query, includeOther: paths }

  summaryLoading.value = true

  // The paths view is made from the summary only.
  const series = paths ? cancelSeries() : loadSeries(dimension, query)

  const summary = getFlowSummary(dimension, summaryQuery).then((result) => {
    if (!isCurrent()) {
      return
    }

    const payload = result.success ? result.payload : undefined

    summaryTable.value = payload ? toSummaryTable(payload, !paths) : null
    summaryPayload.value = payload && paths ? payload : null
    summaryError.value = result.success ? '' : result.message
    summaryLoading.value = false
  })

  // The values the DSCP filter offers. A failure leaves the filter with the selected values only.
  const dscp = getFlowDscpValues(scope).then((result) => {
    if (isCurrent()) {
      dscpValues.value = result.success ? (result.payload ?? []) : []
    }
  })

  await Promise.all([series, summary, dscp])
}

// A relative time range is resolved against the clock at each load, so Refresh moves it to now.
const refresh = () => load()

// A view chosen by the user starts with its own default for "Include Other".
const onViewUpdate = (value: unknown) => {
  state.view = value as FlowView
  state.includeOther = defaultIncludeOther(state.view)
}

const onTimeUpdate = (time: StartEndTime) => {
  state.time = time
}

// ---- graph collections ----

// Graph collections take any logged-in user who is not read-only, as the server enforces.
const { readOnlyRole, rolesAreLoaded } = useRole()
const canAddToCollection = computed(() => rolesAreLoaded.value && !readOnlyRole.value)
const addToCollectionOpen = ref(false)

const interfaceLabel = computed(() => {
  return interfaceOptions.value.find(o => o.value === state.ifIndex)?.label ?? `ifIndex ${state.ifIndex}`
})

// The entry has the selection without the time range: the timespan of the entry gives the time
// range, as for each other graph of a collection. The default title has the name of the
// interface, because a collection cell does not load the interfaces of the node.
const collectionGraph = computed<GraphCollectionGraph | null>(() => {
  return nodeCriteria.value ?
    {
      kind: 'flow',
      title: state.ifIndex === ALL_INTERFACES ? chartTitle.value : `${chartTitle.value}: ${interfaceLabel.value}`,
      resourceId: null,
      graphtype: null,
      timespan: '1_day',
      flowState: flowStateFrom(nodeCriteria.value, state)
    } :
    null
})

const collectionDetails = computed(() => [
  { label: 'Node', value: nodeLabel.value || `Node ${props.id}` },
  { label: 'Interface', value: interfaceLabel.value },
  { label: 'Graph', value: chartTitle.value }
])

// ---- address ----

// The query that this page wrote last. A route change to another query is a navigation (Back, or
// an edited address), and the state is read from it.
let writtenQuery = JSON.stringify(encodeFlowGraphsState(state))

// What a load depends on: the node, and all of the selection but the side choice of the diagram.
const loadKey = () => {
  return JSON.stringify({ ...encodeFlowGraphsState(state), swap: undefined, time: state.time, id: props.id })
}

watch(state, () => {
  const query = encodeFlowGraphsState(state)
  const text = JSON.stringify(query)

  if (text !== writtenQuery) {
    writtenQuery = text
    router.replace({ query })
  }
})

// One load for one change. A new node can come with a new query (the interface filter is not
// kept for the new node), and the node and the query do not change at the same moment. This
// watcher runs after the two are in, so the requests are sent one time, for the new node.
watch(loadKey, () => {
  load()
}, { flush: 'post' })

watch(() => route.query, (query) => {
  const decoded = decodeFlowGraphsState(query as FlowRouteQuery)
  const text = JSON.stringify(encodeFlowGraphsState(decoded))

  if (text !== writtenQuery) {
    writtenQuery = text
    Object.assign(state, decoded)
    timeControlsKey.value++
  }
})

watch(() => props.id, () => {
  loadNode()
  loadExporter()
})

onMounted(() => {
  loadExporters()
  loadNode()
  loadExporter()
  load()
})

// An answer that comes after the page is closed is not used.
onBeforeUnmount(() => {
  loadSequence++
})
</script>

<style scoped lang="scss">
@import '@/styles/onms-typography';

.flow-graphs {
  .content {
    padding: 0 1.25rem;
  }

  .toolbar {
    display: flex;
    flex-wrap: wrap;
    align-items: flex-end;
    gap: 1rem 1.5rem;
    margin-bottom: 1.25rem;

    // TimeControls is a grid row of its own; here it is one item of the toolbar.
    .time-controls {
      flex: 0 0 auto;
      width: auto;
      margin: 0;
    }

    .field {
      flex: 0 1 12rem;
      min-width: 9rem;
    }

    .field-node {
      flex: 0 1 16rem;
      min-width: 12rem;
    }

    .field-interface {
      flex-basis: 18rem;
    }

    // Wide enough for "Conversation Paths".
    .field-view {
      flex-basis: 15rem;
    }

    .field-narrow {
      flex: 0 0 6rem;
      min-width: 6rem;
    }

    // A switch is smaller than a select. The field takes the height of the fields beside it, so
    // its label is in line with their labels, and the bottom edge of the switch is in line with
    // the bottom edge of the selects.
    .field-toggle {
      flex: 0 0 auto;
      align-self: stretch;
      min-width: 0;

      :deep(.p-toggleswitch) {
        align-self: flex-start;
        margin-top: auto;
      }
    }

    // The buttons are at the end of the row.
    .actions {
      display: flex;
      gap: 0.75rem;
      margin-left: auto;
    }
  }

  .note {
    margin: 0 0 1.25rem;
    color: var(--p-text-muted-color);
  }

  .chart-title {
    margin: 0 0 0.5rem;
  }

  .summary {
    margin-top: 2rem;
  }
}
</style>
