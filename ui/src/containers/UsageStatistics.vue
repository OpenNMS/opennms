<template>
  <div class="card">
    <PageHeader title="Usage Statistics Sharing" />
    <div class="onms-row">
      <div class="onms-col-12">
        <div class="usage-stats-container">
          <div class="table-container">
            <UsageStatisticsHeader />
            <div class="spacer-large"></div>
            <UsageStatisticsTable />
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted } from 'vue'

import PageHeader from '@/components/Layout/PageHeader.vue'
import UsageStatisticsHeader from '@/components/UsageStatistics/UsageStatisticsHeader.vue'
import UsageStatisticsTable from '@/components/UsageStatistics/UsageStatisticsTable.vue'
import { useUsageStatisticsStore } from '@/stores/usageStatisticsStore'

const usageStatisticsStore = useUsageStatisticsStore()

// TODO: Spinner until we get data
onMounted(async () => {
  usageStatisticsStore.getStatus()
  usageStatisticsStore.getMetadata()
  usageStatisticsStore.getStatistics()
})
</script>

<style lang="scss" scoped>
.card {
  background: var(--p-content-background);
  padding: 1rem 20px 20px 20px;

  .usage-stats-container {
    display: flex;

    .table-container {
      width: 35rem;
      flex: auto;
    }
  }
}
.spacer-large {
  margin-bottom: 0.75rem;
}
</style>
