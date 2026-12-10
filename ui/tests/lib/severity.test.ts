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

import {
  aggregateNodeSeverities,
  aggregateSeveritiesBy,
  highestSeverity,
  isClearedSeverity,
  isProblemSeverity,
  PROBLEM_SEVERITIES,
  rollUpSeverity,
  severityColorVar,
  severityId,
  severityKey,
  severityName,
  severityRank,
  severityTag,
  severityTintClass
} from '@/lib/severity'
import { describe, expect, it } from 'vitest'

describe('severity', () => {
  describe('severityKey', () => {
    it.each([
      ['CRITICAL', 'critical'],
      ['major', 'major'],
      ['Minor', 'minor'],
      ['WARNING', 'warning'],
      ['NORMAL', 'normal'],
      ['Indeterminate', 'indeterminate']
    ])('gives %s the look %s, in any case', (severity, key) => {
      expect(severityKey(severity)).toBe(key)
    })

    it.each(['CLEARED', 'BOGUS', '', null, undefined])('gives %s no look of its own', (severity) => {
      expect(severityKey(severity)).toBe('none')
    })
  })

  describe('isClearedSeverity', () => {
    it.each(['CLEARED', 'cleared', 'Cleared'])('is true for %s', (severity) => {
      expect(isClearedSeverity(severity)).toBe(true)
    })

    it.each(['NORMAL', 'BOGUS', '', null, undefined])('is false for %s', (severity) => {
      expect(isClearedSeverity(severity)).toBe(false)
    })
  })

  describe('severityName', () => {
    it.each([
      ['CRITICAL', 'Critical'],
      ['major', 'Major'],
      ['INDETERMINATE', 'Indeterminate'],
      ['Cleared', 'Cleared']
    ])('names %s %s', (severity, name) => {
      expect(severityName(severity)).toBe(name)
    })

    it.each(['BOGUS', '', null, undefined])('names %s Unknown', (severity) => {
      expect(severityName(severity)).toBe('Unknown')
    })
  })

  describe('severityId', () => {
    it.each([
      ['INDETERMINATE', 1],
      ['CLEARED', 2],
      ['NORMAL', 3],
      ['WARNING', 4],
      ['minor', 5],
      ['Major', 6],
      ['CRITICAL', 7]
    ])('gives %s the id %i', (severity, id) => {
      expect(severityId(severity)).toBe(id)
    })

    it.each(['BOGUS', '', null, undefined])('gives %s no id', (severity) => {
      expect(severityId(severity)).toBeUndefined()
    })
  })

  describe('severityRank', () => {
    it.each([
      ['indeterminate', 1],
      ['CLEARED', 2],
      ['Critical', 7],
      [null, 0],
      [undefined, 0],
      ['FOO', 0]
    ])('ranks %s as %i', (severity, rank) => {
      expect(severityRank(severity)).toBe(rank)
    })
  })

  describe('highestSeverity', () => {
    it('picks the highest, upper-case', () => {
      expect(highestSeverity(['normal', 'MAJOR', 'warning'])).toBe('MAJOR')
      expect(highestSeverity(['INDETERMINATE', 'CLEARED'])).toBe('INDETERMINATE')
      expect(highestSeverity(['CLEARED', 'INDETERMINATE'])).toBe('INDETERMINATE')
      expect(highestSeverity(['CLEARED', 'cleared'])).toBe('CLEARED')
      expect(highestSeverity(['CLEARED', 'NORMAL'])).toBe('NORMAL')
      expect(highestSeverity(['INDETERMINATE'])).toBe('INDETERMINATE')
      expect(highestSeverity(new Set(['minor', 'critical']))).toBe('CRITICAL')
    })

    it('is undefined when nothing is recognized', () => {
      expect(highestSeverity([])).toBeUndefined()
      expect(highestSeverity([null, 'FOO'])).toBeUndefined()
    })
  })

  describe('problem severities', () => {
    it('lists WARNING up to CRITICAL', () => {
      expect(PROBLEM_SEVERITIES).toEqual(['WARNING', 'MINOR', 'MAJOR', 'CRITICAL'])
    })

    it.each([['warning', true], ['NORMAL', false], ['INDETERMINATE', false], [undefined, false]])('%s -> %s', (severity, problem) => {
      expect(isProblemSeverity(severity)).toBe(problem)
    })
  })

  describe('severityTag', () => {
    it.each([
      ['CRITICAL', 'danger'],
      ['Major', 'danger'],
      ['minor', 'warn'],
      ['WARNING', 'warn'],
      ['NORMAL', 'success'],
      ['CLEARED', 'success'],
      ['INDETERMINATE', 'secondary'],
      ['FOO', 'secondary'],
      [undefined, 'secondary']
    ])('%s -> %s', (severity, tag) => {
      expect(severityTag(severity)).toBe(tag)
    })
  })

  describe('severityColorVar', () => {
    it('names the same --onms-severity-<key>-bg token the icons, badges and markers use', () => {
      expect(severityColorVar('Critical')).toBe('--onms-severity-critical-bg')
      expect(severityColorVar('normal')).toBe('--onms-severity-normal-bg')
      expect(severityColorVar('INDETERMINATE')).toBe('--onms-severity-indeterminate-bg')
      expect(severityColorVar('CLEARED')).toBe('--onms-severity-none-bg')
      expect(severityColorVar('FOO')).toBe('--onms-severity-none-bg')
      expect(severityColorVar(null)).toBe('--onms-severity-none-bg')
    })
  })

  describe('severityTintClass', () => {
    it('names the tint class', () => {
      expect(severityTintClass('MAJOR')).toBe('severity-tint--major')
      expect(severityTintClass('FOO')).toBeUndefined()
    })
  })
})

describe('rollUpSeverity', () => {
  it.each([
    [['MINOR', 'critical'], 'CRITICAL'],
    [['CLEARED'], undefined],
    [['INDETERMINATE', 'CLEARED'], 'INDETERMINATE'],
    [['BOGUS', undefined], undefined],
    [[], undefined]
  ])('rolls %j up to %s', (severities, expected) => {
    expect(rollUpSeverity(severities)).toBe(expected)
  })
})

describe('aggregateSeveritiesBy', () => {
  it('groups by any key and rolls each group up with the shared rule', () => {
    const result = aggregateSeveritiesBy([
      { label: 'a', severity: 'minor' },
      { label: 'a', severity: 'CRITICAL' },
      { label: 'b', severity: 'CLEARED' },
      { label: 'c', severity: 'INDETERMINATE' },
      { label: undefined, severity: 'MAJOR' },
      { label: 'd', severity: null }
    ], alarm => alarm.label)

    expect([...result]).toEqual([['a', 'CRITICAL'], ['c', 'INDETERMINATE']])
  })
})

describe('aggregateNodeSeverities', () => {
  it('rolls alarms up to the highest severity per node id', () => {
    expect(aggregateNodeSeverities([
      { nodeId: 1, severity: 'WARNING' },
      { nodeId: 1, severity: 'major' },
      { nodeId: 1, severity: 'MINOR' },
      { nodeId: 2, severity: 'NORMAL' }
    ])).toEqual({ 1: 'MAJOR', 2: 'NORMAL' })
  })

  it('skips alarms with no node id or no severity', () => {
    expect(aggregateNodeSeverities([
      { severity: 'CRITICAL' },
      { nodeId: 3 },
      { nodeId: 4, severity: 'MINOR' }
    ])).toEqual({ 4: 'MINOR' })
  })

  it('ignores a cleared alarm, in any case, but keeps a real severity beside it', () => {
    expect(aggregateNodeSeverities([{ nodeId: 7, severity: 'CLEARED' }, { nodeId: 8, severity: 'Cleared' }])).toEqual({})
    expect(aggregateNodeSeverities([
      { nodeId: 7, severity: 'CLEARED' },
      { nodeId: 7, severity: 'MINOR' }
    ])).toEqual({ 7: 'MINOR' })
  })
})
