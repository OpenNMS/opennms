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

import MarkerClusterPopupContent from '@/components/Map/MarkerClusterPopupContent.vue'
import { useMapStore } from '@/stores/mapStore'
import { useMenuStore } from '@/stores/menuStore'
import { createTestingPinia } from '@pinia/testing'
import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'

vi.mock('vue-router', () => ({ useRouter: () => ({ resolve: () => ({ href: '/node/1' }) }) }))

const mountContent = (severities: Record<string, string>) => {
  const pinia = createTestingPinia()
  const store = useMapStore(pinia)

  store.getNodes = (() => [{ id: '1', label: 'n1', assetRecord: {}, categories: [] }]) as any
  store.getNodeAlarmSeverityMap = (() => severities) as any
  useMenuStore(pinia).mainMenu = { baseHref: '/' } as any

  const cluster = {
    getLatLng: () => ({ lat: 1, lng: 2 }),
    getChildCount: () => 1,
    getAllChildMarkers: () => [{ options: { name: 'n1' }}]
  }

  return mount(MarkerClusterPopupContent, {
    props: { cluster: cluster as any, ipListForNode: () => [] },
    global: {
      plugins: [pinia],
      stubs: { OnmsIcon: true }
    }
  })
}

describe('MarkerClusterPopupContent', () => {
  it('draws a node with a MAJOR alarm with the major severity badge', () => {
    expect(mountContent({ n1: 'MAJOR' }).find('.alarm-severity').classes()).toContain('severity-badge--major')
  })

  it('draws a node with no alarm severity with the normal badge', () => {
    expect(mountContent({}).find('.alarm-severity').classes()).toContain('severity-badge--normal')
  })
})
