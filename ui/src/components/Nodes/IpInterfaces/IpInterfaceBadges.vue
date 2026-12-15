<template>
  <div class="ip-interface-badges">
    <OnmsTag
      class="node-chip"
      :value="`Polling: ${pollingLabel}`"
      :severity="ipInterface.isManaged === 'M' ? 'success' : 'info'"
      data-test="polling-tag"
    />
    <OnmsTag
      v-if="ifIndex > 0"
      class="node-chip"
      :value="`ifIndex ${ifIndex}`"
      severity="info"
      data-test="ifindex-tag"
    />
    <OnmsTag
      v-if="snmpLabel"
      class="node-chip"
      :value="snmpLabel"
      severity="info"
      data-test="snmp-primary-tag"
    />
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { OnmsTag } from '@opennms/onms-ui'
import { ipInterfaceStatus } from '@/components/Nodes/utils'
import { getSnmpPrimaryLabel } from '@/components/Nodes/hooks/useIpInterfaceQuery'
import { IpInterface } from '@/types'

// The interface's header badges, beside its menus, as Node Details has the node's.
const props = defineProps<{
  ipInterface: IpInterface
}>()

const pollingLabel = computed<string>(() => ipInterfaceStatus(props.ipInterface.isManaged))

// The API sends a number (typed as a string here); -1 or none is no ifIndex.
const ifIndex = computed<number>(() => Number(props.ipInterface.ifIndex ?? -1))

// Only a primary or secondary is worth a badge; 'N' (not eligible) is most interfaces.
const snmpLabel = computed<string | undefined>(() =>
  (props.ipInterface.snmpPrimary === 'P' || props.ipInterface.snmpPrimary === 'S'
    ? `SNMP ${getSnmpPrimaryLabel(props.ipInterface.snmpPrimary)}`
    : undefined))
</script>

<style lang="scss" scoped>
// As NodeDetailsHeader's badges: no margin of its own, since the page lays it out beside the menus.
.ip-interface-badges {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}
</style>
