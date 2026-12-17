<template>
  <div class="notifications-container">
    <PageHeader title="Notifications">
      <template v-if="adminRole" #controls>
        <OnmsButton
          variant="outlined"
          label="Configure Notifications"
          data-test="configure-notifications-button"
          @click="router.push('/notifications-config')"
        />
      </template>
    </PageHeader>

    <NotificationQueriesCard />
    <NotificationsTable />
  </div>
</template>

<script setup lang="ts">
import { computed, markRaw, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { OnmsButton } from '@opennms/onms-ui'

import { useEventListener, whenever } from '@vueuse/core'

import NotificationsTable from '@/components/Notifications/NotificationsTable.vue'
import NotificationsAbout from '@/components/Notifications/NotificationsAbout.vue'
import NotificationQueriesCard from '@/components/Notifications/NotificationQueriesCard.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { providePageHelp } from '@/composables/usePageHelp'
import useRole from '@/composables/useRole'
import { parsePositiveIntegerId } from '@/lib/ids'
import { SAME_PAGE_NAVIGATION_EVENT } from '@/lib/navigation'
import { useAuthStore } from '@/stores/authStore'
import { useNotificationsStore } from '@/stores/notificationsStore'
import { NotificationQueryPreset } from '@/types/notifications'

const authStore = useAuthStore()
const route = useRoute()
const router = useRouter()
const notificationsStore = useNotificationsStore()
const { adminRole } = useRole()
const { withSpinner, report } = useActionFeedback()

providePageHelp({ title: 'Notifications and Escalation', component: markRaw(NotificationsAbout) })

// The default preset filters by the logged-in user; whoAmI is fetched
// fire-and-forget at app startup, so wait for it or the first query would
// silently drop the user filter and show every user's notifications.
const authLoaded = computed<boolean>(() => authStore.loaded)

// Presets a URL can name: the top-bar bell (NMS-20124), Node Details and the dashboard link here.
// userSearch is not one of them; it is typed on the page.
const LINKABLE_PRESETS: readonly NotificationQueryPreset[] = ['yourOutstanding', 'yourAcknowledged', 'teamOutstanding', 'allOutstanding', 'allAcknowledged', 'all']

const queryFor = (preset: NotificationQueryPreset, nodeId: string | null | undefined): Record<string, string> => ({
  ...(preset !== 'userSearch' ? { preset } : {}),
  ...(nodeId ? { node: nodeId } : {})
})

const sameQuery = (a: Record<string, unknown>, b: Record<string, unknown>) =>
  JSON.stringify(Object.entries(a).sort()) === JSON.stringify(Object.entries(b).sort())

// preset is null when the URL names no valid preset, so the page can keep the view it has.
const readRoute = () => {
  const preset = route.query.preset as string
  const node = route.query.node as string
  return {
    preset: (LINKABLE_PRESETS as readonly string[]).includes(preset) ? preset as NotificationQueryPreset : null,
    nodeId: parsePositiveIntegerId(node)
  }
}

// A link with a preset applies exactly what it says. Without one (a bare #/notifications, a menu
// re-click) the current view stays: a user search is never in the URL, so applying the default
// preset would silently drop it.
const loadFromRoute = async () => {
  const { preset, nodeId } = readRoute()
  const bare = !preset && !nodeId
  let result
  if (preset) {
    result = await withSpinner(() => notificationsStore.applyQuery(preset, nodeId))
  } else if (nodeId) {
    result = await withSpinner(() => notificationsStore.setNodeFilter(nodeId))
  } else {
    result = await withSpinner(() => notificationsStore.load())
  }

  // The user left while this loaded: the route now belongs to another page, so its URL and
  // snackbar are not ours to touch.
  if (route.name !== 'Notifications') {
    return
  }
  report(result)

  if (bare) {
    // The view kept may not be what the URL says (a bare link over a node filter, a bookmark that
    // lost it), and the store watcher below only fires on a store change.
    const query = queryFor(notificationsStore.preset, notificationsStore.nodeFilter?.id)
    if (!sameQuery(route.query, query)) {
      router.replace({ query })
    }
  }
}

onMounted(() => {
  if (authLoaded.value) {
    loadFromRoute()
  } else {
    whenever(authLoaded, () => loadFromRoute(), { once: true })
  }
})

// Another link changing the hash query does not remount the page. The page's own router.replace
// (below) also lands here; its query already matches the store, so it is skipped rather than
// loaded a second time.
watch(() => route.query, (query) => {
  if (!authLoaded.value) {
    return
  }
  if (sameQuery(query, queryFor(notificationsStore.preset, notificationsStore.nodeFilter?.id))) {
    return
  }
  loadFromRoute()
})

// Presets chosen and the node chip removed on the page go into the URL, so refresh and bookmarks
// keep the view.
watch(() => [notificationsStore.preset, notificationsStore.nodeFilter?.id] as const, ([preset, nodeId]) => {
  const query = queryFor(preset, nodeId)
  if (!sameQuery(route.query, query)) {
    router.replace({ query })
  }
})

// ...and re-clicking the link for the view already showing leaves the hash unchanged, so neither
// watch fires; the menu signals it instead.
useEventListener(window, SAME_PAGE_NAVIGATION_EVENT, () => {
  if (authLoaded.value) {
    loadFromRoute()
  }
})
</script>

<style lang="scss" scoped>
.notifications-container {
  display: flex;
  flex-direction: column;
  gap: 1rem;
  padding: 1.25rem;
}

// the container gap already spaces the header from the content
.page-header {
  margin-bottom: 0;
}
</style>
