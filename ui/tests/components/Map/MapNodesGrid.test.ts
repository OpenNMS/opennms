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

import MapNodesGrid from '@/components/Map/MapNodesGrid.vue'
import { useMapStore } from '@/stores/mapStore'
import { createTestingPinia } from '@pinia/testing'
import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'

const mountGrid = (severities: Record<string, string>) => {
  const pinia = createTestingPinia()
  const store = useMapStore(pinia)

  store.getNodes = (() => [{ id: '1', label: 'n1', assetRecord: {}}]) as any
  store.getNodeAlarmSeverityMap = (() => severities) as any

  return mount(MapNodesGrid, { global: { plugins: [pinia], directives: { date: () => {} }}})
}

describe('MapNodesGrid', () => {
  it.each([
    [{}, 'severity-edge--normal'],
    [{ n1: 'CRITICAL' }, 'severity-edge--critical'],
    [{ n1: 'CLEARED' }, 'severity-edge--none'],
    [{ n1: 'INDETERMINATE' }, 'severity-edge--indeterminate']
  ])('draws the row edge for %j as %s', (severities, expected) => {
    const wrapper = mountGrid(severities)

    expect(wrapper.find('td.first-td').classes()).toContain(expected)
  })
})
