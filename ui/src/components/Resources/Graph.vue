<template>
  <div class="onms-row">
    <div class="onms-col-12 container" :data-pdf-title="convertedGraphDataRef.title">
      <div class="graph-header">
        <div class="graph-title" data-test="graph-title">{{ convertedGraphDataRef.title }}</div>
        <div v-if="showActions" class="graph-actions">
          <OnmsIconButton
            v-if="graphData"
            variant="outlined"
            :icon="DownloadFile"
            iconSize="1rem"
            tooltip="Download this graph's data as CSV"
            tooltipPosition="top"
            data-test="csv-download-btn"
            @click="downloadCsv"
          />
          <router-link
            v-if="canLink"
            :to="forecastLocation(linkLabel, definition, resourceId)"
            target="_blank"
          >
            <OnmsButton
              v-onms-tooltip.top="'Open a forecast of this graph in a new tab'"
              variant="outlined"
              label="Forecasting"
              data-test="forecasting-btn"
            />
          </router-link>
          <router-link
            v-if="canLink"
            :to="singleGraphLocation(linkLabel, definition, resourceId)"
            target="_blank"
          >
            <OnmsButton
              v-onms-tooltip.top="'Open this graph on its own page in a new tab'"
              variant="outlined"
              label="Open"
              data-test="open-graph-btn"
            />
          </router-link>
          <OnmsButton
            v-if="canAddToCollection && canEditCollections"
            variant="outlined"
            label="Add to collection"
            data-test="add-to-collection-btn"
            @click="addToCollectionOpen = true"
          />
        </div>
      </div>
      <AddToGraphCollectionDialog
        v-if="addToCollectionOpen"
        :visible="addToCollectionOpen"
        :graph="{ kind: 'prefab', title: convertedGraphDataRef.title || definition, resourceId, graphtype: definition, timespan: '1_day' }"
        :details="[{ label: 'Resource', value: label }, { label: 'Graph', value: definition }]"
        @update:visible="(value: boolean) => addToCollectionOpen = value"
      />
      <OnmsTabs value="0" class="graph-data-tabs">
        <OnmsTabList>
          <OnmsTab value="0">Graph</OnmsTab>
          <OnmsTab value="1">Data</OnmsTab>
        </OnmsTabList>
        <OnmsTabPanels>
          <OnmsTabPanel value="0">
            <div class="canvas-wrapper">
              <canvas :id="chartId"></canvas>
              <div ref="legendRef" class="lc" :id="`${chartId}-lc`"></div>
            </div>
          </OnmsTabPanel>
          <OnmsTabPanel value="1">
            <div class="canvas-wrapper" v-if="graphData">
              <GraphDataTable
                :id="chartId"
                :convertedGraphData="convertedGraphDataRef"
                :graphData="graphData"
              />
            </div>
          </OnmsTabPanel>
        </OnmsTabPanels>
      </OnmsTabs>
    </div>
  </div>
</template>

<script setup lang="ts">
import RrdGraphConverter from './utils/RrdGraphConverter.class'
import { formatTimestamps, getFormattedLegendStatements } from './utils/legendFormatter'
import { downloadGraphCsv } from './utils/graphExport'
import GraphDataTable from './GraphDataTable.vue'
import { ConvertedGraphData, GraphMetricsPayload, GraphMetricsResponse, Metric, PreFabGraph, StartEndTime } from '@/types'
import { useGraphStore } from '@/stores/graphStore'
import { useElementSize } from '@vueuse/core'
import { ChartOptions, TitleOptions, ChartData } from 'chart.js'
import { Chart, registerables } from 'chart.js'
import zoomPlugin from 'chartjs-plugin-zoom'
import HtmlLegendPlugin from './plugins/HtmlLegendPlugin'
import { format } from 'd3'
import { OnmsButton, OnmsIconButton, OnmsTab, OnmsTabList, OnmsTabPanel, OnmsTabPanels, OnmsTabs } from '@opennms/onms-ui'
import DownloadFile from '@opennms/onms-ui/icons/action/DownloadFile.vue'
import { PropType, computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import AddToGraphCollectionDialog from '@/components/GraphCollections/AddToGraphCollectionDialog.vue'
import useRole from '@/composables/useRole'
import { forecastLocation, singleGraphLocation } from '@/lib/resourceGraphLinks'

Chart.register(...registerables)
Chart.register(zoomPlugin)

const emit = defineEmits(['addGraphDefinition'])

const props = defineProps({
  definition: {
    required: true,
    type: String
  },
  resourceId: {
    required: true,
    type: String
  },
  time: {
    required: true,
    type: Object as PropType<StartEndTime>
  },
  label: {
    required: true,
    type: String
  },
  isSingleGraph: {
    required: true,
    type: Boolean
  },
  // The canvas and legend element ids default to resource id and definition, which is unique on the
  // resource graphs page; a label is not, as a link may name resources on several nodes. A page that
  // draws the same graph for the same resource more than once (a graph collection with two timespans
  // of one graph) passes its own id.
  canvasId: {
    type: String
  },
  // Offer "Add to collection" (the resource graphs pages do; a collection's own view does not).
  canAddToCollection: {
    type: Boolean,
    default: false
  },
  // A graph collection's cell puts the CSV download in its own header instead.
  showActions: {
    type: Boolean,
    default: true
  }
})

// The single-graph and forecast routes take the label, graph and resource id as path segments, and
// an empty segment matches no route: a resource with no label is named by its id, and a graph with
// no name or resource gets no link.
const canLink = computed<boolean>(() => !props.isSingleGraph && !!props.definition && !!props.resourceId)
const linkLabel = computed<string>(() => props.label || props.resourceId)

const chartId = computed(() => props.canvasId || `${props.resourceId}-${props.definition}`)

const { readOnlyRole, rolesAreLoaded } = useRole()
const canEditCollections = computed(() => rolesAreLoaded.value && !readOnlyRole.value)
// the dialog is only created while open, since a page draws many graphs
const addToCollectionOpen = ref(false)

const graphStore = useGraphStore()
const graphData = ref<GraphMetricsResponse | null>(null)
const convertedGraphDataRef = ref<ConvertedGraphData>({
  title: '',
  verticalLabel: '',
  series: [],
  values: [],
  metrics: [],
  printStatements: [],
  properties: {}
})
let chart: any = null
const legendRef = ref()
const { height } = useElementSize(legendRef)
const yAxisFormatter = format('.3s')

const legendHeight = computed(() => height.value + 'px')

const options = computed<ChartOptions>(() => ({
  responsive: true,
  maintainAspectRatio: false,
  plugins: {
    htmlLegend: {
      // ID of the container to put the legend in
      containerID: `${chartId.value}-lc`
    },
    legend: {
      display: false
    },
    // the title is in the header row beside the buttons
    title: {
      display: false
    } as TitleOptions,
    zoom: {
      zoom: {
        wheel: {
          enabled: true
        },
        mode: 'x'
      },
      pan: {
        enabled: true,
        mode: 'x'
      }
    }
  },
  scales: {
    y: {
      title: {
        display: true,
        text: convertedGraphDataRef.value.verticalLabel
      } as TitleOptions,
      ticks: {
        callback: value => yAxisFormatter(value as number),
        maxTicksLimit: 8
      },
      stacked: false
    },
    x: {
      ticks: {
        maxTicksLimit: 12
      }
    }
  }
}))

const getDatasetsForColumn = (index: number, columnValues: number[], datasetLabels: { name: string, statement: string }[]) => {
  const label = graphData.value?.labels[index] || ''
  const datasetLabelObj = datasetLabels.filter(datasetLabel => datasetLabel.name === label)[0]
  const seriesObjs = []
  const datasets = []

  for (const item of convertedGraphDataRef.value.series) {
    if (item.metric === label) {
      seriesObjs.push(item)
    }
  }

  let areaOrStack = false
  let areaOrStackColor = ''
  for (const obj of seriesObjs) {
    if (obj.type === 'area' || obj.type === 'stack') {
      areaOrStack = true
      areaOrStackColor = obj.color

      if (obj.type === 'stack') {
        (options.value.scales as any).y.stacked = true
      }

      break
    }
  }

  for (const obj of seriesObjs) {
    if (obj.name !== undefined) {
      const index = convertedGraphDataRef.value.series.findIndex(series => series.name === obj.name)
      datasets.push({
        hidden: Boolean(obj.type === 'hidden'),
        fill: areaOrStack ? {
          target: 'origin',
          above: areaOrStackColor
        } : false,
        label: datasetLabelObj.statement,
        data: columnValues,
        borderColor: obj.color,
        backgroundColor: obj.color,
        radius: 0,
        hitRadius: 5,
        hoverRadius: 6,
        order: convertedGraphDataRef.value.series.length - index
      })
    }
  }

  return datasets
}

const dataSets = computed(() => {
  let sets: any = []

  for (const [index, column] of graphData.value?.columns.entries() || []) {
    const datasets = getDatasetsForColumn(index, column.values, graphData.value?.formattedLabels || [])
    sets = [...sets, ...datasets]
  }

  return sets
})

const chartData = computed<ChartData<any>>(() => {
  return {
    labels: graphData.value?.formattedTimestamps,
    datasets: dataSets.value
  }
})

const getGraphMetricsPayload = (source: Metric[]): GraphMetricsPayload => {
  const start = props.time.startTime as number * 1000
  const end = props.time.endTime as number * 1000
  const step = Math.floor((end - start) / 1000)
  const expression = []

  const metricsWithExpressions = source.filter(metric => Boolean(metric.expression))
  const metricsWithoutExpressions = source.filter(metric => Boolean(!metric.expression))

  for (const metric of metricsWithExpressions) {
    expression.push({
      value: metric.expression as string,
      label: metric.label as string,
      transient: metric.transient as boolean
    })
  }

  const payload: GraphMetricsPayload = {
    start,
    end,
    step,
    source: metricsWithoutExpressions
  }

  if (metricsWithExpressions.length) {
    payload.expression = expression
  }

  return payload
}

const render = async (update?: boolean) => {
  const definitionData: PreFabGraph | null = await graphStore.getDefinitionData(props.definition)

  try {
    const rrdGraphConverter = new RrdGraphConverter({
      graphDef: definitionData,
      resourceId: props.resourceId
    })

    const rrdGraphConverterModel = rrdGraphConverter.model
    convertedGraphDataRef.value = rrdGraphConverterModel

    const metrics: Metric[] = rrdGraphConverterModel.metrics.map((metric: Metric): Metric => ({
      aggregation: metric.aggregation,
      attribute: metric.attribute,
      label: metric.name,
      resourceId: metric.resourceId,
      transient: metric.transient,
      expression: metric.expression
    }))

    const payload = getGraphMetricsPayload(metrics)
    const graphMetrics = await graphStore.getGraphMetrics(payload)

    if (graphMetrics === null) {
      graphData.value = null
      return
    }

    let formattedGraphData = formatTimestamps(graphMetrics, props.time.format)
    formattedGraphData = getFormattedLegendStatements(graphMetrics, rrdGraphConverterModel)
    graphData.value = formattedGraphData

    if (update && chart) {
      chart.data = chartData.value
      chart.update()
    } else {
      const ctx: any = document.getElementById(chartId.value)
      // Chart.js throws "Canvas is already in use" if a chart still owns this
      // canvas — e.g. a stale instance left on a reused canvas after navigating
      // away and back. Destroy any prior chart on it before creating the new one.
      if (ctx) {
        Chart.getChart(ctx)?.destroy()
      }
      chart = new Chart(ctx, {
        type: 'line',
        data: chartData.value,
        options: options.value,
        plugins: [HtmlLegendPlugin]
      })
    }
  } catch (error) {
    console.log(error)
    console.log('Could not render graph for ', props.definition)
    emit('addGraphDefinition') // adds another to infinite scroll
  }
}

const downloadCsv = () => {
  if (!graphData.value) {
    return
  }
  downloadGraphCsv(graphData.value, convertedGraphDataRef.value, convertedGraphDataRef.value.title || props.definition)
}

const hasData = computed(() => !!graphData.value)
defineExpose({ downloadCsv, hasData })

// A getter: a plain object (the graph collection cell builds one per render) is not a watch
// source. Deep, so the resource graphs page's in-place changes to its reactive object still count.
watch(() => props.time, () => render(true), { deep: true })

onMounted(() => render())

// Release the canvas when the graph is torn down (navigation away, infinite-
// scroll replacement) so Chart.js doesn't report it "already in use" on the
// next render.
onBeforeUnmount(() => {
  if (chart && typeof chart.destroy === 'function') {
    chart.destroy()
    chart = null
  }
})
</script>

<style scoped lang="scss">
@import '@/styles/onms-typography';
.container {
  position: relative;
}
.canvas-wrapper {
  display: block;
  height: 370px;
}
.graph-data-tabs {
  margin-bottom: v-bind(legendHeight);
}
.graph-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
  min-height: 2.25rem;
  margin: 0.75rem 0 0.25rem 0;
  // lines the title up with the Graph/Data tabs below
  padding: 0 1rem 0 37px;
}
.graph-title {
  font-weight: 600;
  overflow-wrap: anywhere;
}
.graph-actions {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  flex-shrink: 0;
}
.lc {
  @include onms-body-small;
}
.graph-data-tabs {
  :deep(.p-tablist-tab-list) {
    margin-left: 37px;
  }
}
</style>
