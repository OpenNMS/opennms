<template>
  <NodeDetailsPanel
    title="SNMP Interface Information"
    data-test="snmp-interface-info-panel"
  >
    <div class="onms-row">
      <div class="onms-col-6">
        <NodeDetailsFieldList :fields="identityFields" />
      </div>
      <div class="onms-col-6">
        <NodeDetailsFieldList :fields="stateFields" />
      </div>
    </div>
  </NodeDetailsPanel>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import NodeDetailsPanel from '@/components/Nodes/NodeDetailsPanel.vue'
import NodeDetailsFieldList from '@/components/Nodes/NodeDetailsFieldList.vue'
import { NodeDetailsField } from '@/components/Nodes/nodeDetailsField'
import { formatIfSpeed, snmpIfStatusText } from '@/components/Nodes/utils'
import { formatInDisplayZone } from '@/lib/displayTimeZone'
import { ifTypeText } from '@/lib/ifTypeNames'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import { Node, SnmpInterface } from '@/types'

// The interface's details, behind the page's Info toggle. The ifIndex and polling status are badges
// in the summary row, so they are not repeated here.
const props = defineProps<{
  node: Node
  snmpInterface: SnmpInterface
}>()

// What an agent reports for an interface without a MAC address.
const NO_MAC = '000000000000'

/** The value as `format` words it, or '--' for an empty one (the formatters have their own 'N/A'). */
const show = <T>(value: T | null | undefined, format: (value: T) => string = String): string =>
  (value === null || value === undefined || value === '' ? '--' : format(value))

const showDate = (value: number | null | undefined): string => (value ? formatInDisplayZone(value) : '--')

const identityFields = computed<NodeDetailsField[]>(() => [
  { label: 'Node', text: props.node.label, to: nodeDetailsRoute(props.node.id) },
  { label: 'ifName', text: show(props.snmpInterface.ifName) },
  { label: 'ifDescr', text: show(props.snmpInterface.ifDescr) },
  { label: 'ifAlias', text: show(props.snmpInterface.ifAlias) },
  { label: 'ifType', text: ifTypeText(props.snmpInterface.ifType) },
  { label: 'ifSpeed', text: show(props.snmpInterface.ifSpeed, formatIfSpeed) }
])

const stateFields = computed<NodeDetailsField[]>(() => [
  { label: 'physAddr', text: props.snmpInterface.physAddr === NO_MAC ? '--' : show(props.snmpInterface.physAddr) },
  { label: 'Admin Status', text: show(props.snmpInterface.ifAdminStatus, snmpIfStatusText) },
  { label: 'Operational Status', text: show(props.snmpInterface.ifOperStatus, snmpIfStatusText) },
  { label: 'Last SNMP Table Scan', text: showDate(props.snmpInterface.lastCapsdPoll) },
  { label: 'Last SNMP Poll', text: showDate(props.snmpInterface.lastSnmpPoll) }
])
</script>
