<template>
  <div class="onms-row">
    <div class="onms-col-12">
      <BreadCrumbs :items="breadcrumbs" />
    </div>
  </div>
  <div class="onms-row">
    <div class="onms-col-3">
      <ResourceList @select="onSelect" />
    </div>
    <div class="onms-col-8">
      <NodeResourceList :notFoundNode="notFoundNode" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import ResourceList from '@/components/Resources/ResourceList.vue'
import NodeResourceList from '@/components/Resources/NodeResourceList.vue'
import BreadCrumbs from '@/components/Layout/BreadCrumbs.vue'
import { useMenuStore } from '@/stores/menuStore'
import { pickerLocation, readQueryList } from '@/lib/resourceGraphLinks'
import { useResourceStore } from '@/stores/resourceStore'
import { BreadCrumb } from '@/types'

const menuStore = useMenuStore()
const resourceStore = useResourceStore()
const route = useRoute()
const router = useRouter()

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

// The URL selects the node, on entry and whenever ?node changes: a click in the list replaces the
// URL (so it adds no history entry), and back/forward from the graphs view returns to ?node=N.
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
  // Show no node while this one loads: the previous one's graph buttons would open its graphs.
  resourceStore.setNodeResource(null)
  if (!node) {
    return
  }
  const found = await resourceStore.getResourcesForNode(node)
  if (thisLoad === latestLoad) {
    // On failure, clear the node, so the previous one's resources don't stay on screen.
    resourceStore.setNodeResource(found)
    notFoundNode.value = found ? undefined : node
  }
}

// The store outlives this picker, and the next picker counts its own loads: a load still pending
// when this one closes must not land on the next one's node.
onBeforeUnmount(() => {
  latestLoad++
})

const selectedNode = () => readQueryList(route.query.node)[0] ?? ''

watch(selectedNode, selectNode, { immediate: true })

// A click on the node already shown loads it again (after a failure, say): the URL wouldn't change.
const onSelect = (node: string) => {
  if (node === selectedNode()) {
    selectNode(node)
  } else {
    router.replace(pickerLocation(node))
  }
}
</script>
