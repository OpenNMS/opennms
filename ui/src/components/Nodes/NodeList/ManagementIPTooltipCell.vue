<template>
  <router-link
    v-if="ipInfo.label"
    v-onms-tooltip.top="tooltipTitle"
    :to="ipInterfaceRoute(node.id, ipInfo.label)"
    class="pointer"
  >{{ ipInfo.label }}</router-link>
</template>

<script setup lang="ts">
import { IpInterface, Node } from '@/types/index'
import { PropType, computed } from 'vue'
import { IpInterfaceInfo } from '@/types/index'
import { useIpInterfaceQuery } from '@/components/Nodes/hooks/useIpInterfaceQuery'
import { ipInterfaceRoute } from '@/lib/ipInterfaceRoute'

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

const ipInfo = computed<IpInterfaceInfo>(() => getBestIpInterfaceForNode(props.node.id, props.nodeToIpInterfaceMap))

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
