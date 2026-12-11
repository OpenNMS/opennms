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
import { formatPageTitle, routeTitle } from '@/lib/pageTitle'

describe('formatPageTitle', () => {
  it('puts the item first and the app name last', () => {
    expect(formatPageTitle('router01', 'Node Details')).toBe('router01 | Node Details | OpenNMS Web Console')
  })

  it('skips empty, whitespace, null and undefined segments', () => {
    expect(formatPageTitle('  ', 'Edit MIB File')).toBe('Edit MIB File | OpenNMS Web Console')
    expect(formatPageTitle(null, undefined)).toBe('OpenNMS Web Console')
  })

  it('trims segments', () => {
    expect(formatPageTitle(' web ', 'Threshold Group')).toBe('web | Threshold Group | OpenNMS Web Console')
  })
})

describe('routeTitle', () => {
  it('takes the route meta title, trimmed', () => {
    expect(routeTitle({ meta: { title: ' Map ' }})).toBe('Map')
  })

  it('is undefined when the route has no title', () => {
    expect(routeTitle({ meta: {}})).toBeUndefined()
    expect(routeTitle({ meta: { title: ' ' }})).toBeUndefined()
  })
})
