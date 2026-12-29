<template>
  <div class="snmp-interface-badges" data-test="snmp-interface-badges">
    <OnmsTag
      class="node-chip"
      :value="status"
      :severity="snmpInterfaceStatusSeverity[status]"
      data-test="status-tag"
    />
    <OnmsTag
      v-if="ifIndex !== undefined"
      class="node-chip"
      :value="`ifIndex ${ifIndex}`"
      severity="info"
      data-test="ifindex-tag"
    />
    <OnmsTag
      class="node-chip"
      :value="`SNMP Polling: ${snmpPollingStatus(snmpInterface.pollFlag)}`"
      :severity="snmpInterface.pollFlag === 'P' ? 'success' : 'info'"
      data-test="polling-tag"
    />
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { OnmsTag } from '@opennms/onms-ui'
import {
  snmpInterfaceStatus,
  snmpInterfaceStatusSeverity,
  snmpPollingStatus,
  validIfIndex,
  type SnmpInterfaceStatus
} from '@/components/Nodes/utils'
import { SnmpInterface } from '@/types'

// The interface's header badges, beside its menus, as the IP Interface page has.
const props = defineProps<{
  snmpInterface: SnmpInterface
}>()

const status = computed<SnmpInterfaceStatus>(() => snmpInterfaceStatus(props.snmpInterface))
const ifIndex = computed<number | undefined>(() => validIfIndex(props.snmpInterface.ifIndex))
</script>

<style lang="scss" scoped>
// No margin of its own, since the page lays it out beside the menus.
.snmp-interface-badges {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}
</style>
