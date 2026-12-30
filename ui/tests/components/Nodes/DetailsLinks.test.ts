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

import DetailsLinks from '@/components/Nodes/DetailsLinks.vue'
import { DetailsLinkGroup } from '@/components/Nodes/detailsLinkGroups'
import { graphsLocation } from '@/lib/resourceGraphLinks'
import { mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { afterEach, describe, expect, it, vi } from 'vitest'

const { push } = vi.hoisted(() => ({ push: vi.fn() }))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push })
}))

const RT = 'node[5].responseTime[10.0.0.44]'

const groups: DetailsLinkGroup[] = [
  { label: 'Inventory', items: [{ name: 'info', label: 'Info' }] },
  { label: 'Graphs', items: [{ name: 'response-time', label: 'Response Time', to: graphsLocation([RT]) }] },
  {
    label: 'Admin',
    items: [
      { name: 'delete', label: 'Delete' },
      { name: 'rescan', label: 'Rescan', link: 'element/rescan.jsp?node=5&ipaddr=10.0.0.44' }
    ]
  }
]

const mountLinks = () =>
  mount(DetailsLinks, {
    props: { baseHref: '/opennms/', groups, label: 'Interface links' },
    attrs: { 'data-test': 'ip-interface-links' },
    global: { plugins: [PrimeVue] }
  })

type Item = { label: string, items?: Item[], command?: () => void }

const menus = (wrapper: ReturnType<typeof mountLinks>) => (wrapper.vm as any).items as Item[]

const menuItem = (wrapper: ReturnType<typeof mountLinks>, label: string) =>
  menus(wrapper).flatMap(menu => menu.items ?? []).find(i => i.label === label)!

describe('DetailsLinks.vue', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
    vi.clearAllMocks()
  })

  it('renders the menus in a nav with the page\'s label and data-test, for the smoke tests', () => {
    const nav = mountLinks().get('nav[data-test="ip-interface-links"]')

    expect(nav.attributes('aria-label')).toBe('Interface links')
  })

  it('shows a menu for each group, in order', () => {
    expect(menus(mountLinks()).map(menu => [menu.label, menu.items!.map(i => i.label)])).toEqual([
      ['Inventory', ['Info']],
      ['Graphs', ['Response Time']],
      ['Admin', ['Delete', 'Rescan']]
    ])
  })

  it('leaves an item with no target to the page, by name', () => {
    const wrapper = mountLinks()
    menuItem(wrapper, 'Info').command!()
    menuItem(wrapper, 'Delete').command!()

    expect(wrapper.emitted('action')).toEqual([['info'], ['delete']])
    expect(push).not.toHaveBeenCalled()
  })

  it('opens a page of this UI with the router', () => {
    const wrapper = mountLinks()
    menuItem(wrapper, 'Response Time').command!()

    expect(push).toHaveBeenCalledWith(graphsLocation([RT]))
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('opens a legacy page under baseHref', () => {
    const assign = vi.fn()
    vi.stubGlobal('location', { assign } as any)

    const wrapper = mountLinks()
    menuItem(wrapper, 'Rescan').command!()

    expect(assign).toHaveBeenCalledWith('/opennms/element/rescan.jsp?node=5&ipaddr=10.0.0.44')
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})
