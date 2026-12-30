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

import { ifTypeText } from '@/lib/ifTypeNames'
import { describe, expect, it } from 'vitest'

describe('ifTypeText', () => {
  it.each([
    [1, 'other (1)'],
    [6, 'ethernetCsmacd (6)'],
    [24, 'softwareLoopback (24)'],
    [41, 'iso88022llc (41)'],
    [49, 'aal5 (49)'],
    [53, 'propVirtual (53)'],
    [71, 'ieee80211 (71)'],
    [117, 'gigabitEthernet (117)'],
    [123, 'transpHdlc (123)'],
    [131, 'tunnel (131)'],
    [135, 'l2vlan (135)'],
    [161, 'ieee8023adLag (161)'],
    [209, 'bridge (209)'],
    [250, 'gpon (250)']
  ])('names %s', (ifType, text) => {
    expect(ifTypeText(ifType)).toBe(text)
  })

  it.each([0, 251, 9999])('shows only the number of %s, which has no name', (ifType) => {
    expect(ifTypeText(ifType)).toBe(String(ifType))
  })

  it.each([null, undefined])('shows a dash for %s', (ifType) => {
    expect(ifTypeText(ifType)).toBe('--')
  })
})
