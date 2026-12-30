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
  One graph of a graph collection's view: the legacy custom view's cell. The header
  carries the graph's own title, the window, and links to the resource, its parent
  and the single-graph detail page; the body is the prefabricated graph, or a
  placeholder when the server says the entry cannot be drawn. An ad-hoc entry links
  to the builder instead and is drawn from its stored builder state. A flow entry links
  to the Flow Graphs page and is drawn from its stored selection.
-->
<template>
  <div class="gc-cell" data-test="gc-cell" :data-pdf-caption="pdfCaption">
    <div class="gc-cell__header">
      <div class="gc-cell__info">
        <div class="gc-cell__title" data-test="gc-title">{{ heading }}</div>
        <div class="gc-cell__window" data-test="gc-window">
          From {{ formatGraphInstant(graph.start) }} to {{ formatGraphInstant(graph.end) }}
        </div>
        <div v-if="graph.resource?.parent">
          <span class="gc-cell__type">{{ graph.resource.parent.typeLabel ?? 'Parent' }}:</span>
          <ResourceLink :resource="graph.resource.parent" data-test="gc-parent" />
        </div>
        <div v-if="graph.resource">
          <span class="gc-cell__type">{{ graph.resource.typeLabel ?? 'Resource' }}:</span>
          <ResourceLink :resource="graph.resource" data-test="gc-resource" />
        </div>
        <div v-if="flowInterface" data-test="gc-flow-interface">
          <span class="gc-cell__type">Interface:</span>{{ flowInterface }}
        </div>
      </div>
      <div class="gc-cell__actions">
        <OnmsIconButton
          v-if="prefab"
          variant="outlined"
          :icon="DownloadFile"
          iconSize="1rem"
          tooltip="Download this graph's data as CSV"
          tooltipPosition="left"
          :disabled="!graphRef?.hasData"
          data-test="gc-csv"
          @click="graphRef?.downloadCsv()"
        />
        <router-link v-if="detailRoute" :to="detailRoute" target="_blank" data-test="gc-detail">
          <OnmsButton
            v-onms-tooltip.top="'Open this graph on its own page in a new tab'"
            variant="outlined"
            label="Detail"
          />
        </router-link>
        <router-link v-if="builderRoute" :to="builderRoute" target="_blank" data-test="gc-builder">
          <OnmsButton variant="outlined" label="Open in the builder" />
        </router-link>
        <router-link v-if="flowRoute" :to="flowRoute" target="_blank" data-test="gc-flow-graphs">
          <OnmsButton
            v-onms-tooltip.top="'Open this selection on the Flow Graphs page, with its summary table, in a new tab'"
            variant="outlined"
            label="Open in Flow Graphs"
          />
        </router-link>
      </div>
    </div>

    <div v-if="adhoc" class="gc-cell__graph">
      <AdhocCollectionGraph
        :canvasId="canvasId"
        :adhocState="adhoc"
        :start="graph.start"
        :end="graph.end"
      />
    </div>
    <div v-else-if="flow" class="gc-cell__graph">
      <FlowCollectionGraph
        :canvasId="canvasId"
        :flowState="flow.flowState"
        :nodeId="flow.nodeId"
        :start="graph.start"
        :end="graph.end"
      />
    </div>
    <div v-else-if="prefab" class="gc-cell__graph">
      <Graph
        ref="graphRef"
        :canvasId="canvasId"
        :definition="prefab.graphtype"
        :resourceId="prefab.resource.id"
        :time="time"
        :label="prefab.resource.label"
        :isSingleGraph="true"
        :showActions="false"
      />
    </div>
    <div v-else class="gc-cell__placeholder" role="note" data-test="gc-placeholder">
      <strong>This graph cannot be drawn.</strong>
      <span v-if="graph.error">{{ graph.error }}</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, h, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { OnmsButton, OnmsIconButton } from '@opennms/onms-ui'
import DownloadFile from '@opennms/onms-ui/icons/action/DownloadFile.vue'
import Graph from '@/components/Resources/Graph.vue'
import { singleGraphLocation } from '@/lib/resourceGraphLinks'
import { GraphCollectionResource, ResolvedGraphCollectionGraph } from '@/types/graphCollection'
import AdhocCollectionGraph from './AdhocCollectionGraph.vue'
import { adhocBuilderRoute, adhocStateTitle } from './adhocCollectionState'
import FlowCollectionGraph from './FlowCollectionGraph.vue'
import { decodeFlowState, flowGraphsRoute, flowStateTitle } from './flowCollectionState'
import { ALL_INTERFACES } from '@/lib/flowGraphs'
import { formatGraphInstant, graphTimeFor, legacyHref, spaRouteForLegacyLink } from './graphCollectionTime'

const props = defineProps<{
  graph: ResolvedGraphCollectionGraph
  /** Unique within the page: two cells may draw the same graph of the same resource. */
  canvasId: string
}>()

// The resource's label, linked to the page the server names: through the router when that page is
// in this app (a node, an IP or SNMP interface), as a plain link to a legacy page otherwise, or not
// at all.
const ResourceLink = (p: { resource: GraphCollectionResource }, { attrs }: { attrs: Record<string, unknown> }) => {
  const link = p.resource.link
  if (!link) {
    return h('span', attrs, p.resource.label)
  }
  const route = spaRouteForLegacyLink(link)
  if (route) {
    return h(RouterLink, { ...attrs, to: route }, () => p.resource.label)
  }
  return h('a', { ...attrs, href: legacyHref(link) }, p.resource.label)
}
// declared so the data-test attribute falls through to the rendered element instead of becoming a prop
ResourceLink.props = ['resource']

const isAdhoc = computed(() => props.graph.kind === 'adhoc')
const isFlow = computed(() => props.graph.kind === 'flow')

const graphRef = ref<{ downloadCsv: () => void, hasData: boolean } | null>(null)

const heading = computed(() => {
  if (props.graph.title || props.graph.prefabGraphTitle) {
    return props.graph.title || props.graph.prefabGraphTitle
  }
  if (isAdhoc.value) {
    return adhocStateTitle(props.graph.adhocState) || 'Custom performance graph'
  }
  return isFlow.value ? flowStateTitle(props.graph.flowState) || 'Flow graph' : props.graph.graphtype
})

// The cell does not load the interfaces of the node, so it has the ifIndex only. The default
// title of a flow entry has the name of the interface.
const flowInterface = computed(() => {
  const ifIndex = isFlow.value ? decodeFlowState(props.graph.flowState)?.state.ifIndex : undefined
  return ifIndex === undefined || ifIndex === ALL_INTERFACES ? '' : `ifIndex ${ifIndex}`
})

const time = computed(() => graphTimeFor(props.graph.start, props.graph.end))

// the cell header as plain text, which the collection's PDF export prints above the graph
const pdfCaption = computed(() => {
  const resource = props.graph.resource
  const resourceLine = [resource?.parent, resource]
    .filter((r): r is GraphCollectionResource => !!r)
    .map(r => `${r.typeLabel ?? 'Resource'}: ${r.label}`)
    .join('    ')
  return [
    heading.value,
    `From ${formatGraphInstant(props.graph.start)} to ${formatGraphInstant(props.graph.end)}`,
    [resourceLine, flowInterface.value && `Interface: ${flowInterface.value}`].filter(Boolean).join('    ')
  ].filter(Boolean).join('\n')
})

/** The stored builder state of a drawable ad-hoc entry, or null. */
const adhoc = computed(() => (isAdhoc.value && props.graph.valid && props.graph.adhocState) || null)

/** What a drawable flow entry needs, or null. */
const flow = computed(() => {
  const { flowState, flowNodeId, valid } = props.graph
  return isFlow.value && valid && flowState && typeof flowNodeId === 'number' ? { flowState, nodeId: flowNodeId } : null
})

/** What a drawable prefab entry needs, or null. */
const prefab = computed(() => {
  const { resource, graphtype, valid } = props.graph
  return !isAdhoc.value && !isFlow.value && valid && resource && graphtype ? { resource, graphtype } : null
})

// The Flow Graphs page opens the stored selection on this very window, so what it shows matches the cell.
const flowRoute = computed(() => (flow.value ? flowGraphsRoute(flow.value.nodeId, flow.value.flowState, time.value) : null))

// The builder opens the stored state on this very window, so what it shows matches the cell.
const builderRoute = computed(() => (isAdhoc.value && props.graph.adhocState ? adhocBuilderRoute(props.graph.adhocState, time.value) : null))

// The single-graph page: one prefabricated graph for one resource (NMS-15711), not every graph of
// the resource.
const detailRoute = computed(() => {
  if (!prefab.value) {
    return null
  }
  const { resource, graphtype } = prefab.value
  return singleGraphLocation(resource.label, graphtype, resource.id)
})
</script>

<style scoped lang="scss">
.gc-cell {
  border: 1px solid var(--p-content-border-color);
  border-radius: 4px;
  background: var(--p-content-background);
  display: flex;
  flex-direction: column;
  min-width: 0;

  &__header {
    display: flex;
    justify-content: space-between;
    gap: 1rem;
    padding: 0.5rem 0.75rem;
    background: var(--p-datatable-header-cell-background);
    border-bottom: 1px solid var(--p-content-border-color);
    font-size: 0.875rem;
  }

  &__title {
    font-weight: 600;
    overflow-wrap: anywhere;
  }

  &__window {
    color: var(--p-text-muted-color);
  }

  &__info {
    display: flex;
    flex-direction: column;
    gap: 0.15rem;
    min-width: 0;
    overflow-wrap: anywhere;
  }

  &__actions {
    display: flex;
    align-items: flex-start;
    gap: 0.5rem;
    flex-shrink: 0;
  }

  &__type {
    color: var(--p-text-muted-color);
    margin-right: 0.4rem;
  }

  &__graph {
    min-width: 0;
  }

  &__placeholder {
    display: flex;
    flex-direction: column;
    gap: 0.25rem;
    padding: 1.5rem 1rem;
    color: var(--p-text-muted-color);
  }
}
</style>
