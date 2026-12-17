<template>
  <OnmsDialog
    :visible="visible"
    modal
    header="Node Details"
    width="40rem"
    draggable
    @update:visible="onUpdateVisible"
  >
    <div class="node-details-content">
      <div class="onms-row" v-for="item in nodeItems" :key="item.label">
        <div class="onms-col-4">
          <span class="label">{{ item.label }}</span>
        </div>
        <div class="onms-col-8">
          <router-link v-if="item.to" :to="item.to" @click="onUpdateVisible(false)">{{ item.text }}</router-link>
          <a v-else-if="item.href" :href="item.href">{{ item.text }}</a>
          <span v-else>{{ item.text }}</span>
        </div>
      </div>
    </div>
  </OnmsDialog>
</template>

<script setup lang="ts">
import { PropType, computed } from 'vue'
import { RouteLocationNamedRaw } from 'vue-router'
import { OnmsDialog } from '@opennms/onms-ui'
import { hasEgressFlow, hasIngressFlow, NO_ADDRESS, noAddressIfIndex } from './utils'
import { useIpInterfaceQuery } from '@/components/Nodes/hooks/useIpInterfaceQuery'
import { useNodeStore } from '@/stores/nodeStore'
import { ipInterfaceRoute } from '@/lib/ipInterfaceRoute'
import { snmpInterfaceLink } from '@/lib/linkUtils'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import { useMenuStore } from '@/stores/menuStore'
import { Node } from '@/types'

const props = defineProps({
  visible: {
    required: true,
    type: Boolean
  },
  node: {
    required: false,
    type: Object as PropType<Node>
  }
})

const emit = defineEmits(['close'])

const onUpdateVisible = (value: boolean) => {
  if (!value) {
    emit('close')
  }
}

// One row: a value, linked in the app (to) or to a legacy page (href), or neither.
interface DetailItem {
  label: string
  text?: string | number
  to?: RouteLocationNamedRaw
  href?: string
}

const EMPTY = '--'
const nodeStore = useNodeStore()
const menuStore = useMenuStore()
const { getBestIpInterfaceForNode } = useIpInterfaceQuery()

// Where the IP address links: its interface page, or for a 0.0.0.0 interface its SNMP interface
// page by ifIndex, as Node Details' IP interfaces table does (the address route would show the
// node's first 0.0.0.0 interface, which may be another); nowhere for one without an ifIndex.
const ipAddressTarget = (nodeId: string | number, ipAddress: string, ifIndex?: number): Pick<DetailItem, 'to' | 'href'> => {
  const snmpIfIndex = noAddressIfIndex(ipAddress, ifIndex)

  if (snmpIfIndex !== undefined) {
    return { href: snmpInterfaceLink(menuStore.mainMenu.baseHref, nodeId, snmpIfIndex) }
  }

  return ipAddress && ipAddress !== NO_ADDRESS ? { to: ipInterfaceRoute(nodeId, ipAddress) } : {}
}

const nodeItems = computed<DetailItem[]>(() => {
  const ipLabel = getBestIpInterfaceForNode(props.node?.id || '', nodeStore.nodeToIpInterfaceMap)
  const nodeId = props.node?.id || 0
  const nodeRoute = nodeDetailsRoute(nodeId)

  return [
    { label: 'Node ID', text: props.node?.id, to: nodeRoute },
    { label: 'Node Label', text: props.node?.label, to: nodeRoute },
    { label: 'IP Address', text: ipLabel.label, ...ipAddressTarget(nodeId, ipLabel.label, ipLabel.ifIndex) },
    { label: 'Monitoring Location', text: props.node?.location },
    { label: 'FS:FID', text: `${props.node?.foreignSource || EMPTY}:${props.node?.foreignId || EMPTY}` },
    { label: 'Sys Contact', text: props.node?.sysContact || EMPTY },
    { label: 'Sys Description', text: props.node?.sysDescription || EMPTY },
    { label: 'Sys Location', text: props.node?.sysLocation || EMPTY },
    { label: 'Sys Name', text: props.node?.sysName || EMPTY },
    { label: 'Sys Object ID', text: props.node?.sysObjectId || EMPTY },
    { label: 'Flows', text: flowsText(props.node) },
    { label: 'Latitude/Longitude', text: `${props.node?.assetRecord.latitude ?? EMPTY} / ${props.node?.assetRecord.longitude ?? EMPTY}` },
    { label: 'Asset Category', text: props.node?.assetRecord.category || EMPTY },
    { label: 'Asset Description', text: props.node?.assetRecord.description || EMPTY },
    // The legacy node page's Asset Information box showed the description and these comments.
    { label: 'Asset Comments', text: props.node?.assetRecord.comment || EMPTY },
    { label: 'Maintenance Contract', text: props.node?.assetRecord.maintcontract || EMPTY }
  ]
})

const flowsText = (node?: Node) => {
  if (node) {
    const a = [hasIngressFlow(node) ? 'Ingress' : '', hasEgressFlow(node) ? 'Egress' : ''].filter(x => x.length > 0)

    if (a.length === 2) {
      return `${a[0]} / ${a[1]}`
    } else if (a.length === 1) {
      return a[0]
    }
  }

  return EMPTY
}
</script>

<style scoped lang="scss">
.node-details-content {
  min-height: 300px;
  min-width: 550px;
  overflow-x: hidden;
  overflow-y: auto;
  position: relative;

  // Each attribute is its own .onms-row, i.e. its own grid container, so the grid's gap only
  // separates the label from the value -- nothing separated one row from the next and the list
  // read as a solid block. A flex column puts the spacing back between them.
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
}

.label {
  font-weight: bold;
}
</style>
