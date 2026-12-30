<template>
  <div class="bmp-peers">
    <p
      v-if="error"
      class="bmp-error"
      data-test="bmp-peers-error"
    >{{ error }}</p>
    <OnmsTable
      v-else
      :value="rows"
      :loading="loading"
      scrollable
      data-test="bmp-peers-table"
    >
      <OnmsColumn
        v-if="showRouter"
        field="routerLabel"
        header="Router"
        sortable
      >
        <template #body="{ data }">
          <router-link
            v-if="data.nodeId"
            :to="nodeDetailsRoute(String(data.nodeId))"
          >{{ data.routerLabel }}</router-link>
          <span v-else>{{ data.routerLabel }}</span>
        </template>
      </OnmsColumn>
      <OnmsColumn
        field="address"
        header="Peer"
        sortable
      >
        <template #body="{ data }">
          {{ peerLabel(data) }}
          <router-link
            v-if="data.peerNodeId"
            class="bmp-peer-node"
            :to="nodeDetailsRoute(String(data.peerNodeId))"
          >{{ data.peerNodeLabel }}</router-link>
        </template>
      </OnmsColumn>
      <OnmsColumn
        field="asn"
        header="AS"
        sortable
      >
        <template #body="{ data }">{{ asLabel(data.asn, data.asName) }}</template>
      </OnmsColumn>
      <OnmsColumn
        field="bgpId"
        header="BGP ID"
        sortable
      />
      <OnmsColumn
        field="up"
        header="State"
        sortable
      >
        <template #body="{ data }">
          <BmpStateTag :up="data.up" />
          <span
            v-if="!data.up && data.downReason"
            class="bmp-reason"
          >{{ data.downReason }}</span>
        </template>
      </OnmsColumn>
      <OnmsColumn
        field="since"
        header="Since"
        sortable
      >
        <template #body="{ data }">{{ formatBmpTime(data.up ? data.lastUp : data.lastDown) }}</template>
      </OnmsColumn>
      <OnmsColumn header="Routes">
        <template #body="{ data }">
          <a
            href="#"
            :data-test="`bmp-peer-routes-${data.id}`"
            @click.prevent="emit('show-routes', data)"
          >Routes</a>
        </template>
      </OnmsColumn>
      <template #empty>
        <span data-test="bmp-peers-empty">No peers were found.</span>
      </template>
    </OnmsTable>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { OnmsColumn, OnmsTable } from '@opennms/onms-ui'

import BmpStateTag from '@/components/Bmp/BmpStateTag.vue'
import { asLabel, formatBmpTime, peerLabel } from '@/lib/bmp'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import { BmpPeer } from '@/types/bmp'

const props = withDefaults(defineProps<{
  peers: BmpPeer[]
  loading: boolean
  error: string
  /** Off where all peers are of one router, which the surrounding page names. */
  showRouter?: boolean
}>(), {
  showRouter: true
})

// Columns are sorted by what they show
const rows = computed(() => props.peers.map(peer => ({
  ...peer,
  routerLabel: peer.nodeLabel || peer.routerName || '',
  since: peer.up ? peer.lastUp : peer.lastDown
})))

const emit = defineEmits<{
  (e: 'show-routes', peer: BmpPeer): void
}>()
</script>

<style scoped lang="scss">
.bmp-error {
  color: var(--onms-error);
}

.bmp-reason,
.bmp-peer-node {
  margin-left: 0.5rem;
}
</style>
