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

import IpInterfaceBadges from '@/components/Nodes/IpInterfaces/IpInterfaceBadges.vue'
import { mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { describe, expect, it } from 'vitest'

const mountBadges = (over: Record<string, unknown> = {}) =>
  mount(IpInterfaceBadges, {
    props: { ipInterface: { isManaged: 'M', ifIndex: 3, snmpPrimary: 'P', ...over } as any },
    global: { plugins: [PrimeVue] }
  })

const texts = (wrapper: ReturnType<typeof mountBadges>) => wrapper.findAll('.p-tag').map(tag => tag.text())

describe('IpInterfaceBadges.vue', () => {
  it('shows the polling status, ifIndex and SNMP role', () => {
    expect(texts(mountBadges())).toEqual(['Polling: Managed', 'ifIndex 3', 'SNMP Primary'])
    expect(texts(mountBadges({ snmpPrimary: 'S', isManaged: 'U' }))).toEqual(['Polling: Unmanaged', 'ifIndex 3', 'SNMP Secondary'])
  })

  it('shows no ifIndex without one', () => {
    expect(texts(mountBadges({ ifIndex: -1 }))).not.toContain('ifIndex -1')
    expect(texts(mountBadges({ ifIndex: undefined })).some(t => t.startsWith('ifIndex'))).toBe(false)
  })

  it('shows no SNMP badge for an interface that is not eligible', () => {
    expect(texts(mountBadges({ snmpPrimary: 'N' })).some(t => t.startsWith('SNMP'))).toBe(false)
  })
})
