<template>
  <div class="xml-collection-config-container">
    <div class="onms-row">
      <div class="onms-col-12">
        <BreadCrumbs :items="breadcrumbs" />
      </div>
    </div>
    <div class="header">
      <h1>XML Data Collection Configuration</h1>
    </div>
    <OnmsMessage v-if="!store.metadata.configStored" severity="error" class="missing-config" data-test="xml-config-missing">
      No XML data collection configuration is stored, so the XML collector collects nothing.
      The upgrade imports <code>etc/xml-datacollection-config.xml</code>; if that file is invalid, it stays in <code>etc</code> and the upgrade log names the error.
      Fix the file and import it with <em>Import XML files</em> on the
      <RouterLink :to="{ query: { tab: 'transfer' } }" data-test="xml-config-missing-import">Upload / download</RouterLink> tab.
    </OnmsMessage>
    <XmlConfigTabContainer />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { OnmsMessage } from '@opennms/onms-ui'
import BreadCrumbs from '@/components/Layout/BreadCrumbs.vue'
import XmlConfigTabContainer from '@/components/XmlCollectionConfiguration/XmlConfigTabContainer.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { useMenuStore } from '@/stores/menuStore'
import { useXmlCollectionConfigStore } from '@/stores/xmlCollectionConfigStore'
import { BreadCrumb } from '@/types'
import { xmlBreadcrumbs } from '@/lib/xmlCollectionRoutes'

const menuStore = useMenuStore()
const store = useXmlCollectionConfigStore()
const { report } = useActionFeedback()

const breadcrumbs = computed<BreadCrumb[]>(() => xmlBreadcrumbs(menuStore.mainMenu, []))

onMounted(async () => {
  report(await store.fetchAll())
})
</script>

<style lang="scss" scoped>
.xml-collection-config-container {
  padding: 1.5em;

  .header {
    margin-bottom: 1.25em;

    h1 {
      margin: 0;
    }
  }

  .missing-config {
    margin-bottom: 1.25em;
  }
}
</style>
