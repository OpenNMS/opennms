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
import { effectScope, EffectScope, ref } from 'vue'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import useFlowSeries from '@/composables/useFlowSeries'
import { DEFAULT_CHART_WIDTH } from '@/lib/flowGraphs'
import { FlowQuery } from '@/types/flow'
import { createResultWithPayload } from '@/types/validation'

const { getFlowSeries, resize } = vi.hoisted(() => ({
  getFlowSeries: vi.fn(),
  // the function that the composable gives to the resize observer
  resize: { callback: null as (() => void) | null }
}))

vi.mock(import('@/services/flowService'), async importOriginal => ({
  ...await importOriginal(),
  getFlowSeries: (...a: unknown[]) => getFlowSeries(...a)
}))

// happy-dom has no layout, so the observer does not call. The test calls in its place, and
// without the delay of the debounce.
vi.mock(import('@vueuse/core'), async importOriginal => ({
  ...await importOriginal(),
  useResizeObserver: ((_target: unknown, callback: () => void) => {
    resize.callback = callback
  }) as never,
  useDebounceFn: ((fn: () => void) => fn) as never
}))

const HOUR = 3600 * 1000
const END = Date.UTC(2026, 11, 22, 12, 0, 0)

const QUERY: FlowQuery = { exporterNode: 12, start: END - HOUR, end: END, topN: 10, includeOther: false }

const series = (value: number) => createResultWithPayload(true, '', {
  start: END - HOUR,
  end: END,
  columns: [{ label: 'https', ingress: true }],
  timestamps: [END - HOUR],
  values: [[value]]
})

const deferred = <T>() => {
  let resolve: (value: T) => void = () => {}
  const promise = new Promise<T>((r) => {
    resolve = r
  })

  return { promise, resolve }
}

describe('useFlowSeries', () => {
  let scope: EffectScope
  let width: { clientWidth: number }

  const start = () => {
    width = { clientWidth: 800 }
    scope = effectScope()

    return scope.run(() => useFlowSeries(ref(width as HTMLElement)))!
  }

  beforeEach(() => {
    vi.clearAllMocks()
    resize.callback = null
    getFlowSeries.mockResolvedValue(series(1000))
  })

  it('loads with a step from the width of the chart, and with the default width when there is none', async () => {
    const flows = start()

    await flows.loadSeries('applications', QUERY)
    expect(getFlowSeries).toHaveBeenLastCalledWith('applications', QUERY, HOUR / 800)
    expect(flows.rateData.value?.series).toHaveLength(1)
    expect(flows.seriesLoading.value).toBe(false)

    width.clientWidth = 0
    await flows.loadSeries('applications', QUERY)
    expect(getFlowSeries).toHaveBeenLastCalledWith('applications', QUERY, Math.floor(HOUR / DEFAULT_CHART_WIDTH))
    scope.stop()
  })

  it('loads the same selection again when a new width gives a different step', async () => {
    const flows = start()

    await flows.loadSeries('hosts', QUERY)
    expect(getFlowSeries).toHaveBeenCalledTimes(1)

    width.clientWidth = 400
    resize.callback?.()
    expect(getFlowSeries).toHaveBeenCalledTimes(2)
    expect(getFlowSeries).toHaveBeenLastCalledWith('hosts', QUERY, HOUR / 400)
    scope.stop()
  })

  it('does not load again for the same step, for a hidden chart, before the first load, or after a cancel', async () => {
    const flows = start()

    // no load yet
    resize.callback?.()
    expect(getFlowSeries).not.toHaveBeenCalled()

    await flows.loadSeries('hosts', QUERY)

    // the same width
    resize.callback?.()
    // a hidden chart has no width
    width.clientWidth = 0
    resize.callback?.()
    expect(getFlowSeries).toHaveBeenCalledTimes(1)

    await flows.cancelSeries()
    width.clientWidth = 400
    resize.callback?.()
    expect(getFlowSeries).toHaveBeenCalledTimes(1)
    scope.stop()
  })

  it('uses only the answer to the newest load', async () => {
    const flows = start()
    const first = deferred<ReturnType<typeof series>>()

    getFlowSeries.mockReturnValueOnce(first.promise).mockResolvedValueOnce(series(2000))
    const older = flows.loadSeries('hosts', QUERY)

    await flows.loadSeries('hosts', QUERY)
    const shown = flows.rateData.value

    first.resolve(createResultWithPayload(false, 'Could not load the flow series.') as never)
    await older

    expect(flows.rateData.value === shown).toBe(true)
    expect(flows.seriesError.value).toBe('')
    scope.stop()
  })

  it('does not use an answer that comes after its owner is gone', async () => {
    const flows = start()
    const late = deferred<ReturnType<typeof series>>()

    getFlowSeries.mockReturnValueOnce(late.promise)
    const load = flows.loadSeries('hosts', QUERY)

    scope.stop()
    late.resolve(series(1000))
    await load

    expect(flows.rateData.value).toBeNull()
    expect(flows.seriesError.value).toBe('')
  })
})
