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

import { describe, expect, test } from 'vitest'
import {
  compareIpAddressBytes,
  countInterfacesForNodes,
  getInterfaceListMode,
  getInterfaceRowsForNode,
  InterfaceListMode
} from '@/components/Nodes/hooks/useInterfaceListing'
import { ipInterfaceRoute } from '@/lib/ipInterfaceRoute'
import { IF_INDEX_NOT_FOUND_TOOLTIP, snmpInterfaceRoute } from '@/lib/snmpInterfaceRoute'
import { normalizeMacSearch } from '@/lib/macAddress'
import { useNodeQuery } from '@/lib/nodeQuery'
import { IpInterface, MatchType, NodeQueryFilter, SnmpInterface } from '@/types'

const { getDefaultNodeQueryFilter } = useNodeQuery()

const makeIp = (overrides: Partial<IpInterface>): IpInterface => ({
  id: '1',
  ipAddress: '192.168.1.1',
  isManaged: '',
  ifIndex: '1',
  isDown: false,
  lastCapsdPoll: 0,
  lastEgressFlow: null,
  lastIngressFlow: null,
  monitoredServiceCount: 0,
  nodeId: 1,
  snmpInterface: undefined as unknown as SnmpInterface,
  snmpPrimary: '',
  hostName: '',
  ...overrides
} as unknown as IpInterface)

const makeSnmp = (overrides: Partial<SnmpInterface>): SnmpInterface => ({
  collect: true,
  collectFlag: 'C',
  collectionUserSpecified: false,
  hasEgressFlows: false,
  hasFlows: false,
  hasIngressFlows: false,
  id: 1,
  ifAdminStatus: 1,
  ifAlias: null,
  ifDescr: null,
  ifIndex: 1,
  ifName: null,
  ifOperStatus: 1,
  ifSpeed: 0,
  ifType: 6,
  lastCapsdPoll: 0,
  lastEgressFlow: null,
  lastIngressFlow: null,
  lastSnmpPoll: 0,
  physAddr: null,
  poll: true,
  ...overrides
} as unknown as SnmpInterface)

describe('useInterfaceListing', () => {
  describe('getInterfaceListMode', () => {
    test('returns default mode for an unfiltered query', () => {
      const filter = getDefaultNodeQueryFilter()
      expect(getInterfaceListMode(filter)).toEqual({ mode: 'default' })
    })

    test('returns maclike mode when macAddress is set', () => {
      const filter: NodeQueryFilter = { ...getDefaultNodeQueryFilter(), macAddress: 'AA:BB:CC:DD:EE:FF' }
      expect(getInterfaceListMode(filter)).toEqual({ mode: 'maclike', mac: 'AA:BB:CC:DD:EE:FF' })
    })

    test('snmpParm takes priority over maclike, matching legacy DefaultNodeListService', () => {
      // DefaultNodeListService#createModelForNodes checks hasSnmpParm() before hasMaclike(),
      // so when both filters are set the legacy JSP showed the SNMP-attribute matches.
      const filter: NodeQueryFilter = getDefaultNodeQueryFilter()
      filter.macAddress = 'aabbccddeeff'
      filter.extendedSearch.snmpParams!.snmpIfAlias = 'uplink'
      expect(getInterfaceListMode(filter)).toEqual({ mode: 'snmpParm', attr: 'ifAlias', value: 'uplink', matchType: 'equals' })
    })

    test('maclike applies when SNMP parm fields fall through (multiple set)', () => {
      // Legacy fell into the maclike branch whenever the snmpParm branch didn't apply; with
      // more than one SNMP field populated the snmpParm mode is skipped, so maclike wins.
      const filter: NodeQueryFilter = getDefaultNodeQueryFilter()
      filter.macAddress = 'aabbccddeeff'
      filter.extendedSearch.snmpParams!.snmpIfAlias = 'uplink'
      filter.extendedSearch.snmpParams!.snmpIfName = 'eth0'
      expect(getInterfaceListMode(filter)).toEqual({ mode: 'maclike', mac: 'aabbccddeeff' })
    })

    test.each([
      ['snmpIfAlias', 'ifAlias' as const],
      ['snmpIfName', 'ifName' as const],
      ['snmpIfDescription', 'ifDescr' as const]
    ])('returns snmpParm mode for %s (equals, default/undefined match type)', (field, attr) => {
      // Undefined snmpMatchType MUST resolve to 'equals' here, matching buildSnmpQuery
      // (lib/nodeQuery.ts) and parseSnmpParmParams (lib/nodeQueryStringParser.ts), both of which default
      // undefined to an exact-match FIQL query. If this instead defaulted to 'contains', the
      // expanded interfaces panel would show interfaces that didn't actually qualify the node
      // under the (exact-match) filter used to select which nodes appear at all.
      const filter: NodeQueryFilter = getDefaultNodeQueryFilter()
      ;(filter.extendedSearch.snmpParams as any)[field] = 'uplink'
      expect(getInterfaceListMode(filter)).toEqual({ mode: 'snmpParm', attr, value: 'uplink', matchType: 'equals' })
    })

    test('returns snmpParm mode with equals matchType when snmpMatchType is Equals', () => {
      const filter: NodeQueryFilter = getDefaultNodeQueryFilter()
      filter.extendedSearch.snmpParams!.snmpIfName = 'eth0'
      filter.extendedSearch.snmpParams!.snmpMatchType = MatchType.Equals
      expect(getInterfaceListMode(filter)).toEqual({ mode: 'snmpParm', attr: 'ifName', value: 'eth0', matchType: 'equals' })
    })

    test('returns snmpParm mode with contains matchType when snmpMatchType is Contains', () => {
      const filter: NodeQueryFilter = getDefaultNodeQueryFilter()
      filter.extendedSearch.snmpParams!.snmpIfName = 'eth0'
      filter.extendedSearch.snmpParams!.snmpMatchType = MatchType.Contains
      expect(getInterfaceListMode(filter)).toEqual({ mode: 'snmpParm', attr: 'ifName', value: 'eth0', matchType: 'contains' })
    })

    test('falls back to default mode when multiple SNMP fields are set', () => {
      const filter: NodeQueryFilter = getDefaultNodeQueryFilter()
      filter.extendedSearch.snmpParams!.snmpIfName = 'eth0'
      filter.extendedSearch.snmpParams!.snmpIfAlias = 'uplink'
      expect(getInterfaceListMode(filter)).toEqual({ mode: 'default' })
    })

    test('blank/whitespace-only field values do not trigger a mode', () => {
      const filter: NodeQueryFilter = getDefaultNodeQueryFilter()
      filter.macAddress = '   '
      filter.extendedSearch.snmpParams!.snmpIfName = '  '
      expect(getInterfaceListMode(filter)).toEqual({ mode: 'default' })
    })

    // A non-blank macAddress that normalizes to '' (every character stripped by
    // normalizeMacSearch) must NOT enter maclike mode: filterMaclikeModeSnmp's
    // `physAddr.includes('')` would then match every SNMP interface on every node, while
    // buildMaclikeQuery (lib/nodeQuery.ts) already treats the same value as "no maclike filter at
    // all" and applies no node-narrowing. If getInterfaceListMode disagreed, the client-side panel
    // would show every interface as "matching" a filter the server never actually narrowed by.
    test.each([
      ['--', '--'],
      ['::', '::'],
      ['punctuation only', '...---'],
      ['just whitespace-like separators', '  --  ']
    ])('a macAddress that normalizes to empty (%s) resolves to default mode, not maclike', (_title, mac) => {
      const filter: NodeQueryFilter = { ...getDefaultNodeQueryFilter(), macAddress: mac }
      expect(getInterfaceListMode(filter)).toEqual({ mode: 'default' })
    })

    test('a macAddress that still normalizes non-empty (valid partial MAC) still enters maclike mode', () => {
      const filter: NodeQueryFilter = { ...getDefaultNodeQueryFilter(), macAddress: 'aa--bb' }
      expect(getInterfaceListMode(filter)).toEqual({ mode: 'maclike', mac: 'aa--bb' })
    })
  })

  describe('default mode rows', () => {
    const mode: InterfaceListMode = { mode: 'default' }

    test('excludes isManaged D and 0.0.0.0, includes the rest', () => {
      const ips = [
        makeIp({ id: '1', ipAddress: '192.168.1.1', isManaged: '' }),
        makeIp({ id: '2', ipAddress: '10.0.0.5', isManaged: 'D' }),
        makeIp({ id: '3', ipAddress: '0.0.0.0', isManaged: '' }),
        makeIp({ id: '4', ipAddress: '10.0.0.9', isManaged: null })
      ]
      const rows = getInterfaceRowsForNode('7', mode, ips, [])
      expect(rows.map(r => r.key)).toEqual(['ip-4', 'ip-1'])
    })

    test('sorts by IP address bytes ascending, not lexicographically', () => {
      const ips = [
        makeIp({ id: 'a', ipAddress: '192.168.1.1' }),
        makeIp({ id: 'b', ipAddress: '10.0.0.2' }),
        makeIp({ id: 'c', ipAddress: '9.0.0.1' })
      ]
      const rows = getInterfaceRowsForNode('1', mode, ips, [])
      expect(rows.map(r => r.label)).toEqual(['9.0.0.1', '10.0.0.2', '192.168.1.1'])
    })

    test('sorts IPv4 addresses before IPv6 addresses', () => {
      const ips = [
        makeIp({ id: 'a', ipAddress: '::1' }),
        makeIp({ id: 'b', ipAddress: '192.168.1.1' }),
        makeIp({ id: 'c', ipAddress: 'fe80::1' })
      ]
      const rows = getInterfaceRowsForNode('1', mode, ips, [])
      expect(rows.map(r => r.label)).toEqual(['192.168.1.1', '::1', 'fe80::1'])
    })

    test('row shape: label = ipAddress, no suffix, to, key', () => {
      const ips = [makeIp({ id: '42', ipAddress: '192.168.1.1' })]
      const rows = getInterfaceRowsForNode('9', mode, ips, [])
      expect(rows).toEqual([
        { key: 'ip-42', label: '192.168.1.1', to: ipInterfaceRoute('9', '192.168.1.1') }
      ])
    })
  })

  describe('compareIpAddressBytes: IPv4-mapped/-compatible IPv6 addresses', () => {
    // The dotted-quad tail of an IPv4-mapped address (e.g. '::ffff:192.168.1.1') must expand into
    // its two embedded hextets before byte comparison, not fall through to
    // parseInt('192.168.1.1', 16) (NaN) or similar garbage -- this is sort order only, no display
    // impact, but a garbage parse would make the ordering arbitrary rather than reflecting the
    // embedded IPv4 value.
    test('orders two IPv4-mapped addresses by their embedded IPv4 value', () => {
      expect(compareIpAddressBytes('::ffff:192.168.1.1', '::ffff:192.168.1.2')).toBeLessThan(0)
      expect(compareIpAddressBytes('::ffff:192.168.1.2', '::ffff:192.168.1.1')).toBeGreaterThan(0)
      expect(compareIpAddressBytes('::ffff:192.168.1.1', '::ffff:192.168.1.1')).toBe(0)
    })

    test('also handles the fully-written-out (non "::") IPv4-mapped form', () => {
      expect(compareIpAddressBytes('0:0:0:0:0:ffff:192.168.1.1', '0:0:0:0:0:ffff:192.168.1.2')).toBeLessThan(0)
    })

    test('an invalid embedded IPv4 octet makes the address unparseable rather than a garbage match', () => {
      // 999 is not a valid octet: ipv6ToBytes must return null (empty bytes for compare purposes),
      // not parseInt('999.168.1.1', 16) NaN-garbage that could coincidentally compare as equal.
      expect(compareIpAddressBytes('::ffff:999.168.1.1', '::ffff:192.168.1.1')).not.toBe(0)
    })
  })

  describe('maclike mode rows', () => {
    const mac = 'AA:BB-cc'

    test('matches physAddr aabbccddeeff ignoring separators/case, excludes collectFlag D', () => {
      const snmps = [
        makeSnmp({ id: 1, physAddr: 'aabbccddeeff', collectFlag: 'C' }),
        makeSnmp({ id: 2, physAddr: 'aabbccddeeff', collectFlag: 'D' }),
        makeSnmp({ id: 3, physAddr: 'ffeeddccbbaa', collectFlag: 'C' })
      ]
      const mode: InterfaceListMode = { mode: 'maclike', mac }
      const rows = getInterfaceRowsForNode('1', mode, [], snmps)
      expect(rows.map(r => r.key)).toEqual(['snmp-1'])
    })

    // normalizeMacSearch strips ALL non-hex characters (not just ':' and '-'), matching
    // buildMaclikeQuery (lib/nodeQuery.ts) and parseMaclike (lib/nodeQueryStringParser.ts) — a Cisco-style
    // dotted MAC or space-separated octets must match physAddr the same way a colon/dash MAC does.
    test.each([
      ['Cisco-style dotted MAC', 'aabb.ccdd'],
      ['space-separated octets', 'aa bb cc']
    ])('matches physAddr aabbccddeeff for a %s search value', (_title, macValue) => {
      const snmp = makeSnmp({ id: 1, physAddr: 'aabbccddeeff', collectFlag: 'C' })
      const mode: InterfaceListMode = { mode: 'maclike', mac: macValue }
      const rows = getInterfaceRowsForNode('1', mode, [], [snmp])
      expect(rows.map(r => r.key)).toEqual(['snmp-1'])
    })

    test('label falls back: associated IP -> ifName -> ifDescr -> ifIndex:{n}', () => {
      const withIp = makeSnmp({ id: 1, ifIndex: 1, physAddr: 'aabbccddeeff' })
      const withName = makeSnmp({ id: 2, ifIndex: 2, physAddr: 'aabbccddeeff', ifName: 'eth0' })
      const withDescr = makeSnmp({ id: 3, ifIndex: 3, physAddr: 'aabbccddeeff', ifDescr: 'Ethernet0' })
      const withNeither = makeSnmp({ id: 4, ifIndex: 4, physAddr: 'aabbccddeeff' })

      const ips = [makeIp({ id: '100', ipAddress: '10.1.1.1', snmpInterface: withIp })]

      const mode: InterfaceListMode = { mode: 'maclike', mac }
      const rows = getInterfaceRowsForNode('1', mode, ips, [withIp, withName, withDescr, withNeither])

      expect(rows.find(r => r.key === 'snmp-1')?.label).toBe('10.1.1.1')
      expect(rows.find(r => r.key === 'snmp-2')?.label).toBe('eth0')
      expect(rows.find(r => r.key === 'snmp-3')?.label).toBe('Ethernet0')
      expect(rows.find(r => r.key === 'snmp-4')?.label).toBe('ifIndex:4')
    })

    test('links to the ip interface page when associated, otherwise to the SNMP interface page', () => {
      const withIp = makeSnmp({ id: 1, ifIndex: 1, physAddr: 'aabbccddeeff' })
      const withoutIp = makeSnmp({ id: 2, ifIndex: 22, physAddr: 'aabbccddeeff' })
      const ips = [makeIp({ id: '55', ipAddress: '10.1.1.1', snmpInterface: withIp })]

      const mode: InterfaceListMode = { mode: 'maclike', mac }
      const rows = getInterfaceRowsForNode('9', mode, ips, [withIp, withoutIp])

      expect(rows.find(r => r.key === 'snmp-1')).toMatchObject({ to: ipInterfaceRoute('9', '10.1.1.1') })
      expect(rows.find(r => r.key === 'snmp-2')?.to).toEqual(snmpInterfaceRoute('9', 22))
    })

    test('links an interface that was not in the ifTable by its address only', () => {
      const withIp = makeSnmp({ id: 1, ifIndex: -100, physAddr: 'aabbccddeeff' })
      const withoutIp = makeSnmp({ id: 2, ifIndex: -100, physAddr: 'aabbccddeeff', ifName: 'eth0' })
      const ips = [makeIp({ id: '55', ipAddress: '10.1.1.1', snmpInterface: withIp })]

      const rows = getInterfaceRowsForNode('9', { mode: 'maclike', mac }, ips, [withIp, withoutIp])

      const linked = rows.find(r => r.key === 'snmp-1')
      expect(linked?.to).toEqual(ipInterfaceRoute('9', '10.1.1.1'))
      expect(linked?.tooltip).toBeUndefined()
      const unlinked = rows.find(r => r.key === 'snmp-2')
      expect(unlinked?.label).toBe('eth0')
      expect(unlinked?.to).toBeUndefined()
      expect(unlinked?.tooltip).toBe(IF_INDEX_NOT_FOUND_TOOLTIP)
    })

    // An address URL would show the node's first 0.0.0.0 interface, whichever row was clicked.
    test('treats an associated 0.0.0.0 interface as none: named by ifName, linked to the SNMP interface page', () => {
      const snmp = makeSnmp({ id: 1, ifIndex: 9, physAddr: 'aabbccddeeff', ifName: 'eth9' })
      const ips = [makeIp({ id: '55', ipAddress: '0.0.0.0', snmpInterface: snmp })]

      const mode: InterfaceListMode = { mode: 'maclike', mac }
      const [row] = getInterfaceRowsForNode('9', mode, ips, [snmp])

      expect(row.label).toBe('eth9')
      expect(row.to).toEqual(snmpInterfaceRoute('9', 9))
    })

    test('suffix is the physAddr', () => {
      const snmp = makeSnmp({ id: 1, physAddr: 'aabbccddeeff' })
      const mode: InterfaceListMode = { mode: 'maclike', mac }
      const rows = getInterfaceRowsForNode('1', mode, [], [snmp])
      expect(rows[0].suffix).toBe('aabbccddeeff')
    })

    test('excludes null physAddr', () => {
      const snmp = makeSnmp({ id: 1, physAddr: null })
      const mode: InterfaceListMode = { mode: 'maclike', mac }
      const rows = getInterfaceRowsForNode('1', mode, [], [snmp])
      expect(rows).toEqual([])
    })
  })

  describe('snmpParm contains mode rows', () => {
    test('matches case-insensitively', () => {
      const snmp = makeSnmp({ id: 1, ifAlias: 'Uplink-To-Core' })
      const mode: InterfaceListMode = { mode: 'snmpParm', attr: 'ifAlias', value: 'uplink-to-core', matchType: 'contains' }
      const rows = getInterfaceRowsForNode('1', mode, [], [snmp])
      expect(rows.map(r => r.key)).toEqual(['snmp-1'])
    })

    // The panel must use the same rules as the v2 REST search that selected the node:
    // '*' is a wildcard; '%', '_' and '\' are literal (NMS-18294).
    test.each([
      ['* in the middle', 'Gi*1', 'GigabitEthernet0/1', true],
      ['* that matches an empty run', 'Gi*0/1', 'Gi0/1', true],
      ['leading and trailing *', '*Gi*', 'xGiy', true],
      ['* with no match', 'Gi*9', 'GigabitEthernet0/1', false],
      ['literal %', '50%', 'load 50% max', true],
      ['% is not a wildcard', 'Gigabit%0/1', 'GigabitEthernet0/1', false],
      ['literal _', 'Gi0_1', 'port Gi0_1', true],
      ['_ is not a wildcard', 'Gi0_1', 'Gi0X1', false],
      ['literal backslash', 'a\\b', 'xa\\by', true],
      ['regex characters are literal', 'a+b(c)', 'a+b(c)', true],
      ['FIQL characters are literal', 'core,dist;x', 'core,dist;x', true]
    ])('contains: %s', (_title, value, ifName, expected) => {
      const snmp = makeSnmp({ id: 1, ifName })
      const mode: InterfaceListMode = { mode: 'snmpParm', attr: 'ifName', value, matchType: 'contains' }
      const rows = getInterfaceRowsForNode('1', mode, [], [snmp])
      expect(rows.map(r => r.key)).toEqual(expected ? ['snmp-1'] : [])
    })

    test('a literal "." in the search value is escaped and does not act as a wildcard', () => {
      // 'up.link' -> escaped to 'up\.link', which requires a literal '.' character between
      // 'up' and 'link' -- 'uplink' (no separator at all) must NOT match.
      const snmp = makeSnmp({ id: 1, ifDescr: 'uplink' })
      const mode: InterfaceListMode = { mode: 'snmpParm', attr: 'ifDescr', value: 'up.link', matchType: 'contains' }
      const rows = getInterfaceRowsForNode('1', mode, [], [snmp])
      expect(rows).toEqual([])
    })

    test('a literal "." in the search value does match when the literal dot is present', () => {
      const snmp = makeSnmp({ id: 1, ifDescr: 'up.link' })
      const mode: InterfaceListMode = { mode: 'snmpParm', attr: 'ifDescr', value: 'up.link', matchType: 'contains' }
      const rows = getInterfaceRowsForNode('1', mode, [], [snmp])
      expect(rows.map(r => r.key)).toEqual(['snmp-1'])
    })

    test('excludes collectFlag D and null attr values', () => {
      const collected = makeSnmp({ id: 1, ifAlias: 'uplink', collectFlag: 'C' })
      const notCollected = makeSnmp({ id: 2, ifAlias: 'uplink', collectFlag: 'D' })
      const nullAlias = makeSnmp({ id: 3, ifAlias: null })
      const mode: InterfaceListMode = { mode: 'snmpParm', attr: 'ifAlias', value: 'uplink', matchType: 'contains' }
      const rows = getInterfaceRowsForNode('1', mode, [], [collected, notCollected, nullAlias])
      expect(rows.map(r => r.key)).toEqual(['snmp-1'])
    })

    test('suffix is the matched attribute value; label falls back to ifIndex {n} with a space', () => {
      const snmp = makeSnmp({ id: 1, ifIndex: 7, ifAlias: 'uplink' })
      const mode: InterfaceListMode = { mode: 'snmpParm', attr: 'ifAlias', value: 'uplink', matchType: 'contains' }
      const rows = getInterfaceRowsForNode('1', mode, [], [snmp])
      expect(rows[0].suffix).toBe('uplink')
      expect(rows[0].label).toBe('ifIndex 7')
    })
  })

  describe('snmpParm equals mode rows', () => {
    test('matches case-insensitively but not as a substring', () => {
      const exact = makeSnmp({ id: 1, ifName: 'eth0' })
      const substring = makeSnmp({ id: 2, ifName: 'eth01' })
      const mode: InterfaceListMode = { mode: 'snmpParm', attr: 'ifName', value: 'ETH0', matchType: 'equals' }
      const rows = getInterfaceRowsForNode('1', mode, [], [exact, substring])
      expect(rows.map(r => r.key)).toEqual(['snmp-1'])
    })

    test.each([
      ['* is a wildcard', 'gi*1', 'GigabitEthernet0/1', true],
      ['* must still match the full value', 'gi*1', 'GigabitEthernet0/10', false],
      ['literal *', 'a*b', 'a*b', true],
      ['literal %', '50%', '50%', true],
      ['% is not a wildcard', 'Gi%1', 'Gi0/1', false],
      ['literal _', 'Gi0_1', 'gi0_1', true],
      ['_ is not a wildcard', 'Gi0_1', 'Gi0X1', false],
      ['literal backslash', 'a\\b', 'A\\B', true]
    ])('equals: %s', (_title, value, ifName, expected) => {
      const snmp = makeSnmp({ id: 1, ifName })
      const mode: InterfaceListMode = { mode: 'snmpParm', attr: 'ifName', value, matchType: 'equals' }
      const rows = getInterfaceRowsForNode('1', mode, [], [snmp])
      expect(rows.map(r => r.key)).toEqual(expected ? ['snmp-1'] : [])
    })
  })

  describe('normalizeMacSearch', () => {
    test.each([
      ['colons', 'AA:BB:CC:DD:EE:FF', 'aabbccddeeff'],
      ['dashes', 'AA-BB-CC-DD-EE-FF', 'aabbccddeeff'],
      ['dots (Cisco-style)', 'aabb.ccdd.eeff', 'aabbccddeeff'],
      ['spaces', 'aa bb cc dd ee ff', 'aabbccddeeff'],
      ['mixed separators', 'AA:bb-CC.dd ee', 'aabbccddee']
    ])('strips all non-hex characters and lowercases: %s', (_title, input, expected) => {
      expect(normalizeMacSearch(input)).toBe(expected)
    })
  })

  describe('sorting (maclike / snmpParm share SnmpInterfaceComparator)', () => {
    test('sorts by ifName, then ifDescr, then ifIndex, then id (nulls last)', () => {
      const a = makeSnmp({ id: 10, ifName: 'b', physAddr: 'aabbccddeeff' })
      const b = makeSnmp({ id: 11, ifName: 'a', physAddr: 'aabbccddeeff' })
      const c = makeSnmp({ id: 12, ifName: null, ifDescr: 'x', physAddr: 'aabbccddeeff' })
      const d = makeSnmp({ id: 13, ifName: null, ifDescr: null, ifIndex: 1, physAddr: 'aabbccddeeff' })
      const e = makeSnmp({ id: 14, ifName: null, ifDescr: null, ifIndex: 2, physAddr: 'aabbccddeeff' })

      const mode: InterfaceListMode = { mode: 'maclike', mac: 'aabbccddeeff' }
      const rows = getInterfaceRowsForNode('1', mode, [], [a, b, c, d, e])
      expect(rows.map(r => r.key)).toEqual(['snmp-11', 'snmp-10', 'snmp-12', 'snmp-13', 'snmp-14'])
    })

    test('an ifIndex-less interface sorts last among ties on ifName/ifDescr (nulls-last), not NaN-scrambled', () => {
      // ifIndex is typed as required, but real API data can omit it. `a.ifIndex - b.ifIndex`
      // would be NaN here (Array#sort treats a NaN comparator result as an undefined/unstable
      // order), so this must go through the nulls-last numeric compare instead.
      const withIndex = makeSnmp({ id: 20, ifName: null, ifDescr: null, ifIndex: 5, physAddr: 'aabbccddeeff' })
      const withoutIndex = makeSnmp({ id: 21, ifName: null, ifDescr: null, ifIndex: undefined, physAddr: 'aabbccddeeff' })

      const mode: InterfaceListMode = { mode: 'maclike', mac: 'aabbccddeeff' }
      const rows = getInterfaceRowsForNode('1', mode, [], [withoutIndex, withIndex])
      expect(rows.map(r => r.key)).toEqual(['snmp-20', 'snmp-21'])
    })
  })

  describe('countInterfacesForNodes', () => {
    test('sums rows across nodes and tolerates missing map entries', () => {
      const ipMap = new Map<string, IpInterface[]>()
      ipMap.set('1', [makeIp({ id: '1', ipAddress: '10.0.0.1' }), makeIp({ id: '2', ipAddress: '10.0.0.2' })])
      ipMap.set('2', [makeIp({ id: '3', ipAddress: '10.0.0.3' })])
      // node '3' intentionally absent from ipMap

      const snmpMap = new Map<string, SnmpInterface[]>()

      const mode: InterfaceListMode = { mode: 'default' }
      const total = countInterfacesForNodes(['1', '2', '3'], mode, ipMap, snmpMap)
      expect(total).toBe(3)
    })

    test('returns 0 for an empty node id list', () => {
      const mode: InterfaceListMode = { mode: 'default' }
      const total = countInterfacesForNodes([], mode, new Map(), new Map())
      expect(total).toBe(0)
    })
  })
})
