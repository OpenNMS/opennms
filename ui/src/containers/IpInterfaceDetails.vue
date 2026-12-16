<template>
  <div class="onms-ip-interface-details">
    <div class="ip-interface-content">
      <div class="onms-row">
        <div class="onms-col-12">
          <BreadCrumbs :items="items" />
        </div>
      </div>
      <div class="header">
        <h2>{{ heading }}</h2>
      </div>
      <p
        v-if="pageState === 'resolving'"
        data-test="ip-interface-resolving"
      >
        Looking up node {{ lookupValue }}…
      </p>
      <NodeLookupMessage
        v-else-if="pageState === 'invalid' || pageState === 'notFound' || pageState === 'error'"
        :state="pageState"
        :value="lookupValue"
        :routeFor="nodeRouteFor"
        @retry="followRoute"
      />
      <p
        v-else-if="state === 'loading' || respelled"
        data-test="ip-interface-loading"
      >
        Loading interface {{ address }}…
      </p>
      <IpInterfaceLookupMessage
        v-else-if="!shown"
        :heading="lookupMessage.heading"
        :detail="lookupMessage.detail"
        :failed="state === 'error'"
        :nodeId="props.id"
        :nodeLabel="nodeLabel"
        @retry="reload"
      />
      <!-- Keyed by node and address, so a move to another interface gives each panel a new start. -->
      <div
        v-else
        :key="panelKey"
      >
        <div class="onms-row">
          <DetailsSummaryRow class="onms-col-12">
            <template #start>
              <OnmsIconButton
                :icon="infoExpanded ? ExpandLess : ChevronRight"
                :tooltip="infoExpanded ? 'Hide interface info' : 'View interface info'"
                :aria-expanded="String(infoExpanded)"
                :aria-controls="infoExpanded ? 'ip-interface-info' : undefined"
                data-test="ip-interface-info-toggle"
                @click="nodeStore.setIpInterfaceInfoExpanded(!infoExpanded)"
              />
              <IpInterfaceBadges :ipInterface="shown" />
            </template>
            <template #menus="{ availableWidth }">
              <IpInterfaceLinks
                :availableWidth="availableWidth"
                :baseHref="baseHref"
                :context="linkContext"
                @info="nodeStore.setIpInterfaceInfoExpanded(true)"
                @delete="onDelete"
              />
            </template>
          </DetailsSummaryRow>
        </div>
        <IpInterfaceInfoPanel
          v-if="infoExpanded && nodeStore.nodeLoaded"
          id="ip-interface-info"
          class="ip-interface-info"
          :node="nodeStore.node"
          :ipInterface="shown"
          :baseHref="baseHref"
        />
        <IpInterfaceStatusBanner
          :nodeId="nodeId"
          :ipAddress="shown.ipAddress"
          :isManaged="shown.isManaged"
        />
        <div class="onms-row">
          <div class="onms-col-6 ip-interface-column">
            <IpInterfaceAvailabilityPanel
              :nodeId="nodeId"
              :ipAddress="shown.ipAddress"
              :baseHref="baseHref"
            />
            <OutagesTable
              :ipAddress="shown.ipAddress"
              title="Recent Outages"
            />
          </div>
          <div class="onms-col-6 ip-interface-column">
            <EventsTable
              v-if="shown.ipAddress !== NO_ADDRESS"
              :ipAddress="shown.ipAddress"
              :title="`Recent Events (IP Address: ${shown.ipAddress})`"
            />
            <EventsTable
              v-if="ifIndex !== undefined"
              :ifIndex="ifIndex"
              :title="`Recent Events (ifIndex: ${ifIndex})`"
            />
          </div>
        </div>
        <IpInterfaceDeleteDialog
          :visible="deleteTarget !== undefined"
          :ipAddress="deleteTarget?.ipAddress ?? shown.ipAddress"
          :nodeLabel="nodeLabel ?? nodeId"
          :lastInterface="deleteTarget?.lastInterface ?? 'no'"
          @ok="onDeleteConfirmed"
          @cancel="deleteTarget = undefined"
        />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouteLocationNamedRaw, useRouter } from 'vue-router'
import { OnmsIconButton } from '@opennms/onms-ui'
import ChevronRight from '@opennms/onms-ui/icons/navigation/ChevronRight.vue'
import ExpandLess from '@opennms/onms-ui/icons/navigation/ExpandLess.vue'
import BreadCrumbs from '@/components/Layout/BreadCrumbs.vue'
import DetailsSummaryRow from '@/components/Nodes/DetailsSummaryRow.vue'
import NodeLookupMessage from '@/components/Nodes/NodeLookupMessage.vue'
import EventsTable from '@/components/Nodes/EventsTable.vue'
import OutagesTable from '@/components/Nodes/OutagesTable.vue'
import IpInterfaceAvailabilityPanel from '@/components/Nodes/IpInterfaces/IpInterfaceAvailabilityPanel.vue'
import IpInterfaceBadges from '@/components/Nodes/IpInterfaces/IpInterfaceBadges.vue'
import IpInterfaceDeleteDialog from '@/components/Nodes/IpInterfaces/IpInterfaceDeleteDialog.vue'
import IpInterfaceInfoPanel from '@/components/Nodes/IpInterfaces/IpInterfaceInfoPanel.vue'
import IpInterfaceLinks from '@/components/Nodes/IpInterfaces/IpInterfaceLinks.vue'
import IpInterfaceLookupMessage from '@/components/Nodes/IpInterfaces/IpInterfaceLookupMessage.vue'
import IpInterfaceStatusBanner from '@/components/Nodes/IpInterfaces/IpInterfaceStatusBanner.vue'
import { IpInterfaceLinkContext } from '@/components/Nodes/IpInterfaces/ipInterfaceLinkGroups'
import { findInterfaceGraphResources } from '@/components/Nodes/IpInterfaces/interfaceGraphResources'
import { useIpInterfaceDetails } from '@/components/Nodes/IpInterfaces/hooks/useIpInterfaceDetails'
import { useNodeRouteResolution } from '@/components/Nodes/hooks/useNodeRouteResolution'
import { NO_ADDRESS, validIfIndex } from '@/components/Nodes/utils'
import useActionFeedback from '@/composables/useActionFeedback'
import useRole from '@/composables/useRole'
import usePageTitle from '@/composables/usePageTitle'
import { ipInterfaceRoute } from '@/lib/ipInterfaceRoute'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import API from '@/services'
import { useMenuStore } from '@/stores/menuStore'
import { useNodeStore } from '@/stores/nodeStore'
import { BreadCrumb, IpInterface, Node, NodeGraphResources } from '@/types'

const props = defineProps({
  id: {
    type: String
  },
  ip: {
    type: String
  }
})

const menuStore = useMenuStore()
const nodeStore = useNodeStore()
const router = useRouter()
const { adminRole } = useRole()

const baseHref = computed<string>(() => menuStore.mainMenu.baseHref)
const address = computed<string>(() => props.ip ?? '')

// The node, for its label: the panels fetch by id themselves.
const loadNode = (id: string) => nodeStore.getNodeById({ id } as Node)

// A foreign id is resolved and replaced with the node id on this page, keeping the address.
const nodeRouteFor = (id: string | number): RouteLocationNamedRaw => ipInterfaceRoute(id, address.value)
const { lookupValue, pageState, followRoute } = useNodeRouteResolution(() => props.id ?? '', nodeRouteFor, loadNode)

// Asked as soon as the route holds a canonical node id, alongside the node.
const nodeId = computed<string>(() => props.id ?? '')
const { ipInterface, state, notFoundMessage, reload } = useIpInterfaceDetails(
  () => (pageState.value === 'node' ? nodeId.value : undefined),
  () => address.value
)

// The interface, once it is the route's.
const shown = computed<IpInterface | undefined>(() =>
  (state.value === 'found' && ipInterface.value?.ipAddress === address.value ? ipInterface.value : undefined))

// The server finds an interface by any spelling of its address (compressed or full IPv6, any case,
// without its scope) and answers with the stored one, so the page moves to that, as it does for a
// foreign id.
const respelled = computed<string | undefined>(() =>
  (state.value === 'found' && ipInterface.value && ipInterface.value.ipAddress !== address.value
    ? ipInterface.value.ipAddress
    : undefined))

watch(respelled, (stored) => {
  if (stored) {
    router.replace(ipInterfaceRoute(nodeId.value, stored))
  }
})

const panelKey = computed<string>(() => `${nodeId.value}|${address.value}`)

// The store's node, once it is the route's: on a move to another node it still holds the last one.
const nodeLabel = computed<string | undefined>(() =>
  (nodeStore.nodeLoaded && String(nodeStore.node?.id) === nodeId.value ? nodeStore.node.label : undefined))

// The ifIndex the menus and graphs use: undefined when the interface has no valid one, so they need
// not check it again.
const ifIndex = computed<number | undefined>(() => validIfIndex(shown.value?.ifIndex))

const infoExpanded = computed<boolean>(() => nodeStore.ipInterfaceInfoExpanded)

// The node's resource tree, for the Graphs menu: fetched once per node, since every interface's
// resources are in it. A failure leaves the menu out, with no message, as a node with none would.
const graphResources = ref<{ nodeId: string, resources: NodeGraphResources | null }>()
let graphRequest = 0

watch(() => (pageState.value === 'node' ? nodeId.value : undefined), async (id) => {
  const request = ++graphRequest
  graphResources.value = undefined

  if (!id) {
    return
  }

  const resources = await API.getGraphResourcesForNode(id)

  if (request === graphRequest) {
    graphResources.value = { nodeId: id, resources }
  }
}, { immediate: true })

const interfaceGraphs = computed(() => {
  const graphs = graphResources.value

  return graphs?.resources && graphs.nodeId === nodeId.value
    ? findInterfaceGraphResources(graphs.resources, address.value, ifIndex.value)
    : {}
})

const linkContext = computed<IpInterfaceLinkContext>(() => ({
  nodeId: nodeId.value,
  ipAddress: address.value,
  ifIndex: ifIndex.value,
  isAdmin: adminRole.value,
  ...interfaceGraphs.value
}))

const lookupMessage = computed(() => {
  switch (state.value) {
    case 'invalid':
      return { heading: 'Invalid IP Address', detail: `'${address.value}' is not a valid IP address.` }
    case 'notFound':
      // The server says why when it can, as for an unscoped IPv6 address several interfaces share.
      return {
        heading: 'Interface Not Found',
        detail: notFoundMessage.value ?? `Node ${nodeLabel.value ?? nodeId.value} has no interface '${address.value}'.`
      }
  }

  return { heading: 'Interface Lookup Failed', detail: `Interface '${address.value}' could not be loaded. Try again later.` }
})

// Admin → Delete. The v1 DELETE only asks Provisiond to delete the interface (202), so the page
// moves on at once; the interface may still show on Node Details until Provisiond is done. When it
// is the node's last interface, Provisiond deletes the node too, so the page goes to the node list.
const { withSpinner, showError, showSuccess } = useActionFeedback()

// What the dialog asks to delete, kept together so the DELETE is for the interface the dialog
// named, with the count that was asked for its node; undefined while the dialog is closed.
interface DeleteTarget {
  nodeId: string
  ipAddress: string
  lastInterface: 'yes' | 'no' | 'unknown'
}

const deleteTarget = ref<DeleteTarget>()

// A move to another interface closes the dialog: it was about the last one.
watch(panelKey, () => {
  deleteTarget.value = undefined
})

const onDelete = async () => {
  const target = { nodeId: nodeId.value, ipAddress: address.value }
  const count = await withSpinner(() => API.getNodeIpInterfaceCount(target.nodeId))

  // The page has moved to another interface while the count was asked for: it is not this one's.
  if (nodeId.value !== target.nodeId || address.value !== target.ipAddress) {
    return
  }

  // A failed count still asks, with a warning that the node may go too.
  const lastInterface = !count.success ? 'unknown' : count.payload === 1 ? 'yes' : 'no'
  deleteTarget.value = { ...target, lastInterface }
}

const onDeleteConfirmed = async () => {
  const target = deleteTarget.value
  deleteTarget.value = undefined

  if (!target) {
    return
  }

  const { nodeId: targetNodeId, ipAddress } = target
  const from = router.currentRoute.value.fullPath
  const deleted = await withSpinner(() => API.deleteIpInterface(targetNodeId, ipAddress))

  if (!deleted) {
    showError(`Unable to delete interface ${ipAddress}.`)
    return
  }

  showSuccess(`Deletion of interface ${ipAddress} requested. It may still show for a moment.`)

  // The user went elsewhere while the request was pending (Back, another link): they stay there.
  if (router.currentRoute.value.fullPath !== from) {
    return
  }

  // Without a count (it failed) the page goes to Node Details, which says "Node not found" if this
  // was in fact the last interface: the dialog warned that it might be.
  router.push(target.lastInterface === 'yes' ? { name: 'Nodes' } : nodeDetailsRoute(targetNodeId))
}

usePageTitle(() => (pageState.value === 'node' && shown.value ? shown.value.ipAddress : null))

// The JSP's heading: the address, and the hostname when it says something the address does not.
const heading = computed<string>(() => {
  const hostName = shown.value?.hostName

  return hostName && hostName !== address.value ? `Interface: ${address.value} (${hostName})` : `Interface: ${address.value}`
})

const items = computed<BreadCrumb[]>(() => [
  { label: 'Home', to: menuStore.mainMenu.homeUrl, isAbsoluteLink: true },
  { label: 'Nodes', to: '/nodes' },
  // BreadCrumb takes a path, so the route is resolved to one: nodeDetailsRoute owns its shape. An
  // empty id cannot fill the route's param, and has no node to go back to.
  {
    label: nodeLabel.value ?? 'Node Details',
    to: lookupValue.value ? router.resolve(nodeDetailsRoute(lookupValue.value)).fullPath : '/nodes'
  },
  { label: `Interface ${address.value}`, to: '#', position: 'last' }
])
</script>

<style lang="scss" scoped>
.onms-ip-interface-details {
  .ip-interface-content {
    box-sizing: border-box;
    padding: 1.5em;
  }

  .header {
    margin-bottom: 1.25em;
  }

  .ip-interface-info {
    margin-bottom: 1rem;
  }

  // Each column's panels stacked with the grid's gap between them.
  .ip-interface-column {
    display: flex;
    flex-direction: column;
    gap: 1rem;
  }
}
</style>
