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

import NodeDetailsFieldList from '@/components/Nodes/NodeDetailsFieldList.vue'
import { mount, RouterLinkStub } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'

const mountList = (fields: object[]) =>
  mount(NodeDetailsFieldList, {
    props: { fields } as any,
    global: { stubs: { RouterLink: RouterLinkStub }}
  })

describe('NodeDetailsFieldList.vue', () => {
  it('shows plain text', () => {
    const field = mountList([{ label: 'Hostname', text: 'web-01' }]).get('[data-test="field"]')

    expect(field.text()).toContain('web-01')
    expect(field.find('a').exists()).toBe(false)
  })

  it('links a Vue page with a route', () => {
    const to = { name: 'Node Details', params: { id: '5' }}
    const link = mountList([{ label: 'Node', text: 'web-01', to }]).getComponent(RouterLinkStub)

    expect(link.props('to')).toEqual(to)
    expect(link.text()).toBe('web-01')
  })

  it('links a legacy page with an href', () => {
    const link = mountList([{ label: 'SNMP Interface', text: 'eth0', href: '/opennms/element/snmpinterface.jsp?node=5&ifindex=3' }]).get('a')

    expect(link.attributes('href')).toBe('/opennms/element/snmpinterface.jsp?node=5&ifindex=3')
    expect(link.text()).toBe('eth0')
  })
})
