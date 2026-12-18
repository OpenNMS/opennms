<template>
  <div class="provisiond-page">
    <PageHeader title="External Requisitions and Thread Pools" />
    <div class="provisiond-body">
      <p class="page-description">
        An external requisition imports the nodes, interfaces, and services from outside inventory sources.
        Thread pool sizes impact the performance of the provisioning subsystem.
      </p>
      <ConfigurationTableWrapper />
      <ThreadPools />
    </div>
  </div>
</template>

<script
  setup
  lang="ts"
>
import { markRaw } from 'vue'

import ConfigurationTableWrapper from '@/components/Configuration/ConfigurationTableWrapper.vue'
import ThreadPools from '@/components/Configuration/ConfigurationThreadPools.vue'
import ExternalRequisitionsHelp from '@/components/Configuration/ExternalRequisitionsHelp.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import { providePageHelp } from '@/composables/usePageHelp'
import { useConfigurationStore } from '@/stores/configurationStore'

const configurationStore = useConfigurationStore()

providePageHelp({ title: 'External Requisitions', component: markRaw(ExternalRequisitionsHelp) })

configurationStore.getProvisionDService()
</script>
<style
  lang="scss"
  scoped
>
@import '@/styles/onms-typography';

.provisiond-page {
  padding: 1.25rem;
}

.provisiond-body {
  max-width: 75rem;
}

.page-description {
  @include onms-body-small();
  max-width: 47.5rem;
  margin: 0 0 2rem 0;
}
</style>
