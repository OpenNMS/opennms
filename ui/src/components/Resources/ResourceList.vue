<template>
  <div class="onms-row">
    <div class="onms-col-12">
      <FormField label="Search/Filter Resources" class="search-field">
        <OnmsInputText
          :modelValue="searchValue"
          @update:modelValue="(val) => search(val as string)"
        />
      </FormField>
      <ul class="onms-list">
        <li class="list-header">Resources</li>
        <li
          class="list-item"
          v-for="resource in resources"
          :key="resource.label"
          @click="selectResource(resource.name)"
        >{{ resource.label }}</li>
      </ul>
    </div>
  </div>
</template>

<script setup lang="ts">
import { OnmsInputText } from '@opennms/onms-ui'
import { computed, ref } from 'vue'

import FormField from '@/components/Common/FormField.vue'
import { useResourceStore } from '@/stores/resourceStore'
import { Resource } from '@/types'

const resourceStore = useResourceStore()
const emit = defineEmits<{ select: [name: string] }>()
const searchValue = ref('')

const resources = computed<Resource[]>(() => resourceStore.getFilteredResourcesList())

const search = (val: string) => resourceStore.setSearchValue(val || '')

// Resources.vue selects it: through the URL, so a reload keeps the node.
const selectResource = (name: string) => {
  emit('select', name)
}
</script>

<style lang="scss" scoped>
.onms-list {
  list-style: none;
  padding: 0;
  margin: 0.5rem 0 0;

  .list-header {
    font-weight: 700;
    padding: 0.5rem 1rem;
    color: var(--p-text-muted-color);
  }

  .list-item {
    padding: 0.5rem 1rem;
    cursor: pointer;

    &:hover {
      background: var(--p-highlight-background);
    }
  }
}
</style>
