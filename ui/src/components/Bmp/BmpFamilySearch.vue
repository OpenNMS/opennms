<template>
  <div class="bmp-family-search">
    <form
      class="bmp-family-filter"
      data-test="bmp-family-filter"
      @submit.prevent="submit"
    >
      <label v-if="views.length > 1">
        Show
        <OnmsSelect
          v-model="family"
          :options="views"
          option-label="label"
          option-value="family"
          data-test="bmp-family-view"
        />
      </label>
      <label
        v-for="filter in view.filters"
        :key="`${view.family}-${filter.field}`"
      >
        {{ filter.label }}
        <OnmsInputText
          v-model="values[filter.field]"
          :placeholder="filter.placeholder"
          :data-test="`bmp-family-filter-${filter.field}`"
        />
      </label>
      <label>
        RIB
        <OnmsSelect
          v-model="rib"
          :options="RIBS"
          option-label="label"
          option-value="value"
          data-test="bmp-family-rib"
        />
      </label>
      <OnmsButton
        type="submit"
        label="Search"
        data-test="bmp-family-search"
      />
    </form>
    <p
      v-if="error"
      class="bmp-error"
      data-test="bmp-family-error"
    >{{ error }}</p>
    <OnmsTable
      v-else
      :value="entries"
      :loading="loading"
      data-test="bmp-family-table"
    >
      <OnmsColumn
        v-for="column in view.columns"
        :key="`${view.family}-${column.field}`"
        :header="column.header"
      >
        <template #body="{ data }">{{ data.data[column.field] ?? '' }}</template>
      </OnmsColumn>
      <OnmsColumn
        v-if="view.nodeBy"
        header="Node"
      >
        <template #body="{ data }">
          <router-link
            v-if="data.entryNodeId"
            :to="nodeDetailsRoute(String(data.entryNodeId))"
            data-test="bmp-family-node"
          >{{ data.entryNodeLabel }}</router-link>
        </template>
      </OnmsColumn>
      <OnmsColumn header="Next hop">
        <template #body="{ data }">{{ data.nextHop ?? '' }}</template>
      </OnmsColumn>
      <OnmsColumn header="Router">
        <template #body="{ data }">{{ data.routerName ?? '' }}</template>
      </OnmsColumn>
      <OnmsColumn header="Peer">
        <template #body="{ data }">{{ data.peerAddress ?? 'Loc-RIB' }}</template>
      </OnmsColumn>
      <OnmsColumn header="RIB">
        <template #body="{ data }">{{ ribLabel(data.rib) }}</template>
      </OnmsColumn>
      <OnmsColumn header="Updated">
        <template #body="{ data }">{{ formatBmpTime(data.updated) }}</template>
      </OnmsColumn>
      <template #empty>
        <span data-test="bmp-family-empty">{{ view.empty }}</span>
      </template>
    </OnmsTable>
    <div
      v-if="!error"
      class="bmp-family-pages"
    >
      <OnmsButton
        label="Previous"
        variant="outlined"
        :disabled="offset === 0 || loading"
        data-test="bmp-family-previous"
        @click="search(Math.max(0, offset - PAGE_SIZE))"
      />
      <OnmsButton
        label="Next"
        variant="outlined"
        :disabled="entries.length < PAGE_SIZE || offset + PAGE_SIZE > MAX_OFFSET || loading"
        data-test="bmp-family-next"
        @click="search(offset + PAGE_SIZE)"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { OnmsButton, OnmsColumn, OnmsInputText, OnmsSelect, OnmsTable } from '@opennms/onms-ui'

import { BMP_RIBS, bmpErrorMessage, formatBmpTime, ribLabel } from '@/lib/bmp'
import { BmpFamilyView } from '@/lib/bmpFamilies'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import { getBmpFamilyEntries } from '@/services/bmpService'
import { BmpFamilyEntry, BmpFamilyQuery } from '@/types/bmp'

const PAGE_SIZE = 100

// The server reads no further than this: narrow the search instead
const MAX_OFFSET = 100000

const RIBS = [{ value: '', label: 'Any' }, ...BMP_RIBS]

const props = defineProps<{
  /** The address families to choose from, the first one shown at the start. */
  views: BmpFamilyView[]
}>()

const family = ref(props.views[0].family)
const view = computed(() => props.views.find(candidate => candidate.family === family.value) ?? props.views[0])

const values = reactive<Record<string, string>>({})
const rib = ref('')

const entries = ref<BmpFamilyEntry[]>([])
const loading = ref(false)
const error = ref('')
const offset = ref(0)

// The answer to an earlier search must not replace that of a later one
let latest = 0

// What was last searched for: the pages are those of that search, not of what the form holds now
let submitted: { family: string, query: BmpFamilyQuery } = { family: props.views[0].family, query: {}}

const submit = () => {
  const query: BmpFamilyQuery = { rib: rib.value, nodeBy: view.value.nodeBy?.join(',') }

  for (const filter of view.value.filters) {
    query[filter.field] = values[filter.field]?.trim()
  }

  submitted = { family: view.value.family, query }
  search(0)
}

const search = async (from: number) => {
  const request = ++latest

  loading.value = true
  error.value = ''

  try {
    const found = await getBmpFamilyEntries(submitted.family, { ...submitted.query, limit: PAGE_SIZE, offset: from })

    if (request === latest) {
      entries.value = found
      offset.value = from
    }
  } catch (e) {
    if (request === latest) {
      entries.value = []
      error.value = bmpErrorMessage(e, 'The entries could not be loaded.')
    }
  } finally {
    if (request === latest) {
      loading.value = false
    }
  }
}

// These tables are short enough to open on: the first page is listed at once
watch(family, () => {
  Object.keys(values).forEach(field => delete values[field])
  entries.value = []
  submit()
}, { immediate: true })
</script>

<style scoped lang="scss">
.bmp-family-filter {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: 1rem;
  margin-bottom: 1rem;

  label {
    display: flex;
    flex-direction: column;
    gap: 0.25rem;
  }
}

.bmp-family-pages {
  display: flex;
  gap: 0.5rem;
  margin-top: 1rem;
}

.bmp-error {
  color: var(--onms-error);
}
</style>
