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

import IpInterfaceLinks from '@/components/Nodes/IpInterfaces/IpInterfaceLinks.vue'
import { IpInterfaceLinkContext } from '@/components/Nodes/IpInterfaces/ipInterfaceLinkGroups'
import { graphsLocation } from '@/lib/resourceGraphLinks'
import { mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { afterEach, describe, expect, it, vi } from 'vitest'

const { push } = vi.hoisted(() => ({ push: vi.fn() }))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push })
}))

const RT = 'node[5].responseTime[10.0.0.44]'

const context: IpInterfaceLinkContext = {
  nodeId: '5',
  ipAddress: '10.0.0.44',
  ifIndex: 3,
  isAdmin: true,
  responseTimeResourceId: RT
}

const mountLinks = () =>
  mount(IpInterfaceLinks, {
    props: { baseHref: '/opennms/', context },
    global: { plugins: [PrimeVue] }
  })

type Item = { label: string, items?: Item[], command?: () => void }

const menuItem = (wrapper: ReturnType<typeof mountLinks>, label: string) =>
  ((wrapper.vm as any).items as Item[]).flatMap(menu => menu.items ?? []).find(i => i.label === label)!

describe('IpInterfaceLinks.vue', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
    vi.clearAllMocks()
  })

  it('renders the menus in a nav for the smoke tests', () => {
    const nav = mountLinks().get('nav[data-test="ip-interface-links"]')

    expect(nav.attributes('aria-label')).toBe('Interface links')
  })

  it('asks the page to show the info from Info', () => {
    const wrapper = mountLinks()
    menuItem(wrapper, 'Info').command!()

    expect(wrapper.emitted('info')).toHaveLength(1)
  })

  it('asks the page to delete from Delete', () => {
    const wrapper = mountLinks()
    menuItem(wrapper, 'Delete').command!()

    expect(wrapper.emitted('delete')).toHaveLength(1)
  })

  it('opens a graph on the Resource Graphs page', () => {
    menuItem(mountLinks(), 'Response Time').command!()

    expect(push).toHaveBeenCalledWith(graphsLocation([RT]))
  })

  it('opens a legacy page under baseHref', () => {
    const assign = vi.fn()
    vi.stubGlobal('location', { assign } as any)

    menuItem(mountLinks(), 'Rescan').command!()

    expect(assign).toHaveBeenCalledWith('/opennms/element/rescan.jsp?node=5&ipaddr=10.0.0.44')
  })
})
