<template>
  <div class="event-config-detail">
    <PageHeader
      :title="heading"
      :crumbs="[{ label: 'Manage Event Configurations', to: { name: 'Event Configuration' } }, { label: heading }]"
    >
      <template
        v-if="store.selectedSource"
        #controls
      >
        <OnmsButton
          label="Add Event Config"
          data-test="add-event-config"
          :disabled="store.eventsReorderMode"
          @click="onAddEventClick(store.selectedSource)"
        />
        <OnmsButton
          :label="store.selectedSource.enabled ? 'Disable Source' : 'Enable Source'"
          @click="store.showChangeEventConfigSourceStatusDialog(store.selectedSource)"
          data-test="enable-disable-source"
        />
        <OnmsButton
          label="Delete Source"
          @click="store.showDeleteEventConfigSourceDialog(store.selectedSource)"
          data-test="delete-source"
          v-if="store.selectedSource.vendor !== VENDOR_OPENNMS"
        />
      </template>
    </PageHeader>
    <div
      class="event-config-container"
      v-if="store.selectedSource"
    >
      <div
        class="config-details-box"
        data-test="config-box"
      >
        <div class="config-field">
          <span class="field-label">Source</span>
          <span class="field-value field-value-strong">{{ store.selectedSource.name }}</span>
        </div>
        <div class="config-field">
          <span class="field-label">Vendor</span>
          <span class="field-value">{{ store.selectedSource.vendor }}</span>
        </div>
        <div class="config-field">
          <span class="field-label">Event Count</span>
          <span class="field-value">{{ store.selectedSource.eventCount }}</span>
        </div>
        <div class="config-field">
          <span class="field-label">Status</span>
          <span class="field-value">
            <OnmsTag
              :class="store.selectedSource.enabled ? 'enabled-tag' : 'disabled-tag'"
              :value="store.selectedSource.enabled ? 'Enabled' : 'Disabled'"
              data-test="source-status-tag"
            />
          </span>
        </div>
        <div class="config-field">
          <span class="field-label">Uploaded By</span>
          <span class="field-value">{{ store.selectedSource.uploadedBy }}</span>
        </div>
        <div class="config-field">
          <span class="field-label">Creation Date</span>
          <span class="field-value">{{ store.selectedSource.createdTime && format(store.selectedSource.createdTime, 'MM/dd/yyyy') }}</span>
        </div>
        <div class="config-field">
          <span class="field-label">Last Modified Date</span>
          <span class="field-value">{{ store.selectedSource.lastModified && format(store.selectedSource.lastModified, 'MM/dd/yyyy') }}</span>
        </div>
      </div>
      <div class="event-table-section">
        <EventConfigEventTable />
      </div>
      <DeleteEventConfigSourceDialog />
      <ChangeEventConfigSourceStatusDialog />
    </div>
    <div
      v-else
      class="not-found-container"
    >
      <p>No event configuration found.</p>
      <OnmsButton
        label="Go Back"
        @click="router.push({ name: 'Event Configuration' })"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import usePageTitle from '@/composables/usePageTitle'

import PageHeader from '@/components/Layout/PageHeader.vue'
import ChangeEventConfigSourceStatusDialog from '@/components/EventConfigurationDetail/Dialog/ChangeEventConfigSourceStatusDialog.vue'
import DeleteEventConfigSourceDialog from '@/components/EventConfigurationDetail/Dialog/DeleteEventConfigSourceDialog.vue'
import EventConfigEventTable from '@/components/EventConfigurationDetail/EventConfigEventTable.vue'
import { VENDOR_OPENNMS } from '@/lib/utils'
import { getDefaultEventConfigEvent, useEventConfigDetailStore } from '@/stores/eventConfigDetailStore'
import { useEventModificationStore } from '@/stores/eventModificationStore'
import { CreateEditMode } from '@/types'
import { EventConfigSource } from '@/types/eventConfig'
import { OnmsButton, OnmsTag } from '@opennms/onms-ui'
import { format } from 'date-fns-tz'

const store = useEventConfigDetailStore()
const router = useRouter()
const route = useRoute()

// Only the route's own source: the store outlives the page and still holds the last one until the fetch lands.
const loadedName = computed(() => {
  const source = store.selectedSource

  return source && String(source.id) === String(route.params.id) ? source.name : null
})

// The source sits under the event configuration list, with the events it holds below it, so it shows the
// trail, as its event pages do (Manage Event Configurations › source › Edit Event).
const heading = computed(() => loadedName.value ?? 'Event Configuration Source')

usePageTitle(() => loadedName.value)

const onAddEventClick = (source: EventConfigSource) => {
  const modificationStore = useEventModificationStore()
  modificationStore.setSelectedEventConfigSource(source, CreateEditMode.Create, getDefaultEventConfigEvent())
  router.push({
    name: 'Event Configuration Create'
  })
}

onMounted(async () => {
  if (route.params.id) {
    await store.fetchSourceById(route.params.id as string)
    store.refreshEventConfigEvents()
    if (store.selectedSource) {
      await store.fetchEventsBySourceId()
    }
  }
})
</script>

<style scoped lang="scss">
@use '@/styles/onms-typography' as *;

.event-config-detail {
  padding: 1.25rem;
}

.event-config-container {
  .config-details-box {
    border: 1px solid var(--p-content-border-color);
    border-radius: 8px;
    padding: 16px 20px;
    background: var(--p-content-background);
    margin-bottom: 30px;
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 16px 32px;

    .config-field {
      display: flex;
      flex-direction: column;
      gap: 4px;
      min-width: 0;
    }

    .field-label {
      font-size: 0.72rem;
      font-weight: 600;
      text-transform: uppercase;
      letter-spacing: 0.04em;
      color: var(--p-text-muted-color);
    }

    .field-value {
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .field-value-strong {
      font-weight: 600;
    }

    .enabled-tag {
      border-radius: 4px;
      background-color: #0B720C1F;

      :deep(.p-tag-label) {
        color: #0B720C !important;
      }
    }

    .disabled-tag {
      border-radius: 4px;
      background-color: #7575751F;

      :deep(.p-tag-label) {
        color: #757575 !important;
      }
    }
  }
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
