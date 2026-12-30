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
import {
  ALL_INTERFACES,
  chooseFlowStep,
  decodeFlowGraphsState,
  dscpLabel,
  encodeFlowGraphsState,
  flowGraphsHash,
  formatBytes,
  formatSi,
  resolveFlowWindow,
  summaryCsv,
  timeLabel,
  toRateData,
  toSankeyData,
  toSummaryTable
} from '@/lib/flowGraphs'
import { FlowSeriesResponse } from '@/types/flow'

const MINUTE = 60_000

describe('flowGraphs', () => {
  describe('flowGraphsHash', () => {
    it('addresses the page of a node, and optionally one interface', () => {
      expect(flowGraphsHash(42)).toBe('#/flowgraphs/42')
      expect(flowGraphsHash(42, 14)).toBe('#/flowgraphs/42?ifIndex=14')
    })
  })

  // The rule of the flow datasource of the Grafana plugin: the range divided by the width.
  describe('chooseFlowStep', () => {
    it('gives one bucket for each pixel of the chart width, with no minimum', () => {
      expect(chooseFlowStep(0, 60 * MINUTE, 1282)).toBe(2808)
      expect(chooseFlowStep(0, 24 * 60 * MINUTE, 1000)).toBe(86400)
      expect(chooseFlowStep(0, MINUTE, 1200)).toBe(50)
    })

    it('uses a default width when the chart has none', () => {
      expect(chooseFlowStep(0, 60 * MINUTE, 0)).toBe(3600)
    })

    it('is never less than one millisecond', () => {
      expect(chooseFlowStep(0, 0, 1000)).toBe(1)
      expect(chooseFlowStep(10, 5, 1000)).toBe(1)
    })
  })

  describe('dscpLabel', () => {
    it.each([
      [0, 'CS0 (0)'],
      [1, 'LE (1)'],
      [10, 'AF11 (10)'],
      [38, 'AF43 (38)'],
      [46, 'EF (46)'],
      [56, 'CS7 (56)'],
      ['8', 'CS1 (8)']
    ])('names %s as %s', (code, label) => {
      expect(dscpLabel(code)).toBe(label)
    })

    it('leaves a code with no standard name as it is', () => {
      expect(dscpLabel(3)).toBe('3')
      expect(dscpLabel('Other')).toBe('Other')
    })
  })

  describe('formatBytes', () => {
    it.each([
      [0, '0.00 B'],
      [999, '999.00 B'],
      [1500, '1.50 kB'],
      [41_951_234, '41.95 MB'],
      [419_233_462, '419.23 MB'],
      [999_999, '1.00 MB']
    ])('formats %s as %s', (value, text) => {
      expect(formatBytes(value)).toBe(text)
    })
  })

  describe('formatSi', () => {
    it.each([
      [0, '0 b/s'],
      [999, '999 b/s'],
      [1234, '1.23 kb/s'],
      [1_234_567, '1.23 Mb/s'],
      [999_999, '1 Mb/s'],
      [-2_500_000_000, '-2.5 Gb/s']
    ])('formats %s as %s', (value, text) => {
      expect(formatSi(value, 'b/s')).toBe(text)
    })

    it('has no number for a value that is not finite', () => {
      expect(formatSi(NaN, 'B')).toBe('N/A')
    })
  })

  describe('toRateData', () => {
    const response = (overrides: Partial<FlowSeriesResponse> = {}): FlowSeriesResponse => ({
      start: 0,
      end: 3 * MINUTE,
      columns: [
        { label: 'https', ingress: true },
        { label: 'https', ingress: false }
      ],
      timestamps: [0, MINUTE, 2 * MINUTE],
      values: [
        [7500, 15000, 'NaN'],
        [750, 0, 1500]
      ],
      ...overrides
    })

    it('gives the In and the Out series of an entry one entry number, and "Other" none', () => {
      const data = toRateData(response({
        columns: [
          { label: 'https', ingress: true },
          { label: 'https', ingress: false },
          { label: 'ssh', ingress: true },
          { label: 'Other', ingress: true }
        ],
        values: [[1, 1, 1], [1, 1, 1], [1, 1, 1], [1, 1, 1]]
      }), 'applications', MINUTE)

      expect(data.series.map(s => [s.label, s.ingress, s.entry])).toEqual([
        ['https', true, 0],
        ['https', false, 0],
        ['ssh', true, 1],
        ['Other', true, -1]
      ])
    })

    it('keeps two conversations that have one label apart', () => {
      const label = '10.0.0.1 <-> 10.0.0.2 : domain'
      const data = toRateData(response({
        columns: [
          { label, ingress: true },
          { label, ingress: false },
          { label, ingress: true },
          { label, ingress: false }
        ],
        values: [[1, 1, 1], [1, 1, 1], [1, 1, 1], [1, 1, 1]]
      }), 'conversations', MINUTE)

      expect(data.series.map(s => [s.label, s.ingress, s.entry])).toEqual([
        [label, true, 0],
        [label, false, 0],
        [`${label} [2]`, true, 1],
        [`${label} [2]`, false, 1]
      ])
    })

    it('does not pair the columns of two conversations that have one label and one direction each', () => {
      const label = '10.0.0.1 <-> 10.0.0.2 : domain'
      const data = toRateData(response({
        columns: [{ label, ingress: false }, { label, ingress: true }, { label, ingress: false }],
        values: [[1, 1, 1], [1, 1, 1], [1, 1, 1]]
      }), 'conversations', MINUTE)

      // The first two columns are one entry: nothing in the response says otherwise. The third
      // column cannot be for that entry, which has its two directions.
      expect(data.series.map(s => [s.label, s.ingress, s.entry])).toEqual([
        [label, false, 0],
        [label, true, 0],
        [`${label} [2]`, false, 1]
      ])
    })

    it('keeps the entry number of a series when a series before it has no traffic', () => {
      const data = toRateData(response({
        columns: [{ label: 'https', ingress: true }, { label: 'ssh', ingress: true }],
        values: [[0, 0, 0], [1, 1, 1]]
      }), 'applications', MINUTE)

      expect(data.series.map(s => [s.label, s.entry])).toEqual([['ssh', 1]])
    })

    it('converts bytes in a bucket to bits per second, with egress below zero', () => {
      const data = toRateData(response(), 'applications', MINUTE)

      // 7500 bytes in 60 seconds is 1000 bits per second.
      expect(data.timestamps).toEqual([0, MINUTE, 2 * MINUTE])
      expect(data.series).toEqual([
        // "NaN" in a returned bucket: there were flows, and none of this series.
        { label: 'https', entry: 0, ingress: true, values: [1000, 2000, 0] },
        { label: 'https', entry: 0, ingress: false, values: [-100, 0, -200] }
      ])
    })

    // The server returns only the buckets that have data. The chart must cover the requested
    // range, as the Resource Graphs do: empty before and after the data, and zero for a bucket
    // with no flows between two buckets that have them.
    it('covers the whole requested range: null outside the returned buckets, zero between them', () => {
      const data = toRateData(response({
        start: 0,
        end: 8 * MINUTE,
        timestamps: [3 * MINUTE, 4 * MINUTE, 6 * MINUTE],
        values: [[7500, 15000, 7500], [0, 0, 0]]
      }), 'applications', MINUTE)

      expect(data.timestamps).toEqual([0, 1, 2, 3, 4, 5, 6, 7].map(n => n * MINUTE))
      expect(data.series[0].values).toEqual([null, null, null, 1000, 2000, 0, 1000, null])
    })

    it('keeps the buckets in step with the ones the server returned', () => {
      const data = toRateData(response({
        start: 10_000,
        end: 10_000 + 4 * MINUTE,
        timestamps: [25_000 + MINUTE, 25_000 + 2 * MINUTE],
        values: [[7500, 7500], [0, 0]]
      }), 'applications', MINUTE)

      expect(data.timestamps).toEqual([25_000, 25_000 + MINUTE, 25_000 + 2 * MINUTE])
      expect(data.series[0].values).toEqual([null, 1000, 1000])
    })

    it('keeps a bucket whose timestamp is a fraction off its place', () => {
      const data = toRateData(response({
        end: 4 * MINUTE,
        timestamps: [0, MINUTE, 3 * MINUTE + 0.4],
        values: [[7500, 7500, 7500], [0, 0, 0]]
      }), 'applications', MINUTE)

      expect(data.series[0].values).toEqual([1000, 1000, 0, 1000])
    })

    it('uses the distance between the timestamps when they do not fit the requested step', () => {
      const data = toRateData(response({ timestamps: [0, 90_000], end: 180_000, values: [[7500, 15000], [0, 0]] }), 'applications', MINUTE)

      // 7500 bytes in 90 seconds.
      expect(data.timestamps).toEqual([0, 90_000])
      expect(data.series[0].values[0]).toBeCloseTo(666.67, 1)
    })

    it('uses the requested step when the response has one timestamp', () => {
      const data = toRateData(response({ timestamps: [0], values: [[7500], [750]] }), 'applications', MINUTE)

      expect(data.series[0].values).toEqual([1000, null, null])
    })

    // The server returns a last bucket that starts at the end of the range and is almost empty.
    it('drops a bucket that ends after the end of the range', () => {
      const data = toRateData(response({ end: 2 * MINUTE + 1 }), 'applications', MINUTE)

      expect(data.timestamps).toEqual([0, MINUTE])
      expect(data.series[1].values).toEqual([-100, 0])
    })

    it('drops a direction that has no traffic', () => {
      const data = toRateData(response({ values: [[7500, 15000, 'NaN'], [0, 0, null]] }), 'applications', MINUTE)

      expect(data.series.map(s => s.ingress)).toEqual([true])
    })

    it('names the series of the dscp dimension', () => {
      const data = toRateData(response({ columns: [{ label: '46', ingress: true }], values: [[1, 1, 1]] }), 'dscp', MINUTE)

      expect(data.series[0].label).toBe('EF (46)')
    })

    it('names the "Other" series of the conversations as the other dimensions do', () => {
      const data = toRateData(
        response({ columns: [{ label: 'Other <-> Other : Other', ingress: true }], values: [[1, 1, 1]] }),
        'conversations',
        MINUTE
      )

      expect(data.series[0].label).toBe('Other')
    })

    it('gives nothing for an empty response', () => {
      expect(toRateData({ start: 0, end: 1, columns: [], timestamps: [], values: [] }, 'hosts', MINUTE))
        .toEqual({ timestamps: [], series: [] })
    })
  })

  describe('toSummaryTable', () => {
    it('keeps a conversation in a location with the name "Other"', () => {
      const response = {
        start: 0,
        end: 1,
        headers: ['Location', 'Protocol', 'Source', 'Dest.', 'Application', 'Bytes In', 'Bytes Out', 'ECN'],
        rows: [['Other', -1, 'Other', 'Other', 'Other', 500, 0, 1], ['Other', 6, '10.0.0.1', '10.0.0.2', 'https', 100, 0, 1]]
      }

      expect(toSummaryTable(response, false).rows.map(row => row.c2)).toEqual(['10.0.0.1'])
    })

    it('leaves the "Other" row out when asked to', () => {
      const response = { start: 0, end: 1, headers: ['Application', 'Bytes In', 'Bytes Out', 'ECN'], rows: [['Other', 500, 0, 1], ['https', 100, 0, 1]] }

      expect(toSummaryTable(response).rows.map(row => row.c0)).toEqual(['Other', 'https'])
      expect(toSummaryTable(response, false).rows.map(row => row.c0)).toEqual(['https'])
    })

    const table = toSummaryTable({
      start: 0,
      end: 1,
      headers: ['Location', 'Protocol', 'Source', 'Dest.', 'Application', 'Bytes In', 'Bytes Out', 'ECN'],
      rows: [
        ['Default', 17, '10.0.0.1', '10.0.0.2', 'https', 926917, null, 1],
        ['Default', 250, '10.0.0.3', '10.0.0.2', null, 'NaN', 12, 9]
      ]
    })

    it('makes one column for each header, with the byte counts marked and "Dest." as a full word', () => {
      expect(table.columns.map(c => c.header))
        .toEqual(['Location', 'Protocol', 'Source', 'Destination', 'Application', 'Bytes In', 'Bytes Out', 'ECN'])
      expect(table.columns.filter(c => c.kind === 'bytes').map(c => c.header)).toEqual(['Bytes In', 'Bytes Out'])
    })

    it('names protocols and ECN codes, and keeps byte counts as numbers', () => {
      expect(Object.values(table.rows[0])).toEqual(['Default', 'UDP', '10.0.0.1', '10.0.0.2', 'https', 926917, 0, 'non-ect / no ce'])
    })

    it('keeps a code it has no name for, and shows a missing value as empty', () => {
      expect(Object.values(table.rows[1])).toEqual(['Default', '250', '10.0.0.3', '10.0.0.2', '', 0, 12, '9'])
    })

    it('leaves the protocol of the "Other" row empty', () => {
      const other = toSummaryTable({
        start: 0, end: 1, headers: ['Location', 'Protocol', 'Bytes In'], rows: [['Other', -1, 5]]
      })

      expect(other.rows[0]).toEqual({ c0: 'Other', c1: '', c2: 5 })
    })

    it('drops an "Other" row that has no traffic', () => {
      const none = toSummaryTable({
        start: 0, end: 1, headers: ['Application', 'Bytes In', 'Bytes Out', 'ECN'], rows: [['https', 0, 0, 1], ['Other', 0, null, 0]]
      })

      expect(none.rows.map(r => r.c0)).toEqual(['https'])
    })

    it('names DSCP values', () => {
      const dscp = toSummaryTable({ start: 0, end: 1, headers: ['DSCP', 'Bytes In'], rows: [['0', 5]] })

      expect(dscp.rows[0]).toEqual({ c0: 'CS0 (0)', c1: 5 })
    })

    it('writes CSV with raw byte counts and quoted text where needed', () => {
      const csv = summaryCsv(toSummaryTable({
        start: 0,
        end: 1,
        headers: ['Application', 'Bytes In'],
        rows: [['a,b "c"', 1500]]
      }))

      expect(csv).toBe('Application,Bytes In\n"a,b ""c""",1500\n')
    })
  })

  describe('toSankeyData', () => {
    const headers = ['Location', 'Protocol', 'Source', 'Dest.', 'Application', 'Bytes In', 'Bytes Out', 'ECN']

    const data = toSankeyData({
      start: 0,
      end: 1,
      headers,
      rows: [
        ['Other', -1, 'Other', 'Other', 'Other', 9000, 1000, 1],
        ['Default', 6, '10.0.0.1', '10.0.0.9', 'https', 600, 400, 1],
        ['Default', 17, '10.0.0.1', '10.0.0.9', 'https', 100, null, 1],
        ['Default', 6, '10.0.0.2', '10.0.0.1', 'ssh', 50, 0, 1],
        ['Default', 1, '10.0.0.3', '10.0.0.9', null, 5, 5, 1],
        ['Default', 6, '10.0.0.4', '10.0.0.9', 'https', 0, 0, 1]
      ]
    })

    // The API gives the hosts in address order, which says nothing. 10.0.0.1 has the largest
    // usage (1150), then 10.0.0.9 (1110), so each is on the left of its conversations with a
    // smaller host, whichever of the two the API gave first.
    it('links the busier host of a conversation to its application, and the application to the other host', () => {
      expect(data.links).toEqual([
        { from: '0:10.0.0.1', to: '1:https', flow: 1100 },
        { from: '1:https', to: '2:10.0.0.9', flow: 1100 },
        { from: '0:10.0.0.1', to: '1:ssh', flow: 50 },
        { from: '1:ssh', to: '2:10.0.0.2', flow: 50 },
        { from: '0:10.0.0.9', to: '1:Unknown', flow: 10 },
        { from: '1:Unknown', to: '2:10.0.0.3', flow: 10 }
      ])
    })

    it('puts the busier host on the right when the sides are swapped', () => {
      const swapped = toSankeyData({ start: 0, end: 1, headers, rows: [
        ['Default', 6, '10.0.0.1', '10.0.0.9', 'https', 600, 400, 1],
        ['Default', 6, '10.0.0.2', '10.0.0.1', 'ssh', 50, 0, 1]
      ] }, true)

      expect(swapped.links).toEqual([
        { from: '0:10.0.0.9', to: '1:https', flow: 1000 },
        { from: '1:https', to: '2:10.0.0.1', flow: 1000 },
        { from: '0:10.0.0.2', to: '1:ssh', flow: 50 },
        { from: '1:ssh', to: '2:10.0.0.1', flow: 50 }
      ])
    })

    it('keeps the order of the API for hosts with equal usage', () => {
      const tie = toSankeyData({ start: 0, end: 1, headers, rows: [['Default', 6, '10.0.0.1', '10.0.0.9', 'https', 5, 0, 1]] })

      expect(tie.links[0].from).toBe('0:10.0.0.1')
    })

    // 10.0.0.9 is the smaller host of one conversation and the busier host of another.
    it('gives a host in both host columns two nodes with one label', () => {
      expect(data.labels['0:10.0.0.9']).toBe('10.0.0.9')
      expect(data.labels['2:10.0.0.9']).toBe('10.0.0.9')
      expect(data.columns).toMatchObject({ '0:10.0.0.9': 0, '1:https': 1, '2:10.0.0.9': 2 })
    })

    it('keeps "Other" out of the diagram and gives its bytes apart', () => {
      expect(data.otherBytes).toBe(10000)
      expect(data.shownBytes).toBe(1160)
      expect(Object.values(data.labels)).not.toContain('Other')
    })

    it('leaves out a conversation with no bytes', () => {
      expect(data.labels['0:10.0.0.4']).toBeUndefined()
    })

    it('gives no links for a summary that is not of conversations', () => {
      expect(toSankeyData({ start: 0, end: 1, headers: ['Host', 'Bytes In'], rows: [['10.0.0.1', 5]] }).links).toEqual([])
    })
  })

  describe('URL state', () => {
    it('has no query for the default page', () => {
      expect(encodeFlowGraphsState(decodeFlowGraphsState({}))).toEqual({})
    })

    it('reads the defaults from an empty query', () => {
      const state = decodeFlowGraphsState({})

      expect(state).toMatchObject({ ifIndex: ALL_INTERFACES, view: 'applications', topN: 10, includeOther: true, dscp: [] })
      expect(state.time.range).toEqual({ unit: 'hours', amount: 24 })
    })

    it('round-trips a selection with a relative range', () => {
      const query = { ifIndex: '14', view: 'hosts', n: '20', other: '1', dscp: '0,46', range: 'days:7' }

      expect(encodeFlowGraphsState(decodeFlowGraphsState(query))).toEqual(query)
    })

    // As the Flow Deep Dive dashboard: "Other" is in the applications view only, unless chosen.
    it('includes Other by default in the applications view only', () => {
      expect(decodeFlowGraphsState({}).includeOther).toBe(true)
      expect(decodeFlowGraphsState({ view: 'hosts' }).includeOther).toBe(false)
      expect(decodeFlowGraphsState({ view: 'conversations' }).includeOther).toBe(false)
      expect(decodeFlowGraphsState({ other: '0' }).includeOther).toBe(false)
      expect(decodeFlowGraphsState({ range: 'years:999999999' }).time).toEqual(decodeFlowGraphsState({}).time)
      expect(decodeFlowGraphsState({ ifIndex: '99999999999999999999' }).ifIndex).toBe(ALL_INTERFACES)
      expect(encodeFlowGraphsState({ ...decodeFlowGraphsState({}), includeOther: false })).toEqual({ other: '0' })
      expect(encodeFlowGraphsState(decodeFlowGraphsState({ view: 'hosts' }))).toEqual({ view: 'hosts' })
    })

    it('has no Include Other choice in the paths view', () => {
      const state = decodeFlowGraphsState({ view: 'paths', other: '1', n: '50' })

      expect(state).toMatchObject({ view: 'paths', includeOther: false, topN: 50 })
      expect(encodeFlowGraphsState(state)).toEqual({ view: 'paths', n: '50' })
    })

    it('keeps the side choice of the paths view, and only there', () => {
      expect(encodeFlowGraphsState(decodeFlowGraphsState({ view: 'paths', swap: '1' }))).toEqual({ view: 'paths', swap: '1' })
      expect(decodeFlowGraphsState({ view: 'hosts', swap: '1' }).swapSides).toBe(false)
      expect(decodeFlowGraphsState({ view: 'paths' }).swapSides).toBe(false)
    })

    it('round-trips an absolute range', () => {
      const query = { start: '1700000000', end: '1700003600' }
      const state = decodeFlowGraphsState(query)

      expect(state.time.range).toBeUndefined()
      expect(encodeFlowGraphsState(state)).toEqual(query)
    })

    it('ignores values that are not valid', () => {
      const state = decodeFlowGraphsState({
        ifIndex: 'eth0', view: 'ports', n: '7', dscp: '64,x,8', range: 'eons:2', start: '10', end: '5'
      })

      expect(state).toMatchObject({ ifIndex: ALL_INTERFACES, view: 'applications', topN: 10, dscp: [8] })
      expect(state.time.range).toEqual({ unit: 'hours', amount: 24 })
    })
  })

  describe('time', () => {
    it('labels a preset with its name and anything else as custom', () => {
      expect(timeLabel(decodeFlowGraphsState({ range: 'days:7' }).time)).toBe('Last week')
      expect(timeLabel(decodeFlowGraphsState({ range: 'hours:3' }).time)).toBe('Last 3 hours')
      expect(timeLabel({ startTime: 1, endTime: 2, format: 'hours' })).toBe('Custom Time')
    })

    it('resolves a relative range against the clock at the time of the call', () => {
      const time = decodeFlowGraphsState({ range: 'hours:1' }).time
      const now = new Date(2_000_000_000_000)

      expect(resolveFlowWindow(time, now)).toEqual({ start: 2_000_000_000_000 - 3_600_000, end: 2_000_000_000_000 })
    })

    it('gives an absolute range in milliseconds', () => {
      expect(resolveFlowWindow({ startTime: 100, endTime: 200, format: 'hours' })).toEqual({ start: 100_000, end: 200_000 })
    })
  })
})
