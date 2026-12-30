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

import SnmpInterfaceBadges from '@/components/Nodes/SnmpInterfaces/SnmpInterfaceBadges.vue'
import { mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { describe, expect, it } from 'vitest'

const mountBadges = (over: Record<string, unknown> = {}) =>
  mount(SnmpInterfaceBadges, {
    props: { snmpInterface: { ifIndex: 11, ifAdminStatus: 1, ifOperStatus: 1, pollFlag: 'P', ...over } as any },
    global: { plugins: [PrimeVue] }
  })

const tags = (wrapper: ReturnType<typeof mountBadges>) =>
  wrapper.findAllComponents({ name: 'OnmsTag' }).map(tag => [tag.text(), tag.props('severity')])

describe('SnmpInterfaceBadges.vue', () => {
  it('shows the status, ifIndex and polling, in order', () => {
    const wrapper = mountBadges()

    expect(wrapper.attributes('data-test')).toBe('snmp-interface-badges')
    expect(tags(wrapper)).toEqual([['UP', 'success'], ['ifIndex 11', 'info'], ['SNMP Polling: Polled', 'success']])
  })

  it.each([
    [1, 2, 'DOWN', 'danger'],
    [2, 2, 'DISABLED', 'warn'],
    [3, 1, 'TESTING', 'info'],
    [undefined, undefined, 'UNKNOWN', 'info']
  ])('shows %s/%s as %s with severity %s', (ifAdminStatus, ifOperStatus, label, severity) => {
    expect(tags(mountBadges({ ifAdminStatus, ifOperStatus }))[0]).toEqual([label, severity])
  })

  it('shows no ifIndex for 0', () => {
    expect(mountBadges({ ifIndex: 0 }).find('[data-test="ifindex-tag"]').exists()).toBe(false)
  })

  it.each([
    ['P', 'Polled'],
    ['I', 'Not Polled'],
    ['N', 'Not Monitored'],
    [null, 'Not Monitored']
  ])('words poll flag %s as %s', (pollFlag, expected) => {
    expect(mountBadges({ pollFlag }).get('[data-test="polling-tag"]').text()).toBe(`SNMP Polling: ${expected}`)
  })
})
