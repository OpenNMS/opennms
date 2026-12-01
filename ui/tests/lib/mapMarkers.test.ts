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
import { clusterBadgeIcon, clusterSeverity, severityMarkerIcon } from '@/lib/mapMarkers'

describe('severityMarkerIcon', () => {
  it('draws a pin in the severity class with an accessible label', () => {
    const icon = severityMarkerIcon('MAJOR', 'pin')

    expect(icon.options.className).toContain('severity-marker--major')
    expect(icon.options.iconSize).toEqual([25, 42])
    expect(icon.options.iconAnchor).toEqual([12, 42])
    // Leaflet's default [0, 0]: the popup opens from the pin's tip, where LeafletMap's popupopen offset expects it
    expect(icon.options.popupAnchor).toEqual([0, 0])
    expect(icon.options.html).toContain('overflow="visible"')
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

  it('labels CLEARED and unknown severities separately although they share a key', () => {
    const cleared = severityMarkerIcon('CLEARED', 'pin')
    const bogus = severityMarkerIcon('BOGUS', 'pin')

    expect(cleared.options.html).toContain('aria-label="Cleared severity"')
    expect(bogus.options.html).toContain('aria-label="Unknown severity"')
    expect(cleared.options.className).toContain('severity-marker--none')
    expect(bogus.options.className).toContain('severity-marker--none')
  })
})

describe('clusterBadgeIcon', () => {
  it('uses a dedicated class and a severity badge span holding the count', () => {
    const icon = clusterBadgeIcon('MAJOR', 7)

    expect(icon.options.className).toBe('map-cluster-icon')
    expect(icon.options.html).toBe('<span class="severity-badge--major">7</span>')
  })

  // Leaflet sets the size inline and centres an icon without an iconAnchor, so no CSS has to force either
  it('is 30px square and centred on the cluster', () => {
    const icon = clusterBadgeIcon('MAJOR', 7)

    expect(icon.options.iconSize).toEqual([30, 30])
    expect(icon.options.iconAnchor).toBeUndefined()
  })
})

// a cluster shows the highest of what its markers show, and a node with no alarms shows a Normal pin
describe('clusterSeverity', () => {
  it('counts a node without alarms as Normal, which ranks above Indeterminate', () => {
    expect(clusterSeverity([undefined, 'INDETERMINATE'])).toBe('NORMAL')
    expect(clusterSeverity(['NORMAL', 'INDETERMINATE'])).toBe('NORMAL')
  })

  it('shows Indeterminate when every node is Indeterminate', () => {
    expect(clusterSeverity(['INDETERMINATE', 'INDETERMINATE'])).toBe('INDETERMINATE')
  })

  it('shows the highest severity of its nodes', () => {
    expect(clusterSeverity([undefined, 'MINOR', 'MAJOR', 'INDETERMINATE'])).toBe('MAJOR')
  })

  it('shows Normal when no node has alarms, or for an empty cluster', () => {
    expect(clusterSeverity([undefined, undefined])).toBe('NORMAL')
    expect(clusterSeverity([])).toBe('NORMAL')
  })
})
