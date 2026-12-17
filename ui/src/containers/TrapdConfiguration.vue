<template>
  <div class="trap-configuration-container">
    <PageHeader title="Trap Configuration" />
    <div class="tab-container">
      <OnmsTabs v-model:value="store.activeTab">
        <OnmsTabList>
          <OnmsTab :value="0">General Configuration</OnmsTab>
          <OnmsTab :value="1">SNMPv3 User Management</OnmsTab>
          <OnmsTab :value="2">Advanced</OnmsTab>
        </OnmsTabList>
        <OnmsTabPanels>
          <OnmsTabPanel :value="0">
            <GeneralConfiguration :active="store.activeTab === 0" />
          </OnmsTabPanel>
          <OnmsTabPanel :value="1">
            <SnmpV3UserManagement :active="store.activeTab === 1" />
            <CreateSnmpV3User />
          </OnmsTabPanel>
          <OnmsTabPanel :value="2">
            <TrapdAdvancedConfiguration />
          </OnmsTabPanel>
        </OnmsTabPanels>
      </OnmsTabs>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted } from 'vue'

import PageHeader from '@/components/Layout/PageHeader.vue'
import CreateSnmpV3User from '@/components/TrapdConfiguration/CreateSnmpV3User.vue'
import GeneralConfiguration from '@/components/TrapdConfiguration/GeneralConfiguration.vue'
import TrapdAdvancedConfiguration from '@/components/TrapdConfiguration/TrapdAdvancedConfiguration.vue'
import SnmpV3UserManagement from '@/components/TrapdConfiguration/SnmpV3UserManagement.vue'
import { providePageHelp } from '@/composables/usePageHelp'
import useSnackbar from '@/composables/useSnackbar'
import { useTrapdConfigStore } from '@/stores/trapdConfigStore'
import { OnmsTab, OnmsTabList, OnmsTabPanel, OnmsTabPanels, OnmsTabs } from '@opennms/onms-ui'

const store = useTrapdConfigStore()
const { showSnackBar } = useSnackbar()

// no page help: the General and SNMPv3 tabs register their own
providePageHelp()

onMounted(async () => {
  try {
    await store.fetchTrapConfig()
  } catch (err) {
    const msg = err instanceof Error ? err.message : 'Failed to retrieve trapd configuration.'
    showSnackBar({ msg, error: true })
  }
})
</script>

<style lang="scss" scoped>
.trap-configuration-container {
  padding: 1.25rem;

  .tab-container {
    padding: 0;
  }
}
</style>
