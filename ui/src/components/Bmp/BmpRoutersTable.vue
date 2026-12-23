<template>
  <div class="bmp-routers">
    <p
      v-if="error"
      class="bmp-error"
      data-test="bmp-routers-error"
    >{{ error }}</p>
    <OnmsTable
      v-else
      :value="rows"
      :loading="loading"
      scrollable
      data-test="bmp-routers-table"
    >
      <OnmsColumn
        field="label"
        header="Router"
        sortable
      >
        <template #body="{ data }">
          <router-link
            v-if="data.nodeId"
            :to="nodeDetailsRoute(String(data.nodeId))"
          >{{ routerLabel(data) }}</router-link>
          <span v-else>{{ routerLabel(data) }}</span>
        </template>
      </OnmsColumn>
      <OnmsColumn
        field="sourceAddress"
        header="Source address"
        sortable
      />
      <OnmsColumn
        field="location"
        header="Location"
        sortable
      />
      <OnmsColumn
        field="bgpId"
        header="BGP ID"
        sortable
      />
      <OnmsColumn
        field="connected"
        header="BMP session"
        sortable
      >
        <template #body="{ data }">
          <BmpStateTag
            :up="data.connected"
            up-label="Connected"
            down-label="Disconnected"
          />
          <span
            v-if="!data.connected && data.termReason"
            class="bmp-reason"
          >{{ data.termReason }}</span>
        </template>
      </OnmsColumn>
      <OnmsColumn
        field="peersUp"
        header="Peers up"
        sortable
      >
        <template #body="{ data }">
          <a
            href="#"
            :data-test="`bmp-router-peers-${data.id}`"
            @click.prevent="emit('show-peers', data)"
          >{{ data.peersUp }} of {{ data.peers }}</a>
        </template>
      </OnmsColumn>
      <OnmsColumn
        field="lastSeen"
        header="Last message"
        sortable
      >
        <template #body="{ data }">{{ formatBmpTime(data.lastSeen) }}</template>
      </OnmsColumn>
      <template #empty>
        <span data-test="bmp-routers-empty">No router has connected with BMP. Routers appear here once the BMP listener and the persisting adapter are enabled.</span>
      </template>
    </OnmsTable>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { OnmsColumn, OnmsTable } from '@opennms/onms-ui'

import BmpStateTag from '@/components/Bmp/BmpStateTag.vue'
import { formatBmpTime, routerLabel } from '@/lib/bmp'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import { BmpRouter } from '@/types/bmp'

const props = defineProps<{
  routers: BmpRouter[]
  loading: boolean
  error: string
}>()

// The column is sorted by what it shows
const rows = computed(() => props.routers.map(router => ({ ...router, label: routerLabel(router) })))

const emit = defineEmits<{
  (e: 'show-peers', router: BmpRouter): void
}>()
</script>

<style scoped lang="scss">
.bmp-error {
  color: var(--onms-error);
}

.bmp-reason {
  margin-left: 0.5rem;
}
</style>
