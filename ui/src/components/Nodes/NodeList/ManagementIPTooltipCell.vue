<template>
  <a
    v-if="snmpIfIndex !== undefined"
    v-onms-tooltip.top="tooltipTitle"
    :href="snmpInterfaceLink(baseHref, node.id, snmpIfIndex)"
    class="pointer"
    data-test="management-ip-snmp-link"
  >{{ ipInfo.label }}</a>
  <router-link
    v-else-if="ipInfo.label && ipInfo.label !== NO_ADDRESS"
    v-onms-tooltip.top="tooltipTitle"
    :to="ipInterfaceRoute(node.id, ipInfo.label)"
    class="pointer"
  >{{ ipInfo.label }}</router-link>
  <span
    v-else-if="ipInfo.label"
    v-onms-tooltip.top="tooltipTitle"
  >{{ ipInfo.label }}</span>
</template>

<script setup lang="ts">
import { IpInterface, Node } from '@/types/index'
import { PropType, computed } from 'vue'
import { IpInterfaceInfo } from '@/types/index'
import { useIpInterfaceQuery } from '@/components/Nodes/hooks/useIpInterfaceQuery'
import { NO_ADDRESS, noAddressIfIndex } from '@/components/Nodes/utils'
import { ipInterfaceRoute } from '@/lib/ipInterfaceRoute'
import { snmpInterfaceLink } from '@/lib/linkUtils'
import { useMenuStore } from '@/stores/menuStore'

const { getBestIpInterfaceForNode } = useIpInterfaceQuery()
const props = defineProps({
  node: {
    required: true,
    type: Object as PropType<Node>
  },
  nodeToIpInterfaceMap: {
    required: true,
    type: Object as PropType<Map<string, IpInterface[]>>
  }
})

const menuStore = useMenuStore()
const baseHref = computed<string>(() => menuStore.mainMenu.baseHref)

const ipInfo = computed<IpInterfaceInfo>(() => getBestIpInterfaceForNode(props.node.id, props.nodeToIpInterfaceMap))

// A 0.0.0.0 interface links to its SNMP interface page by ifIndex, as Node Details' IP interfaces
// table does: the address route would show the node's first 0.0.0.0 interface, which may be
// another. Without an ifIndex the address is text.
const snmpIfIndex = computed<number | undefined>(() => noAddressIfIndex(ipInfo.value.label, ipInfo.value.ifIndex))

const tooltipTitle = computed<string>(() => {
  const managed = ipInfo.value.managed ? 'Managed' : 'Unmanaged'
  const primary = ipInfo.value.primaryLabel
  return [managed, primary].join(', ')
})
</script>

<style lang="scss" scoped>
.pointer {
  cursor: pointer;
}
</style>
