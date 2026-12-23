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

import { useDebounceFn, useResizeObserver } from '@vueuse/core'
import { onScopeDispose, Ref, ref } from 'vue'
import { chooseFlowStep, toRateData } from '@/lib/flowGraphs'
import { getFlowSeries } from '@/services/flowService'
import { FlowDimension, FlowQuery, FlowRateData } from '@/types/flow'

/**
 * The series of one flow chart: the load, and the load again when the width of the chart changes.
 *
 * The step is the time range divided by the chart width, as in Grafana. `widthSource` is an
 * element that has the width of the chart and is always mounted, because a load can start
 * before the chart is in the DOM.
 */
const useFlowSeries = (widthSource: Ref<HTMLElement | null>) => {
  const rateData = ref<FlowRateData | null>(null)
  const seriesLoading = ref(false)
  const seriesError = ref('')

  // Only the answer to the newest load is used.
  let sequence = 0
  let shown: { dimension: FlowDimension, query: FlowQuery, step: number } | null = null

  const chartWidth = () => widthSource.value?.clientWidth ?? 0

  /** Stops the use of an answer that is not here yet. The data that is shown stays. */
  const cancelSeries = (): Promise<void> => {
    sequence++
    shown = null
    seriesLoading.value = false

    return Promise.resolve()
  }

  const loadSeries = (dimension: FlowDimension, query: FlowQuery): Promise<void> => {
    const current = ++sequence
    const step = chooseFlowStep(query.start, query.end, chartWidth())

    shown = { dimension, query, step }
    seriesLoading.value = true

    return getFlowSeries(dimension, query, step).then((result) => {
      if (current !== sequence) {
        return
      }

      rateData.value = result.success && result.payload ? toRateData(result.payload, dimension, step) : null
      seriesError.value = result.success ? '' : result.message
      seriesLoading.value = false
    })
  }

  // When the width changes and stays changed, the series is loaded again for the same selection
  // and the same time range, so the chart still agrees with a table made for that time range.
  // A hidden chart has a width of 0 and is left alone.
  useResizeObserver(widthSource, useDebounceFn(() => {
    const width = chartWidth()

    if (shown && width > 0 && Number.isFinite(shown.step) && chooseFlowStep(shown.query.start, shown.query.end, width) !== shown.step) {
      loadSeries(shown.dimension, shown.query)
    }
  }, 500))

  // An answer that comes after the owner is gone is not used.
  onScopeDispose(() => {
    sequence++
  })

  return { rateData, seriesLoading, seriesError, loadSeries, cancelSeries }
}

export default useFlowSeries
