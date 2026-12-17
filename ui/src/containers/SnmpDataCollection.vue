<template>
  <div class="snmp-data-collection-container">
    <PageHeader title="Manage SNMP Data Collection Sources">
      <template #controls>
        <!-- Page-level export of the assembled <datacollection-config>. The
             per-source export lives in the table row dropdown — paired with
             this, an operator can grab the full pre-edit state on disk and
             push it back via the Import tab. -->
        <OnmsButton
          variant="outlined"
          aria-haspopup="true"
          aria-controls="download-config-menu"
          data-test="download-config-button"
          @click="toggleDownloadMenu"
        >
          <OnmsIcon :icon="DownloadIcon" /> Download Data Collection Config
        </OnmsButton>
        <OnmsMenu
          id="download-config-menu"
          ref="downloadMenu"
          :items="downloadMenuItems"
        />
      </template>
    </PageHeader>
    <div class="tab-container">
      <OnmsTabs
        class="tabs"
        :value="store.activeTab"
        @update:value="onTabChange"
      >
        <OnmsTabList>
          <OnmsTab :value="0">Data Collection Sources</OnmsTab>
          <OnmsTab :value="1">Import Data Collection Sources</OnmsTab>
          <OnmsTab :value="2">Profiles</OnmsTab>
          <OnmsTab :value="3">Find by Name</OnmsTab>
        </OnmsTabList>
        <OnmsTabPanels>
          <OnmsTabPanel :value="0">
            <SnmpDataCollectionSourcesTable />
          </OnmsTabPanel>
          <OnmsTabPanel :value="1">
            <SnmpDataCollectionSourceImport />
          </OnmsTabPanel>
          <OnmsTabPanel :value="2">
            <SnmpDataCollectionProfilesTable />
          </OnmsTabPanel>
          <OnmsTabPanel :value="3">
            <SnmpDataCollectionDefinitionSearch />
          </OnmsTabPanel>
        </OnmsTabPanels>
      </OnmsTabs>
    </div>
  </div>
</template>

<script lang="ts" setup>
import { computed, ref } from 'vue'

import PageHeader from '@/components/Layout/PageHeader.vue'
import SnmpDataCollectionDefinitionSearch from '@/components/SnmpDataCollection/SnmpDataCollectionDefinitionSearch.vue'
import SnmpDataCollectionProfilesTable from '@/components/SnmpDataCollection/SnmpDataCollectionProfilesTable.vue'
import SnmpDataCollectionSourceImport from '@/components/SnmpDataCollection/SnmpDataCollectionSourceImport.vue'
import SnmpDataCollectionSourcesTable from '@/components/SnmpDataCollection/SnmpDataCollectionSourcesTable.vue'
import useSnackbar from '@/composables/useSnackbar'
import { downloadDatacollectionConfig } from '@/services/snmpDataCollectionService'
import { useSnmpDataCollectionStore } from '@/stores/snmpDataCollectionStore'
import { OnmsButton, OnmsIcon, OnmsMenu, OnmsMenuItem, OnmsTab, OnmsTabList, OnmsTabPanel, OnmsTabPanels, OnmsTabs } from '@opennms/onms-ui'
import DownloadIcon from '@opennms/onms-ui/icons/action/DownloadFile.vue'

const store = useSnmpDataCollectionStore()
const snackbar = useSnackbar()

const onTabChange = (value: string | number) => {
  store.activeTab = Number(value)
}

const downloadMenu = ref()
const downloadMenuItems = computed<OnmsMenuItem[]>(() => ([
  { label: 'Download XML', command: () => downloadConfig('xml') },
  { label: 'Download JSON', command: () => downloadConfig('json') }
]))

const toggleDownloadMenu = (event: Event) => {
  downloadMenu.value?.toggle(event)
}

const downloadConfig = async (format: 'xml' | 'json') => {
  try {
    const blob = await downloadDatacollectionConfig(format)
    const link = document.createElement('a')
    link.href = window.URL.createObjectURL(blob)
    link.download = `datacollection-config.${format}`
    link.click()
    window.URL.revokeObjectURL(link.href)
  } catch (_e) {
    snackbar.showSnackBar({
      msg: `Failed to download datacollection-config (${format}).`,
      error: true
    })
  }
}
</script>

<style lang="scss" scoped>
.snmp-data-collection-container {
  padding: 1.25rem;

  .tab-container {
    padding: 0.5rem;
  }
}
</style>
