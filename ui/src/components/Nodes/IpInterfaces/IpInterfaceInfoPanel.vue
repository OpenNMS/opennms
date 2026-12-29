<template>
  <NodeDetailsPanel
    title="Interface Information"
    data-test="ip-interface-info-panel"
  >
    <div class="onms-row ip-interface-info-fields">
      <div class="onms-col-6">
        <NodeDetailsFieldList :fields="interfaceFields" />
        <!-- The field list's label and value columns, so the values start where the fields' do. -->
        <div
          v-if="showPackages"
          class="onms-row ip-interface-packages"
          data-test="polling-packages"
        >
          <div class="onms-col-4">
            <span class="label">Polling Packages</span>
          </div>
          <div class="onms-col-8">
            <span v-if="packagesFailed">{{ packagesFailed }}</span>
            <span v-else-if="!packages">Loading&hellip;</span>
            <span v-else-if="packages.length === 0">None</span>
            <ul v-else>
              <li
                v-for="pkg in packages"
                :key="pkg.name"
              >{{ pkg.name }}: {{ pkg.services.length ? pkg.services.join(', ') : '--' }}</li>
            </ul>
          </div>
        </div>
      </div>
      <div
        v-if="snmpFields"
        class="onms-col-6"
        data-test="ip-interface-snmp-fields"
      >
        <NodeDetailsFieldList :fields="snmpFields" />
      </div>
    </div>
  </NodeDetailsPanel>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import API from '@/services/index'
import useRole from '@/composables/useRole'
import NodeDetailsPanel from '@/components/Nodes/NodeDetailsPanel.vue'
import NodeDetailsFieldList from '@/components/Nodes/NodeDetailsFieldList.vue'
import { NodeDetailsField } from '@/components/Nodes/nodeDetailsField'
import { isIfIndexNotFound } from '@/components/Nodes/utils'
import { formatInDisplayZone } from '@/lib/displayTimeZone'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import { hasSnmpInterfacePage, snmpInterfaceRoute } from '@/lib/snmpInterfaceRoute'
import { compareBy } from '@/lib/sorting'
import { IpInterface, Node, PollingPackage } from '@/types'

// The interface's details, behind the page's Info toggle. Polling status, ifIndex and SNMP primary
// are badges in the summary row, so they are not repeated here.
const props = defineProps<{
  node: Node
  ipInterface: IpInterface
}>()

const { adminRole } = useRole()

const show = (value: unknown) => (value === null || value === undefined || value === '' ? '--' : String(value))

const interfaceFields = computed<NodeDetailsField[]>(() => [
  { label: 'Node', text: props.node.label, to: nodeDetailsRoute(props.node.id) },
  { label: 'Hostname', text: show(props.ipInterface.hostName) },
  { label: 'Monitored Services', text: show(props.ipInterface.monitoredServiceCount) },
  {
    label: 'Last Service Scan',
    text: props.ipInterface.lastCapsdPoll ? formatInDisplayZone(props.ipInterface.lastCapsdPoll) : '--'
  }
])

const snmpFields = computed<NodeDetailsField[] | undefined>(() => {
  const snmp = props.ipInterface.snmpInterface

  if (!snmp) {
    return undefined
  }

  return [
    { label: 'ifName', text: show(snmp.ifName) },
    { label: 'ifDescr', text: show(snmp.ifDescr) },
    { label: 'ifAlias', text: show(snmp.ifAlias) },
    { label: 'ifSpeed', text: show(snmp.ifSpeed) },
    { label: 'physAddr', text: show(snmp.physAddr) },
    {
      label: 'SNMP Interface',
      text: show(snmp.ifName ?? (isIfIndexNotFound(snmp.ifIndex) ? undefined : snmp.ifIndex)),
      to: hasSnmpInterfacePage(snmp.ifIndex) ? snmpInterfaceRoute(props.node.id, snmp.ifIndex) : undefined
    }
  ]
})

// Polling packages: an admin's, for a managed interface only -- the endpoint is admin-only, and an
// interface that is not managed is in no package's polling. Fetched once per address, not polled.
const wantsPackages = computed<boolean>(() => adminRole.value && props.ipInterface.isManaged === 'M')
const forbidden = ref(false)
const packages = ref<PollingPackage[]>()
const packagesFailed = ref<string>()
let requestId = 0

// A 403 is a user without the role, not an error: the section goes away.
const showPackages = computed<boolean>(() => wantsPackages.value && !forbidden.value)

const fetchPackages = async () => {
  const id = ++requestId
  forbidden.value = false
  packages.value = undefined
  packagesFailed.value = undefined

  if (!wantsPackages.value) {
    return
  }

  const result = await API.getIpInterfacePollingPackages(String(props.node.id), props.ipInterface.ipAddress)

  if (id !== requestId) {
    return
  }

  if (result.kind === 'ok') {
    packages.value = [...result.packages].sort(compareBy<PollingPackage>('name'))
  } else if (result.kind === 'forbidden') {
    forbidden.value = true
  } else {
    packagesFailed.value = result.message
  }
}

watch([() => props.node.id, () => props.ipInterface.ipAddress, wantsPackages], fetchPackages, { immediate: true })
</script>

<style scoped lang="scss">
.ip-interface-packages {
  margin-top: 0.75rem;

  .label {
    font-weight: bold;
  }

  ul {
    margin: 0;
    padding: 0;
    list-style: none;
  }
}
</style>
