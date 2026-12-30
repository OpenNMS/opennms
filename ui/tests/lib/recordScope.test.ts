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

import { describe, expect, it } from 'vitest'
import { eventScopeFilter, outageScopeFilter, recordScopeKey } from '@/lib/recordScope'

describe('recordScope', () => {
  describe('recordScopeKey', () => {
    it('tells the node, its address and its ifIndex apart', () => {
      const keys = [
        recordScopeKey({ nodeId: '5' }),
        recordScopeKey({ nodeId: '5', ipAddress: '10.0.0.44' }),
        recordScopeKey({ nodeId: '5', ifIndex: 3 }),
        recordScopeKey({ nodeId: '6' })
      ]

      expect(new Set(keys).size).toBe(4)
    })

    it('is the same for the same scope', () => {
      expect(recordScopeKey({ nodeId: '5', ipAddress: '10.0.0.44' })).toBe(recordScopeKey({ ipAddress: '10.0.0.44', nodeId: '5' }))
    })
  })

  describe('eventScopeFilter', () => {
    it('is the node alone without an interface', () => {
      expect(eventScopeFilter({ nodeId: '5' })).toBe('node.id==5')
    })

    it('adds the address as an encoded FIQL value', () => {
      expect(eventScopeFilter({ nodeId: '5', ipAddress: 'fe80::1%5' })).toBe('node.id==5;ipAddr==fe80%253A%253A1%25255')
    })

    it('adds the ifIndex', () => {
      expect(eventScopeFilter({ nodeId: '5', ifIndex: 3 })).toBe('node.id==5;ifIndex==3')
    })
  })

  describe('outageScopeFilter', () => {
    it('is the node alone without an interface', () => {
      expect(outageScopeFilter({ nodeId: '5' })).toBe('node.id==5')
    })

    it('matches the interface by its stored address', () => {
      expect(outageScopeFilter({ nodeId: '5', ipAddress: 'fe80::1%5' })).toBe('node.id==5;ipInterface.ipAddress==fe80%253A%253A1%25255')
    })
  })
})
