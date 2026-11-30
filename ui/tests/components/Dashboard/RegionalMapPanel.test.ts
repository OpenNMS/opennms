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
import { defineComponent, h } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { TimeframePreset } from '@/types/dashboard'
import API from '@/services'
import RegionalMapPanel from '@/components/Dashboard/panels/RegionalMapPanel.vue'
import CriticalIcon from '@/assets/Critical-icon.png'
import MajorIcon from '@/assets/Major-icon.png'
import NormalIcon from '@/assets/Normal-icon.png'

vi.mock('@/services', () => ({ default: { getNodes: vi.fn(), getAlarms: vi.fn() }}))
vi.mock('@/services/dashboardFilterService', () => ({ resolveFilterNodeIds: vi.fn().mockResolvedValue(undefined) }))
vi.mock('@/stores/geolocationStore', () => ({
  useGeolocationStore: () => ({ fetchTileProviders: vi.fn(), tileProviders: [] })
}))

// The panel only draws its markers once the map is ready; a stub map is ready at once and renders its markers.
const LMapStub = defineComponent({
  emits: ['ready'],
  mounted() {
    this.$emit('ready', { on: vi.fn(), invalidateSize: vi.fn() })
  },
  render() {
    return h('div', this.$slots.default?.())
  }
})
const LMarkerStub = defineComponent({ render() {
  return h('div', { class: 'marker' }, this.$slots.default?.())
} })
const LIconStub = defineComponent({ props: ['iconUrl'], render() {
  return h('i')
} })

const node = (id: number, label: string) => ({ id: String(id), label, assetRecord: { latitude: '10', longitude: '10' }})
const alarm = (nodeId: number, severity: string) => ({ nodeId, severity })

describe('Dashboard RegionalMapPanel', () => {
  beforeEach(() => {
    vi.mocked(API.getNodes).mockResolvedValue({ node: [node(1, 'A'), node(2, 'B'), node(3, 'C')] } as never)
    vi.mocked(API.getAlarms).mockResolvedValue({
      alarm: [alarm(1, 'WARNING'), alarm(1, 'MAJOR'), alarm(2, 'CLEARED'), alarm(2, 'CLEARED')]
    } as never)
  })

  it('rolls each node\'s alarms up to one severity, Normal when only cleared', async () => {
    const wrapper = mount(RegionalMapPanel, {
      props: { panelId: 'p', options: {}, filter: {}, timeframe: { preset: TimeframePreset.Last24h, from: null, to: null }, refreshTick: 0 } as never,
      global: { stubs: { LMap: LMapStub, LTileLayer: true, LMarker: LMarkerStub, LIcon: LIconStub }}
    })
    await flushPromises()

    // Task 5 moves the markers to SVG; update this to read the severity the markers draw.
    const urls = wrapper.findAllComponents(LIconStub).map(i => i.props('iconUrl'))

    expect(urls).toEqual([MajorIcon, NormalIcon, NormalIcon])
    expect(urls).not.toContain(CriticalIcon)
  })
})
