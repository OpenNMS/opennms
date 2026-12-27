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
import { categories, monitoringLocations, serviceTypes } from './nodeQueryFixtures'
import { buildFlowsQuery, parseNodeIdQueryParam, useNodeQuery } from '@/lib/nodeQuery'
import { FlowFilter, MatchType, NodeQueryFilter, SetOperator } from '@/types/index'
import { DEFAULT_MONITORING_LOCATION } from '@/lib/constants'

const {
  buildNodeQueryFilterFromQueryString,
  buildUpdatedNodeListQueryParameters,
  getDefaultNodeQueryFilter,
  getDefaultNodeQuerySnmpParams,
  queryStringHasTrackedValues
} = useNodeQuery()

describe('Nodes useNodeQuery test', () => {
  describe('buildNodeQueryFilterFromQueryString', () => {
    test('empty query', () => {
      const queryObject = {}
      const filter: NodeQueryFilter = buildNodeQueryFilterFromQueryString(queryObject, categories, monitoringLocations)

      const expected = getDefaultNodeQueryFilter()
      expect(filter).toEqual(expected)
    })

    test('nodename -> searchTerm', () => {
      const queryObject = { nodename: 'Node1' }
      const filter = buildNodeQueryFilterFromQueryString(queryObject, categories, monitoringLocations)

      const expected = getDefaultNodeQueryFilter()
      expected.searchTerm = 'Node1'
      expect(filter).toEqual(expected)
    })

    test.each([
      [ 'by id, union', { categories: '1,2' }, SetOperator.Union, [categories[0], categories[1]]],
      [ 'by id, intersection', { categories: '1;2' }, SetOperator.Intersection, [categories[0], categories[1]]],
      [ 'by names, union', { categories: 'Routers,Switches' }, SetOperator.Union, [categories[0], categories[1]]],
      [ 'by names, intersection', { categories: 'Routers;Switches' }, SetOperator.Intersection, [categories[0], categories[1]]],
      [ 'by names, including invalid name', { categories: 'Routers,Whatever,Switches,Development' }, SetOperator.Union, [categories[0], categories[1], categories[5]]],
      [ 'by names, no valid names', { categories: 'Whatever,Something' }, SetOperator.Union, []]
    ]) (
      'buildNodeQueryFilterFromQueryString: categories %s',
      (title, queryObject, expectedCategoryMode, expectedCategories) => {
        const filter = buildNodeQueryFilterFromQueryString(queryObject, categories, monitoringLocations)

        const expected = getDefaultNodeQueryFilter()
        expected.categoryMode = expectedCategoryMode
        expected.selectedCategories = expectedCategories
        expect(filter).toEqual(expected)
      }
    )

    test.each([
      [ DEFAULT_MONITORING_LOCATION, { monitoringLocation: DEFAULT_MONITORING_LOCATION }, SetOperator.Union, [monitoringLocations[0]]],
      [ 'Loc0', { monitoringLocation: 'Loc0' }, SetOperator.Union, [monitoringLocations[1]]],
      [ 'not found', { monitoringLocation: 'Somewhere' }, SetOperator.Union, []]
    ]) (
      'buildNodeQueryFilterFromQueryString: monitoring locations, %s',
      (title, queryObject, expectedCategoryMode, expectedLocations) => {
        const filter = buildNodeQueryFilterFromQueryString(queryObject, categories, monitoringLocations)

        const expected = getDefaultNodeQueryFilter()
        expected.categoryMode = expectedCategoryMode
        expected.selectedMonitoringLocations = expectedLocations
        expect(filter).toEqual(expected)
      }
    )

    test.each([
      [ 'true', { flows: 'true' }, SetOperator.Union, ['Ingress', 'Egress']],
      [ 'ingress', { flows: 'ingress' }, SetOperator.Union, ['Ingress']],
      [ 'egress', { flows: 'egress' }, SetOperator.Union, ['Egress']],
      [ 'both', { flows: 'both' }, SetOperator.Union, ['Both']],
      [ 'false', { flows: 'false' }, SetOperator.Union, ['No Flows']],
      [ 'invalid', { flows: 'whatever' }, SetOperator.Union, []],
      [ 'empty', { flows: '' }, SetOperator.Union, []]
    ]) (
      'buildNodeQueryFilterFromQueryString: flows, %s',
      (title, queryObject, expectedCategoryMode, expectedFlows) => {
        const filter = buildNodeQueryFilterFromQueryString(queryObject, categories, monitoringLocations)

        const expected = getDefaultNodeQueryFilter()
        expected.categoryMode = expectedCategoryMode
        expected.selectedFlows = expectedFlows as FlowFilter[]
        expect(filter).toEqual(expected)
      }
    )

    test.each([
      [ 'iplike, empty', { iplike: '' }, ''],
      [ 'iplike, valid IPv4', { iplike: '192.168.1.1' }, '192.168.1.1'],
      [ 'iplike, valid IPv6', { iplike: 'FE80:0000:0000:0000:0202:B3FF:FE1E:8329' }, 'FE80:0000:0000:0000:0202:B3FF:FE1E:8329'],
      [ 'iplike, invalid IP', { iplike: '192.168.' }, ''],
      [ 'ipAddress, valid IPv4', { ipAddress: '192.168.1.1' }, '192.168.1.1'],
      [ 'ipAddress, valid IPv6', { ipAddress: 'FE80:0000:0000:0000:0202:B3FF:FE1E:8329' }, 'FE80:0000:0000:0000:0202:B3FF:FE1E:8329'],
      [ 'ipAddress, invalid IP', { ipAddress: '192.168.' }, '']
    ]) (
      'buildNodeQueryFilterFromQueryString: ipLike, %s',
      (title, queryObject, expectedIp) => {
        const filter = buildNodeQueryFilterFromQueryString(queryObject, categories, monitoringLocations)

        const expected = getDefaultNodeQueryFilter()
        expected.ipAddress = expectedIp
        expect(filter).toEqual(expected)
      }
    )

    test.each([
      [
        'all properties, contains',
        {
          snmpifalias: 'Alias',
          snmpifdescription: 'Description',
          snmpifindex: 14,
          snmpifname: 'Name',
          snmpiftype: 'Type',
          snmpMatchType: 'contains'
        },
        {
          snmpIfAlias: 'Alias',
          snmpIfDescription: 'Description',
          snmpIfIndex: 14,
          snmpIfName: 'Name',
          snmpIfType: 'Type',
          snmpMatchType: MatchType.Contains
        }
      ],
      [
        'most properties, equals',
        {
          snmpifalias: 'Alias',
          snmpifdescription: 'Description',
          snmpifindex: 14,
          snmpifname: 'Name',
          snmpiftype: 'Type',
          snmpMatchType: ''
        },
        {
          snmpIfAlias: 'Alias',
          snmpIfDescription: 'Description',
          snmpIfIndex: 14,
          snmpIfName: 'Name',
          snmpIfType: 'Type',
          snmpMatchType: MatchType.Equals
        }
      ]
    ]) (
      'buildNodeQueryFilterFromQueryString: snmpParams, %s',
      (title, queryObject, expectedSnmp) => {
        const filter = buildNodeQueryFilterFromQueryString(queryObject, categories, monitoringLocations)

        const expected = getDefaultNodeQueryFilter()
        expected.extendedSearch.snmpParams = expectedSnmp
        expect(filter).toEqual(expected)
      }
    )

    test.each([
      [
        'all properties',
        {
          sysContact: 'Contact',
          sysDescription: 'Description',
          sysLocation: 'Location',
          sysName: 'Name',
          sysObjectId: '.1.3.6.1'
        },
        {
          sysContact: 'Contact',
          sysDescription: 'Description',
          sysLocation: 'Location',
          sysName: 'Name',
          sysObjectId: '.1.3.6.1'
        }
      ],
      [
        'some properties',
        {
          sysContact1: 'Contact',
          sysDescription: 'Description',
          sysLocation3: 'Location',
          sysName: 'Name',
          sysObjectId: '.1.3.6.1',
          somethingElse: 'Something'
        },
        {
          sysContact: '',
          sysDescription: 'Description',
          sysLocation: '',
          sysName: 'Name',
          sysObjectId: '.1.3.6.1'
        }
      ]
    ]) (
      'buildNodeQueryFilterFromQueryString: sysParams, %s',
      (title, queryObject, expectedSys) => {
        const filter = buildNodeQueryFilterFromQueryString(queryObject, categories, monitoringLocations)

        const expected = getDefaultNodeQueryFilter()
        expected.extendedSearch.sysParams = expectedSys
        expect(filter).toEqual(expected)
      }
    )

    test.each([
      [
        'foreignSource only',
        {
          foreignSource: 'FS'
        },
        {
          foreignSource: 'FS',
          foreignId: '',
          foreignSourceId: ''
        }
      ],
      [
        'foreignId only',
        {
          foreignId: 'ID'
        },
        {
          foreignSource: '',
          foreignId: 'ID',
          foreignSourceId: ''
        }
      ],
      [
        'fsfid only',
        {
          fsfid: 'FS:FID'
        },
        {
          foreignSource: '',
          foreignId: '',
          foreignSourceId: 'FS:FID'
        }
      ],
      [
        'foreignSourceId only',
        {
          foreignSourceId: 'FS:FID'
        },
        {
          foreignSource: '',
          foreignId: '',
          foreignSourceId: 'FS:FID'
        }
      ],
      [
        'all',
        {
          foreignSource: 'FS',
          foreignId: 'ID',
          foreignSourceId: 'FS:FID'
        },
        {
          foreignSource: 'FS',
          foreignId: 'ID',
          foreignSourceId: 'FS:FID'
        }
      ]
    ]) (
      'buildNodeQueryFilterFromQueryString: foreignSource, %s',
      (title, queryObject, expectedParams) => {
        const filter = buildNodeQueryFilterFromQueryString(queryObject, categories, monitoringLocations)

        const expected = getDefaultNodeQueryFilter()
        expected.extendedSearch.foreignSourceParams = expectedParams
        expect(filter).toEqual(expected)
      }
    )

    test('category1 alias maps to selectedCategories', () => {
      const filter = buildNodeQueryFilterFromQueryString({ category1: 'Routers' }, categories, monitoringLocations)
      const expected = getDefaultNodeQueryFilter()
      expected.selectedCategories = [categories[0]]
      expect(filter).toEqual(expected)
    })

    test('category2 alias maps to selectedCategories', () => {
      const filter = buildNodeQueryFilterFromQueryString({ category2: 'Switches' }, categories, monitoringLocations)
      const expected = getDefaultNodeQueryFilter()
      expected.selectedCategories = [categories[1]]
      expect(filter).toEqual(expected)
    })

    test('foreignsource lowercase maps to foreignSourceParams', () => {
      const filter = buildNodeQueryFilterFromQueryString({ foreignsource: 'MyFS' }, categories, monitoringLocations)
      const expected = getDefaultNodeQueryFilter()
      expected.extendedSearch.foreignSourceParams = { foreignSource: 'MyFS', foreignId: '', foreignSourceId: '' }
      expect(filter).toEqual(expected)
    })

    test('mib2Parm/mib2ParmValue maps to extendedSearch.sysParams', () => {
      const filter = buildNodeQueryFilterFromQueryString(
        { mib2Parm: 'sysDescription', mib2ParmValue: 'Linux', mib2ParmMatchType: 'contains' },
        categories, monitoringLocations
      )
      const expected = getDefaultNodeQueryFilter()
      expected.extendedSearch.sysParams = {
        sysContact: '', sysDescription: 'Linux', sysLocation: '', sysName: '', sysObjectId: '',
        sysMatchType: MatchType.Contains
      }
      expect(filter).toEqual(expected)
    })

    test('mib2Parm does not override explicit sysParams if both present', () => {
      const filter = buildNodeQueryFilterFromQueryString(
        { sysContact: 'admin', mib2Parm: 'sysDescription', mib2ParmValue: 'Linux' },
        categories, monitoringLocations
      )
      // explicit sysContact should be set; mib2Parm should be ignored since sysParams already present
      expect(filter.extendedSearch.sysParams?.sysContact).toBe('admin')
      expect(filter.extendedSearch.sysParams?.sysDescription).toBe('')
    })

    test('snmpParm/snmpParmValue maps to extendedSearch.snmpParams', () => {
      const filter = buildNodeQueryFilterFromQueryString(
        { snmpParm: 'ifAlias', snmpParmValue: 'Uplink', snmpParmMatchType: 'equals' },
        categories, monitoringLocations
      )
      const expected = getDefaultNodeQueryFilter()
      expected.extendedSearch.snmpParams = {
        snmpIfAlias: 'Uplink', snmpIfDescription: '', snmpIfIndex: '', snmpIfName: '', snmpIfType: '',
        snmpMatchType: MatchType.Equals
      }
      expect(filter).toEqual(expected)
    })

    test('snmpParm does not override explicit snmpParams if both present', () => {
      const filter = buildNodeQueryFilterFromQueryString(
        { snmpifalias: 'existing', snmpParm: 'ifName', snmpParmValue: 'eth0' },
        categories, monitoringLocations
      )
      // explicit snmpifalias should be preserved; snmpParm should be ignored
      expect(filter.extendedSearch.snmpParams?.snmpIfAlias).toBe('existing')
      expect(filter.extendedSearch.snmpParams?.snmpIfName).toBe('')
    })

    test('maclike maps to macAddress (stripped, lowercase)', () => {
      const filter = buildNodeQueryFilterFromQueryString({ maclike: 'AA:BB:CC:DD:EE:FF' }, categories, monitoringLocations)
      const expected = getDefaultNodeQueryFilter()
      expected.macAddress = 'aabbccddeeff'
      expect(filter).toEqual(expected)
    })

    test('maclike maps to macAddress (stripped, remove FIQL characters, lowercase)', () => {
      const filter = buildNodeQueryFilterFromQueryString({ maclike: 'AA:B,B:CC:DD:E;E:FF' }, categories, monitoringLocations)
      const expected = getDefaultNodeQueryFilter()
      expected.macAddress = 'aabbccddeeff'
      expect(filter).toEqual(expected)
    })

    test('maclike coexists with explicit snmpParams', () => {
      const filter = buildNodeQueryFilterFromQueryString(
        { snmpifalias: 'Uplink', maclike: 'AA:BB:CC' },
        categories, monitoringLocations
      )
      expect(filter.extendedSearch.snmpParams?.snmpIfAlias).toBe('Uplink')
      expect(filter.macAddress).toBe('aabbcc')
    })

    test('monitoredService maps to selectedServices (by name)', () => {
      const filter = buildNodeQueryFilterFromQueryString({ monitoredService: 'HTTP' }, categories, monitoringLocations, serviceTypes)
      const expected = getDefaultNodeQueryFilter()
      expected.selectedServices = ['HTTP']
      expect(filter).toEqual(expected)
    })

    test('monitoredService by numeric id maps to selectedServices', () => {
      const filter = buildNodeQueryFilterFromQueryString({ monitoredService: '8' }, categories, monitoringLocations, serviceTypes)
      const expected = getDefaultNodeQueryFilter()
      expected.selectedServices = ['HTTPS']
      expect(filter).toEqual(expected)
    })

    test('monitoredService unknown name returns no selectedServices', () => {
      const filter = buildNodeQueryFilterFromQueryString({ monitoredService: 'UNKNOWN' }, categories, monitoringLocations, serviceTypes)
      const expected = getDefaultNodeQueryFilter()
      expect(filter).toEqual(expected)
    })
  })

  describe('test buildUpdatedNodeListQueryParameters', () => {
    test.each([
      [
        'empty filter, _s is the node.type!=D guard alone',
        {
          limit: 10,
          offset: 20,
          _s: ''
        },
        {
          ...getDefaultNodeQueryFilter()
        },
        {
          limit: 10,
          offset: 20,
          _s: 'node.type!=D'
        }
      ],
      [
        'search term, overrides _s with correct label FIQL query',
        {
          limit: 10,
          offset: 20,
          _s: 'whatever'
        },
        {
          ...getDefaultNodeQueryFilter(),
          searchTerm: 'Node1'
        },
        {
          limit: 10,
          offset: 20,
          _s: '(label==*Node1*);node.type!=D'
        }
      ]
    ]) (
      'buildUpdatedNodeListQueryParameters: %s',
      (title, queryParams, filter, expectedParams) => {
        const updatedParams = buildUpdatedNodeListQueryParameters(queryParams, filter)
        expect(updatedParams).toEqual(expectedParams)
      }
    )
  })

  describe('buildUpdatedNodeListQueryParameters: sysParams match type', () => {
    test('sysMatchType Contains uses wildcards', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.extendedSearch.sysParams = {
        sysContact: '',
        sysDescription: 'Linux',
        sysLocation: '',
        sysName: '',
        sysObjectId: '',
        sysMatchType: MatchType.Contains
      }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(node.sysDescription==*Linux*);node.type!=D')
    })

    test('sysMatchType Equals uses no wildcards', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.extendedSearch.sysParams = {
        sysContact: '',
        sysDescription: 'Linux',
        sysLocation: '',
        sysName: '',
        sysObjectId: '',
        sysMatchType: MatchType.Equals
      }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(node.sysDescription==Linux);node.type!=D')
    })

    test('sysMatchType undefined defaults to wildcard (Contains)', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.extendedSearch.sysParams = {
        sysContact: '',
        sysDescription: 'Linux',
        sysLocation: '',
        sysName: '',
        sysObjectId: ''
      }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(node.sysDescription==*Linux*);node.type!=D')
    })
  })

  describe('buildUpdatedNodeListQueryParameters: snmpParams match type', () => {
    test('snmpMatchType Contains uses wildcards on string fields', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.extendedSearch.snmpParams = {
        snmpIfAlias: 'Uplink',
        snmpIfDescription: '',
        snmpIfIndex: '',
        snmpIfName: '',
        snmpIfType: '',
        snmpMatchType: MatchType.Contains
      }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(snmpInterface.ifAlias==*Uplink*);node.type!=D')
    })

    test('snmpMatchType Equals uses no wildcards', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.extendedSearch.snmpParams = {
        snmpIfAlias: 'Uplink',
        snmpIfDescription: '',
        snmpIfIndex: '',
        snmpIfName: '',
        snmpIfType: '',
        snmpMatchType: MatchType.Equals
      }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(snmpInterface.ifAlias==Uplink);node.type!=D')
    })

    test('snmpMatchType undefined defaults to Equals (no wildcards)', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.extendedSearch.snmpParams = {
        snmpIfAlias: 'Uplink',
        snmpIfDescription: '',
        snmpIfIndex: '',
        snmpIfName: '',
        snmpIfType: ''
      } as any
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(snmpInterface.ifAlias==Uplink);node.type!=D')
    })
  })

  describe('buildUpdatedNodeListQueryParameters: physAddr', () => {
    test('physAddr generates snmpInterface.physAddr wildcard FIQL query', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.extendedSearch.snmpParams = { ...getDefaultNodeQuerySnmpParams(), physAddr: 'aabbccddeeff' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(snmpInterface.physAddr==*aabbccddeeff*);node.type!=D')
    })

    test('physAddr combined with ifAlias produces semicolon-joined query', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.extendedSearch.snmpParams = {
        snmpIfAlias: 'Uplink',
        snmpIfDescription: '',
        snmpIfIndex: '',
        snmpIfName: '',
        snmpIfType: '',
        snmpMatchType: MatchType.Equals,
        physAddr: 'aabbcc'
      }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(snmpInterface.ifAlias==Uplink;snmpInterface.physAddr==*aabbcc*);node.type!=D')
    })
  })

  describe('buildUpdatedNodeListQueryParameters: macAddress / maclike', () => {
    test('emits maclike== for a MAC with colons (stripped, lowercase)', () => {
      const filter = { ...getDefaultNodeQueryFilter(), macAddress: 'AA:BB:CC:DD:EE:FF' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(maclike==aabbccddeeff);node.type!=D')
    })

    test('emits maclike== for a MAC with dashes', () => {
      const filter = { ...getDefaultNodeQueryFilter(), macAddress: 'AA-BB-CC-DD-EE-FF' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(maclike==aabbccddeeff);node.type!=D')
    })

    test('emits maclike== for a partial MAC (manufacturer prefix)', () => {
      const filter = { ...getDefaultNodeQueryFilter(), macAddress: 'AA:BB:CC' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(maclike==aabbcc);node.type!=D')
    })

    test('omits maclike query when macAddress is empty', () => {
      const filter = { ...getDefaultNodeQueryFilter(), macAddress: '' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s ?? '').not.toContain('maclike==')
    })

    test('omits maclike query when macAddress is only separators', () => {
      const filter = { ...getDefaultNodeQueryFilter(), macAddress: '::--' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s ?? '').not.toContain('maclike==')
    })
  })

  describe('buildUpdatedNodeListQueryParameters: searchTerm-as-IP union', () => {
    test('a searchTerm that looks like an IP, with no explicit ipAddress filter, unions label and ipInterface.ipAddress inside the node.type guard', () => {
      const filter = { ...getDefaultNodeQueryFilter(), searchTerm: '192.168.1.1' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      // Exact shape (not toContain): buildSearchQuery wraps the label term in wildcards, the union
      // (',') is spliced in ahead of the closing node.type!=D guard, and the whole thing stays
      // inside the guard's mandatory parens so the OR branch can't escape it.
      expect(params._s).toBe('(label==*192.168.1.1*,ipInterface.ipAddress==192.168.1.1);node.type!=D')
    })

    test('encodes the scope of an IPv6 searchTerm', () => {
      const filter = { ...getDefaultNodeQueryFilter(), searchTerm: 'fe80::1%5' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(label==*fe80%253A%253A1%25255*,ipInterface.ipAddress==fe80%253A%253A1%25255);node.type!=D')
    })

    test('searches only the label for an address that the server refuses', () => {
      const filter = { ...getDefaultNodeQueryFilter(), searchTerm: 'fe80::1%eth0' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(label==*fe80%253A%253A1%2525eth0*);node.type!=D')
    })
  })

  describe('buildUpdatedNodeListQueryParameters: search term double-encoding (NMS-20125 PR review)', () => {
    // The search box no longer blocks # % & ( ) — instead, buildSearchQuery double-encodes the
    // search term (minus '*', the FIQL wildcard) so it survives the two URL-decodes on the way to
    // the backend (the servlet container's decode of the unencoded query string, then CXF's
    // search.decode.values=true) and arrives as the exact literal. Verified against a live server:
    // a single-encoded '(' 500s, but double-encoded parses cleanly and matches. Values below were
    // computed via the same strictEncode(strictEncode(...)) round applied by encodeFiqlValue.
    test.each([
      ['#', 'has#hash', 'label==*has%2523hash*'],
      ['%', 'has%percent', 'label==*has%2525percent*'],
      ['&', 'has&amp', 'label==*has%2526amp*'],
      ['(', 'has(paren', 'label==*has%2528paren*'],
      [')', 'has)paren', 'label==*has%2529paren*']
    ])('double-encodes a term containing %s', (_char, searchTerm, expectedLabelClause) => {
      const filter = { ...getDefaultNodeQueryFilter(), searchTerm }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe(`(${expectedLabelClause});node.type!=D`)
    })

    test('a mixed term with a legitimate label character combination (R&D-sw1) double-encodes just the ampersand', () => {
      const filter = { ...getDefaultNodeQueryFilter(), searchTerm: 'R&D-sw1' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(label==*R%2526D-sw1*);node.type!=D')
    })

    test('other clauses are preserved alongside the encoded label clause', () => {
      const filter = {
        ...getDefaultNodeQueryFilter(),
        searchTerm: 'bad%term',
        nodesWithDownAggregateStatus: true
      }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(label==*bad%2525term*;nodesWithDownAggregateStatus==true);node.type!=D')
    })

    test('a valid searchTerm containing only *, letters, digits, dots, dashes and spaces still searches (spaces double-encode too)', () => {
      const filter = { ...getDefaultNodeQueryFilter(), searchTerm: '*node-1 A.b*' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(label==*node-1%2520A.b*);node.type!=D')
    })

    test('keeps * raw as the wildcard while double-encoding the surrounding text', () => {
      const filter = { ...getDefaultNodeQueryFilter(), searchTerm: 'ser*ice' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(label==*ser*ice*);node.type!=D')
    })

    test('preserves consecutive stars (empty segments) unchanged', () => {
      const filter = { ...getDefaultNodeQueryFilter(), searchTerm: 'a**b' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(label==*a**b*);node.type!=D')
    })

    test('a term that is only stars stays as-is (no extra wrapping stars added)', () => {
      const filter = { ...getDefaultNodeQueryFilter(), searchTerm: '**' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(label==**);node.type!=D')
    })
  })

  describe('buildUpdatedNodeListQueryParameters: FIQL set operators in values (NMS-18294)', () => {
    // ',' (OR) and ';' (AND) used to be replaced with spaces in the search term, so the term no
    // longer matched the label. Now they are double-encoded like every other reserved character
    // and reach the backend as literals (see NodeRestServiceIT 'search.decode.values').
    test.each([
      ['a comma', 'ABC Systems., Inc.', 'label==*ABC%2520Systems.%252C%2520Inc.*'],
      ['a semicolon', 'a;b', 'label==*a%253Bb*'],
      ['both', 'a,b;c', 'label==*a%252Cb%253Bc*']
    ])('double-encodes a search term containing %s', (_title, searchTerm, expectedLabelClause) => {
      const filter = { ...getDefaultNodeQueryFilter(), searchTerm }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe(`(${expectedLabelClause});node.type!=D`)
    })

    test('a search term with a comma is not treated as an IP address', () => {
      const filter = { ...getDefaultNodeQueryFilter(), searchTerm: '10.0.0.1,10.0.0.2' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(label==*10.0.0.1%252C10.0.0.2*);node.type!=D')
    })

    test('sysParams Contains double-encodes the value and keeps the wildcards raw', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.extendedSearch.sysParams = {
        sysContact: '',
        sysDescription: 'Cisco IOS, C2960 (rev;2)',
        sysLocation: '',
        sysName: '',
        sysObjectId: '',
        sysMatchType: MatchType.Contains
      }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(node.sysDescription==*Cisco%2520IOS%252C%2520C2960%2520%2528rev%253B2%2529*);node.type!=D')
    })

    test('sysParams Equals double-encodes the value without adding wildcards', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.extendedSearch.sysParams = {
        sysContact: '',
        sysDescription: '',
        sysLocation: 'Bldg 3, Floor 2',
        sysName: '',
        sysObjectId: '',
        sysMatchType: MatchType.Equals
      }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(node.sysLocation==Bldg%25203%252C%2520Floor%25202);node.type!=D')
    })

    test('snmpParams Contains and Equals double-encode the value', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.extendedSearch.snmpParams = {
        ...getDefaultNodeQuerySnmpParams(),
        snmpIfAlias: 'uplink,core',
        snmpMatchType: MatchType.Contains
      }
      expect(buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)._s)
        .toBe('(snmpInterface.ifAlias==*uplink%252Ccore*);node.type!=D')

      filter.extendedSearch.snmpParams = { ...filter.extendedSearch.snmpParams, snmpMatchType: MatchType.Equals }
      expect(buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)._s)
        .toBe('(snmpInterface.ifAlias==uplink%252Ccore);node.type!=D')
    })

    test('a contains value already wrapped in stars gets no extra stars, and an inner star stays a wildcard', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.extendedSearch.sysParams = {
        sysContact: '',
        sysDescription: '*Linux*',
        sysLocation: '',
        sysName: 'core*sw',
        sysObjectId: '',
        sysMatchType: MatchType.Contains
      }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(node.sysDescription==*Linux*;node.sysName==*core*sw*);node.type!=D')
    })

    test('foreignSource, foreignId and foreignSource:foreignId double-encode their values', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.extendedSearch.foreignSourceParams = { foreignSource: 'East, DC', foreignId: '', foreignSourceId: '' }
      expect(buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)._s)
        .toBe('(node.foreignSource==East%252C%2520DC);node.type!=D')

      filter.extendedSearch.foreignSourceParams = { foreignSource: '', foreignId: 'a;b', foreignSourceId: '' }
      expect(buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)._s)
        .toBe('(node.foreignId==a%253Bb);node.type!=D')

      filter.extendedSearch.foreignSourceParams = { foreignSource: '', foreignId: '', foreignSourceId: 'East,DC:a;b' }
      expect(buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)._s)
        .toBe('((node.foreignSource==East%252CDC;node.foreignId==a%253Bb));node.type!=D')
    })

    test('topology double-encodes the value', () => {
      const filter = { ...getDefaultNodeQueryFilter(), topology: 'ring,east' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(topology==*ring%252Ceast*);node.type!=D')
    })

    test('monitoring location and service names double-encode their values', () => {
      const filter = {
        ...getDefaultNodeQueryFilter(),
        selectedMonitoringLocations: [{ ...monitoringLocations[0], name: 'Data Center, East' }],
        selectedServices: ['My;Service']
      }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(node.location.locationName==Data%2520Center%252C%2520East;serviceType.name==My%253BService);node.type!=D')
    })
  })

  describe('buildUpdatedNodeListQueryParameters: nodesWithDownAggregateStatus', () => {
    test('emits nodesWithDownAggregateStatus==true when set', () => {
      const filter = { ...getDefaultNodeQueryFilter(), nodesWithDownAggregateStatus: true }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(nodesWithDownAggregateStatus==true);node.type!=D')
    })

    test('omits the down filter when false', () => {
      const filter = { ...getDefaultNodeQueryFilter(), nodesWithDownAggregateStatus: false }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s ?? '').not.toContain('nodesWithDownAggregateStatus')
    })
  })

  describe('buildUpdatedNodeListQueryParameters: nodesWithAssets', () => {
    test('emits nodesWithAssets==true when set', () => {
      const filter = { ...getDefaultNodeQueryFilter(), nodesWithAssets: true }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(nodesWithAssets==true);node.type!=D')
    })

    test('omits the filter when false', () => {
      const filter = { ...getDefaultNodeQueryFilter(), nodesWithAssets: false }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s ?? '').not.toContain('nodesWithAssets')
    })

    test('parses nodesWithAssets from the query string', () => {
      const filter = buildNodeQueryFilterFromQueryString(
        { nodesWithAssets: 'true' }, categories, monitoringLocations
      )
      expect(filter.nodesWithAssets).toBe(true)
    })
  })

  describe('buildUpdatedNodeListQueryParameters: nodesWithOutages', () => {
    test('emits nodesWithOutages==true when set', () => {
      const filter = { ...getDefaultNodeQueryFilter(), nodesWithOutages: true }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(nodesWithOutages==true);node.type!=D')
    })

    test('omits the filter when false', () => {
      const filter = { ...getDefaultNodeQueryFilter(), nodesWithOutages: false }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s ?? '').not.toContain('nodesWithOutages')
    })

    test('parses nodesWithOutages from the query string', () => {
      const filter = buildNodeQueryFilterFromQueryString(
        { nodesWithOutages: 'true' }, categories, monitoringLocations
      )
      expect(filter.nodesWithOutages).toBe(true)
    })

    test('combines with another filter using a semicolon', () => {
      const filter = { ...getDefaultNodeQueryFilter(), nodesWithAssets: true, nodesWithOutages: true }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(nodesWithAssets==true;nodesWithOutages==true);node.type!=D')
    })
  })

  describe('buildUpdatedNodeListQueryParameters: asset filters', () => {
    test('emits assetRecord.<col>== for a single allowed column', () => {
      const filter = { ...getDefaultNodeQueryFilter(), assetFilters: [{ column: 'building', value: 'HQ' }] }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(assetRecord.building==HQ);node.type!=D')
    })

    test('intersects multiple asset filters', () => {
      const filter = {
        ...getDefaultNodeQueryFilter(),
        assetFilters: [{ column: 'building', value: 'HQ' }, { column: 'region', value: 'East' }]
      }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(assetRecord.building==HQ;assetRecord.region==East);node.type!=D')
    })

    test('emits assetRecord.geolocation.<field>== for a geolocation-backed column', () => {
      const filter = { ...getDefaultNodeQueryFilter(), assetFilters: [{ column: 'city', value: 'Pittsburgh' }] }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(assetRecord.geolocation.city==Pittsburgh);node.type!=D')
    })

    test('omits disallowed (unknown) columns', () => {
      const filter = { ...getDefaultNodeQueryFilter(), assetFilters: [{ column: 'bogusColumn', value: 'Whatever' }] }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s ?? '').not.toContain('assetRecord')
    })

    test('omits entries with an empty value', () => {
      const filter = { ...getDefaultNodeQueryFilter(), assetFilters: [{ column: 'building', value: '' }] }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s ?? '').not.toContain('assetRecord')
    })

    test('combines categories, asset and down filter with intersection', () => {
      const filter = {
        ...getDefaultNodeQueryFilter(),
        assetFilters: [{ column: 'building', value: 'HQ' }],
        nodesWithDownAggregateStatus: true
      }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toContain('assetRecord.building==HQ')
      expect(params._s).toContain('nodesWithDownAggregateStatus==true')
      expect(params._s).toContain(';')
    })

    // Asset values are free text; FIQL/URL-structural characters are double-encoded so they survive
    // the two URL-decodes (servlet container + CXF search.decode.values) and reach the backend as the
    // exact literal, without corrupting the FIQL expression. The exception is '*': the server has no
    // escape for it, so it stays raw and is a wildcard. See encodeFiqlValue / encodeFiqlPattern.
    test.each([
      ['comma', 'A,B', '(assetRecord.building==A%252CB);node.type!=D'],
      ['semicolon', 'A;B', '(assetRecord.building==A%253BB);node.type!=D'],
      ['parentheses', '(A)', '(assetRecord.building==%2528A%2529);node.type!=D'],
      ['ampersand', 'A&B', '(assetRecord.building==A%2526B);node.type!=D'],
      ['percent', '50%', '(assetRecord.building==50%2525);node.type!=D'],
      ['asterisk (raw: a wildcard on the server)', 'A*', '(assetRecord.building==A*);node.type!=D'],
      ['space', 'Data Center', '(assetRecord.building==Data%2520Center);node.type!=D'],
      ['mixed', 'Bldg 1, Floor (2)', '(assetRecord.building==Bldg%25201%252C%2520Floor%2520%25282%2529);node.type!=D']
    ])('double-encodes a value with %s', (title, value, expected) => {
      const filter = { ...getDefaultNodeQueryFilter(), assetFilters: [{ column: 'building', value }] }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe(expected)
    })

    test('round-trips back to the original value after two URL-decodes', () => {
      const value = 'Bldg 1, Floor (2) & A;B 50%'
      const filter = { ...getDefaultNodeQueryFilter(), assetFilters: [{ column: 'building', value }] }
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      // params._s is now wrapped as `(assetRecord.building==<encoded>);node.type!=D`
      const match = (params._s as string).match(/assetRecord\.building==([^)]*)\)/)
      const encoded = match ? match[1] : ''
      // container decode, then CXF search.decode.values decode
      expect(decodeURIComponent(decodeURIComponent(encoded))).toBe(value)
    })
  })

  describe('buildNodeQueryFilterFromQueryString: down + asset params', () => {
    test('parses nodesWithDownAggregateStatus and asset filters', () => {
      const filter = buildNodeQueryFilterFromQueryString(
        { nodesWithDownAggregateStatus: 'true', assetColumn: 'building', assetValue: 'HQ' },
        categories, monitoringLocations
      )
      expect(filter.nodesWithDownAggregateStatus).toBe(true)
      expect(filter.assetFilters).toEqual([{ column: 'building', value: 'HQ' }])
    })

    test('ignores a disallowed (unknown) asset column', () => {
      const filter = buildNodeQueryFilterFromQueryString(
        { assetColumn: 'bogusColumn', assetValue: 'Pittsburgh' },
        categories, monitoringLocations
      )
      expect(filter.assetFilters).toEqual([])
    })

    test('accepts a formerly-rejected geolocation column (city)', () => {
      const filter = buildNodeQueryFilterFromQueryString(
        { assetColumn: 'city', assetValue: 'Pittsburgh' },
        categories, monitoringLocations
      )
      expect(filter.assetFilters).toEqual([{ column: 'city', value: 'Pittsburgh' }])
    })

    test('accepts assetNumber (a non-curated but valid asset column)', () => {
      const filter = buildNodeQueryFilterFromQueryString(
        { assetColumn: 'assetNumber', assetValue: 'A-123' },
        categories, monitoringLocations
      )
      expect(filter.assetFilters).toEqual([{ column: 'assetNumber', value: 'A-123' }])
    })
  })

  describe('buildUpdatedNodeListQueryParameters: selectedServices', () => {
    test('single selectedService generates serviceType.name FIQL query', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.selectedServices = ['HTTP']
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('(serviceType.name==HTTP);node.type!=D')
    })

    test('two selectedServices generates OR FIQL query', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.selectedServices = ['HTTP', 'HTTPS']
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('((serviceType.name==HTTP,serviceType.name==HTTPS));node.type!=D')
    })

    test('empty selectedServices still emits the node.type!=D guard', () => {
      const filter = getDefaultNodeQueryFilter()
      filter.selectedServices = []
      const params = buildUpdatedNodeListQueryParameters({ limit: 10 }, filter)
      expect(params._s).toBe('node.type!=D')
    })
  })

  describe('buildUpdatedNodeListQueryParameters: ipAddress / iplike', () => {
    test('emits ipInterface.ipAddress== for an exact IP', () => {
      const filter = { ...getDefaultNodeQueryFilter(), ipAddress: '192.168.1.100' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 25, offset: 0 }, filter)
      expect(params._s).toContain('ipInterface.ipAddress==192.168.1.100')
      expect(params._s).not.toContain('iplike==')
    })

    test('emits iplike== for a wildcard pattern', () => {
      const filter = { ...getDefaultNodeQueryFilter(), ipAddress: '192.168.1.*' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 25, offset: 0 }, filter)
      expect(params._s).toContain('iplike==192.168.1.*')
      expect(params._s).not.toContain('ipInterface.ipAddress==')
    })

    test('omits IP query when ipAddress is empty', () => {
      const filter = { ...getDefaultNodeQueryFilter(), ipAddress: '' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 25, offset: 0 }, filter)
      expect(params._s ?? '').not.toContain('ipInterface.ipAddress==')
      expect(params._s ?? '').not.toContain('iplike==')
    })

    test('emits iplike== for a range-only pattern (no wildcard)', () => {
      const filter = { ...getDefaultNodeQueryFilter(), ipAddress: '10.0.0.1-255' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 25, offset: 0 }, filter)
      expect(params._s).toContain('iplike==10.0.0.1-255')
      expect(params._s).not.toContain('ipInterface.ipAddress==')
    })

    test('emits iplike== with double-encoded commas for a comma-list pattern', () => {
      const filter = { ...getDefaultNodeQueryFilter(), ipAddress: '192.168.1,2.*' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 25, offset: 0 }, filter)
      expect(params._s).toContain('iplike==192.168.1%252C2.*')
      expect(params._s).not.toContain('ipInterface.ipAddress==')
    })

    test('normalizes spaces around commas before encoding', () => {
      const filter = { ...getDefaultNodeQueryFilter(), ipAddress: '192.168.1, 2, 3-255.*' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 25, offset: 0 }, filter)
      expect(params._s).toContain('iplike==192.168.1%252C2%252C3-255.*')
    })

    test('omits IP query when ipAddress is not a valid IP or iplike pattern', () => {
      const filter = { ...getDefaultNodeQueryFilter(), ipAddress: 'notanip' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 25, offset: 0 }, filter)
      expect(params._s ?? '').not.toContain('ipInterface.ipAddress==')
      expect(params._s ?? '').not.toContain('iplike==')
    })

    test('emits iplike== for an IPv6 wildcard pattern', () => {
      const filter = { ...getDefaultNodeQueryFilter(), ipAddress: '2001:db8:*:*:*:*:*:*' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 25, offset: 0 }, filter)
      expect(params._s).toContain('iplike==2001%253Adb8%253A*%253A*%253A*%253A*%253A*%253A*')
      expect(params._s).not.toContain('ipInterface.ipAddress==')
    })

    test('emits ipInterface.ipAddress== for an exact IPv6 address', () => {
      const filter = { ...getDefaultNodeQueryFilter(), ipAddress: 'FE80:0000:0000:0000:0202:B3FF:FE1E:8329' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 25, offset: 0 }, filter)
      expect(params._s).toContain('ipInterface.ipAddress==FE80%253A0000%253A0000%253A0000%253A0202%253AB3FF%253AFE1E%253A8329')
      expect(params._s).not.toContain('iplike==')
    })

    test.each([
      ['fe80::1%5', 'ipInterface.ipAddress==fe80%253A%253A1%25255'],
      ['fe80:*:*:*:*:*:*:1%5', 'iplike==fe80%253A*%253A*%253A*%253A*%253A*%253A*%253A1%25255']
    ])('encodes the scope of %s', (ipAddress, expected) => {
      const filter = { ...getDefaultNodeQueryFilter(), ipAddress }
      const params = buildUpdatedNodeListQueryParameters({ limit: 25, offset: 0 }, filter)
      expect(params._s).toBe(`(${expected});node.type!=D`)
    })

    test('omits IP query for a scope that is not a number', () => {
      const filter = { ...getDefaultNodeQueryFilter(), ipAddress: 'fe80::1%eth0' }
      const params = buildUpdatedNodeListQueryParameters({ limit: 25, offset: 0 }, filter)
      expect(params._s).toBe('node.type!=D')
    })
  })

  describe('queryStringHasTrackedValues', () => {
    const trackedValues = [
      'categories',
      'category1',
      'category2',
      'flows',
      'foreignsource',
      'ipAddress',
      'iplike',
      'listInterfaces',
      'maclike',
      'mib2Parm',
      'mib2ParmValue',
      'mib2ParmMatchType',
      'monitoredService',
      'monitoringLocation',
      'nodeLabel',
      'nodename',
      'service',
      'snmpifalias',
      'snmpifdescription',
      'snmpifindex',
      'snmpifname',
      'snmpiftype',
      'snmpMatchType',
      'snmpphysaddr',
      'snmpParm',
      'snmpParmValue',
      'snmpParmMatchType',
      'foreignSource',
      'foreignId',
      'fsfid',
      'sysContact',
      'sysDescription',
      'sysLocation',
      'sysName',
      'sysObjectId'
    ]

    test.each([
      [ 'empty', {}, false ],
      [ 'untracked values', { something: 'abc' }, false ],
      [ 'empty flows', { flows: '' }, false ],
      [ 'flows false', { flows: 'false' }, true ],
      [ 'flows false, untracked value', { flows: 'false', something: 'whatever' }, true ]
    ]) (
      'queryStringHasTrackedValues: %s',
      (title, queryObject, expected) => {
        expect(queryStringHasTrackedValues(queryObject)).toBe(expected)
      }
    )

    test('queryStringHasTrackedValues: check all tracked values', () => {
      for (const t of trackedValues) {
        const queryObject = {};
        (queryObject as any)[t] = 'something'

        expect(queryStringHasTrackedValues(queryObject)).toBe(true)
      }
    })
  })

  describe('legacy nodeId redirect', () => {
    describe('parseNodeIdQueryParam', () => {
      test.each([
        [ 'positive integer string', { nodeId: '42' }, 42 ],
        [ 'single digit', { nodeId: '1' }, 1 ],
        [ 'missing', {}, null ],
        [ 'non-numeric', { nodeId: 'abc' }, null ],
        [ 'zero', { nodeId: '0' }, null ],
        [ 'negative', { nodeId: '-5' }, null ],
        [ 'decimal', { nodeId: '3.5' }, null ],
        [ 'empty string', { nodeId: '' }, null ],
        [ 'array value', { nodeId: [ '1', '2' ] }, null ],
        [ 'whitespace', { nodeId: '  ' }, null ],
        [ 'leading zeros', { nodeId: '007' }, 7 ],
        [ 'hexadecimal', { nodeId: '0x10' }, null ],
        [ 'exponent', { nodeId: '5e2' }, null ],
        [ 'plus sign', { nodeId: '+5' }, null ],
        [ 'exponent too large to be exact', { nodeId: '1e21' }, null ],
        [ 'digits too many to be exact', { nodeId: '99999999999999999999' }, null ]
      ])('%s -> %s', (_title, query, expected) => {
        expect(parseNodeIdQueryParam(query as any)).toBe(expected)
      })
    })
  })

  describe('buildFlowsQuery', () => {
    test.each<[string, FlowFilter[], string]>([
      ['no choice', [], ''],
      ['Ingress', ['Ingress'], 'lastIngressFlow=gt=0'],
      ['Egress', ['Egress'], 'lastEgressFlow=gt=0'],
      ['Ingress and Egress: either kind', ['Ingress', 'Egress'], '(lastIngressFlow=gt=0,lastEgressFlow=gt=0)'],
      ['Both: both kinds', ['Both'], 'lastIngressFlow=gt=0;lastEgressFlow=gt=0'],
      ['No Flows: neither kind', ['No Flows'], 'lastIngressFlow==null;lastEgressFlow==null']
    ])('%s', (_title, selected, expected) => {
      expect(buildFlowsQuery(selected)).toBe(expected)
    })
  })
})
