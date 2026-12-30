<template>
  <div class="onms-row">
    <div class="onms-col-12">
      <p v-if="notFoundNode" class="node-message" data-test="node-not-found">
        Could not load the resources of node {{ notFoundNode }}.
      </p>
      <template v-else-if="resourceStore.nodeResource.id">
        <h2 class="node-heading headline4" data-test="node-resource-heading">{{ resourceStore.nodeResource.label }}</h2>
        <p v-if="!resources.length" class="node-message" data-test="node-no-resources">
          This node has no resources to graph.
        </p>
      </template>
      <div class="action-buttons" v-if="resources.length">
        <OnmsButton @click="selectAll">Select All</OnmsButton>
        <OnmsButton @click="clearAll">Clear All</OnmsButton>
        <OnmsButton @click="graphAll">Graph All</OnmsButton>
        <OnmsButton @click="graphSelected" :disabled="!resourceIsSelected">Graph Selected</OnmsButton>
      </div>
      <ul class="onms-list">
        <template v-for="(resources, header) in groupedResourcesObject" :key="header">
          <li class="list-header">{{ header }}</li>
          <li
            class="list-item"
            v-for="resource in resources"
            :key="resource.label"
          >
            <OnmsCheckbox
              :inputId="`resource-${resource.id}`"
              @update:modelValue="selectCheckbox(resource.id)"
              :modelValue="selectedResourceObject[resource.id]"
            />
            <label :for="`resource-${resource.id}`">{{ resource.label }}</label>
          </li>
          <li class="list-separator" aria-hidden="true"></li>
        </template>
      </ul>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'

import { OnmsButton, OnmsCheckbox } from '@opennms/onms-ui'
import { graphsLocation, nodeGraphsLocation } from '@/lib/resourceGraphLinks'
import { nodeCriteriaOf } from '@/lib/resourceIds'
import { useResourceStore } from '@/stores/resourceStore'
import { Resource } from '@/types'

interface GroupedResourcesObject {
  [x: string]: Resource[]
}

defineProps<{
  // The node the URL named, when its resources could not be loaded.
  notFoundNode?: string
}>()

const resourceStore = useResourceStore()
const router = useRouter()

const selectedResourceObject = ref<any>({})

const resources = computed<Resource[]>(() => resourceStore.nodeResource.children?.resource || [])
// No prototype, so a type labelled 'constructor' or '__proto__' gets its own group like any other.
const groupedResourcesObject = computed<GroupedResourcesObject>(() => resources.value.reduce<GroupedResourcesObject>((groups, resource) => {
  (groups[resource.typeLabel] ??= []).push(resource)
  return groups
}, Object.create(null)))
const resourceIsSelected = computed<boolean>(() => Object.values(selectedResourceObject.value).includes(true))

const selectCheckbox = (resourceId: string) => selectedResourceObject.value[resourceId] = !selectedResourceObject.value[resourceId]

const selectAll = () => {
  for (const resource of resources.value) {
    selectedResourceObject.value[resource.id] = true
  }
}

const clearAll = () => selectedResourceObject.value = {}

// Ticks belong to one node: don't carry them to the next.
watch(() => resourceStore.nodeResource, clearAll)

// The graphs view loads what its URL names, so these only navigate.
const graphSelected = () => {
  const selectedIds = resources.value.map(resource => resource.id).filter(id => selectedResourceObject.value[id])
  router.push(graphsLocation(selectedIds))
}

// By node rather than by id: the link stays short, and shows resources the node gains later. A node
// resource's id always starts with its node segment; the id list is only a fallback.
const graphAll = () => {
  const node = nodeCriteriaOf(resourceStore.nodeResource.id)
  router.push(node ? nodeGraphsLocation(node) : graphsLocation(resources.value.map(resource => resource.id)))
}
</script>

<style lang="scss" scoped>
.node-heading,
.node-message {
  margin: 0 0 0.75rem;
}
.action-buttons {
  display: flex;
  gap: 0.5rem;
  margin-bottom: 1rem;
}
.onms-list {
  list-style: none;
  padding: 0;
  margin: 0;

  .list-header {
    font-weight: 700;
    padding: 0.5rem 1rem;
    color: var(--p-text-muted-color);
  }

  .list-item {
    display: flex;
    align-items: center;
    gap: 0.5rem;
    padding: 0.5rem 1rem;

    label {
      cursor: pointer;
    }
  }

  .list-separator {
    border-bottom: 1px solid var(--p-content-border-color);
    margin: 0.25rem 0;
  }
}
</style>
