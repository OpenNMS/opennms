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
// The stub renders the divIcon class, markup and title option the real marker would put on its icon element.
const LMarkerStub = defineComponent({ props: ['icon', 'options'], render() {
  return h('div', { class: ['marker', this.icon.options.className], title: this.options?.title, innerHTML: this.icon.options.html })
} })

const node = (id: number, label: string) => ({ id: String(id), label, assetRecord: { latitude: '10', longitude: '10' }})
const alarm = (nodeId: number, severity: string) => ({ nodeId, severity })

describe('Dashboard RegionalMapPanel', () => {
  beforeEach(() => {
    vi.mocked(API.getNodes).mockResolvedValue({ node: [node(1, 'A'), node(2, 'B'), node(3, 'C'), node(4, 'D')] } as never)
    vi.mocked(API.getAlarms).mockResolvedValue({
      alarm: [alarm(1, 'WARNING'), alarm(1, 'MAJOR'), alarm(2, 'CLEARED'), alarm(2, 'CLEARED'), alarm(4, 'INDETERMINATE')]
    } as never)
  })

  it('rolls each node\'s alarms up to one severity: Normal when none or only cleared, Indeterminate kept', async () => {
    const wrapper = mount(RegionalMapPanel, {
      props: { panelId: 'p', options: {}, filter: {}, timeframe: { preset: TimeframePreset.Last24h, from: null, to: null }, refreshTick: 0 } as never,
      global: { stubs: { LMap: LMapStub, LTileLayer: true, LMarker: LMarkerStub }}
    })
    await flushPromises()

    const classes = wrapper.findAll('.marker').map(m => m.classes().filter(c => c.startsWith('severity-marker--')))

    expect(classes).toEqual([['severity-marker--major'], ['severity-marker--normal'], ['severity-marker--normal'], ['severity-marker--indeterminate']])
    // each marker is named for its node (the severity icon alone doesn't say which node it is)
    expect(wrapper.findAll('.marker').map(m => m.attributes('title'))).toEqual(['A', 'B', 'C', 'D'])
    // and its accessible name says which node it is, as well as the severity
    expect(wrapper.findAll('.marker svg').map(svg => svg.attributes('aria-label')))
      .toEqual(['A, Major severity', 'B, Normal severity', 'C, Normal severity', 'D, Indeterminate severity'])
  })
})
