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
            Could not load: {{ missing.join(', ') }}.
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
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useDebounceFn, useScroll } from '@vueuse/core'
import { useRoute, useRouter } from 'vue-router'

import GraphContainer from './GraphContainer.vue'
import TimeControls from '@/components/Common/TimeControls.vue'
import { exportGraphsToPdf } from './utils/graphExport'
import useSnackbar from '@/composables/useSnackbar'
import { sub, getUnixTime } from 'date-fns'
import { StartEndTime } from '@/types'
import useSpinner from '@/composables/useSpinner'
import { pickerLocation, readGraphsRequest } from '@/lib/resourceGraphLinks'
import { nodeCriteriaOf } from '@/lib/resourceIds'
import { UpdateModelFunction } from '@/types'
import BreadCrumbs from '@/components/Layout/BreadCrumbs.vue'
import { GraphDefinition, LoadedGraphs, useGraphStore } from '@/stores/graphStore'
import { createResultWithPayload } from '@/types/validation'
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
// The spinner is one flag for the whole app, so this view remembers whether it turned it on: on
// leaving, it turns off only its own (see onBeforeUnmount below).
let spinning = false
const spin = () => {
  spinning = true
  startSpinner()
}
const unspin = () => {
  spinning = false
  stopSpinner()
}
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

// What the URL asks for; the resources with their graphs, as the latest load gave them; and the
// requested ids that could not be loaded.
const request = computed(() => readGraphsRequest(route.query))
const loadedDefinitions = ref<GraphDefinition[]>([])
const missing = ref<string[]>([])
type LoadOutcome = 'loading' | 'loaded' | 'noneFound' | 'noneMatched'
const outcome = ref<LoadOutcome>('loading')
const failure = ref('')

const emptyMessage = computed<string>(() => {
  if (outcome.value === 'noneFound') {
    return failure.value
  }
  if (outcome.value === 'noneMatched') {
    if (request.value?.reports) {
      return 'None of the requested graphs apply to these resources.'
    }
    return request.value?.kind === 'node' ? 'This node has no resources to graph.' : 'The requested resources have no graphs.'
  }
  return ''
})

// Back to the picker at the node: the one asked for, or the one every requested resource is on.
const pickerTarget = computed<string>(() => {
  const asked = request.value
  const nodes = new Set(asked?.kind === 'node' ? [asked.node] : (asked?.resourceIds ?? []).map(nodeCriteriaOf))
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
  loadedDefinitions

// The single graph loads nothing here, so it starts its page view afresh before its graph mounts and
// asks for its definition, as a load does for the other graph views.
if (props.singleGraphDefinition) {
  graphStore.forgetDefinitions()
}

const definitionsList = computed<string[]>(() => [...new Set(loadedDefinitions.value.flatMap(item => item.definitions))])

// Filled reactively (see seedInitialGraphs) rather than snapshotted at setup:
// the definitions may still be loading when this view mounts.
let definitionsListCopy: string[] = []
let seeded = false

/** The loaded graphs that match the search, in order. */
const searchedDefinitions = () => {
  const term = searchVal.value.toLowerCase()
  return definitionsList.value.filter(definition => definition.toLowerCase().includes(term))
}

// Show the first page of graphs matching the search, and keep the rest for scrolling.
const showFirstGraphs = () => {
  definitionsListCopy = searchedDefinitions()
  definitionsToDisplay.value = definitionsListCopy.splice(0, initNumOfGraphs)
}

// Seed the initial page of graphs once the definitions are available, once per load. A search
// typed while the load ran applies to it.
const seedInitialGraphs = () => {
  if (seeded || props.singleGraphDefinition || !definitionsList.value.length) {
    return
  }
  seeded = true
  showFirstGraphs()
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

// The query is the only input: load what it names on entry and whenever it changes while this
// view is shown (back/forward). Each load is numbered so an older one finishing late is ignored.
const ownPath = route.path
let latestLoad = 0

// A single shared debounced function: creating it per keystroke (inside the
// handler) would give every keystroke its own independent 1s timer, so the
// search would run once per keystroke instead of once per pause. A search typed
// before the latest load began belongs to the graphs that load replaced. While
// the load runs, it is left to the load: the seed applies the search, and the
// load turns the spinner off.
const debouncedSearch = useDebounceFn((forLoad: number) => {
  if (forLoad !== latestLoad || outcome.value === 'loading') {
    return
  }
  showFirstGraphs()
  unspin()
}, 1000)

const searchHandler: UpdateModelFunction = (searchInputVal: string) => {
  spin()
  searchVal.value = searchInputVal
  debouncedSearch(latestLoad)
}

watch(arrivedState, () => {
  // add a new graph when the scroll bar hits the bottom
  if (arrivedState.bottom && !props.singleGraphDefinition) {
    addGraphDefinition()
  }
})

const load = async () => {
  // The single-graph route renders from its props; and while leaving for another page, the
  // query is that page's.
  if (props.singleGraphDefinition || route.path !== ownPath) {
    return
  }
  const asked = request.value
  if (!asked) {
    router.replace(pickerLocation())
    return
  }

  const thisLoad = ++latestLoad
  loadedDefinitions.value = []
  missing.value = []
  outcome.value = 'loading'
  seeded = false
  definitionsListCopy = []
  definitionsToDisplay.value = []
  searchVal.value = ''

  // Only the latest load turns the spinner off: an older one finishing first would hide it early.
  spin()
  let result
  try {
    result = asked.kind === 'node'
      ? await graphStore.loadGraphsForNode(asked.node, asked.reports)
      : await graphStore.loadGraphsForResourceIds(asked.resourceIds, asked.reports)
  } catch (error) {
    // The services turn HTTP errors into failures; this is an answer of an unexpected shape. Say
    // so, rather than leaving the view loading with no message.
    console.error('Loading the resource graphs failed', error)
    result = createResultWithPayload<LoadedGraphs>(false, 'The graphs could not be loaded.', { definitions: [], missing: [] })
  } finally {
    if (thisLoad === latestLoad) {
      unspin()
    }
  }
  if (thisLoad !== latestLoad) {
    return
  }
  loadedDefinitions.value = result.payload?.definitions ?? []
  missing.value = result.payload?.missing ?? []
  failure.value = result.message
  if (!result.success) {
    outcome.value = 'noneFound'
  } else {
    outcome.value = loadedDefinitions.value.length === 0 ? 'noneMatched' : 'loaded'
  }
}

// The next view counts its own loads: a load or search still pending when this one closes must not
// touch the spinner or the store after it. Leaving mid-load turns off the spinner this view started.
onBeforeUnmount(() => {
  latestLoad++
  if (spinning) {
    unspin()
  }
})

// Seed as soon as definitions are present: they arrive after the load above.
watch(definitionsList, seedInitialGraphs, { immediate: true })

// Only a change to what is asked for reloads: another query parameter, such as a time range
// added later, leaves the graphs as they are.
watch(() => JSON.stringify(request.value), load, { immediate: true })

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
