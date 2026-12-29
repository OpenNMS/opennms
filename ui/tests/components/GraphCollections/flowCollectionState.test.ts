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

import { describe, expect, it } from 'vitest'
import {
  decodeFlowState,
  flowGraphsRoute,
  flowNodeCriteria,
  flowStateFrom,
  flowStateTitle
} from '@/components/GraphCollections/flowCollectionState'
import { defaultFlowGraphsState } from '@/lib/flowGraphs'

describe('flowCollectionState', () => {
  it('names a node by foreign source and foreign ID, and by database id when that form is not possible', () => {
    expect(flowNodeCriteria({ id: 7, foreignSource: 'Routers', foreignId: 'core1' })).toBe('Routers:core1')
    expect(flowNodeCriteria({ id: 7, foreignSource: null, foreignId: null })).toBe('7')
    expect(flowNodeCriteria({ id: '7', foreignSource: 'Routers', foreignId: '' })).toBe('7')
    // a colon in one part cannot be told from the separator
    expect(flowNodeCriteria({ id: 7, foreignSource: 'imported:', foreignId: '1' })).toBe('7')
  })

  it('stores the node and the selection without the time range, and reads them back', () => {
    const state = {
      ...defaultFlowGraphsState(),
      ifIndex: 4,
      view: 'hosts' as const,
      topN: 20,
      includeOther: true,
      dscp: [0, 46],
      time: { startTime: 1_700_000_000, endTime: 1_700_003_600, format: 'hours' as const }
    }
    const text = flowStateFrom('Routers:core1', state)
    const params = new URLSearchParams(text)

    expect(params.get('node')).toBe('Routers:core1')
    for (const key of ['range', 'start', 'end']) {
      expect(params.has(key)).toBe(false)
    }
    // what the server accepts: printable ASCII only
    expect(text).toMatch(/^[\x21-\x7e]+$/)

    const decoded = decodeFlowState(text)
    expect(decoded?.node).toBe('Routers:core1')
    expect(decoded?.state).toMatchObject({ ifIndex: 4, view: 'hosts', topN: 20, includeOther: true, dscp: [0, 46] })
  })

  it('stores each value that applies to the view, also a value that is the default of the page', () => {
    expect(flowStateFrom('3', defaultFlowGraphsState())).toBe('node=3&view=applications&n=10&other=1')
    expect(flowStateFrom('3', { ...defaultFlowGraphsState(), view: 'dscp', includeOther: false })).toBe('node=3&view=dscp')
    expect(flowStateFrom('3', { ...defaultFlowGraphsState(), view: 'paths', includeOther: false, swapSides: true }))
      .toBe('node=3&view=paths&n=10&swap=1')
  })

  it('reads a state with unknown values as the defaults, and a state with no node as nothing', () => {
    expect(decodeFlowState('node=3&view=nonsense&n=7')?.state).toMatchObject({ view: 'applications', topN: 10 })
    expect(decodeFlowState('view=hosts')).toBeNull()
    expect(decodeFlowState('')).toBeNull()
    expect(decodeFlowState(null)).toBeNull()
  })

  it('gives the chart title of a stored selection', () => {
    expect(flowStateTitle('node=3')).toBe('Throughput by Applications (Top 10)')
    expect(flowStateTitle('node=3&view=dscp')).toBe('Throughput by DSCP')
    expect(flowStateTitle('node=3&view=paths&n=5')).toBe('Data Usage by Conversation Path (Top 5)')
    expect(flowStateTitle('view=paths')).toBe('')
  })

  it('opens the Flow Graphs page for the node id of now, on the window of the cell', () => {
    expect(flowGraphsRoute(12, 'node=Routers%3Acore1&view=hosts&ifIndex=4')).toEqual({
      path: '/flowgraphs/12',
      query: { view: 'hosts', ifIndex: '4' }
    })
    expect(flowGraphsRoute(12, 'node=12', { startTime: 100, endTime: 200, format: 'hours' })).toEqual({
      path: '/flowgraphs/12',
      query: { start: '100', end: '200' }
    })
    expect(flowGraphsRoute(12, 'view=hosts')).toBeNull()
  })
})
