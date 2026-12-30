<template>
  <div class="flow-series-chart">
    <div class="chart-area">
      <div
        v-if="loading"
        class="chart-status"
        data-test="flow-chart-loading"
      >
        <OnmsSpinner />
      </div>
      <p
        v-else-if="error"
        class="chart-status chart-error"
        role="alert"
        data-test="flow-chart-error"
      >{{ error }}</p>
      <p
        v-else-if="!hasData"
        class="chart-status"
        data-test="flow-chart-empty"
      >No flows were found for this selection in the time range.</p>

      <!-- The canvas stays mounted in all states, so Chart.js keeps its context. -->
      <div
        class="canvas-wrapper"
        :class="{ 'is-hidden': !showCanvas, 'is-loading': loading }"
      >
        <canvas
          :id="canvasId"
          :aria-label="ariaLabel"
          role="img"
          data-test="flow-chart-canvas"
        ></canvas>
      </div>
    </div>
    <div
      v-show="showCanvas"
      :id="`${canvasId}-lc`"
      class="chart-legend"
    ></div>
  </div>
</template>

<script setup lang="ts">
import { Chart, ChartDataset, ChartOptions, registerables } from 'chart.js'
import zoomPlugin from 'chartjs-plugin-zoom'
import { computed, onBeforeUnmount, onMounted, watch } from 'vue'
import { OnmsSpinner } from '@opennms/onms-ui'

import { color as chartColor } from 'chart.js/helpers'
import { chartInk } from '@/components/AdhocGraphs/utils/adhocColors'
import { flowSeriesColor } from './flowColors'
import HtmlLegendPlugin from '@/components/Resources/plugins/HtmlLegendPlugin'
import { formatInDisplayZone } from '@/lib/displayTimeZone'
import { formatSi } from '@/lib/flowGraphs'
import { useAppStore } from '@/stores/appStore'
import { FlowRateData } from '@/types/flow'

Chart.register(...registerables)
Chart.register(zoomPlugin)

/**
 * Throughput by entry over time, in bits per second: a stacked area chart with ingress above
 * zero and egress below it. The two directions of one entry have the same color.
 */
const props = withDefaults(defineProps<{
  data: FlowRateData | null
  loading: boolean
  error: string
  ariaLabel?: string
  canvasId?: string
}>(), {
  ariaLabel: 'Flow throughput',
  canvasId: 'flow-series-chart'
})

const appStore = useAppStore()
let chart: Chart | null = null

const hasData = computed(() => {
  return !!props.data && props.data.series.length > 0 && props.data.timestamps.length > 0
})
// The chart stays while its data is loaded again (a Refresh, or a new step after a resize), under
// the spinner, so the hidden series and the zoom are not lost.
const showCanvas = computed(() => {
  return !props.error && hasData.value
})

const DAY_MS = 24 * 60 * 60 * 1000

// The color of "Other" when the muted ink of the theme is not a color that Chart.js can read.
const OTHER_FALLBACK_COLOR = '#7a7a7a'

const MINUTE_MS = 60 * 1000

// The labels are in the display time zone of the instance, as the dates on other pages are.
// With seconds when the buckets are smaller than a minute, so two buckets do not have one label.
const labels = computed<string[]>(() => {
  const timestamps = props.data?.timestamps ?? []
  const span = timestamps.length ? timestamps[timestamps.length - 1] - timestamps[0] : 0
  const step = timestamps.length > 1 ? timestamps[1] - timestamps[0] : MINUTE_MS
  const time = step < MINUTE_MS ? 'HH:mm:ss' : 'HH:mm'
  const pattern = span > DAY_MS ? `MMM d ${time}` : time
  return timestamps.map(t => formatInDisplayZone(t, pattern))
})

const buildDatasets = (): ChartDataset<'line'>[] => {
  const series = props.data?.series ?? []
  const ink = chartInk()

  // All ingress series, then all egress series: each direction is one stack.
  const ordered = [...series.filter(s => s.ingress), ...series.filter(s => !s.ingress)]
  // The muted ink is a theme token and can be in any CSS color format. A value that Chart.js
  // cannot read gets a fixed grey, because an invalid color is painted black on a canvas.
  const otherColor = chartColor(ink.muted).valid ? ink.muted : OTHER_FALLBACK_COLOR

  return ordered.map((s, index) => {
    // The first series of a direction fills to the zero line, and each of the others fills to
    // the series before it, which is in the same stack. Not `fill: 'stack'`: Chart.js 3 builds
    // that boundary from every line below, whatever its stack, and ends it at the bottom of the
    // chart, so the ingress bands would be painted across the egress half. When a series is
    // hidden from the legend, the filler plugin goes on to the next visible target.
    const firstOfStack = index === 0 || ordered[index - 1].ingress !== s.ingress

    // "Other" is not an entry, so it does not take a palette color.
    const color = s.entry < 0 ? otherColor : flowSeriesColor(s.entry, appStore.theme)

    return {
      label: `${s.label} (${s.ingress ? 'In' : 'Out'})`,
      data: s.values as number[],
      stack: s.ingress ? 'in' : 'out',
      borderColor: color,
      backgroundColor: chartColor(color).alpha(0.4).rgbString(),
      borderWidth: 1,
      fill: firstOfStack ? 'origin' : '-1',
      // A value is the rate of the whole bucket that starts at its timestamp.
      stepped: 'before' as const,
      tension: 0,
      spanGaps: false,
      pointRadius: 0,
      pointHoverRadius: 4,
      hitRadius: 8
    }
  })
}

const rate = (value: number) => formatSi(Math.abs(value), 'b/s')

const buildOptions = (): ChartOptions<'line'> => {
  const ink = chartInk()

  return {
    responsive: true,
    maintainAspectRatio: false,
    animation: false,
    interaction: {
      mode: 'index',
      intersect: false
    },
    plugins: {
      htmlLegend: { containerID: `${props.canvasId}-lc` },
      legend: { display: false },
      tooltip: {
        // An entry with no traffic in the bucket adds a line and no information.
        filter: item => Number.isFinite(item.parsed.y) && item.parsed.y !== 0,
        callbacks: {
          label: context => `${context.dataset.label}: ${rate(context.parsed.y)}`
        }
      },
      zoom: {
        zoom: {
          wheel: { enabled: true },
          pinch: { enabled: true },
          mode: 'x'
        },
        pan: { enabled: true, mode: 'x' }
      }
    },
    scales: {
      x: {
        ticks: { maxTicksLimit: 12, color: ink.muted },
        grid: { color: ink.grid }
      },
      y: {
        stacked: true,
        // The height of a band is its rate only when the axis starts at zero.
        beginAtZero: true,
        title: {
          display: true,
          text: 'Out (-) / In (+)',
          color: ink.muted
        },
        ticks: {
          maxTicksLimit: 8,
          color: ink.muted,
          callback: value => rate(Number(value))
        },
        grid: { color: ink.grid }
      }
    }
  } as ChartOptions<'line'>
}

const destroyChart = () => {
  chart?.destroy()
  chart = null
}

let shownRangeStart: number | undefined

const render = () => {
  const canvas = document.getElementById(props.canvasId) as HTMLCanvasElement | null

  if (!canvas || !showCanvas.value) {
    return
  }

  const data = { labels: labels.value, datasets: buildDatasets() }

  const rangeStart = props.data?.timestamps[0]

  if (chart) {
    // Chart.js forgets which datasets are hidden when the datasets are replaced, so the series
    // that the user hid in the legend are hidden again by label.
    const hidden = new Set(chart.data.datasets.filter((_, index) => !chart?.isDatasetVisible(index)).map(dataset => dataset.label))

    chart.data = data
    chart.options = buildOptions()
    data.datasets.forEach((dataset, index) => chart?.setDatasetVisibility(index, !hidden.has(dataset.label)))

    // A zoom window from another time range would hide the new data. The same range with another
    // step (after a resize) keeps its zoom.
    if (rangeStart !== shownRangeStart) {
      chart.resetZoom('none')
    }

    shownRangeStart = rangeStart
    chart.update()
    return
  }

  shownRangeStart = rangeStart

  // Chart.js refuses a canvas that another chart still owns.
  Chart.getChart(canvas)?.destroy()
  chart = new Chart(canvas, {
    type: 'line',
    data,
    options: buildOptions(),
    plugins: [HtmlLegendPlugin]
  })
}

watch(
  () => [props.data, appStore.theme, showCanvas.value],
  () => {
    if (showCanvas.value) {
      render()
    } else {
      destroyChart()
    }
  },
  { flush: 'post' }
)

onMounted(render)
onBeforeUnmount(destroyChart)
</script>

<style scoped lang="scss">
.flow-series-chart {
  .chart-area {
    position: relative;
    height: 380px;
  }

  .canvas-wrapper {
    height: 100%;

    &.is-loading {
      opacity: 0.35;
    }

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

  .chart-legend {
    margin-top: 0.75rem;
    line-height: 1.8;
  }
}
</style>
