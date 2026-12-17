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
import { nodeCriteriaOf, stripNodeSegment } from '@/lib/resourceIds'

describe('resourceIds', () => {
  describe('nodeCriteriaOf', () => {
    it('reads a database node id', () => {
      expect(nodeCriteriaOf('node[12].x[y]')).toBe('12')
      expect(nodeCriteriaOf('node[1]')).toBe('1')
    })

    it('reads a foreign source and id', () => {
      expect(nodeCriteriaOf('nodeSource[FS:FID].x[y]')).toBe('FS:FID')
    })

    it('unescapes the bracketed name', () => {
      expect(nodeCriteriaOf('nodeSource[FS:a\\]b].x[y]')).toBe('FS:a]b')
    })

    it('returns null for anything that is not under a node', () => {
      expect(nodeCriteriaOf('snmp[1]')).toBeNull()
      expect(nodeCriteriaOf('')).toBeNull()
    })
  })

  describe('stripNodeSegment', () => {
    it('drops the node segment and its dot', () => {
      expect(stripNodeSegment('node[1].interfaceSnmp[eth0]')).toBe('interfaceSnmp[eth0]')
      expect(stripNodeSegment('node[1]')).toBe('')
    })

    it('skips an escaped bracket inside the node name', () => {
      expect(stripNodeSegment('nodeSource[FS:a\\]b].interfaceSnmp[eth0]')).toBe('interfaceSnmp[eth0]')
    })

    it('leaves an id that is not under a node as it is', () => {
      expect(stripNodeSegment('snmp[1]')).toBe('snmp[1]')
    })
  })
})
