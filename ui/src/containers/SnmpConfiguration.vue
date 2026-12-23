<template>
  <div class="snmp-config">
    <PageHeader title="Manage SNMP Configuration" />
    <div class="tabs">
      <SnmpConfigTabContainer />
    </div>
  </div>
</template>

<script lang="ts" setup>
import { onMounted } from 'vue'

import PageHeader from '@/components/Layout/PageHeader.vue'
import SnmpConfigTabContainer from '@/components/SnmpConfiguration/SnmpConfigTabContainer.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { providePageHelp } from '@/composables/usePageHelp'
import { useScvStore } from '@/stores/scvStore'
import { useSnmpConfigStore } from '@/stores/snmpConfigStore'

const store = useSnmpConfigStore()
const scvStore = useScvStore()
const { withSpinner, report } = useActionFeedback()

// no page help: each tab registers its own
providePageHelp()

onMounted(async () => {
  store.resetState()
  store.fetchMonitoringLocations()
  store.populateSnmpConfig()
  report(await withSpinner(() => scvStore.load()))
})
</script>

<style lang="scss" scoped>
.snmp-config {
  padding: 1.25rem;
}
</style>
