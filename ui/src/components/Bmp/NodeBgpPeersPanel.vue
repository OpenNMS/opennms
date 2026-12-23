<template>
  <NodeDetailsPanel
    v-if="peers.length > 0"
    title="BGP peers"
    data-test="bgp-peers-panel"
  >
    <BmpPeersTable
      :peers="peers"
      :loading="false"
      error=""
      :show-router="false"
      @show-routes="showRoutes"
    />
  </NodeDetailsPanel>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRouter } from 'vue-router'

import BmpPeersTable from '@/components/Bmp/BmpPeersTable.vue'
import NodeDetailsPanel from '@/components/Nodes/NodeDetailsPanel.vue'
import useActiveNodeId from '@/components/Nodes/hooks/useActiveNodeId'
import { getBmpPeers } from '@/services/bmpService'
import { BmpPeer } from '@/types/bmp'

// The BGP sessions a node reports over BMP. Most nodes report none, and for those the panel is
// not there at all: a failed or empty answer is no reason to show anything on a node page.
const router = useRouter()
const nodeId = useActiveNodeId()
const peers = ref<BmpPeer[]>([])

let latest = 0

const load = async () => {
  const request = ++latest
  const id = Number(nodeId.value)

  peers.value = []

  if (!id) {
    return
  }

  try {
    const found = await getBmpPeers({ nodeId: id, limit: 1000 })

    if (request === latest) {
      peers.value = found
    }
  } catch {
    if (request === latest) {
      peers.value = []
    }
  }
}

const showRoutes = (peer: BmpPeer) => {
  router.push({ path: '/bgp-monitoring', query: { peer: String(peer.id) }})
}

watch(nodeId, load, { immediate: true })
</script>
