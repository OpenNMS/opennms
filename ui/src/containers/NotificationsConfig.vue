<template>
  <div class="notifications-config-container">
    <PageHeader
      title="Configure Notifications"
      :back="{ label: 'Notifications', to: { name: 'Notifications' } }"
    />

    <NotificationsConfigTabs />
  </div>
</template>

<script setup lang="ts">
import { onUnmounted } from 'vue'

import PageHeader from '@/components/Layout/PageHeader.vue'
import NotificationsConfigTabs from '@/components/Notifications/NotificationsConfigTabs.vue'
import { NOTIFICATIONS_CONFIG_HELP } from '@/components/Notifications/notificationsHelp'
import { providePageHelp } from '@/composables/usePageHelp'
import { useNotificationConfigStore } from '@/stores/notificationConfigStore'

const notificationConfigStore = useNotificationConfigStore()

// the Notifications page help; the Path Outages tab adds its own below it
providePageHelp(NOTIFICATIONS_CONFIG_HELP)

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
