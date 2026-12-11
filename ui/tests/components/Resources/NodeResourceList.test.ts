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

import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createTestingPinia } from '@pinia/testing'
import PrimeVue from 'primevue/config'
import NodeResourceList from '@/components/Resources/NodeResourceList.vue'
import { useResourceStore } from '@/stores/resourceStore'
import { Resource } from '@/types'

const push = vi.fn()

vi.mock('vue-router', () => ({
  useRouter: () => ({ push })
}))

const resource = (id: string, label: string, typeLabel: string) => ({
  id,
  label,
  typeLabel,
  name: label,
  link: '',
  parentId: 'node[1]',
  externalValueAttributes: {},
  rrdGraphAttributes: {},
  stringPropertyAttributes: {}
}) as Resource

const mountList = (resources: Resource[], props: { notFoundNode?: string } = {}) => mount(NodeResourceList, {
  props,
  global: {
    plugins: [
      createTestingPinia({
        initialState: { resourceStore: { nodeResource: { id: 'node[1]', label: 'one', children: { resource: resources }}}}
      }),
      PrimeVue
    ]
  }
})

const buttonLabelled = (wrapper: ReturnType<typeof mountList>, label: string) =>
  wrapper.findAll('button').find(button => button.text() === label)!

describe('NodeResourceList.vue', () => {
  beforeEach(() => {
    push.mockClear()
  })

  it('Graph Selected pushes the graphs URL with the selected ids', async () => {
    const wrapper = mountList([
      resource('node[1].interfaceSnmp[eth0]', 'eth0', 'SNMP Interface Data'),
      resource('node[1].interfaceSnmp[eth1]', 'eth1', 'SNMP Interface Data')
    ])

    await wrapper.get('[id="resource-node[1].interfaceSnmp[eth1]"]').trigger('change')
    await buttonLabelled(wrapper, 'Graph Selected').trigger('click')
    await flushPromises()

    expect(push).toHaveBeenCalledWith({ path: '/resource-graphs/graphs', query: { resourceId: ['node[1].interfaceSnmp[eth1]'] }})
  })

  it('Graph All pushes every id', async () => {
    const wrapper = mountList([
      resource('node[1].interfaceSnmp[eth0]', 'eth0', 'SNMP Interface Data'),
      resource('node[1].interfaceSnmp[eth1]', 'eth1', 'SNMP Interface Data')
    ])

    await buttonLabelled(wrapper, 'Graph All').trigger('click')
    await flushPromises()

    expect(push).toHaveBeenCalledWith({
      path: '/resource-graphs/graphs',
      query: { resourceId: ['node[1].interfaceSnmp[eth0]', 'node[1].interfaceSnmp[eth1]'] }
    })
  })

  it('shows node-no-resources for a node without resources', () => {
    const wrapper = mountList([])

    expect(wrapper.get('[data-test="node-no-resources"]').text()).toBe('This node has no resources to graph.')
  })

  it('shows node-not-found instead of the list when the node could not be loaded', () => {
    const wrapper = mountList([], { notFoundNode: '99' })

    expect(wrapper.get('[data-test="node-not-found"]').text()).toBe('Could not load the resources of node 99.')
    expect(wrapper.find('[data-test="node-no-resources"]').exists()).toBe(false)
  })

  it('clears the selection when the node changes', async () => {
    const wrapper = mountList([resource('node[1].interfaceSnmp[eth0]', 'eth0', 'SNMP Interface Data')])
    await wrapper.get('[id="resource-node[1].interfaceSnmp[eth0]"]').trigger('change')
    expect(buttonLabelled(wrapper, 'Graph Selected').attributes('disabled')).toBeUndefined()

    const store = useResourceStore()
    store.nodeResource = { id: 'node[2]', label: 'two', children: { resource: [resource('node[2].interfaceSnmp[eth0]', 'eth0', 'SNMP Interface Data')] }} as unknown as Resource
    await flushPromises()

    expect(buttonLabelled(wrapper, 'Graph Selected').attributes('disabled')).toBeDefined()
  })

  it('groups the resources under their type label, in order of first appearance', () => {
    const wrapper = mountList([
      resource('node[1].interfaceSnmp[eth0]', 'eth0', 'SNMP Interface Data'),
      resource('node[1].nodeSnmp[]', 'Node-level Performance Data', 'SNMP Node Data'),
      resource('node[1].interfaceSnmp[eth1]', 'eth1', 'SNMP Interface Data')
    ])

    expect(wrapper.findAll('.list-header').map(header => header.text())).toEqual(['SNMP Interface Data', 'SNMP Node Data'])
    expect(wrapper.findAll('.list-item label').map(label => label.text())).toEqual(['eth0', 'eth1', 'Node-level Performance Data'])
  })

  it('groups type labels that are also Object.prototype property names like any other', () => {
    const wrapper = mountList([
      resource('node[1].a[1]', 'first', 'constructor'),
      resource('node[1].b[1]', 'second', '__proto__'),
      resource('node[1].c[1]', 'third', 'toString'),
      resource('node[1].a[2]', 'fourth', 'constructor')
    ])

    expect(wrapper.findAll('.list-header').map(header => header.text())).toEqual(['constructor', '__proto__', 'toString'])
    expect(wrapper.findAll('.list-item label').map(label => label.text())).toEqual(['first', 'fourth', 'second', 'third'])
  })
})
