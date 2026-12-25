<template>
  <div class="bmp-route-search">
    <form
      class="bmp-route-filter"
      data-test="bmp-route-filter"
      @submit.prevent="submit"
    >
      <label>
        Address or prefix
        <OnmsInputText
          v-model="prefix"
          placeholder="192.0.2.1 or 2001:db8::/32"
          data-test="bmp-route-prefix"
        />
      </label>
      <label>
        Match
        <OnmsSelect
          v-model="match"
          :options="MATCHES"
          option-label="label"
          option-value="value"
          data-test="bmp-route-match"
        />
      </label>
      <label>
        RIB
        <OnmsSelect
          v-model="rib"
          :options="RIBS"
          option-label="label"
          option-value="value"
          data-test="bmp-route-rib"
        />
      </label>
      <label>
        Origin AS
        <OnmsInputText
          v-model="originAs"
          inputmode="numeric"
          data-test="bmp-route-origin-as"
        />
      </label>
      <label>
        AS on path
        <OnmsInputText
          v-model="pathAs"
          inputmode="numeric"
          data-test="bmp-route-path-as"
        />
      </label>
      <OnmsButton
        type="submit"
        label="Search"
        data-test="bmp-route-search"
      />
    </form>
    <p
      v-if="peer"
      class="bmp-route-scope"
      data-test="bmp-route-scope"
    >
      Routes of peer {{ peerLabel(peer) }} on {{ peer.nodeLabel || peer.routerName }}.
      <a
        href="#"
        @click.prevent="emit('clear-peer')"
      >Search all peers</a>
    </p>
    <p
      v-if="error"
      class="bmp-error"
      data-test="bmp-routes-error"
    >{{ error }}</p>
    <BmpRoutesTable
      v-else
      :routes="routes"
      :loading="loading"
      :history="history"
      :empty-message="emptyMessage"
    />
    <div
      v-if="searched && !error"
      class="bmp-route-pages"
    >
      <OnmsButton
        label="Previous"
        variant="outlined"
        :disabled="offset === 0 || loading"
        data-test="bmp-routes-previous"
        @click="search(Math.max(0, offset - PAGE_SIZE))"
      />
      <OnmsButton
        label="Next"
        variant="outlined"
        :disabled="routes.length < PAGE_SIZE || offset + PAGE_SIZE > MAX_OFFSET || loading"
        data-test="bmp-routes-next"
        @click="search(offset + PAGE_SIZE)"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { OnmsButton, OnmsInputText, OnmsSelect } from '@opennms/onms-ui'

import BmpRoutesTable from '@/components/Bmp/BmpRoutesTable.vue'
import { BMP_RIBS, bmpErrorMessage, peerLabel } from '@/lib/bmp'
import { getBmpRouteHistory, getBmpRoutes } from '@/services/bmpService'
import { BmpPeer, BmpRoute, BmpRouteMatch, BmpRouteQuery } from '@/types/bmp'

const PAGE_SIZE = 100

// The server reads no further than this: narrow the search instead
const MAX_OFFSET = 100000

const MATCHES: { value: BmpRouteMatch, label: string }[] = [
  { value: 'covering', label: 'Routes covering it' },
  { value: 'exact', label: 'Exactly this prefix' },
  { value: 'more-specific', label: 'Routes within it' }
]

const RIBS = [{ value: '', label: 'Any' }, ...BMP_RIBS]

const props = withDefaults(defineProps<{
  /** Only the routes of this peer. */
  peer?: BmpPeer | null
  /** Search the changes to routes instead of the routes now in the RIBs. */
  history?: boolean
}>(), {
  peer: null,
  history: false
})

const emit = defineEmits<{
  (e: 'clear-peer'): void
}>()

const prefix = ref('')
const match = ref<BmpRouteMatch>('covering')
const rib = ref('')
const originAs = ref('')
const pathAs = ref('')

const routes = ref<BmpRoute[]>([])
const loading = ref(false)
const error = ref('')
const searched = ref(false)
const offset = ref(0)

const emptyMessage = computed(() => {
  if (!searched.value) {
    return props.history
      ? 'Enter a prefix, an AS number or both to see the changes to its routes.'
      : 'Enter an address to see the routes covering it, or an AS number to list its routes.'
  }

  return props.history
    ? 'No changes were found. The route history is empty unless the persisting adapter is set to keep it.'
    : 'No routes were found.'
})

// An AS number as it is usually written: plain, or with AS in front. Undefined when the field is
// empty, and null when it holds something else, which must not be searched as if it were empty.
const asNumber = (value: string) => {
  const trimmed = value.trim().replace(/^AS/i, '')

  if (!trimmed) {
    return undefined
  }

  return /^\d+$/.test(trimmed) ? Number(trimmed) : null
}

// The answer to an earlier search must not replace that of a later one
let latest = 0

// What was last searched for: the pages are those of that search, not of what the form holds now
let submitted: BmpRouteQuery = {}

const submit = () => {
  const origin = asNumber(originAs.value)
  const path = asNumber(pathAs.value)

  if (origin === null || path === null) {
    ++latest
    loading.value = false
    routes.value = []
    error.value = 'An AS number is a number, such as 65000.'
    return
  }

  submitted = {
    prefix: prefix.value.trim(),
    match: match.value,
    rib: rib.value,
    originAs: origin,
    pathAs: path,
    peerId: props.peer?.id
  }
  search(0)
}

const search = async (from: number) => {
  const request = ++latest

  loading.value = true
  error.value = ''

  try {
    const query = { ...submitted, limit: PAGE_SIZE, offset: from }
    const found = props.history ? await getBmpRouteHistory(query) : await getBmpRoutes(query)

    if (request === latest) {
      routes.value = found
      offset.value = from
      searched.value = true
    }
  } catch (e) {
    if (request === latest) {
      routes.value = []
      error.value = bmpErrorMessage(e, 'The routes could not be loaded.')
    }
  } finally {
    if (request === latest) {
      loading.value = false
    }
  }
}

// A peer is a complete question on its own: its routes are listed at once. Without one, the
// routes of the peer that was shown are no answer to anything any more.
watch(() => props.peer?.id, (id, previous) => {
  if (id !== undefined) {
    submit()
  } else if (previous !== undefined) {
    ++latest
    loading.value = false
    routes.value = []
    error.value = ''
    offset.value = 0
    searched.value = false
    submitted = {}
  }
}, { immediate: true })
</script>

<style scoped lang="scss">
.bmp-route-filter {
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

.bmp-route-pages {
  display: flex;
  gap: 0.5rem;
  margin-top: 1rem;
}

.bmp-error {
  color: var(--onms-error);
}
</style>
