<template>
  <div class="onms-bgp-monitoring">
    <PageHeader
      title="BGP Monitoring"
      subtitle="The routers that report over the BGP Monitoring Protocol (BMP), their BGP peers and the routes in their tables."
    />
    <p
      v-if="summary"
      class="bmp-summary"
      data-test="bmp-summary"
    >
      {{ summary.routersConnected }} of {{ summary.routers }} routers connected,
      {{ summary.peersUp }} of {{ summary.peers }} peers up,
      about {{ summary.routes.toLocaleString() }} routes.
    </p>
    <OnmsTabs v-model:value="activeTab">
      <OnmsTabList>
        <OnmsTab
          value="routers"
          data-test="tab-routers"
        >Routers</OnmsTab>
        <OnmsTab
          value="peers"
          data-test="tab-peers"
        >Peers</OnmsTab>
        <OnmsTab
          value="routes"
          data-test="tab-routes"
        >Routes</OnmsTab>
        <OnmsTab
          value="changes"
          data-test="tab-changes"
        >Changes</OnmsTab>
        <OnmsTab
          v-for="tab in BMP_FAMILY_TABS"
          :key="tab.value"
          :value="tab.value"
          :data-test="`tab-${tab.value}`"
        >{{ tab.label }}</OnmsTab>
      </OnmsTabList>
      <OnmsTabPanels>
        <OnmsTabPanel value="routers">
          <p
            v-if="routers.length >= LIST_LIMIT"
            class="bmp-scope"
            data-test="bmp-routers-cut"
          >The first {{ LIST_LIMIT }} routers are listed.</p>
          <BmpRoutersTable
            :routers="routers"
            :loading="loadingRouters"
            :error="routersError"
            @show-peers="showPeers"
          />
        </OnmsTabPanel>
        <OnmsTabPanel value="peers">
          <p
            v-if="peersRouter"
            class="bmp-scope"
            data-test="bmp-peers-scope"
          >
            Peers of {{ routerLabel(peersRouter) }}.
            <a
              href="#"
              @click.prevent="showPeers(null)"
            >Show the peers of all routers</a>
          </p>
          <p
            v-if="peers.length >= LIST_LIMIT"
            class="bmp-scope"
            data-test="bmp-peers-cut"
          >The first {{ LIST_LIMIT }} peers are listed. Choose a router to see all of its peers.</p>
          <BmpPeersTable
            :peers="peers"
            :loading="loadingPeers"
            :error="peersError"
            :show-router="!peersRouter"
            @show-routes="showRoutes"
          />
        </OnmsTabPanel>
        <OnmsTabPanel value="routes">
          <BmpRouteSearch
            :peer="routesPeer"
            @clear-peer="routesPeer = null"
          />
        </OnmsTabPanel>
        <OnmsTabPanel value="changes">
          <BmpChurnTable v-if="activeTab === 'changes'" />
          <h2 class="bmp-heading">Changes to routes</h2>
          <BmpRouteSearch history />
        </OnmsTabPanel>
        <OnmsTabPanel
          v-for="tab in BMP_FAMILY_TABS"
          :key="tab.value"
          :value="tab.value"
        >
          <BmpFamilySearch
            v-if="activeTab === tab.value"
            :views="tab.views"
          />
        </OnmsTabPanel>
      </OnmsTabPanels>
    </OnmsTabs>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { OnmsTab, OnmsTabList, OnmsTabPanel, OnmsTabPanels, OnmsTabs } from '@opennms/onms-ui'

import BmpChurnTable from '@/components/Bmp/BmpChurnTable.vue'
import BmpFamilySearch from '@/components/Bmp/BmpFamilySearch.vue'
import BmpPeersTable from '@/components/Bmp/BmpPeersTable.vue'
import BmpRouteSearch from '@/components/Bmp/BmpRouteSearch.vue'
import BmpRoutersTable from '@/components/Bmp/BmpRoutersTable.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import { bmpErrorMessage, routerLabel } from '@/lib/bmp'
import { BMP_FAMILY_TABS } from '@/lib/bmpFamilies'
import { getBmpPeer, getBmpPeers, getBmpRouters, getBmpSummary } from '@/services/bmpService'
import { BmpPeer, BmpRouter, BmpSummary } from '@/types/bmp'

// More than this is not a list to read: the route search and the node pages narrow it down
const LIST_LIMIT = 1000

const activeTab = ref('routers')

const summary = ref<BmpSummary | null>(null)

const routers = ref<BmpRouter[]>([])
const loadingRouters = ref(false)
const routersError = ref('')

const peers = ref<BmpPeer[]>([])
const loadingPeers = ref(false)
const peersError = ref('')
const peersRouter = ref<BmpRouter | null>(null)

const routesPeer = ref<BmpPeer | null>(null)

const loadRouters = async () => {
  loadingRouters.value = true
  routersError.value = ''

  try {
    routers.value = await getBmpRouters({ limit: LIST_LIMIT })
  } catch (e) {
    routersError.value = bmpErrorMessage(e, 'The routers could not be loaded.')
  } finally {
    loadingRouters.value = false
  }
}

// The answer to an earlier request must not replace that of a later one
let latestPeers = 0

const loadPeers = async () => {
  const request = ++latestPeers

  loadingPeers.value = true
  peersError.value = ''

  try {
    const found = await getBmpPeers({ routerId: peersRouter.value?.id, limit: LIST_LIMIT })

    if (request === latestPeers) {
      peers.value = found
    }
  } catch (e) {
    if (request === latestPeers) {
      peers.value = []
      peersError.value = bmpErrorMessage(e, 'The peers could not be loaded.')
    }
  } finally {
    if (request === latestPeers) {
      loadingPeers.value = false
    }
  }
}

const showPeers = (router: BmpRouter | null) => {
  peersRouter.value = router
  activeTab.value = 'peers'
  loadPeers()
}

const showRoutes = (peer: BmpPeer) => {
  routesPeer.value = peer
  activeTab.value = 'routes'
}

const route = useRoute()

// A node page links here for the routes of one of its peers
const showRoutesOfLinkedPeer = async () => {
  const id = Number(route.query.peer)

  if (!id) {
    return
  }

  try {
    showRoutes(await getBmpPeer(id))
  } catch {
    // The peer is gone: the page opens on its first tab
  }
}

onMounted(async () => {
  loadRouters()
  loadPeers()
  showRoutesOfLinkedPeer()

  try {
    summary.value = await getBmpSummary()
  } catch {
    // The tables below say what is wrong
    summary.value = null
  }
})
</script>

<style lang="scss" scoped>
.onms-bgp-monitoring {
  padding: 1.25rem;
}

.bmp-summary,
.bmp-scope {
  margin: 0 0 1rem;
}

.bmp-heading {
  margin: 2rem 0 1rem;
}
</style>
