<template>
  <NodeDetailsPanel :title="title">
    <template #actions>
      <OnmsIconButton
        :aria-label="viewAllLabel"
        :tooltip="viewAllLabel"
        data-test="view-outages-button"
        :icon="IconViewDetails"
        @click="onViewOutagesClick"
      />
      <NodeDownloadDropdown
        :onCsvDownload="onCsvDownload"
        :onJsonDownload="onJsonDownload"
      />
    </template>
    <OnmsTable
      lazy
      :value="outages"
      paginator
      :rows="rows"
      :first="first"
      :totalRecords="totalRecords"
      :rowsPerPageOptions="[5, 10, 20, 50]"
      data-test="outages-table"
      @page="onPage"
    >
      <OnmsColumn field="id" header="ID">
        <template #body="{ data }">
          <a :href="outageDetailLink(data)">{{ data.id }}</a>
        </template>
      </OnmsColumn>
      <OnmsColumn field="ipAddress" header="IP Address">
        <template #body="{ data }">
          <router-link v-if="interfaceRoute(data)" :to="interfaceRoute(data)!">{{ data.ipAddress }}</router-link>
          <span v-else>{{ data.ipAddress || 'N/A' }}</span>
        </template>
      </OnmsColumn>
      <OnmsColumn field="serviceName" header="Service Name">
        <template #body="{ data }">
          <a v-if="serviceName(data) && data.ipAddress" :href="serviceLink(data)">{{ serviceName(data) }}</a>
          <span v-else>{{ serviceName(data) || 'N/A' }}</span>
        </template>
      </OnmsColumn>
      <OnmsColumn field="ifLostService" header="Lost">
        <template #body="{ data }">
          <OnmsTag v-if="isUnresolved(data)" severity="danger">
            <span v-date>{{ data.ifLostService }}</span>
          </OnmsTag>
          <span v-else-if="data.ifLostService" v-date>{{ data.ifLostService }}</span>
          <span v-else>N/A</span>
        </template>
      </OnmsColumn>
      <OnmsColumn field="ifRegainedService" header="Regained">
        <template #body="{ data }">
          <span v-if="data.ifRegainedService" v-date>{{ data.ifRegainedService }}</span>
          <span v-else>N/A</span>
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
import { useMenuStore } from '@/stores/menuStore'
import { useOutageStore } from '@/stores/outageStore'
import { useRecordDownload } from './hooks/useRecordDownload'
import {
  OUTAGE_LIST_TYPE_BOTH,
  nodeOutageListLink,
  outageDetailLink as buildOutageDetailLink,
  serviceLink as buildServiceLink
} from '@/lib/linkUtils'
import { RecordScope, recordScopeKey } from '@/lib/recordScope'
import { Outage } from '@/types/index'
import useActiveNodeId from './hooks/useActiveNodeId'
import useNodeTablePaging from './hooks/useNodeTablePaging'
import { ipInterfaceRouteWithId } from './utils'

// A node's recent outages, or one interface's when `ipAddress` is given. The node is the route's.
const props = withDefaults(defineProps<{
  ipAddress?: string
  title?: string
}>(), {
  ipAddress: undefined,
  title: 'Recent Outages'
})

const menuStore = useMenuStore()
const outageStore = useOutageStore()

const { showSnackBar } = useSnackbar()
const { downloadRecords } = useRecordDownload()

const nodeId = useActiveNodeId()

// An outage's interface, by address, or by id for a 0.0.0.0 one, which the address cannot tell
// from the node's others; none for a 0.0.0.0 one without an id.
const interfaceRoute = (outage: Outage) => ipInterfaceRouteWithId(nodeId.value, outage.ipAddress, outage.monitoredService?.ipInterfaceId)
const baseHref = computed(() => menuStore.mainMenu.baseHref)

const DEFAULT_PAGE_SIZE = 5

const scope = computed<RecordScope>(() => (props.ipAddress ? { nodeId: nodeId.value, ipAddress: props.ipAddress } : { nodeId: nodeId.value }))
const subject = computed<string>(() => (props.ipAddress ? 'this interface' : 'this node'))
const viewAllLabel = computed<string>(() => (props.ipAddress ? 'View Outages for this Interface' : 'View Outages for this Node'))

// The store keeps a slice per scope, replaced only on a successful fetch, so there may be nothing
// for this scope yet -- after a failed fetch, or while its first is in flight. Only this scope's
// slice is shown.
const slice = computed(() => outageStore.scopedOutages[recordScopeKey(scope.value)])
const outages = computed<Outage[]>(() => slice.value?.records ?? [])
const totalRecords = computed<number>(() => slice.value?.totalCount ?? 0)

// With nothing on hand for this scope, say why: still loading, failed to load, or truly none.
const emptyListContent = computed(() => {
  if (slice.value) {
    return { msg: 'No results found.' }
  }

  return outageStore.scopedOutagesFailed[recordScopeKey(scope.value)]
    ? { msg: `Unable to load outages for ${subject.value}.` }
    : { msg: 'Loading outages…' }
})

const { first, rows, onPage, firstPage } = useNodeTablePaging({
  pageSize: DEFAULT_PAGE_SIZE,
  load: page => outageStore.getScopedOutages(scope.value, page),
  shownPage: () => slice.value?.page,
  total: () => totalRecords.value
})

// outtype=both so the legacy list shows current AND resolved outages, matching this panel.
const onViewOutagesClick = () => {
  window.location.assign(nodeOutageListLink(baseHref.value, nodeId.value, OUTAGE_LIST_TYPE_BOTH, props.ipAddress))
}

const outageDetailLink = (outage: Outage) => buildOutageDetailLink(baseHref.value, outage.id)

const serviceLink = (outage: Outage) =>
  buildServiceLink(baseHref.value, nodeId.value, outage.ipAddress, outage.serviceId)

// Every outage carries its service inline, so the name needs no lookup: OnmsMonitoredService
// requires a serviceType, and the outage row nests it.
const serviceName = (outage: Outage) => outage.monitoredService?.serviceType?.name

// Still down: the service was lost and has not come back, so the lost time is called out.
const isUnresolved = (outage: Outage) => !!outage.ifLostService && !outage.ifRegainedService

// The download is the page the paginator is showing, which the store already holds -- no
// second request, and no way for the file to disagree with the table. Raising rows-per-page is
// how a user takes more than the default page.
const onDownload = (format: 'csv' | 'json') => {
  if (outages.value.length === 0) {
    showSnackBar({
      msg: `No outages found for '${format}' download for ${subject.value}`,
      error: true
    })

    return
  }

  downloadRecords(outages.value, 'Outages', format)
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
