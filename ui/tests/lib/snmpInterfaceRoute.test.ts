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

import {
  hasSnmpInterfacePage,
  parseIfIndex,
  SNMP_INTERFACE_PATH,
  SNMP_INTERFACE_ROUTE_NAME,
  snmpInterfaceRoute
} from '@/lib/snmpInterfaceRoute'
import { createMemoryHistory, createRouter } from 'vue-router'
import { describe, expect, it } from 'vitest'

const Page = { template: '<div />' }

describe('snmpInterfaceRoute', () => {
  it('names the page and passes the node id and ifIndex as strings', () => {
    expect(snmpInterfaceRoute(5, 0)).toEqual({ name: 'SNMP Interface Details', params: { id: '5', ifIndex: '0' }})
  })

  it('resolves to the node\'s path', () => {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: SNMP_INTERFACE_PATH, name: SNMP_INTERFACE_ROUTE_NAME, component: Page }]
    })

    expect(router.resolve(snmpInterfaceRoute('5', '11')).path).toBe('/node/5/snmpinterface/11')
  })
})

describe('hasSnmpInterfacePage', () => {
  it.each([[0, true], [11, true], [-1, false], [-100, false], [null, false], [undefined, false]])('gives %s: %s', (ifIndex, expected) => {
    expect(hasSnmpInterfacePage(ifIndex)).toBe(expected)
  })
})

describe('parseIfIndex', () => {
  it.each([
    ['0', 0],
    ['11', 11],
    ['2147483647', 2147483647]
  ])('reads %s', (value, ifIndex) => {
    expect(parseIfIndex(value)).toBe(ifIndex)
  })

  it.each(['', ' ', '-1', '-100', '1.5', '1e3', 'abc', '2147483648'])('refuses \'%s\'', (value) => {
    expect(parseIfIndex(value)).toBeUndefined()
  })
})
