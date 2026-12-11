<template>
  <div class="onms-row">
    <div class="onms-col-12">
      <BreadCrumbs :items="breadcrumbs" />
    </div>
  </div>
  <div class="onms-row">
    <div class="onms-col-11" ref="graphsContainerRef">
      <div class="controls">
        <TimeControls
          label="Time Range:"
          @updateTime="updateTime"
        />
        <div class="controls-right" v-if="!singleGraphDefinition">
          <OnmsIconButton
            variant="outlined"
            :icon="PdfIcon"
            iconSize="1rem"
            tooltip="Download the graphs currently loaded on this page as a PDF"
            tooltipPosition="bottom"
            data-test="pdf-download-btn"
            @click="downloadPdf"
          />
          <OnmsSearchInput
            class="search-input"
            placeholder="Search graphs"
            ariaLabel="Search graphs"
            dataTest="graph-search"
            :modelValue="searchVal"
            @update:modelValue="(val) => searchHandler(val ?? '')"
          />
        </div>
      </div>
      <template v-if="!singleGraphDefinition">
        <p v-if="emptyMessage" class="graphs-message" data-test="graphs-empty">
          {{ emptyMessage }}
          <template v-if="missing.length">
            Not found: {{ missing.join(', ') }}.
          </template>
          <router-link :to="pickerTarget" data-test="graphs-picker-link">Choose resources</router-link>
        </p>
        <p v-else-if="missing.length" class="graphs-message" data-test="graphs-missing">
          Some of the requested resources could not be loaded: {{ missing.join(', ') }}.
        </p>
      </template>
      <GraphContainer
        v-for="resource in resources"
        :resource="resource"
        :key="resource.id"
        :time="time"
        :definitionsToDisplay="definitionsToDisplay"
        :isSingleGraph="Boolean(singleGraphDefinition)"
        @addGraphDefinition="addGraphDefinition"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { OnmsIconButton, OnmsSearchInput } from '@opennms/onms-ui'
import PdfIcon from '@opennms/onms-ui/icons/file/Pdf.vue'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useDebounceFn, useScroll } from '@vueuse/core'
import { useRoute, useRouter } from 'vue-router'

import GraphContainer from './GraphContainer.vue'
import TimeControls from '@/components/Common/TimeControls.vue'
import { exportGraphsToPdf } from './utils/graphExport'
import useSnackbar from '@/composables/useSnackbar'
import { sub, getUnixTime } from 'date-fns'
import { StartEndTime } from '@/types'
import useSpinner from '@/composables/useSpinner'
import useActionFeedback from '@/composables/useActionFeedback'
import { nodeCriteriaOf, pickerLocation, readQueryList, readReports } from '@/lib/resourceGraphLinks'
import { UpdateModelFunction } from '@/types'
import BreadCrumbs from '@/components/Layout/BreadCrumbs.vue'
import { GraphDefinition, useGraphStore } from '@/stores/graphStore'
import { useMenuStore } from '@/stores/menuStore'
import { BreadCrumb } from '@/types'

const el = document.getElementById('card')
const { arrivedState } = useScroll(el, { offset: { bottom: 100 }})
const definitionsToDisplay = ref<string[]>([])

const graphStore = useGraphStore()
const menuStore = useMenuStore()
const route = useRoute()
const router = useRouter()
const { startSpinner, stopSpinner } = useSpinner()
const { withSpinner } = useActionFeedback()
const now = new Date()
const initNumOfGraphs = 4
const searchVal = ref<string>('')
const { showSnackBar } = useSnackbar()
const graphsContainerRef = ref<HTMLElement | null>(null)

const downloadPdf = () => {
  if (!graphsContainerRef.value) {
    return
  }
  const exported = exportGraphsToPdf(graphsContainerRef.value, 'Resource Graphs')
  if (!exported) {
    showSnackBar({ msg: 'No graphs are ready to export yet.' })
  } else {
    // only DOM-mounted graphs are captured; tell the user how many so a partially
    // scrolled page isn't mistaken for the whole set
    showSnackBar({ msg: `Exported ${exported} loaded graph${exported === 1 ? '' : 's'} to PDF.` })
  }
}

const props = defineProps({
  singleGraphDefinition: {
    type: String
  },
  singleGraphResourceId: {
    type: String
  },
  label: {
    type: String
  }
})

const homeUrl = computed<string>(() => menuStore.mainMenu.homeUrl)

// The resources the URL asked for, and those of them that could not be loaded.
const requestedIds = ref<string[]>([])
const missing = ref<string[]>([])
type LoadOutcome = 'loading' | 'loaded' | 'noneFound' | 'noneMatched'
const outcome = ref<LoadOutcome>('loading')

const emptyMessage = computed<string>(() => {
  if (outcome.value === 'noneFound') {
    return 'None of the requested resources could be loaded.'
  }
  if (outcome.value === 'noneMatched') {
    return 'None of the requested graphs apply to these resources.'
  }
  return ''
})

// Back to the picker at the node, when every requested resource is on the same one.
const pickerTarget = computed<string>(() => {
  const nodes = new Set(requestedIds.value.map(nodeCriteriaOf))
  const [node] = nodes
  return nodes.size === 1 && node ? router.resolve(pickerLocation(node)).fullPath : '/resource-graphs'
})

const breadcrumbs = computed<BreadCrumb[]>(() => {
  return [
    { label: 'Home', to: homeUrl.value, isAbsoluteLink: true },
    { label: 'Resource Graphs', to: pickerTarget.value },
    { label: 'Graphs', to: '#', position: 'last' }
  ]
})

const resources = props.singleGraphResourceId ?
  ref([{ id: props.singleGraphResourceId, definitions: [props.singleGraphDefinition as string], label: props.label as string } as GraphDefinition]) :
  computed<GraphDefinition[]>(() => graphStore.definitions)

const definitionsList = computed<string[]>(() => graphStore.definitionsList)

// Filled reactively (see seedInitialGraphs) rather than snapshotted at setup:
// the definitions may still be loading when this view mounts.
let definitionsListCopy: string[] = []
let seeded = false

// Seed the initial page of graphs once the definitions are available. Idempotent
// and guarded so it runs a single time per mount (Graphs.vue is not kept-alive,
// so `seeded` resets on every navigation back in).
const seedInitialGraphs = () => {
  if (seeded || props.singleGraphDefinition || !definitionsList.value.length) {
    return
  }
  seeded = true
  definitionsListCopy = [...definitionsList.value]
  definitionsToDisplay.value = definitionsListCopy.splice(0, initNumOfGraphs)
}

const time = reactive<StartEndTime>({
  startTime: getUnixTime(sub(now, { hours: 24 })),
  endTime: getUnixTime(now),
  format: 'hours'
})

const updateTime = (newStartEndTime: StartEndTime) => {
  time.endTime = newStartEndTime.endTime
  time.startTime = newStartEndTime.startTime
  time.format = newStartEndTime.format
}

const addGraphDefinition = () => {
  const next = definitionsListCopy.shift()
  if (next) {
    definitionsToDisplay.value = [...definitionsToDisplay.value, next]
  }
}

// A single shared debounced function: creating it per keystroke (inside the
// handler) would give every keystroke its own independent 1s timer, so the
// search would run once per keystroke instead of once per pause.
const debouncedSearch = useDebounceFn((val: string) => {
  if (val) {
    definitionsListCopy = definitionsList.value.filter(definition =>
      definition.toLowerCase().includes(val.toLowerCase()))
  } else {
    definitionsListCopy = [...definitionsList.value]
  }

  definitionsToDisplay.value = definitionsListCopy.splice(0, 4)
  stopSpinner()
}, 1000)

const searchHandler: UpdateModelFunction = (searchInputVal: string) => {
  startSpinner()
  searchVal.value = searchInputVal
  debouncedSearch(searchInputVal)
}

watch(arrivedState, () => {
  // add a new graph when the scroll bar hits the bottom
  if (arrivedState.bottom && !props.singleGraphDefinition) {
    addGraphDefinition()
  }
})

// The query is the only input: load what it names on entry and whenever it changes while this
// view is shown (back/forward). Each load is numbered so an older one finishing late is ignored.
const ownPath = route.path
let latestLoad = 0

const load = async () => {
  // The single-graph route renders from its props; and while leaving for another page, the
  // query is that page's.
  if (props.singleGraphDefinition || route.path !== ownPath) {
    return
  }
  const ids = readQueryList(route.query.resourceId)
  if (ids.length === 0) {
    router.replace(pickerLocation())
    return
  }

  const thisLoad = ++latestLoad
  requestedIds.value = ids
  missing.value = []
  outcome.value = 'loading'
  seeded = false
  definitionsListCopy = []
  definitionsToDisplay.value = []
  searchVal.value = ''

  const result = await withSpinner(() => graphStore.loadGraphsForResourceIds(ids, readReports(route.query)))
  if (thisLoad !== latestLoad) {
    return
  }
  missing.value = result.payload?.missing ?? []
  if (!result.success) {
    outcome.value = 'noneFound'
  } else {
    outcome.value = graphStore.definitions.length === 0 ? 'noneMatched' : 'loaded'
  }
}

if (!props.singleGraphDefinition) {
  // Before the seeding watch below, so a previous visit's graphs are not seeded.
  graphStore.clearDefinitions()
}

// Seed as soon as definitions are present: they arrive after the load above.
watch(definitionsList, seedInitialGraphs, { immediate: true })

watch(() => route.query, load, { immediate: true })

onMounted(() => {
  // for displaying only selected graph
  if (props.singleGraphDefinition) {
    definitionsToDisplay.value = [props.singleGraphDefinition]
  }
  // multi-graph seeding is handled reactively by the definitionsList watch above
})
</script>

<style scoped lang="scss">
.graphs-message {
  margin-bottom: 0.75rem;
}

.controls {
  display: flex;
  justify-content: space-between;

  align-items: center;
  margin-bottom: 0.75rem;

  .controls-right {
    display: flex;
    align-items: center;
    gap: 0.75rem;
  }

  .search-input {
    width: 230px;
  }
}
</style>
