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
import { createTestingPinia } from '@pinia/testing'
import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'

const resolve = vi.fn((_to: unknown) => ({ href: '/node/1' }))
vi.mock('vue-router', () => ({ useRouter: () => ({ resolve }) }))

const mountContent = (severities: Record<string, string>, ipAddresses: string[] = [], labels = ['n1']) => {
  const pinia = createTestingPinia()
  const store = useMapStore(pinia)

  store.getNodes = (() => [
    { id: '1', label: 'n1', assetRecord: {}, categories: [] },
    { id: '2', label: 'n2', assetRecord: {}, categories: [] }
  ]) as any
  store.getNodeAlarmSeverityMap = (() => severities) as any

  const cluster = {
    getLatLng: () => ({ lat: 1, lng: 2 }),
    getChildCount: () => 1,
    getAllChildMarkers: () => labels.map(name => ({ options: { name }}))
  }

  return mount(MarkerClusterPopupContent, {
    props: { cluster: cluster as any, ipListForNode: () => ipAddresses.map(ipAddress => ({ ipAddress })) as any },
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

  // one line per address, so a node with several doesn't widen the column and push Status out of view
  it('lists each of a node\'s IP addresses on its own line', () => {
    const lines = mountContent({}, ['192.0.2.3', '192.86.1.2']).findAll('[data-test="ip-address"]')

    expect(lines.map(line => line.text())).toEqual(['192.0.2.3', '192.86.1.2'])
  })

  it('lists an address that sits on two interfaces once', () => {
    const lines = mountContent({}, ['192.0.2.3', '192.0.2.3']).findAll('[data-test="ip-address"]')

    expect(lines.map(line => line.text())).toEqual(['192.0.2.3'])
  })

  it('links to the topology map focused on every node of the cluster', () => {
    mountContent({}, [], ['n1', 'n2'])

    expect(resolve).toHaveBeenCalledWith(expect.objectContaining({
      name: 'Topology',
      params: { source: 'all-protocols' },
      query: { focus: ['placed-1', 'placed-2'], szl: '1' }
    }))
  })

  it('shows N/A for a node with no IP address', () => {
    expect(mountContent({}).findAll('[data-test="ip-address"]').map(line => line.text())).toEqual(['N/A'])
  })
})
