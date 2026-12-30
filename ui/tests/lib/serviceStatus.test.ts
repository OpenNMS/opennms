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

import { SERVICE_STATUS_COLORS, serviceStatusColorVar, serviceStatusName } from '@/lib/serviceStatus'
import { describe, expect, it } from 'vitest'

describe('serviceStatus', () => {
  // Down is Critical's red, as the legacy pages colored a down service.
  it.each([
    ['up', 'normal', 'Up'],
    ['down', 'critical', 'Down'],
    ['unknown', 'none', 'Unknown']
  ] as const)('gives %s the %s colors and the name %s', (status, colors, name) => {
    expect(SERVICE_STATUS_COLORS[status]).toBe(colors)
    expect(serviceStatusColorVar(status)).toBe(`--onms-severity-${colors}-bg`)
    expect(serviceStatusName(status)).toBe(name)
  })
})
