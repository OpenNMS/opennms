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


import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import HtmlLegendPlugin from '@/components/Resources/plugins/HtmlLegendPlugin'

const makeChart = (count: number) => {
  const visible = Array.from({ length: count }, () => true)

  return {
    visible,
    updates: 0,
    data: { datasets: visible.map(() => ({})) },
    options: {
      plugins: {
        legend: {
          labels: {
            generateLabels: () => visible.map((shown, datasetIndex) => ({ datasetIndex, text: `series ${datasetIndex}`, hidden: !shown }))
          }
        }
      }
    },
    isDatasetVisible(index: number) {
      return visible[index]
    },
    setDatasetVisibility(index: number, shown: boolean) {
      visible[index] = shown
    },
    update() {
      this.updates++
    }
  }
}

describe('HtmlLegendPlugin', () => {
  let chart: ReturnType<typeof makeChart>

  const click = (index: number, init: MouseEventInit = {}) => {
    HtmlLegendPlugin.afterUpdate(chart, {}, { containerID: 'legend' })
    document.querySelectorAll('#legend li')[index].dispatchEvent(new MouseEvent('click', init))
  }

  beforeEach(() => {
    document.body.innerHTML = '<div id="legend"></div>'
    chart = makeChart(3)
  })

  afterEach(() => {
    document.body.innerHTML = ''
  })

  it('hides and shows one dataset on a plain click', () => {
    click(1)
    expect(chart.visible).toEqual([true, false, true])

    click(1)
    expect(chart.visible).toEqual([true, true, true])
    expect(chart.updates).toBe(2)
  })

  it.each([
    ['Ctrl', { ctrlKey: true }],
    ['Shift', { shiftKey: true }],
    ['Meta', { metaKey: true }]
  ])('shows only the clicked dataset on a %s+click', (_name, init) => {
    click(1, init)

    expect(chart.visible).toEqual([false, true, false])
  })

  it('shows only the clicked dataset when it was hidden', () => {
    click(2)
    click(2, { ctrlKey: true })

    expect(chart.visible).toEqual([false, false, true])
  })

  it('shows all datasets again on a second modifier click on the only one shown', () => {
    click(0, { ctrlKey: true })
    click(0, { ctrlKey: true })

    expect(chart.visible).toEqual([true, true, true])
  })

  it('changes to another dataset on a modifier click on a hidden one', () => {
    click(0, { ctrlKey: true })
    click(2, { shiftKey: true })

    expect(chart.visible).toEqual([false, false, true])
  })
})
