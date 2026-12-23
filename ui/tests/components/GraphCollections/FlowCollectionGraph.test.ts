///
/// Licensed to The OpenNMS Group, Inc (TOG) under one or more
/// contributor license agreements.  See the LICENSE.md file
/// distributed with this work for additional information
/// regarding copyright ownership.
///
/// TOG licenses this file to You under the GNU Affero General
/// Public License Version 3 (the "License") or (at your option)
/// any later version.  You may not use this file except in
/// compliance with the License.  You may obtain a copy of the
/// License at:
///
///      https://www.gnu.org/licenses/agpl-3.0.txt
///
/// Unless required by applicable law or agreed to in writing,
/// software distributed under the License is distributed on an
/// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
/// either express or implied.  See the License for the specific
/// language governing permissions and limitations under the
/// License.
///

import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import FlowCollectionGraph from '@/components/GraphCollections/FlowCollectionGraph.vue'
import { DEFAULT_CHART_WIDTH } from '@/lib/flowGraphs'
import { createResultWithPayload } from '@/types/validation'

const { getFlowSeries, getFlowSummary } = vi.hoisted(() => ({
  getFlowSeries: vi.fn(),
  getFlowSummary: vi.fn()
}))

vi.mock(import('@/services/flowService'), async importOriginal => ({
  ...await importOriginal(),
  getFlowSeries: (...a: unknown[]) => getFlowSeries(...a),
  getFlowSummary: (...a: unknown[]) => getFlowSummary(...a)
}))

const ok = <T>(payload: T) => createResultWithPayload<T>(true, '', payload)

const HOUR = 3600 * 1000
const END = Date.UTC(2026, 11, 22, 12, 0, 0)

const series = {
  start: END - HOUR,
  end: END,
  columns: [{ label: 'https', ingress: true }],
  timestamps: [END - HOUR],
  values: [[1000]]
}

const summary = {
  start: END - HOUR,
  end: END,
  headers: ['Location', 'Protocol', 'Source', 'Dest.', 'Application', 'Bytes In', 'Bytes Out', 'ECN'],
  rows: [['Default', 6, '10.0.0.1', '10.0.0.2', 'https', 1000, 500, 0]]
}

// The real charts draw on a canvas; what matters here is what they are given.
const SeriesStub = {
  name: 'FlowSeriesChart',
  props: ['canvasId', 'data', 'loading', 'error', 'ariaLabel'],
  template: '<div data-test="series-stub" :data-canvas="canvasId" :data-error="error" :data-series="data ? data.series.length : -1" />'
}
const SankeyStub = {
  name: 'FlowSankeyChart',
  props: ['canvasId', 'data', 'loading', 'error', 'swapped', 'maxHeight'],
  template: '<div data-test="sankey-stub" :data-canvas="canvasId" :data-swapped="swapped" :data-links="data ? data.links.length : -1" />'
}

const mountCell = (flowState: string, over: Record<string, unknown> = {}) => mount(FlowCollectionGraph, {
  props: { flowState, nodeId: 12, start: END - HOUR, end: END, canvasId: 'gc-3-0', ...over },
  global: { stubs: { FlowSeriesChart: SeriesStub, FlowSankeyChart: SankeyStub }}
})

describe('FlowCollectionGraph.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    getFlowSeries.mockResolvedValue(ok(series))
    getFlowSummary.mockResolvedValue(ok(summary))
  })

  it('makes one series request for the stored selection, for the node id and the window it is given', async () => {
    const wrapper = mountCell('node=Routers%3Acore1&view=hosts&ifIndex=4&n=20&dscp=0%2C46&other=1')
    await flushPromises()

    expect(getFlowSummary).not.toHaveBeenCalled()
    expect(getFlowSeries).toHaveBeenCalledTimes(1)
    const [dimension, query, step] = getFlowSeries.mock.calls[0]
    expect(dimension).toBe('hosts')
    expect(query).toEqual({ exporterNode: 12, ifIndex: 4, start: END - HOUR, end: END, dscp: [0, 46], topN: 20, includeOther: true })
    // happy-dom gives no layout, so the step is that of the default width
    expect(step).toBe(HOUR / DEFAULT_CHART_WIDTH)

    const stub = wrapper.find('[data-test="series-stub"]')
    expect(stub.attributes('data-canvas')).toBe('gc-3-0')
    expect(stub.attributes('data-series')).toBe('1')
  })

  it('leaves out the interface filter for all interfaces', async () => {
    mountCell('node=12')
    await flushPromises()

    expect(getFlowSeries.mock.calls[0][0]).toBe('applications')
    expect(getFlowSeries.mock.calls[0][1].ifIndex).toBeUndefined()
  })

  it('draws the paths view from one summary request, with the "Other" row', async () => {
    const wrapper = mountCell('node=12&view=paths&swap=1')
    await flushPromises()

    expect(getFlowSeries).not.toHaveBeenCalled()
    expect(getFlowSummary).toHaveBeenCalledTimes(1)
    expect(getFlowSummary.mock.calls[0][0]).toBe('conversations')
    expect(getFlowSummary.mock.calls[0][1]).toMatchObject({ exporterNode: 12, includeOther: true, topN: 10 })

    const stub = wrapper.find('[data-test="sankey-stub"]')
    expect(stub.attributes('data-swapped')).toBe('true')
    expect(Number(stub.attributes('data-links'))).toBeGreaterThan(0)
    expect(wrapper.findComponent(SankeyStub).props('maxHeight')).toBeGreaterThan(0)
  })

  it('does not use an answer that comes after the cell is unmounted', async () => {
    let answerSeries: (value: unknown) => void = () => {}
    let answerSummary: (value: unknown) => void = () => {}
    getFlowSeries.mockReturnValue(new Promise((resolve) => {
      answerSeries = resolve
    }))
    getFlowSummary.mockReturnValue(new Promise((resolve) => {
      answerSummary = resolve
    }))

    const seriesCell = mountCell('node=12')
    const pathsCell = mountCell('node=12&view=paths')
    await flushPromises()
    expect(getFlowSeries).toHaveBeenCalledTimes(1)
    expect(getFlowSummary).toHaveBeenCalledTimes(1)

    // The state of a component stays readable after the unmount.
    const seriesState = seriesCell.vm as unknown as { rateData: unknown, seriesLoading: boolean }
    const pathsState = pathsCell.vm as unknown as { summaryPayload: unknown, summaryLoading: boolean }
    seriesCell.unmount()
    pathsCell.unmount()
    answerSeries(ok(series))
    answerSummary(ok(summary))
    await flushPromises()

    expect(seriesState.rateData).toBeNull()
    expect(seriesState.seriesLoading).toBe(true)
    expect(pathsState.summaryPayload).toBeNull()
    expect(pathsState.summaryLoading).toBe(true)
  })

  it('shows the message of a failed request', async () => {
    getFlowSeries.mockResolvedValue(createResultWithPayload(false, 'Could not load the flow series.'))
    const wrapper = mountCell('node=12')
    await flushPromises()

    expect(wrapper.find('[data-test="series-stub"]').attributes('data-error')).toBe('Could not load the flow series.')
  })

  it('makes no request for a state that names no node', async () => {
    const wrapper = mountCell('view=hosts')
    await flushPromises()

    expect(getFlowSeries).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="gc-flow-error"]').exists()).toBe(true)
  })
})
