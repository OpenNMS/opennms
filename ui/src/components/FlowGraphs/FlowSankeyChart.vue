<template>
  <div class="flow-sankey-chart">
    <div
      class="chart-area"
      :style="{ height: `${height}px` }"
    >
      <div
        v-if="loading"
        class="chart-status"
        data-test="flow-sankey-loading"
      >
        <OnmsSpinner />
      </div>
      <p
        v-else-if="error"
        class="chart-status chart-error"
        role="alert"
        data-test="flow-sankey-error"
      >{{ error }}</p>
      <p
        v-else-if="!hasData"
        class="chart-status"
        data-test="flow-sankey-empty"
      >No conversations were found for this selection in the time range.</p>

      <!-- The canvas stays mounted in all states, so Chart.js keeps its context. -->
      <div
        class="canvas-wrapper"
        :class="{ 'is-hidden': !showCanvas }"
      >
        <canvas
          :id="canvasId"
          aria-label="Data usage of the top conversations: host, application, host"
          role="img"
          data-test="flow-sankey-canvas"
        ></canvas>
      </div>
    </div>
    <!-- The id is that of a chart legend, so the PDF export of a graph collection prints the note below the diagram. -->
    <p
      v-if="showCanvas"
      :id="`${canvasId}-lc`"
      class="chart-note"
      data-test="flow-sankey-note"
    >
      The width of a link is the data usage in both directions.
      The host of a conversation with the larger data usage is on the {{ swapped ? 'right' : 'left' }}.
      <template v-if="data && data.otherBytes > 0">
        <br>
        <span data-test="flow-sankey-other">
          Not shown: {{ formatSi(data.otherBytes, 'B') }} in other conversations
          ({{ otherPercent }} of the data usage of this selection).
        </span>
      </template>
    </p>
  </div>
</template>

<script setup lang="ts">
import { Chart, ChartConfiguration, registerables } from 'chart.js'
import { Flow, NodeElement, SankeyController } from 'chartjs-chart-sankey'
import { computed, onBeforeUnmount, onMounted, watch } from 'vue'
import { OnmsSpinner } from '@opennms/onms-ui'

import { chartInk } from '@/components/AdhocGraphs/utils/adhocColors'
import { flowSeriesColor } from './flowColors'
import { formatSi } from '@/lib/flowGraphs'
import { useAppStore } from '@/stores/appStore'
import { FlowSankeyData, FlowSankeyLink } from '@/types/flow'

Chart.register(...registerables)
Chart.register(SankeyController, Flow, NodeElement)

/**
 * The top conversations as a Sankey diagram: host, application, host. The width of a link is
 * the data usage of the conversations it stands for. A link has the color of its application.
 */
const props = withDefaults(defineProps<{
  data: FlowSankeyData | null
  loading: boolean
  error: string
  /** The busier host of each conversation is on the right. Only the note uses this. */
  swapped?: boolean
  canvasId?: string
  /** A limit for the height in px. Without it, the height grows with the number of hosts. */
  maxHeight?: number
}>(), {
  swapped: false,
  canvasId: 'flow-sankey-chart',
  maxHeight: undefined
})

const appStore = useAppStore()
let chart: Chart | null = null

const hasData = computed(() => {
  return !!props.data && props.data.links.length > 0
})
const showCanvas = computed(() => {
  return !props.loading && !props.error && hasData.value
})

const APPLICATION_COLUMN = 1

// Room for each node of the column that has the most nodes, so their labels do not touch.
const MIN_HEIGHT = 380
const NODE_HEIGHT = 26

const height = computed(() => {
  const counts = [0, 0, 0]

  for (const column of Object.values(props.data?.columns ?? {})) {
    counts[column]++
  }

  const wanted = Math.max(MIN_HEIGHT, Math.max(...counts) * NODE_HEIGHT)

  return props.maxHeight ? Math.min(wanted, Math.max(MIN_HEIGHT, props.maxHeight)) : wanted
})

const otherPercent = computed(() => {
  const other = props.data?.otherBytes ?? 0
  const total = other + (props.data?.shownBytes ?? 0)
  const percent = total > 0 ? (other / total) * 100 : 0

  return percent > 99.9 && percent < 100 ? '> 99.9%' : `${Number(percent.toFixed(1))}%`
})

const buildConfig = (): ChartConfiguration<'sankey'> => {
  const data = props.data as FlowSankeyData
  const ink = chartInk()

  // One color for each application, in the order of first appearance.
  const applications = Object.keys(data.columns).filter(key => data.columns[key] === APPLICATION_COLUMN)
  const colors = new Map(applications.map((key, index) => [key, flowSeriesColor(index, appStore.theme)]))

  // Each link has an application at one end.
  const linkColor = (link?: FlowSankeyLink) => colors.get(link?.from ?? '') ?? colors.get(link?.to ?? '') ?? ink.muted

  return {
    type: 'sankey',
    data: {
      datasets: [{
        data: data.links,
        labels: data.labels,
        column: data.columns,
        colorFrom: context => linkColor(context.raw as FlowSankeyLink),
        colorTo: context => linkColor(context.raw as FlowSankeyLink),
        colorMode: 'gradient',
        color: ink.text,
        borderWidth: 0,
        nodeWidth: 12,
        nodePadding: 12,
        size: 'max'
      }]
    },
    options: {
      responsive: true,
      maintainAspectRatio: false,
      animation: false,
      plugins: {
        legend: { display: false },
        tooltip: {
          callbacks: {
            title: () => '',
            label: (context) => {
              const link = context.raw as FlowSankeyLink
              return `${data.labels[link.from]} - ${data.labels[link.to]}: ${formatSi(link.flow, 'B')}`
            }
          }
        }
      }
    }
  }
}

const destroyChart = () => {
  chart?.destroy()
  chart = null
}

// The chart is made again for new data: the nodes and their layout are all different, and the
// controller keeps state of the old ones.
const render = () => {
  destroyChart()

  const canvas = document.getElementById(props.canvasId) as HTMLCanvasElement | null

  if (!canvas || !showCanvas.value) {
    return
  }

  // Chart.js refuses a canvas that another chart still owns.
  Chart.getChart(canvas)?.destroy()
  chart = new Chart(canvas, buildConfig())
}

watch(() => [props.data, appStore.theme, showCanvas.value], render, { flush: 'post' })

onMounted(render)
onBeforeUnmount(destroyChart)
</script>

<style scoped lang="scss">
.flow-sankey-chart {
  .chart-area {
    position: relative;
  }

  .canvas-wrapper {
    height: 100%;

    &.is-hidden {
      visibility: hidden;
    }
  }

  .chart-status {
    position: absolute;
    inset: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    margin: 0;
    color: var(--p-text-muted-color);
  }

  .chart-error {
    color: var(--onms-error);
  }

  .chart-note {
    margin: 0.75rem 0 0;
    color: var(--p-text-muted-color);
  }
}
</style>
