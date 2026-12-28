<template>
  <NodeDetailsPanel
    title="IP Addresses"
    data-test="snmp-interface-ip-addresses"
  >
    <template v-if="failure">
      <OnmsMessage severity="error" data-test="snmp-interface-ip-addresses-error">{{ failure }}</OnmsMessage>
      <OnmsButton
        class="retry"
        label="Try Again"
        data-test="snmp-interface-ip-addresses-retry"
        @click="fetchIpInterfaces"
      />
    </template>
    <div v-else-if="!ipInterfaces">Loading&hellip;</div>
    <div v-else-if="ipInterfaces.length === 0">No IP addresses.</div>
    <ul v-else>
      <li
        v-for="ipInterface in ipInterfaces"
        :key="ipInterface.id"
      >
        <!-- The link of a 0.0.0.0 interface would lead back to this page. -->
        <span v-if="ipInterface.ipAddress === NO_ADDRESS">{{ ipInterface.ipAddress }}</span>
        <router-link
          v-else
          :to="ipInterfaceRoute(nodeId, ipInterface.ipAddress)"
        >{{ ipInterface.ipAddress }}</router-link>
        <span>{{ ipInterfaceStatus(ipInterface.isManaged) }}</span>
        <span>{{ snmpRole(ipInterface) }}</span>
      </li>
    </ul>
  </NodeDetailsPanel>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { OnmsButton, OnmsMessage } from '@opennms/onms-ui'
import API from '@/services/index'
import NodeDetailsPanel from '@/components/Nodes/NodeDetailsPanel.vue'
import { getSnmpPrimaryLabel } from '@/components/Nodes/hooks/useIpInterfaceQuery'
import { ipInterfaceStatus, NO_ADDRESS } from '@/components/Nodes/utils'
import { ipInterfaceRoute } from '@/lib/ipInterfaceRoute'
import { IpInterface } from '@/types'

// The node's IP interfaces on this SNMP interface, each linked to its page.
const props = defineProps<{
  nodeId: string
  ifIndex: number
}>()

// Undefined until they are known, which is not the same as none.
const ipInterfaces = ref<IpInterface[]>()
const failure = ref<string>()
let requestId = 0

// Only a primary or secondary is worth a word; 'N' (not eligible) is most interfaces.
const snmpRole = ({ snmpPrimary }: IpInterface): string =>
  (snmpPrimary === 'P' || snmpPrimary === 'S' ? getSnmpPrimaryLabel(snmpPrimary) : '')

const fetchIpInterfaces = async () => {
  const id = ++requestId
  ipInterfaces.value = undefined
  failure.value = undefined

  const result = await API.getSnmpInterfaceIpInterfaces(props.nodeId, props.ifIndex)

  // An answer for an interface the page has since left.
  if (id !== requestId) {
    return
  }

  if (result.success) {
    ipInterfaces.value = result.payload ?? []
  } else {
    failure.value = result.message
  }
}

watch([() => props.nodeId, () => props.ifIndex], fetchIpInterfaces, { immediate: true })
</script>

<style lang="scss" scoped>
ul {
  margin: 0;
  padding: 0;
  list-style: none;
}

// The same columns in every row, so the statuses line up; an IPv6 address may wrap.
li {
  display: grid;
  grid-template-columns: minmax(0, 2fr) minmax(0, 1fr) minmax(0, 1fr);
  gap: 0.75rem;
  padding: 0.375rem 0;
  overflow-wrap: anywhere;
}

.retry {
  margin-top: 1rem;
}
</style>
