<template>
  <div class="onms-snmp-interface-details">
    <div class="snmp-interface-content">
      <PageHeader
        :title="`SNMP Interface: ${name}`"
        :crumbs="crumbs"
      />
      <p
        v-if="pageState === 'resolving'"
        data-test="snmp-interface-resolving"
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
        v-else-if="state === 'loading'"
        data-test="snmp-interface-loading"
      >
        Loading SNMP interface {{ ifIndexText }}…
      </p>
      <InterfaceLookupMessage
        v-else-if="!shown"
        testId="snmp-interface"
        :heading="lookupMessage.heading"
        :detail="lookupMessage.detail"
        :failed="state === 'error'"
        :nodeId="nodeId"
        :nodeLabel="nodeLabel"
        @retry="reload"
      />
      <!-- Keyed by node and ifIndex, so a move to another interface gives each panel a new start. -->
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
                :aria-controls="infoExpanded ? 'snmp-interface-info' : undefined"
                data-test="snmp-interface-info-toggle"
                @click="nodeStore.setSnmpInterfaceInfoExpanded(!infoExpanded)"
              />
              <SnmpInterfaceBadges :snmpInterface="shown" />
            </template>
            <template #menus="{ availableWidth }">
              <DetailsLinks
                :availableWidth="availableWidth"
                :baseHref="baseHref"
                :groups="linkGroups"
                label="SNMP interface links"
                data-test="snmp-interface-links"
                @action="onLinkAction"
              />
            </template>
          </DetailsSummaryRow>
        </div>
        <SnmpInterfaceInfoPanel
          v-if="infoExpanded && nodeStore.nodeLoaded"
          id="snmp-interface-info"
          class="snmp-interface-info"
          :node="nodeStore.node"
          :snmpInterface="shown"
        />
        <div class="onms-row">
          <div class="onms-col-6">
            <SnmpInterfaceIpAddresses
              :nodeId="nodeId"
              :ifIndex="shown.ifIndex"
            />
          </div>
          <div class="onms-col-6">
            <EventsTable
              v-if="positiveIfIndex !== undefined"
              :ifIndex="positiveIfIndex"
              :title="`Recent Events (ifIndex: ${positiveIfIndex})`"
            />
          </div>
        </div>
        <SnmpInterfaceDeleteDialog
          :visible="deleteTarget !== undefined"
          :name="deleteTarget?.name ?? name"
          :nodeLabel="nodeLabel ?? nodeId"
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
import PageHeader from '@/components/Layout/PageHeader.vue'
import DetailsLinks from '@/components/Nodes/DetailsLinks.vue'
import DetailsSummaryRow from '@/components/Nodes/DetailsSummaryRow.vue'
import EventsTable from '@/components/Nodes/EventsTable.vue'
import InterfaceLookupMessage from '@/components/Nodes/InterfaceLookupMessage.vue'
import NodeLookupMessage from '@/components/Nodes/NodeLookupMessage.vue'
import SnmpInterfaceBadges from '@/components/Nodes/SnmpInterfaces/SnmpInterfaceBadges.vue'
import SnmpInterfaceDeleteDialog from '@/components/Nodes/SnmpInterfaces/SnmpInterfaceDeleteDialog.vue'
import SnmpInterfaceInfoPanel from '@/components/Nodes/SnmpInterfaces/SnmpInterfaceInfoPanel.vue'
import SnmpInterfaceIpAddresses from '@/components/Nodes/SnmpInterfaces/SnmpInterfaceIpAddresses.vue'
import { DetailsLinkGroup } from '@/components/Nodes/detailsLinkGroups'
import { findInterfaceGraphResources } from '@/components/Nodes/interfaceGraphResources'
import {
  createSnmpInterfaceLinkGroups,
  SNMP_INTERFACE_DELETE_ITEM,
  SNMP_INTERFACE_FLOWS_ITEM,
  SNMP_INTERFACE_INFO_ITEM
} from '@/components/Nodes/SnmpInterfaces/snmpInterfaceLinkGroups'
import { useSnmpInterfaceDetails } from '@/components/Nodes/SnmpInterfaces/hooks/useSnmpInterfaceDetails'
import { useNodeRouteResolution } from '@/components/Nodes/hooks/useNodeRouteResolution'
import { useOpenFlowGraphs } from '@/components/Nodes/hooks/useOpenFlowGraphs'
import { validIfIndex } from '@/components/Nodes/utils'
import useActionFeedback from '@/composables/useActionFeedback'
import useRole from '@/composables/useRole'
import usePageTitle from '@/composables/usePageTitle'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import { parseIfIndex, snmpInterfaceRoute } from '@/lib/snmpInterfaceRoute'
import API from '@/services'
import { useMenuStore } from '@/stores/menuStore'
import { useNodeStore } from '@/stores/nodeStore'
import { Node, NodeGraphResources, PageCrumb, SnmpInterface } from '@/types'

const props = defineProps({
  id: {
    type: String
  },
  ifIndex: {
    type: String
  }
})

const menuStore = useMenuStore()
const nodeStore = useNodeStore()
const router = useRouter()
const { adminRole } = useRole()
const { openFlowGraphs } = useOpenFlowGraphs()

const baseHref = computed<string>(() => menuStore.mainMenu.baseHref)

// The route's ifIndex, undefined when it is not one, and as text: without leading zeros, or as the
// route has it when it is not an ifIndex, for the messages.
const routeIfIndex = computed<number | undefined>(() => parseIfIndex(props.ifIndex ?? ''))
const ifIndexText = computed<string>(() => String(routeIfIndex.value ?? props.ifIndex ?? ''))

// The ifIndex the events, menus and graphs use: undefined for 0, which loads the page but names no
// interface in them.
const positiveIfIndex = computed<number | undefined>(() => validIfIndex(routeIfIndex.value))

// The node, for its label: the panels fetch by id themselves.
const loadNode = (id: string) => nodeStore.getNodeById({ id } as Node)

// A foreign id is resolved and replaced with the node id on this page, keeping the ifIndex.
const nodeRouteFor = (id: string | number): RouteLocationNamedRaw => snmpInterfaceRoute(id, ifIndexText.value)
const { lookupValue, pageState, followRoute } = useNodeRouteResolution(() => props.id ?? '', nodeRouteFor, loadNode)

const nodeId = computed<string>(() => props.id ?? '')

// Another spelling of the ifIndex, with leading zeros: the page moves to the plain one, as it does
// for a foreign id, and asks for the interface only then.
const respelled = computed<boolean>(() => ifIndexText.value !== (props.ifIndex ?? ''))

watch(() => pageState.value === 'node' && respelled.value, (replace) => {
  if (replace) {
    router.replace(nodeRouteFor(nodeId.value))
  }
}, { immediate: true })

// Asked as soon as the route is canonical, alongside the node.
const { snmpInterface, state, reload } = useSnmpInterfaceDetails(
  () => (pageState.value === 'node' && !respelled.value ? nodeId.value : undefined),
  () => ifIndexText.value
)

const shown = computed<SnmpInterface | undefined>(() => (state.value === 'found' ? snmpInterface.value : undefined))

const panelKey = computed<string>(() => `${nodeId.value}|${ifIndexText.value}`)

// The store's node, once it is the route's: on a move to another node it still holds the last one.
const nodeLabel = computed<string | undefined>(() =>
  (nodeStore.nodeLoaded && String(nodeStore.node?.id) === nodeId.value ? nodeStore.node.label : undefined))

// What the page calls the interface: its ifName, else its ifDescr, else its ifIndex.
const name = computed<string>(() => shown.value?.ifName || shown.value?.ifDescr || ifIndexText.value)

const infoExpanded = computed<boolean>(() => nodeStore.snmpInterfaceInfoExpanded)

// The node's resource tree, for the Graphs menu: fetched once per node, since every interface's
// resources are in it, and only for an ifIndex that can have one. A failure leaves the item out,
// with no message, as a node with none would.
const graphResources = ref<{ nodeId: string, resources: NodeGraphResources | null }>()
let graphRequest = 0

watch(() => (pageState.value === 'node' && positiveIfIndex.value !== undefined ? nodeId.value : undefined), async (id) => {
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

const snmpResourceId = computed<string | undefined>(() => {
  const graphs = graphResources.value

  return graphs?.resources && graphs.nodeId === nodeId.value
    ? findInterfaceGraphResources(graphs.resources, undefined, positiveIfIndex.value).snmpResourceId
    : undefined
})

const linkGroups = computed<DetailsLinkGroup[]>(() => createSnmpInterfaceLinkGroups({
  nodeId: nodeId.value,
  ifIndex: positiveIfIndex.value,
  hasFlows: shown.value?.hasFlows ?? false,
  isAdmin: adminRole.value,
  snmpResourceId: snmpResourceId.value
}))

const lookupMessage = computed(() => {
  switch (state.value) {
    case 'invalid':
      return { heading: 'Invalid ifIndex', detail: `'${ifIndexText.value}' is not a valid ifIndex.` }
    case 'notFound':
      return {
        heading: 'SNMP Interface Not Found',
        detail: `Node ${nodeLabel.value ?? nodeId.value} has no SNMP interface with ifIndex ${ifIndexText.value}.`
      }
  }

  return {
    heading: 'SNMP Interface Lookup Failed',
    detail: `SNMP interface ${ifIndexText.value} could not be loaded. Try again later.`
  }
})

// Admin → Delete. The v2 DELETE has deleted the interface when it answers.
const { withSpinner, showError, showSuccess } = useActionFeedback()

// What the dialog asks to delete, kept together so the DELETE is for the interface the dialog
// named; undefined while the dialog is closed.
interface DeleteTarget {
  nodeId: string
  ifIndex: number
  name: string
}

const deleteTarget = ref<DeleteTarget>()

// A move to another interface closes the dialog: it was about the last one.
watch(panelKey, () => {
  deleteTarget.value = undefined
})

const onDelete = () => {
  if (shown.value) {
    deleteTarget.value = { nodeId: nodeId.value, ifIndex: shown.value.ifIndex, name: name.value }
  }
}

const onDeleteConfirmed = async () => {
  const target = deleteTarget.value
  deleteTarget.value = undefined

  if (!target) {
    return
  }

  const from = router.currentRoute.value.fullPath
  const result = await withSpinner(() => API.deleteSnmpInterface(target.nodeId, target.ifIndex))

  if (result === 'failed') {
    showError(`Unable to delete SNMP interface ${target.name}.`)
    return
  }

  showSuccess(result === 'notFound'
    ? `SNMP interface ${target.name} is already gone.`
    : `SNMP interface ${target.name} deleted.`)

  // The user went elsewhere while the request was pending (Back, another link): they stay there.
  if (router.currentRoute.value.fullPath === from) {
    router.push(nodeDetailsRoute(target.nodeId))
  }
}

// The menu items that are this page's own.
const onLinkAction = (item: string) => {
  if (item === SNMP_INTERFACE_INFO_ITEM) {
    nodeStore.setSnmpInterfaceInfoExpanded(true)
  } else if (item === SNMP_INTERFACE_FLOWS_ITEM && positiveIfIndex.value !== undefined) {
    openFlowGraphs(nodeId.value, positiveIfIndex.value)
  } else if (item === SNMP_INTERFACE_DELETE_ITEM) {
    onDelete()
  }
}

usePageTitle(() => (pageState.value === 'node' && shown.value ? name.value : null))

const crumbs = computed<PageCrumb[]>(() => [
  { label: 'Nodes', to: '/nodes' },
  // An empty id cannot fill the route's param, and has no node to go back to: the crumb is then plain text.
  {
    label: nodeLabel.value ?? 'Node Details',
    to: lookupValue.value ? nodeDetailsRoute(lookupValue.value) : undefined
  },
  { label: `SNMP Interface ${ifIndexText.value}` }
])
</script>

<style lang="scss" scoped>
.onms-snmp-interface-details {
  .snmp-interface-content {
    box-sizing: border-box;
    padding: 1.25rem;
  }

  .snmp-interface-info {
    margin-bottom: 1rem;
  }
}
</style>
