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
import { joinUserInfo, splitUserInfo } from '@/lib/httpUserInfo'
import { isSecretKey } from '@/lib/securityHelper'

describe('httpUserInfo', () => {
  it('splits at the first colon outside placeholders', () => {
    expect(splitUserInfo('admin:pa:ss')).toEqual({ user: 'admin', password: 'pa:ss' })
    expect(splitUserInfo('${scv:web:username}:${scv:web:password}')).toEqual({ user: '${scv:web:username}', password: '${scv:web:password}' })
    expect(splitUserInfo('admin')).toEqual({ user: 'admin', password: '' })
    expect(splitUserInfo(null)).toEqual({ user: '', password: '' })
  })

  it('joins user and password', () => {
    expect(joinUserInfo('admin', 'secret')).toBe('admin:secret')
    expect(joinUserInfo('admin', '')).toBe('admin')
    expect(joinUserInfo('', 'secret')).toBe(':secret')
    expect(joinUserInfo('', '')).toBeNull()
  })

  it('recognizes the names of credentials', () => {
    expect(isSecretKey('Authorization')).toBe(true)
    expect(isSecretKey('X-API-Key')).toBe(true)
    expect(isSecretKey('Accept')).toBe(false)
    expect(isSecretKey(undefined)).toBe(false)
  })
})
