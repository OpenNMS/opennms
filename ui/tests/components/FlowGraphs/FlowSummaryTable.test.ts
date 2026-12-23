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

import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import FlowSummaryTable from '@/components/FlowGraphs/FlowSummaryTable.vue'
import { toSummaryTable } from '@/lib/flowGraphs'

const { downloadTextFile } = vi.hoisted(() => ({ downloadTextFile: vi.fn() }))

vi.mock('@/components/Resources/utils/graphExport', async importOriginal => ({
  ...await importOriginal<typeof import('@/components/Resources/utils/graphExport')>(),
  downloadTextFile
}))

const table = toSummaryTable({
  start: 0,
  end: 1,
  headers: ['Application', 'Bytes In', 'Bytes Out', 'ECN'],
  rows: [
    ['http', 555128137, 0, 1],
    ['https', 1447429531, 2000, 1]
  ]
})

const mountTable = (props: Record<string, unknown> = {}) => mount(FlowSummaryTable, {
  props: { title: 'Data Usage by Applications', table, loading: false, error: '', fileStem: 'flows node 42', ...props },
  global: { plugins: [PrimeVue] }
})

describe('FlowSummaryTable.vue', () => {
  afterEach(() => {
    vi.restoreAllMocks()
    downloadTextFile.mockClear()
  })

  it('shows one column for each header of the summary', () => {
    const wrapper = mountTable()

    expect(wrapper.findAll('th').map(th => th.text())).toEqual(['Application', 'Bytes In', 'Bytes Out', 'ECN'])
  })

  it('shows byte counts with SI prefixes and two decimals, in the order of the API', () => {
    const rows = mountTable().findAll('tbody tr').map(tr => tr.findAll('td').map(td => td.text()))

    expect(rows).toEqual([
      ['http', '555.13 MB', '0.00 B', 'non-ect / no ce'],
      ['https', '1.45 GB', '2.00 kB', 'non-ect / no ce']
    ])
  })

  it('says so when there are no rows', () => {
    const wrapper = mountTable({ table: { columns: table.columns, rows: [] }})

    expect(wrapper.find('[data-test="flow-summary-empty"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="flow-summary-csv"]').exists()).toBe(false)
  })

  it('shows an error in place of the table', () => {
    const wrapper = mountTable({ table: null, error: 'Could not load the flow summary.' })

    expect(wrapper.find('[data-test="flow-summary-error"]').text()).toBe('Could not load the flow summary.')
    expect(wrapper.find('[data-test="flow-summary-table"]').exists()).toBe(false)
  })

  it('downloads the table as CSV with raw byte counts', async () => {
    await mountTable().find('[data-test="flow-summary-csv"]').trigger('click')

    expect(downloadTextFile).toHaveBeenCalledWith(
      'flows_node_42.csv',
      'Application,Bytes In,Bytes Out,ECN\nhttp,555128137,0,non-ect / no ce\nhttps,1447429531,2000,non-ect / no ce\n',
      'text/csv'
    )
  })
})
