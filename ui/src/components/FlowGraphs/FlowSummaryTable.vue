<template>
  <div class="flow-summary-table">
    <div class="table-header">
      <h2 class="subtitle1">{{ title }}</h2>
      <OnmsIconButton
        v-if="table?.rows.length"
        variant="outlined"
        :icon="DownloadFile"
        iconSize="1rem"
        tooltip="Download this table as CSV"
        tooltipPosition="left"
        data-test="flow-summary-csv"
        @click="downloadCsv"
      />
    </div>
    <p
      v-if="error"
      class="table-error"
      role="alert"
      data-test="flow-summary-error"
    >{{ error }}</p>
    <OnmsTable
      v-else
      :value="table?.rows ?? []"
      :loading="loading"
      scrollable
      data-test="flow-summary-table"
    >
      <OnmsColumn
        v-for="column in table?.columns ?? []"
        :key="column.field"
        :field="column.field"
        :header="column.header"
        :class="column.kind === 'bytes' ? 'bytes-column' : undefined"
        sortable
      >
        <template #body="{ data }">
          {{ column.kind === 'bytes' ? formatBytes(data[column.field]) : data[column.field] }}
        </template>
      </OnmsColumn>
      <template #empty>
        <span data-test="flow-summary-empty">No flows were found for this selection in the time range.</span>
      </template>
    </OnmsTable>
  </div>
</template>

<script setup lang="ts">
import { OnmsColumn, OnmsIconButton, OnmsTable } from '@opennms/onms-ui'
import DownloadFile from '@opennms/onms-ui/icons/action/DownloadFile.vue'

import { downloadTextFile, safeFileStem } from '@/components/Resources/utils/graphExport'
import { formatBytes, summaryCsv } from '@/lib/flowGraphs'
import { FlowSummaryTable } from '@/types/flow'

/** Total bytes by entry for the time range, as the flow API's summary gives them. */
const props = defineProps<{
  title: string
  table: FlowSummaryTable | null
  loading: boolean
  error: string
  /** The name of the CSV file, without the extension. */
  fileStem: string
}>()

const downloadCsv = () => {
  if (props.table) {
    downloadTextFile(`${safeFileStem(props.fileStem)}.csv`, summaryCsv(props.table), 'text/csv')
  }
}
</script>

<style scoped lang="scss">
@import '@/styles/onms-typography';

.flow-summary-table {
  .table-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 0.5rem;

    h2 {
      margin: 0;
    }
  }

  .table-error {
    color: var(--onms-error);
  }

  :deep(.bytes-column) {
    text-align: right;
    font-variant-numeric: tabular-nums;
  }
}
</style>
