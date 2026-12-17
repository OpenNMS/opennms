<template>
  <div
    class="onms-node-details"
    :class="{ 'onms-node-details--node': pageState === 'node' }"
  >
    <!--
      Below this width the badges, menus and panels start to wrap into each other, so the page
      keeps it and scrolls sideways instead.
    -->
    <div class="node-details-content">
      <div class="onms-row">
        <div class="onms-col-12">
          <BreadCrumbs :items="items" />
        </div>
      </div>
      <div class="header">
        <div class="heading">
          <h2>{{ heading }}</h2>
        </div>
        <div
          v-if="pageState === 'node'"
          class="header-controls"
        >
          <OnmsSelectButton
            v-model="activeTab"
            :options="tabOptions"
            option-label="label"
            option-value="value"
            aria-label="Node details view"
            data-test="node-details-tab-select"
          />
        </div>
      </div>
      <p
        v-if="pageState === 'resolving'"
        data-test="node-details-resolving"
      >
        Looking up node {{ lookupValue }}…
      </p>
      <NodeLookupMessage
        v-else-if="pageState === 'invalid' || pageState === 'notFound' || pageState === 'error'"
        :state="pageState"
        :value="lookupValue"
        @retry="followRoute"
      />
      <template v-else>
        <div
          v-if="nodeLoaded"
          class="onms-row"
        >
          <DetailsSummaryRow class="onms-col-12">
            <template #start>
              <OnmsIconButton
                :icon="systemInfoExpanded ? ExpandLess : ChevronRight"
                :tooltip="systemInfoExpanded ? 'Hide node system info' : 'View node system info'"
                :aria-expanded="String(systemInfoExpanded)"
                :aria-controls="systemInfoExpanded ? 'node-system-info' : undefined"
                data-test="node-system-info-toggle"
                @click="nodeStore.setNodeSystemInfoExpanded(!systemInfoExpanded)"
              />
              <NodeDetailsHeader :node="nodeStore.node" />
            </template>
            <template #menus="{ availableWidth }">
              <NodeDetailsLinks
                :availableWidth="availableWidth"
                :baseHref="baseHref"
                :node="nodeStore.node"
                :snmpPrimaryIpAddress="snmpPrimaryIpAddress"
                :existsInRequisition="nodeStore.existsInRequisition"
                :services="nodeStore.linkServices"
                :triggerNodeInfo="onNodeInfo"
                :data-requisition-checked="requisitionChecked || undefined"
              />
            </template>
          </DetailsSummaryRow>
        </div>
        <!--
          A row of its own under the badges, on every tab. Outside the grid above, whose row gap
          would add to the badges' bottom margin.
        -->
        <NodeSystemInfoPanel
          v-if="nodeLoaded && systemInfoExpanded"
          id="node-system-info"
          :node="nodeStore.node"
        />

        <!--
          KeepAlive so a tab mounts -- and its tables fetch -- only when first shown, then keeps its
          paging and sorting when the user switches away and back. A hidden tab does not follow the
          route (see useActiveNodeId): it refreshes for the node on screen when it is shown again.
        -->
        <KeepAlive>
          <NodeDetailsMonitoringTab
            v-if="activeTab === 'monitoring'"
            :node="nodeStore.node"
            :nodeLoaded="nodeLoaded"
            :baseHref="baseHref"
          />
          <NodeDetailsEventsTab v-else-if="activeTab === 'events'" />
          <NodeDetailsNeighborsTab v-else />
        </KeepAlive>

        <NodeDetailsDialog
          :visible="dialogVisible"
          :node="nodeStore.node"
          @close="dialogVisible = false"
        />
      </template>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { OnmsIconButton, OnmsSelectButton } from '@opennms/onms-ui'
import ChevronRight from '@opennms/onms-ui/icons/navigation/ChevronRight.vue'
import ExpandLess from '@opennms/onms-ui/icons/navigation/ExpandLess.vue'
import BreadCrumbs from '@/components/Layout/BreadCrumbs.vue'
import DetailsSummaryRow from '@/components/Nodes/DetailsSummaryRow.vue'
import NodeDetailsDialog from '@/components/Nodes/NodeDetailsDialog.vue'
import NodeDetailsEventsTab from '@/components/Nodes/NodeDetails/NodeDetailsEventsTab.vue'
import NodeDetailsHeader from '@/components/Nodes/NodeDetails/NodeDetailsHeader.vue'
import NodeDetailsLinks from '@/components/Nodes/NodeDetails/NodeDetailsLinks.vue'
import NodeDetailsMonitoringTab from '@/components/Nodes/NodeDetails/NodeDetailsMonitoringTab.vue'
import NodeDetailsNeighborsTab from '@/components/Nodes/NodeDetails/NodeDetailsNeighborsTab.vue'
import NodeLookupMessage from '@/components/Nodes/NodeLookupMessage.vue'
import NodeSystemInfoPanel from '@/components/Nodes/NodeDetails/NodeSystemInfoPanel.vue'
import { useNodeRouteResolution } from '@/components/Nodes/hooks/useNodeRouteResolution'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import useRole from '@/composables/useRole'
import usePageTitle from '@/composables/usePageTitle'
import { useMenuStore } from '@/stores/menuStore'
import { NodeDetailsTab, useNodeStore } from '@/stores/nodeStore'
import { BreadCrumb, Node } from '@/types'

const menuStore = useMenuStore()
const nodeStore = useNodeStore()
const { provisionRole } = useRole()

const props = defineProps({
  id: {
    type: String
  }
})

const baseHref = computed<string>(() => menuStore.mainMenu.baseHref)

const tabOptions: { label: string, value: NodeDetailsTab }[] = [
  { label: 'Monitoring', value: 'monitoring' },
  { label: 'Events', value: 'events' },
  { label: 'Neighbors', value: 'neighbors' }
]

const activeTab = computed<NodeDetailsTab>({
  get: () => nodeStore.nodeDetailsTab,
  set: tab => nodeStore.setNodeDetailsTab(tab)
})

// The node attributes now live behind the actions menu's Info... rather than in a panel of their
// own. The dialog takes the node it is given; this page only ever has one, so the handler
// ignores the node the menu hands back and shows the page's.
const dialogVisible = ref(false)

const onNodeInfo = () => {
  dialogVisible.value = true
}

// Panels that read the node wait for a real one: the store's node starts as {}, which is
// truthy and answers undefined for every field. The events, outages and interface tables fetch
// by node id themselves and do not need it.
const nodeLoaded = computed<boolean>(() => nodeStore.nodeLoaded)

// Fetched alongside the node: the node payload carries no interfaces, and the IP Interfaces
// table holds only whatever page it is showing.
const snmpPrimaryIpAddress = computed<string | undefined>(() => nodeStore.snmpPrimaryIpAddress)

// The System Information panel, opened from the expander before the badges. In the store, so it
// stays open from one node to the next.
const systemInfoExpanded = computed<boolean>(() => nodeStore.nodeSystemInfoExpanded)

const fetchNode = async (id: string) => {
  nodeStore.getNodeSnmpPrimaryInterface(id)
  nodeStore.getNodeCriticalPath(id)
  nodeStore.getNodeLinkServices(id)

  await nodeStore.getNodeById({ id } as Node)
}

// The tabs read route.params.id themselves (useActiveNodeId), so they mount only once the route
// holds a canonical node id; a foreign id is resolved and replaced first.
const { lookupValue, pageState, followRoute } = useNodeRouteResolution(() => props.id ?? '', nodeDetailsRoute, fetchNode)

// Only the route's own node: on a move to another node the store still holds the last one until the fetch lands.
usePageTitle(() => {
  const node = nodeStore.node

  return pageState.value === 'node' && node?.label && String(node.id) === props.id ? node.label : null
})

const heading = computed<string>(() => {
  if (pageState.value !== 'node') {
    return 'Node Details'
  }

  // The store starts with an empty node object, so the label is what says the fetch has landed.
  const node = nodeStore.node

  return node?.label ? `Node Details for ${node.label} (ID: ${node.id})` : 'Node Details for'
})

const homeUrl = computed<string>(() => menuStore.mainMenu.homeUrl)

const items = computed<BreadCrumb[]>(() => [
  { label: 'Home', to: homeUrl.value, isAbsoluteLink: true },
  { label: 'Nodes', to: '/nodes' },
  { label: 'Node Details', to: '#', position: 'last' }
])

// Whether the requisition check has answered for this node, so the links row's Edit in Requisition
// action is final. On the links row as data-requisition-checked: the smoke tests wait for it
// before they check that the action is absent.
const requisitionChecked = computed(() =>
  nodeStore.nodeLoaded && nodeStore.existsInRequisitionNodeId === nodeStore.node?.id)

// The Edit in Requisition action needs to know whether the node is in its requisition, which the
// node payload does not say. Asked once the node has loaded, and only of a user who could use
// the answer; roles can arrive after the node, so both are followed.
watch(
  [() => (nodeStore.nodeLoaded ? nodeStore.node : undefined), provisionRole],
  ([node, canEdit]) => {
    if (node && canEdit) {
      nodeStore.getNodeExistsInRequisition(node)
    }
  },
  { immediate: true }
)
</script>

<style lang="scss" scoped>
.onms-node-details {
  // Scrolls sideways below the content's minimum width (the page itself cannot: <html> hides its
  // horizontal overflow).
  overflow-x: auto;

  // A scroll container clips in both directions, though, and the link menus' dropdowns are not
  // teleported out of it, so a short tab (an empty Neighbors tab, say) leaves room for the deepest
  // of them -- the hamburger list with one submenu open -- below the header. Only while a node is
  // shown: the lookup and error messages have no menus. Remove this if OnmsMenubar gets an
  // appendTo (teleported dropdowns).
  &.onms-node-details--node {
    min-height: 36rem;
  }

  .node-details-content {
    box-sizing: border-box;
    min-width: 1200px;
    padding: 1.5em;
  }

  .header {
    display: flex;
    justify-content: space-between;
    align-items: center;
    margin-bottom: 1.25em;
    padding: 0;

    .header-controls {
      display: flex;
      align-items: center;
      gap: 0.75em;
    }
  }

}
</style>
