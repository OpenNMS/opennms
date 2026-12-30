<template>
  <PageHeader title="Resource Graphs" />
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
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import ResourceList from '@/components/Resources/ResourceList.vue'
import NodeResourceList from '@/components/Resources/NodeResourceList.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import { pickerLocation, readQueryList } from '@/lib/resourceGraphLinks'
import { useResourceStore } from '@/stores/resourceStore'

const resourceStore = useResourceStore()
const route = useRoute()
const router = useRouter()

// The node named in ?node, when it could not be loaded.
const notFoundNode = ref<string | undefined>(undefined)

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
