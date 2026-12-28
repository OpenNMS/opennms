<template>
  <OnmsTable
    :value="routes"
    :loading="loading"
    scrollable
    data-test="bmp-routes-table"
  >
    <OnmsColumn
      v-if="history"
      field="updated"
      header="Changed"
    >
      <template #body="{ data }">{{ formatBmpTime(data.updated) }}</template>
    </OnmsColumn>
    <OnmsColumn
      v-if="history"
      field="withdrawn"
      header="Change"
    >
      <template #body="{ data }">{{ data.withdrawn ? 'Withdrawn' : 'Announced' }}</template>
    </OnmsColumn>
    <OnmsColumn
      field="prefix"
      header="Prefix"
    >
      <template #body="{ data }">
        {{ data.prefix }}
        <span
          v-if="data.distinguisher"
          class="bmp-detail"
        >RD {{ data.distinguisher }}</span>
      </template>
    </OnmsColumn>
    <OnmsColumn header="Router">
      <template #body="{ data }">
        <router-link
          v-if="data.nodeId"
          :to="nodeDetailsRoute(String(data.nodeId))"
        >{{ data.routerName }}</router-link>
        <span v-else>{{ data.routerName }}</span>
      </template>
    </OnmsColumn>
    <OnmsColumn header="Peer">
      <template #body="{ data }">{{ data.peerAddress ?? 'Loc-RIB' }}</template>
    </OnmsColumn>
    <OnmsColumn
      field="rib"
      header="RIB"
    >
      <template #body="{ data }">{{ routeRibLabel(data) }}</template>
    </OnmsColumn>
    <OnmsColumn
      field="nextHop"
      header="Next hop"
    />
    <OnmsColumn
      field="asPath"
      header="AS path"
    />
    <OnmsColumn header="Origin AS">
      <template #body="{ data }">{{ asLabel(data.originAs, data.originAsName) }}</template>
    </OnmsColumn>
    <OnmsColumn
      field="rpki"
      header="RPKI"
    >
      <template #body="{ data }">
        <OnmsTag
          v-if="data.rpki === 'valid'"
          value="Valid"
          severity="success"
        />
        <OnmsTag
          v-else-if="data.rpki === 'invalid'"
          value="Invalid"
          severity="danger"
        />
        <span v-else-if="data.rpki === 'not-found'">No ROA</span>
      </template>
    </OnmsColumn>
    <OnmsColumn
      field="localPref"
      header="Local pref"
    />
    <OnmsColumn
      field="med"
      header="MED"
    />
    <OnmsColumn
      field="communities"
      header="Communities"
    >
      <template #body="{ data }">{{ [data.communities, data.largeCommunities, data.extCommunities].filter(Boolean).join(' ') }}</template>
    </OnmsColumn>
    <template #empty>
      <span data-test="bmp-routes-empty">{{ emptyMessage }}</span>
    </template>
  </OnmsTable>
</template>

<script setup lang="ts">
import { OnmsColumn, OnmsTable, OnmsTag } from '@opennms/onms-ui'

import { asLabel, formatBmpTime, routeRibLabel } from '@/lib/bmp'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import { BmpRoute } from '@/types/bmp'

withDefaults(defineProps<{
  routes: BmpRoute[]
  loading: boolean
  /** Rows are changes to routes, with the time and kind of change. */
  history?: boolean
  emptyMessage?: string
}>(), {
  history: false,
  emptyMessage: 'No routes were found.'
})
</script>

<style scoped lang="scss">
.bmp-detail {
  margin-left: 0.5rem;
}
</style>
