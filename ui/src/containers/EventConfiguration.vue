<template>
  <div class="event-config">
    <PageHeader title="Manage Event Configurations">
      <template #controls>
        <OnmsButton
          variant="outlined"
          data-test="reorder-sources-button"
          :disabled="store.sourcesReorderMode"
          @click="onReorderSources"
        >
          <OnmsIcon
            :icon="SortIcon"
            aria-hidden="true"
            focusable="false"
          />
          Reorder Sources
        </OnmsButton>
        <OnmsButton
          aria-haspopup="true"
          aria-controls="create-event-config-menu"
          data-test="create-menu-button"
          :disabled="store.sourcesReorderMode"
          @click="toggleCreateMenu"
        >
          Create
          <OnmsIcon
            :icon="ArrowDown"
            aria-hidden="true"
            focusable="false"
          />
        </OnmsButton>
        <OnmsMenu
          id="create-event-config-menu"
          ref="createMenu"
          :items="createMenuItems"
        />
      </template>
    </PageHeader>
    <div class="tabs">
      <EventConfigTabContainer />
    </div>
  </div>
  <CreateEventConfigurationDialog />
</template>

<script lang="ts" setup>
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'

import CreateEventConfigurationDialog from '@/components/EventConfiguration/Dialog/CreateEventConfigurationDialog.vue'
import EventConfigTabContainer from '@/components/EventConfiguration/EventConfigTabContainer.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { getDefaultEventConfigEvent } from '@/stores/eventConfigDetailStore'
import { useEventConfigStore } from '@/stores/eventConfigStore'
import { useEventModificationStore } from '@/stores/eventModificationStore'
import { CreateEditMode } from '@/types'
import { OnmsButton, OnmsIcon, OnmsMenu, OnmsMenuItem } from '@opennms/onms-ui'
import SortIcon from '@opennms/onms-ui/icons/action/Sort.vue'
import ArrowDown from '@opennms/onms-ui/icons/navigation/ArrowDropDown.vue'

const store = useEventConfigStore()
const router = useRouter()
const { report } = useActionFeedback()

const createMenu = ref()
const createMenuItems = computed<OnmsMenuItem[]>(() => [
  {
    label: 'New Event Source',
    command: () => store.showCreateEventConfigSourceDialog()
  },
  {
    label: 'New Event Config',
    command: () => goToCreateEventConfig()
  }
])

const toggleCreateMenu = (event: Event) => {
  createMenu.value?.toggle(event)
}

const goToCreateEventConfig = () => {
  const modificationStore = useEventModificationStore()
  modificationStore.openCreateWithoutSource(CreateEditMode.Create, getDefaultEventConfigEvent())
  router.push({ name: 'Event Configuration Create' })
}

// the reorder editor lives on the View tab: starting it from the Upload tab switches there first
const onReorderSources = async () => {
  store.activeTab = 0
  report(await store.startSourcesReorder())
}
</script>

<style lang="scss" scoped>
.event-config {
  padding: 1.25rem;
}
</style>
