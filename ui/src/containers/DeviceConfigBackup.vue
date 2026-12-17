<template>
  <div class="card">
    <PageHeader title="Device Configuration">
      <template #controls>
        <DCBSearch class="dcb-search" />
      </template>
    </PageHeader>
    <div class="onms-row">
      <div class="onms-col-12">
        <div class="dcb-container">
          <div class="table-container">
            <DCBTable />
          </div>
          <div v-if="false" class="filters-container">
            <DCBGroupFilters />
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted } from 'vue'

import DCBTable from '@/components/Device/DCBTable.vue'
import DCBGroupFilters from '@/components/Device/DCBGroupFilters.vue'
import DCBSearch from '@/components/Device/DCBSearch.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import { useDeviceStore } from '@/stores/deviceStore'
import useActionFeedback from '@/composables/useActionFeedback'

const deviceStore = useDeviceStore()
const { withSpinner } = useActionFeedback()

onMounted(() => withSpinner(() => deviceStore.getDeviceConfigBackups(true)))
</script>

<style scoped lang="scss">
@mixin status-bar($color) {
  background: $color;
  background: linear-gradient(90deg, $color 1%, rgba(255, 255, 255, 0) 9%);
}
:deep(.success) {
  @include status-bar(var(--p-green-500));
}
:deep(.failed) {
  @include status-bar(var(--p-red-500));
}
:deep(.none) {
  @include status-bar(var(--p-datatable-header-cell-background));
}

.card {
  background: var(--p-content-background);
  padding: 1rem 20px 20px 20px;

  .dcb-search {
    width: 30rem;
  }

  .dcb-container {
    display: flex;

    .table-container {
      width: 35rem;
      flex: auto;

    }

    .filters-container {
      width: 15rem;
    }
  }
}
</style>
