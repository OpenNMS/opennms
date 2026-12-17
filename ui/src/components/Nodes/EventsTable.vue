<template>
  <NodeDetailsPanel :title="title">
    <template #actions>
      <OnmsIconButton
        :aria-label="viewAllLabel"
        :tooltip="viewAllLabel"
        data-test="events-for-node-button"
        :icon="IconViewDetails"
        @click="onEventsForNodeClick"
      />
      <NodeDownloadDropdown
        :onCsvDownload="onCsvDownload"
        :onJsonDownload="onJsonDownload"
      />
    </template>
    <OnmsTable
      lazy
      :value="events"
      paginator
      :rows="rows"
      :first="first"
      :totalRecords="totalRecords"
      :rowsPerPageOptions="[5, 10, 20, 50]"
      data-test="events-table"
      @page="onPage"
    >
      <OnmsColumn field="id" header="Id">
        <template #body="{ data }">
          <a :href="eventDetailLink(baseHref, data.id)">{{ data.id }}</a>
        </template>
      </OnmsColumn>
      <OnmsColumn field="createTime" header="Created">
        <template #body="{ data }">
          <span v-date>{{ data.createTime }}</span>
        </template>
      </OnmsColumn>
      <OnmsColumn field="severity" header="Severity">
        <template #body="{ data }">
          <OnmsTag :value="data.severity" :severity="severityTag(data.severity)" />
        </template>
      </OnmsColumn>
      <OnmsColumn field="logMessage" header="Message">
        <template #body="{ data }">
          <span v-html="sanitizeHtml(data.logMessage)" class="log-message" />
        </template>
      </OnmsColumn>
      <template #empty>
        <EmptyList :content="emptyListContent" data-test="empty-list" />
      </template>
    </OnmsTable>
  </NodeDetailsPanel>
</template>

<script setup lang="ts">
import { computed, watch } from 'vue'
import { OnmsColumn, OnmsIconButton, OnmsTable, OnmsTag } from '@opennms/onms-ui'
import IconViewDetails from '@opennms/onms-ui/icons/action/ViewDetails.vue'
import EmptyList from '@/components/Common/EmptyList.vue'
import NodeDetailsPanel from '@/components/Nodes/NodeDetailsPanel.vue'
import NodeDownloadDropdown from '@/components/Nodes/NodeDownloadDropdown.vue'
import useSnackbar from '@/composables/useSnackbar'
import { eventDetailLink, eventListLink } from '@/lib/linkUtils'
import { RecordScope, recordScopeKey } from '@/lib/recordScope'
import { sanitizeHtml } from '@/lib/sanitizeHtml'
import { useEventStore } from '@/stores/eventStore'
import { useMenuStore } from '@/stores/menuStore'
import { useRecordDownload } from './hooks/useRecordDownload'
import { severityTag } from '@/lib/severity'
import useActiveNodeId from './hooks/useActiveNodeId'
import useNodeTablePaging from './hooks/useNodeTablePaging'

// A node's recent events, or one interface's: by address (`ipAddress`) or by ifIndex (`ifIndex`).
// The node is the route's; the IP Interface page shows two of these at once, one per filter.
const props = withDefaults(defineProps<{
  ipAddress?: string
  ifIndex?: number
  title?: string
}>(), {
  ipAddress: undefined,
  ifIndex: undefined,
  title: 'Recent Events'
})

const eventStore = useEventStore()
const menuStore = useMenuStore()

const { showSnackBar } = useSnackbar()
const { downloadRecords } = useRecordDownload()

const baseHref = computed(() => menuStore.mainMenu.baseHref)

const nodeId = useActiveNodeId()

const DEFAULT_PAGE_SIZE = 5

const scope = computed<RecordScope>(() => ({
  nodeId: nodeId.value,
  ...(props.ipAddress ? { ipAddress: props.ipAddress } : {}),
  ...(props.ifIndex !== undefined ? { ifIndex: props.ifIndex } : {})
}))
const isInterface = computed<boolean>(() => !!props.ipAddress || props.ifIndex !== undefined)
const subject = computed<string>(() => (isInterface.value ? 'this interface' : 'this node'))
// The IP Interface page shows a panel by address and one by ifIndex, which open differently
// filtered lists, so each says which: in the words of the page's Monitoring menu.
const viewAllLabel = computed<string>(() => {
  if (props.ipAddress) {
    return 'View Events by IP Address'
  }

  return props.ifIndex !== undefined ? 'View Events by ifIndex' : 'Events for this Node'
})

// The store keeps a slice per scope, replaced only on a successful fetch, so there may be nothing
// for this scope yet -- after a failed fetch, or while its first is in flight -- while the store
// still holds another node's or another panel's. Only this scope's slice is shown.
const slice = computed(() => eventStore.scopedEvents[recordScopeKey(scope.value)])
const events = computed(() => slice.value?.records ?? [])
const totalRecords = computed<number>(() => slice.value?.totalCount ?? 0)

// With nothing on hand for this scope, say why: still loading, failed to load, or truly none.
const emptyListContent = computed(() => {
  if (slice.value) {
    return { msg: 'No results found.' }
  }

  return eventStore.scopedEventsFailed[recordScopeKey(scope.value)]
    ? { msg: `Unable to load events for ${subject.value}.` }
    : { msg: 'Loading events…' }
})

const { first, rows, onPage, firstPage } = useNodeTablePaging({
  pageSize: DEFAULT_PAGE_SIZE,
  load: page => eventStore.getScopedEvents(scope.value, page),
  shownPage: () => slice.value?.page,
  total: () => totalRecords.value
})

// The legacy event list, with the same filter as this panel.
const onEventsForNodeClick = () => {
  window.location.assign(eventListLink(menuStore.mainMenu.baseHref, nodeId.value, { ipAddress: props.ipAddress, ifIndex: props.ifIndex }))
}

// The download is the page the paginator is showing, which the store already holds -- no
// second request, and no way for the file to disagree with the table. Raising rows-per-page is
// how a user takes more than the default page.
const onDownload = (format: 'csv' | 'json') => {
  if (events.value.length === 0) {
    showSnackBar({
      msg: `No events found for '${format}' download for ${subject.value}`,
      error: true
    })

    return
  }

  downloadRecords(events.value, 'Events', format)
}

const onCsvDownload = () => {
  onDownload('csv')
}

const onJsonDownload = () => {
  onDownload('json')
}

// The details page keeps one instance of this panel across node ids, so the scope has to be
// followed rather than read once: otherwise the table, its view-all link and its downloads would
// disagree about which node they are for. Back to the first page, since the page the user was on
// says nothing about the new scope.
watch(() => recordScopeKey(scope.value), firstPage, { immediate: true })

defineExpose({ onPage })
</script>

<style lang="scss" scoped>
.log-message {
  p {
    margin: 0;
  }
}
</style>
