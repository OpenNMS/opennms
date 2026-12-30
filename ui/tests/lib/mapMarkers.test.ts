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
import { map, marker } from 'leaflet'
import { clusterBadgeIcon, clusterSeverity, createSeverityMarkerIcons, severityMarkerIcon } from '@/lib/mapMarkers'

describe('severityMarkerIcon', () => {
  it('draws a pin in the severity class, named for its node and severity', () => {
    const icon = severityMarkerIcon('MAJOR', 'pin', 'router-1')

    expect(icon.options.className).toBe('severity-marker severity-marker--major')
    expect(icon.options.iconSize).toEqual([24, 42])
    // the tip, at the middle of the even width, sits exactly on the node
    expect(icon.options.iconAnchor).toEqual([12, 42])
    // Leaflet's default [0, 0]: the popup opens from the pin's tip, where LeafletMap's popupopen offset expects it
    expect(icon.options.popupAnchor).toEqual([0, 0])
    expect(icon.options.html).toContain('overflow="visible"')
    expect(icon.options.html).toContain('role="img"')
    // Leaflet makes the marker a focusable button named by this label, so it says which node it is
    expect(icon.options.html).toContain('aria-label="router-1, Major severity"')
    expect(icon.options.html).toContain('class="marker-body"')
    expect(icon.options.html).toContain('<circle cx="12" cy="12" r="5" class="marker-dot"/>')
  })

  it('draws the pin symmetric about its tip', () => {
    const html = severityMarkerIcon('MAJOR', 'pin', 'router-1').options.html as string
    const path = /<path d="([^"]+)"/.exec(html)![1]!
    const xs = [...path.matchAll(/(-?[\d.]+)[ ,](-?[\d.]+)/g)].map(m => Number(m[1]))

    expect(Math.min(...xs)).toBe(0)
    expect(Math.max(...xs)).toBe(24)
    expect(path).toContain('12 42')
  })

  it.each([
    [undefined, 'normal'],
    ['NORMAL', 'normal'],
    ['INDETERMINATE', 'indeterminate'],
    ['CLEARED', 'none']
  ])('maps %s to severity-marker--%s', (severity, key) => {
    expect(severityMarkerIcon(severity, 'pin', 'n').options.className).toContain(`severity-marker--${key}`)
  })

  it('names a node without alarms as Normal', () => {
    expect(severityMarkerIcon(undefined, 'pin', 'n').options.html).toContain('aria-label="n, Normal severity"')
  })

  it('draws a dot with a single circle', () => {
    const icon = severityMarkerIcon('CRITICAL', 'dot', 'n')

    expect(icon.options.iconSize).toEqual([16, 16])
    expect(icon.options.iconAnchor).toEqual([8, 8])
    expect(icon.options.html).toContain('class="marker-body"')
    expect(icon.options.html).toContain('aria-label="n, Critical severity"')
    expect(icon.options.html).not.toContain('marker-dot')
  })

  it('escapes the node label in the markup', () => {
    const html = severityMarkerIcon('MAJOR', 'pin', 'a "b" <c> & d').options.html as string

    expect(html).toContain('aria-label="a &quot;b&quot; &lt;c&gt; &amp; d, Major severity"')
  })

  it('labels CLEARED and unknown severities separately although they share a key', () => {
    const cleared = severityMarkerIcon('CLEARED', 'pin', 'n')
    const bogus = severityMarkerIcon('BOGUS', 'pin', 'n')

    expect(cleared.options.html).toContain('aria-label="n, Cleared severity"')
    expect(bogus.options.html).toContain('aria-label="n, Unknown severity"')
    expect(cleared.options.className).toContain('severity-marker--none')
    expect(bogus.options.className).toContain('severity-marker--none')
  })
})

// one map's icons: memoized for the markers it shows now, and nothing else
describe('createSeverityMarkerIcons', () => {
  it('makes each current marker its icon, in the map\'s shape', () => {
    const iconFor = createSeverityMarkerIcons('dot')([{ severity: 'MAJOR', label: 'a' }])
    const icon = iconFor('MAJOR', 'a')

    expect(icon.options.className).toContain('severity-marker--major')
    expect(icon.options.iconSize).toEqual([16, 16])
    expect(icon.options.html).toContain('aria-label="a, Major severity"')
  })

  it('keeps a marker\'s icon across updates while its node and severity are unchanged', () => {
    const update = createSeverityMarkerIcons('pin')
    const first = update([{ severity: 'MAJOR', label: 'a' }, { label: 'b' }])
    const second = update([{ severity: 'major', label: 'a' }, { severity: undefined, label: 'b' }])

    expect(second('MAJOR', 'a')).toBe(first('MAJOR', 'a'))
    expect(second(undefined, 'b')).toBe(first('NORMAL', 'b'))
  })

  it('makes a new icon when a node\'s severity changes', () => {
    const update = createSeverityMarkerIcons('pin')
    const first = update([{ severity: 'MAJOR', label: 'a' }])
    const second = update([{ severity: 'CRITICAL', label: 'a' }])

    expect(second('CRITICAL', 'a')).not.toBe(first('MAJOR', 'a'))
    expect(second('CRITICAL', 'a').options.className).toContain('severity-marker--critical')
  })

  it('keeps two nodes with the same label and different severities apart', () => {
    const iconFor = createSeverityMarkerIcons('dot')([{ severity: 'MAJOR', label: 'a' }, { severity: 'MINOR', label: 'a' }])

    expect(iconFor('MAJOR', 'a').options.className).toContain('severity-marker--major')
    expect(iconFor('MINOR', 'a').options.className).toContain('severity-marker--minor')
  })

  it('forgets the icons of markers no longer on the map', () => {
    const update = createSeverityMarkerIcons('pin')
    const original = update([{ severity: 'MAJOR', label: 'a' }])('MAJOR', 'a')

    update([{ severity: 'MAJOR', label: 'b' }])

    expect(update([{ severity: 'MAJOR', label: 'a' }])('MAJOR', 'a')).not.toBe(original)
  })

  it('still makes an icon for a marker it wasn\'t given', () => {
    const iconFor = createSeverityMarkerIcons('pin')([])

    expect(iconFor('MINOR', 'z').options.html).toContain('aria-label="z, Minor severity"')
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

// With no stylesheet forcing it, Leaflet itself sizes each icon and offsets it so its anchor sits on the point.
describe('the icons on a real Leaflet marker', () => {
  const iconElement = (icon: ReturnType<typeof clusterBadgeIcon>) => {
    const container = document.createElement('div')
    const leafletMap = map(container).setView([0, 0], 1)
    const element = marker([0, 0], { icon }).addTo(leafletMap).getElement()!

    leafletMap.remove()

    return element
  }

  it('sizes and centres the cluster badge inline, without Leaflet\'s white box class', () => {
    const element = iconElement(clusterBadgeIcon('MAJOR', 7))

    expect([element.style.width, element.style.height]).toEqual(['30px', '30px'])
    expect([element.style.marginLeft, element.style.marginTop]).toEqual(['-15px', '-15px'])
    expect(element.classList.contains('leaflet-div-icon')).toBe(false)
  })

  it('puts the pin\'s tip on the point', () => {
    const element = iconElement(severityMarkerIcon('MAJOR', 'pin', 'n'))

    expect([element.style.width, element.style.height]).toEqual(['24px', '42px'])
    expect([element.style.marginLeft, element.style.marginTop]).toEqual(['-12px', '-42px'])
    expect(element.classList.contains('leaflet-div-icon')).toBe(false)
  })
})
