<template>
  <div class="bmp-churn">
    <div class="bmp-churn-filter">
      <label>
        Most changes by
        <OnmsSelect
          v-model="by"
          :options="GROUPS"
          option-label="label"
          option-value="value"
          data-test="bmp-churn-by"
        />
      </label>
      <label>
        In the last
        <OnmsSelect
          v-model="windowSeconds"
          :options="WINDOWS"
          option-label="label"
          option-value="value"
          data-test="bmp-churn-window"
        />
      </label>
    </div>
    <p
      v-if="error"
      class="bmp-error"
      data-test="bmp-churn-error"
    >{{ error }}</p>
    <OnmsTable
      v-else
      :value="rows"
      :loading="loading"
      data-test="bmp-churn-table"
    >
      <OnmsColumn
        field="key"
        :header="GROUPS.find(group => group.value === by)?.label"
      >
        <template #body="{ data }">{{ by === 'origin-as' ? asLabel(Number(data.key), data.label) : data.label || data.key }}</template>
      </OnmsColumn>
      <OnmsColumn
        field="changes"
        header="Changes"
      />
      <OnmsColumn
        field="withdrawals"
        header="Of which withdrawals"
      />
      <template #empty>
        <span data-test="bmp-churn-empty">No changes in this time. The route history is empty unless the persisting adapter is set to keep it.</span>
      </template>
    </OnmsTable>
  </div>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { OnmsColumn, OnmsSelect, OnmsTable } from '@opennms/onms-ui'

import { asLabel, bmpErrorMessage } from '@/lib/bmp'
import { getBmpChurn } from '@/services/bmpService'
import { BmpChurn, BmpChurnBy } from '@/types/bmp'

const GROUPS: { value: BmpChurnBy, label: string }[] = [
  { value: 'prefix', label: 'Prefix' },
  { value: 'origin-as', label: 'Origin AS' },
  { value: 'peer', label: 'Peer' }
]

const WINDOWS = [
  { value: 900, label: '15 minutes' },
  { value: 3600, label: 'Hour' },
  { value: 21600, label: '6 hours' },
  { value: 86400, label: 'Day' }
]

const by = ref<BmpChurnBy>('prefix')
const windowSeconds = ref(3600)
const rows = ref<BmpChurn[]>([])
const loading = ref(false)
const error = ref('')

let latest = 0

const load = async () => {
  const request = ++latest

  loading.value = true
  error.value = ''
  // Rows of another grouping are not rows of this one
  rows.value = []

  try {
    const found = await getBmpChurn(by.value, windowSeconds.value)

    if (request === latest) {
      rows.value = found
    }
  } catch (e) {
    if (request === latest) {
      rows.value = []
      error.value = bmpErrorMessage(e, 'The route changes could not be loaded.')
    }
  } finally {
    if (request === latest) {
      loading.value = false
    }
  }
}

watch([by, windowSeconds], load, { immediate: true })
</script>

<style scoped lang="scss">
.bmp-churn-filter {
  display: flex;
  gap: 1rem;
  margin-bottom: 1rem;

  label {
    display: flex;
    flex-direction: column;
    gap: 0.25rem;
  }
}

.bmp-error {
  color: var(--onms-error);
}
</style>
