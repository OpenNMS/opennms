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

import { divIcon } from 'leaflet'
import type { DivIcon } from 'leaflet'
import { highestSeverity, severityKey, severityName } from '@/lib/severity'
import type { OnmsSeverityName } from '@/lib/severity'

export type MarkerShape = 'pin' | 'dot'

// The colors come from the .severity-marker--<key> rules in styles/_severity-marks.scss.
// An even width, so the tip is on a whole pixel and sits exactly on the node.
const PIN_PATH = 'M12 0C5.4 0 0 5.4 0 12C0 21.6 12 42 12 42S24 21.6 24 12C24 5.4 18.6 0 12 0Z'

const SHAPES = {
  pin: {
    iconSize: [24, 42] as [number, number],
    // the tip marks the node; a popup opens from the tip too (see the popupopen handler in LeafletMap.vue)
    iconAnchor: [12, 42] as [number, number],
    shapes: `<path d="${PIN_PATH}" class="marker-body"/><circle cx="12" cy="12" r="5" class="marker-dot"/>`
  },
  dot: {
    iconSize: [16, 16] as [number, number],
    iconAnchor: [8, 8] as [number, number],
    shapes: '<circle cx="8" cy="8" r="7" class="marker-body"/>'
  }
}

const HTML_ESCAPES: Record<string, string> = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', '\'': '&#39;' }

const escapeHtml = (text: string): string => text.replace(/[&<>"']/g, char => HTML_ESCAPES[char]!)

/**
 * A Leaflet divIcon holding an SVG marker drawn in the severity's theme colors (no severity means Normal).
 * Leaflet makes the marker a focusable button whose accessible name is the SVG's label, so the label
 * names the node as well as its severity. A new icon each call: a map gets its markers' icons from
 * createSeverityMarkerIcons, which reuses them.
 */
export const severityMarkerIcon = (severity: string | undefined, shape: MarkerShape, nodeLabel: string): DivIcon => {
  const name = severityName(severity ?? 'NORMAL')
  const key = severityKey(severity ?? 'NORMAL')
  const { iconSize, iconAnchor, shapes } = SHAPES[shape]
  const [width, height] = iconSize
  const label = escapeHtml(`${nodeLabel}, ${name} severity`)

  return divIcon({
    // our own class instead of Leaflet's leaflet-div-icon, so there's no white box to undo
    className: `severity-marker severity-marker--${key}`,
    // overflow visible: the shapes touch the viewBox edges, and an inline svg would clip half their stroke
    html: `<svg xmlns="http://www.w3.org/2000/svg" width="${width}" height="${height}" viewBox="0 0 ${width} ${height}" overflow="visible" role="img" aria-label="${label}">${shapes}</svg>`,
    iconSize,
    iconAnchor
  })
}

/** The part of a map marker its icon depends on. */
export interface MarkerIconSource {
  severity?: string
  label: string
}

/** A marker's icon, by its node's severity and label. */
export type MarkerIconLookup = (severity: string | undefined, label: string) => DivIcon

/**
 * The severity marker icons for one map. Each call takes the markers the map shows now and returns their
 * icons. A marker whose node label and severity are unchanged since the last call keeps the same icon, so
 * Vue hands Leaflet the same object and the marker isn't rebuilt. Only the current markers' icons are
 * kept, so the memo never holds more than the map shows.
 */
export const createSeverityMarkerIcons = (shape: MarkerShape): ((markers: Iterable<MarkerIconSource>) => MarkerIconLookup) => {
  const keyOf = (severity: string | undefined, label: string) => `${severityName(severity ?? 'NORMAL')}:${label}`
  let icons = new Map<string, DivIcon>()

  return (markers) => {
    const previous = icons
    const current = new Map<string, DivIcon>()

    for (const { severity, label } of markers) {
      const key = keyOf(severity, label)

      if (!current.has(key)) {
        current.set(key, previous.get(key) ?? severityMarkerIcon(severity, shape, label))
      }
    }
    icons = current

    return (severity, label) => current.get(keyOf(severity, label)) ?? severityMarkerIcon(severity, shape, label)
  }
}

/**
 * A marker cluster's severity: the highest of what its node markers show. A node with no rolled-up
 * severity (no open alarms, or only Cleared ones) shows a Normal pin, so it counts as Normal here too,
 * and Normal ranks above Indeterminate, as it does across one node's alarms.
 */
export const clusterSeverity = (nodeSeverities: Iterable<string | undefined>): OnmsSeverityName =>
  highestSeverity([...nodeSeverities].map(severity => severity ?? 'NORMAL')) ?? 'NORMAL'

const CLUSTER_BADGE_SIZE = 30

/**
 * The Map's marker-cluster icon: a severity badge holding the child count, drawn by the .map-cluster-icon
 * rule in styles/_severity-marks.scss. Leaflet sizes the icon from iconSize and centres it on the cluster
 * (no iconAnchor), and without Leaflet's leaflet-div-icon class there is no white box to undo.
 */
export const clusterBadgeIcon = (severity: string, count: number): DivIcon =>
  divIcon({
    className: 'map-cluster-icon',
    html: `<span class="severity-badge--${severityKey(severity)}">${count}</span>`,
    iconSize: [CLUSTER_BADGE_SIZE, CLUSTER_BADGE_SIZE]
  })
