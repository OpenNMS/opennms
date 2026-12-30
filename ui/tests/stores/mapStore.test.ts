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
import { beforeEach, describe, expect, it } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { latLngBounds } from 'leaflet'
import { useMapStore } from '@/stores/mapStore'
import type { Alarm, Node } from '@/types'

const node = (label: string): Node => ({ id: label, label, assetRecord: { latitude: '10', longitude: '10' }}) as unknown as Node
const alarm = (nodeLabel: string, severity: string): Alarm => ({ nodeLabel, severity }) as unknown as Alarm

describe('mapStore severity', () => {
  let store: ReturnType<typeof useMapStore>

  beforeEach(() => {
    setActivePinia(createPinia())
    store = useMapStore()
    store.nodesWithCoordinates = [node('A'), node('B'), node('C')]
    store.alarms = [
      alarm('A', 'MINOR'), alarm('A', 'CRITICAL'),
      alarm('B', 'CLEARED'),
      alarm('C', 'INDETERMINATE')
    ]
    store.mapBounds = latLngBounds([0, 0], [20, 20])
  })

  it('rolls each node\'s alarms up, leaving out a node with only cleared alarms', () => {
    expect(store.getNodeAlarmSeverityMap()).toEqual({ A: 'CRITICAL', C: 'INDETERMINATE' })
  })

  it('keeps only nodes at the selected severity or above', () => {
    store.setSelectedSeverity('WARNING')

    expect(store.getNodes().map(n => n.label)).toEqual(['A'])
  })

  it('keeps every node in view when the selected severity is Normal', () => {
    expect(store.getNodes().map(n => n.label)).toEqual(['A', 'B', 'C'])
  })
})
