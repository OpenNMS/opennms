<template>
  <div class="onms-row">
    <div class="onms-col-12">
      <BreadCrumbs :items="breadcrumbs" />
    </div>
  </div>
  <div class="onms-row">
    <div class="onms-col-3">
      <ResourceList />
    </div>
    <div class="onms-col-8">
      <NodeResourceList :notFoundNode="notFoundNode" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'

import ResourceList from '@/components/Resources/ResourceList.vue'
import NodeResourceList from '@/components/Resources/NodeResourceList.vue'
import BreadCrumbs from '@/components/Layout/BreadCrumbs.vue'
import { useMenuStore } from '@/stores/menuStore'
import { readQueryList } from '@/lib/resourceGraphLinks'
import { useResourceStore } from '@/stores/resourceStore'
import { BreadCrumb } from '@/types'

const menuStore = useMenuStore()
const resourceStore = useResourceStore()
const route = useRoute()

// The node named in ?node, when it could not be loaded.
const notFoundNode = ref<string | undefined>(undefined)

const homeUrl = computed<string>(() => menuStore.mainMenu.homeUrl)

const breadcrumbs = computed<BreadCrumb[]>(() => {
  return [
    { label: 'Home', to: homeUrl.value, isAbsoluteLink: true },
    { label: 'Resource Graphs', to: '#', position: 'last' }
  ]
})

onMounted(() => {
  resourceStore.getResources()
})

// The URL selects the node, on entry and whenever ?node changes (a click in the list, back/forward).
// Each load is numbered so an older one finishing late is ignored.
const ownPath = route.path
let latestLoad = 0

const selectNode = async (node: string) => {
  // While leaving for another page, the query is that page's.
  if (route.path !== ownPath) {
    return
  }
  const thisLoad = ++latestLoad
  notFoundNode.value = undefined
  if (!node) {
    resourceStore.clearNodeResource()
    return
  }
  const found = await resourceStore.getResourcesForNode(node)
  if (thisLoad === latestLoad) {
    notFoundNode.value = found ? undefined : node
  }
}

watch(() => readQueryList(route.query.node)[0] ?? '', selectNode, { immediate: true })
</script>
