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
import { asLabel, bmpErrorMessage, peerLabel, ribLabel, routeRibLabel, routerLabel } from '@/lib/bmp'

describe('bmp labels', () => {
  it('names a router by its node, then its own name, then its address', () => {
    expect(routerLabel({ nodeLabel: 'border1', name: 'rtr', sourceAddress: '192.0.2.1' })).toBe('border1')
    expect(routerLabel({ nodeLabel: null, name: 'rtr', sourceAddress: '192.0.2.1' })).toBe('rtr')
    expect(routerLabel({ nodeLabel: null, name: null, sourceAddress: '192.0.2.1' })).toBe('192.0.2.1')
  })

  it('tells apart sessions to one address in different VRFs', () => {
    expect(peerLabel({ type: 'global', address: '192.0.2.2', distinguisher: null, tableName: null })).toBe('192.0.2.2')
    expect(peerLabel({ type: 'rd', address: '192.0.2.2', distinguisher: '65000:1', tableName: null })).toBe('192.0.2.2 (65000:1)')
  })

  it('names the table of the router itself', () => {
    expect(peerLabel({ type: 'loc-rib', address: null, distinguisher: null, tableName: null })).toBe('Loc-RIB')
    expect(peerLabel({ type: 'loc-rib', address: null, distinguisher: null, tableName: 'customer-a' })).toBe('Loc-RIB (customer-a)')
  })

  it('shows an AS with its name when one is known', () => {
    expect(asLabel(3356, 'LEVEL3')).toBe('AS3356 LEVEL3')
    expect(asLabel(4200000001, null)).toBe('AS4200000001')
    expect(asLabel(null, null)).toBe('')
  })

  it('labels the RIBs and passes on what it does not know', () => {
    expect(ribLabel('adj-rib-out-post-policy')).toBe('Adj-RIB-Out (post-policy)')
    expect(ribLabel('loc-rib')).toBe('Loc-RIB')
    expect(ribLabel('7')).toBe('7')
    expect(routeRibLabel({ rib: 'loc-rib', safi: 'unicast' })).toBe('Loc-RIB')
    expect(routeRibLabel({ rib: 'loc-rib', safi: 'labeled-unicast' })).toBe('Loc-RIB, labeled unicast')
  })
})

describe('bmpErrorMessage', () => {
  it('shows what the server said about invalid input', () => {
    expect(bmpErrorMessage({ response: { status: 400, data: 'Not an address or prefix: x' }}, 'fallback')).toBe('Not an address or prefix: x')
  })

  it('says when the store is missing', () => {
    expect(bmpErrorMessage({ response: { status: 503 }}, 'fallback')).toBe('The BMP store is not available.')
  })

  it('falls back for anything else', () => {
    expect(bmpErrorMessage(new Error('Network Error'), 'fallback')).toBe('fallback')
    expect(bmpErrorMessage({ response: { status: 500, data: '<html>' }}, 'fallback')).toBe('fallback')
  })
})
