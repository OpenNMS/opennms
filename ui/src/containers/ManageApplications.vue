<template>
  <div class="manage-applications-container">
    <PageHeader
      title="Manage Service Groups"
      subtitle="Group monitored services into service groups and choose where the perspective poller checks them from."
      flush
    />
    <ApplicationsTable />
  </div>
</template>

<script setup lang="ts">
import { markRaw, onMounted } from 'vue'

import PageHeader from '@/components/Layout/PageHeader.vue'
import ApplicationsAbout from '@/components/ManageApplications/ApplicationsAbout.vue'
import ApplicationsTable from '@/components/ManageApplications/ApplicationsTable.vue'
import { providePageHelp } from '@/composables/usePageHelp'
import { useApplicationAdminStore } from '@/stores/applicationAdminStore'

const store = useApplicationAdminStore()

providePageHelp({ title: 'Service Groups', component: markRaw(ApplicationsAbout) })

onMounted(() => {
  store.getApplications()
})
</script>

<style lang="scss" scoped>
.manage-applications-container {
  display: flex;
  flex-direction: column;
  gap: 1rem;
  padding: 1.25rem;
}
</style>
