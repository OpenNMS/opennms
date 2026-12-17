<template>
  <div class="event-config-event-create">
    <PageHeader
      :title="heading"
      :back="header.back"
      :crumbs="header.crumbs"
    />
    <div v-if="store.eventModificationState.isEditMode !== CreateEditMode.None">
      <BasicInformation />
    </div>
    <div
      v-else
      class="not-found-container"
    >
      <p>No event configuration found.</p>
      <OnmsButton
        label="Go Back"
        @click="goBack()"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'

import usePageTitle from '@/composables/usePageTitle'
import BasicInformation from '@/components/EventConfigEventCreate/BasicInformation.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import { useEventModificationStore } from '@/stores/eventModificationStore'
import { CreateEditMode, PageBack, PageCrumb } from '@/types'
import { OnmsButton } from '@opennms/onms-ui'

const router = useRouter()
const store = useEventModificationStore()

// One route both creates and edits an event, so the page says which.
const MODE_TITLES: Partial<Record<CreateEditMode, string>> = {
  [CreateEditMode.Create]: 'Create Event Configuration',
  [CreateEditMode.Edit]: 'Edit Event Configuration'
}
const mode = computed(() => store.eventModificationState.isEditMode)
usePageTitle(
  () => {
    const event = store.eventModificationState.eventConfigEvent
    return mode.value === CreateEditMode.Edit ? event?.eventLabel?.trim() || event?.uei : null
  },
  () => MODE_TITLES[mode.value]
)

const heading = computed(() => {
  if (mode.value === CreateEditMode.Create) {
    return 'Create New Event Configuration'
  }

  return mode.value === CreateEditMode.Edit ? 'Edit Event Configuration Details' : 'Event Configuration'
})

// An event of a source goes Back to that source, under the full trail; one created without a source
// has only the Event Configuration page above it.
const header = computed<{ back: PageBack, crumbs?: PageCrumb[] }>(() => {
  const source = store.selectedSource
  const list = { label: 'Manage Event Configurations', to: { name: 'Event Configuration' }}

  if (!source?.id || source.id <= 0) {
    return { back: list }
  }

  const back = { label: source.name, to: { name: 'Event Configuration Detail', params: { id: source.id }}}

  return {
    back,
    crumbs: [list, back, { label: mode.value === CreateEditMode.Edit ? 'Edit Event' : 'Create Event' }]
  }
})

// The form's Cancel and its old Go Back cleared the event being edited; the header Back (and any other way out)
// is a plain navigation, so clear it here, or the next create without a source would still carry this source.
onUnmounted(() => {
  store.resetEventModificationState()
})

const goBack = () => {
  if (store.selectedSource?.id) {
    router.push({ name: 'Event Configuration Detail', params: { id: store.selectedSource.id }})
  } else {
    router.push({ name: 'Event Configuration' })
  }
}
</script>

<style lang="scss" scoped>
@use '@/styles/onms-typography' as *;

.event-config-event-create {
  padding: 1.25rem;
}

.not-found-container {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 25px;

  p {
    @include onms-headline3;
    margin: 0;
  }
}
</style>
