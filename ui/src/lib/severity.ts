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

import type { OnmsTagSeverity } from '@opennms/onms-ui'

export type OnmsSeverityName = 'INDETERMINATE' | 'CLEARED' | 'NORMAL' | 'WARNING' | 'MINOR' | 'MAJOR' | 'CRITICAL'

/** Alarm severities as OpenNMS names them (OnmsSeverity), lowest to highest: the position plus 1 is the severity's id. */
export const ONMS_SEVERITIES: readonly OnmsSeverityName[] =
  ['INDETERMINATE', 'CLEARED', 'NORMAL', 'WARNING', 'MINOR', 'MAJOR', 'CRITICAL']

/** The severities that need attention: Warning and above, lowest first. */
export const PROBLEM_SEVERITIES: readonly OnmsSeverityName[] = ONMS_SEVERITIES.slice(ONMS_SEVERITIES.indexOf('WARNING'))

const nameOf = (severity: string | null | undefined): OnmsSeverityName | undefined => {
  const upper = (severity ?? '').toUpperCase()

  return ONMS_SEVERITIES.find(name => name === upper)
}

/**
 * The severities with colors of their own (the --onms-severity-<key>-bg/-fg tokens, which
 * severityColorVar names too). Every other severity (cleared, one that is unknown or missing) is
 * `none`, which is grey. SeverityIcon draws each key's symbol, and gives Cleared one of its own.
 */
export type SeverityKey = 'none' | 'indeterminate' | 'normal' | 'warning' | 'minor' | 'major' | 'critical'

const KEYS = ['indeterminate', 'normal', 'warning', 'minor', 'major', 'critical'] as const

/** The look for a severity name, in any case; `none` for one with no look of its own. */
export const severityKey = (severity: string | null | undefined): SeverityKey => {
  const key = (severity ?? '').toLowerCase()

  return KEYS.find(k => k === key) ?? 'none'
}

/** Whether the severity, in any case, is Cleared. */
export const isClearedSeverity = (severity: string | null | undefined): boolean => nameOf(severity) === 'CLEARED'

/** A severity name for people to read, for example "Major"; "Unknown" for one OpenNMS does not have. */
export const severityName = (severity: string | null | undefined): string => {
  const name = nameOf(severity)

  return name === undefined ? 'Unknown' : name.charAt(0) + name.slice(1).toLowerCase()
}

/** The OnmsSeverity id for a severity name, in any case, for example 6 for MAJOR; undefined for an unknown one. */
export const severityId = (severity: string | null | undefined): number | undefined => {
  const name = nameOf(severity)

  return name === undefined ? undefined : ONMS_SEVERITIES.indexOf(name) + 1
}

/** The OnmsSeverity id (1-7) for a severity name, in any case; 0 for an unknown or missing one. */
export const severityRank = (severity: string | null | undefined): number => severityId(severity) ?? 0

// The order highestSeverity picks in: Cleared is a resolved state, so it ranks below Indeterminate,
// unlike in the OnmsSeverity ids (Indeterminate 1, Cleared 2). A mix of the two shows Indeterminate.
const showRank = (name: OnmsSeverityName): number => (name === 'CLEARED' ? 0 : severityRank(name))

/**
 * The highest of the severities to show for a group (a node's alarms, a user's notifications), as an
 * upper-case name; undefined when none is a severity OpenNMS has. Cleared ranks lowest.
 */
export const highestSeverity = (severities: Iterable<string | null | undefined>): OnmsSeverityName | undefined => {
  let highest: OnmsSeverityName | undefined

  for (const severity of severities) {
    const name = nameOf(severity)

    if (name !== undefined && (highest === undefined || showRank(name) > showRank(highest))) {
      highest = name
    }
  }

  return highest
}

/**
 * The highest severity of a group that is a state to show: Cleared is skipped, like a severity OpenNMS
 * does not have; undefined when nothing is left. Used to roll a node's alarms up to one color.
 */
export const rollUpSeverity = (severities: Iterable<string | null | undefined>): OnmsSeverityName | undefined =>
  highestSeverity([...severities].filter(severity => !isClearedSeverity(severity)))

/** The part of an alarm that rolls up per node. */
export interface NodeSeverityAlarm {
  nodeId?: number
  severity?: string
}

/**
 * Each key's rolled-up severity, grouping the alarms by `keyOf` (a node id, a node label): the one place
 * a group of alarms becomes one severity. Alarms with no key or no severity, and keys with nothing to
 * show, are left out.
 */
export const aggregateSeveritiesBy = <A extends { severity?: string | null }, K>(
  alarms: Iterable<A>,
  keyOf: (alarm: A) => K | null | undefined
): Map<K, OnmsSeverityName> => {
  const severitiesByKey = new Map<K, string[]>()

  for (const alarm of alarms) {
    const key = keyOf(alarm)

    if (key != null && alarm.severity) {
      const list = severitiesByKey.get(key)

      if (list) {
        list.push(alarm.severity)
      } else {
        severitiesByKey.set(key, [alarm.severity])
      }
    }
  }

  const result = new Map<K, OnmsSeverityName>()

  for (const [key, severities] of severitiesByKey) {
    const rolled = rollUpSeverity(severities)

    if (rolled !== undefined) {
      result.set(key, rolled)
    }
  }

  return result
}

/** Node id -> the alarms' rolled-up severity; alarms with no node id, and nodes with nothing to show, are left out. */
export const aggregateNodeSeverities = (alarms: NodeSeverityAlarm[]): Record<number, OnmsSeverityName> =>
  Object.fromEntries(aggregateSeveritiesBy(alarms, alarm => alarm.nodeId))

/** Whether the severity is Warning or above. */
export const isProblemSeverity = (severity: string | null | undefined): boolean => {
  const name = nameOf(severity)

  return name !== undefined && PROBLEM_SEVERITIES.includes(name)
}

const SEVERITY_TAGS: Record<OnmsSeverityName, OnmsTagSeverity> = {
  CRITICAL: 'danger',
  MAJOR: 'danger',
  MINOR: 'warn',
  WARNING: 'warn',
  NORMAL: 'success',
  CLEARED: 'success',
  INDETERMINATE: 'secondary'
}

/** The tag color for an event, alarm or notification severity (any case); grey for one OpenNMS does not have. */
export const severityTag = (severity: string | null | undefined): OnmsTagSeverity => {
  const name = nameOf(severity)

  return name === undefined ? 'secondary' : SEVERITY_TAGS[name]
}

/**
 * The CSS custom property that holds the severity's color: the same --onms-severity-<key>-bg token the
 * icons, badges and markers fill with, so the grey `none` one for Cleared and an unknown or missing severity.
 */
export const severityColorVar = (severity: string | null | undefined): string =>
  `--onms-severity-${severityKey(severity)}-bg`

/** The CSS class that tints a panel for the severity; undefined for an unknown or missing one. */
export const severityTintClass = (severity: string | null | undefined): string | undefined => {
  const name = nameOf(severity)

  return name === undefined ? undefined : `severity-tint--${name.toLowerCase()}`
}
