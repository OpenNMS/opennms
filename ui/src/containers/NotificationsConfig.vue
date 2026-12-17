<template>
  <div class="notifications-config-container">
    <PageHeader
      title="Configure Notifications"
      :back="{ label: 'Notifications', to: { name: 'Notifications' } }"
    >
      <template #controls>
        <OnmsButton
          variant="outlined"
          label="View Notifications"
          data-test="view-notifications-button"
          @click="router.push('/notifications')"
        />
      </template>
    </PageHeader>

    <NotificationsConfigTabs />
  </div>
</template>

<script setup lang="ts">
import { onUnmounted } from 'vue'
import { useRouter } from 'vue-router'

import { OnmsButton } from '@opennms/onms-ui'

import PageHeader from '@/components/Layout/PageHeader.vue'
import NotificationsConfigTabs from '@/components/Notifications/NotificationsConfigTabs.vue'
import { providePageHelp } from '@/composables/usePageHelp'
import { useNotificationConfigStore } from '@/stores/notificationConfigStore'

const router = useRouter()
const notificationConfigStore = useNotificationConfigStore()

// no page help: the Path Outages tab registers its own
providePageHelp()

// The editor state lives in the store so it survives switching tabs; leaving
// the page should land back on the tables next time.
onUnmounted(() => {
  notificationConfigStore.closeEventNotificationEditor()
  notificationConfigStore.closeDestinationPathEditor()
})
</script>

<style lang="scss" scoped>
.notifications-config-container {
  display: flex;
  flex-direction: column;
  gap: 1rem;
  padding: 1.25rem 1.25rem 2rem;
}

// the container gap already spaces the header from the content
.page-header {
  margin-bottom: 0;
}
</style>
