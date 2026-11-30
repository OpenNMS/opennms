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
import { severityMarkerIcon } from '@/lib/mapMarkers'

describe('severityMarkerIcon', () => {
  it('draws a pin in the severity class with an accessible label', () => {
    const icon = severityMarkerIcon('MAJOR', 'pin')

    expect(icon.options.className).toContain('severity-marker--major')
    expect(icon.options.iconSize).toEqual([25, 42])
    expect(icon.options.iconAnchor).toEqual([12, 42])
    expect(icon.options.popupAnchor).toEqual([1, -34])
    expect(icon.options.html).toContain('role="img"')
    expect(icon.options.html).toContain('aria-label="Major severity"')
    expect(icon.options.html).toContain('class="marker-body"')
    expect(icon.options.html).toContain('class="marker-dot"')
  })

  it.each([
    [undefined, 'normal'],
    ['NORMAL', 'normal'],
    ['INDETERMINATE', 'indeterminate'],
    ['CLEARED', 'none']
  ])('maps %s to severity-marker--%s', (severity, key) => {
    expect(severityMarkerIcon(severity, 'pin').options.className).toContain(`severity-marker--${key}`)
  })

  it('draws a dot with a single circle', () => {
    const icon = severityMarkerIcon('CRITICAL', 'dot')

    expect(icon.options.iconSize).toEqual([16, 16])
    expect(icon.options.iconAnchor).toEqual([8, 8])
    expect(icon.options.html).toContain('class="marker-body"')
    expect(icon.options.html).not.toContain('marker-dot')
  })

  it('returns the same icon for the same key and shape', () => {
    expect(severityMarkerIcon('MINOR', 'pin')).toBe(severityMarkerIcon('minor', 'pin'))
    expect(severityMarkerIcon('MINOR', 'pin')).not.toBe(severityMarkerIcon('MINOR', 'dot'))
  })
})
