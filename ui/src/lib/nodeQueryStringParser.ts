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
  AssetFilter,
  Category,
  FlowFilter,
  MatchType,
  MonitoringLocation,
  NodeQueryForeignSourceParams,
  NodeQuerySnmpParams,
  NodeQuerySysParams,
  ServiceType,
  SetOperator
} from '@/types/index'
import { isIP } from 'is-ip'

/** Parse node label from a vue-router route.query object */
export const parseNodeLabel = (queryObject: any) => {
  return queryObject.nodename as string || queryObject.nodeLabel as string || ''
}

/**
 * Parse categories from a vue-router route.query object.
 *
 * Two formats are supported:
 * - 'categories': flat comma- or semicolon-separated list (comma=Union, semicolon=Intersection).
 *   Returns a single group in selectedCategories with selectedCategories2 empty.
 * - 'category1' / 'category2': legacy format from surveillance-view links. Each param may be a
 *   single string or an array (vue-router repeats params as arrays). Each group is union internally;
 *   when both groups are non-empty, intersection is applied between them via selectedCategories2.
 *   If only one of the two is present, all items go into selectedCategories.
 *
 * @returns categoryMode, selectedCategories (group 1), selectedCategories2 (group 2, may be empty)
 */
export const parseCategories = (queryObject: any, categories: Category[]): {
  categoryMode: SetOperator
  selectedCategories: Category[]
  selectedCategories2: Category[]
} => {
  let categoryMode: SetOperator = SetOperator.Union
  const selectedCategories: Category[] = []
  const selectedCategories2: Category[] = []

  if (categories.length === 0) {
    return { categoryMode, selectedCategories, selectedCategories2 }
  }

  const resolveCategory = (vals: string[]): Category[] => {
    const result: Category[] = []
    vals.forEach((c) => {
      if (!c) {
        return
      }
      if (/^\d+$/.test(c)) {
        const item = categories.find(x => x.id === parseInt(c))
        if (item) {
          result.push(item)
        }
      } else {
        const item = categories.find(x => x.name.toLowerCase() === c.toLowerCase())
        if (item) {
          result.push(item)
        }
      }
    })
    return result
  }

  if (queryObject.categories) {
    // Flat 'categories' string: comma=union, semicolon=intersection
    const queryCategories = queryObject.categories as string
    categoryMode = queryCategories.includes(';') ? SetOperator.Intersection : SetOperator.Union
    const cats = queryCategories.replace(/;/g, ',').split(',')
    selectedCategories.push(...resolveCategory(cats))
  } else if (queryObject.category1 || queryObject.category2) {
    // Legacy category1/category2: union within each group, intersection between groups.
    // Vue-router gives a string for a single occurrence, array for multiple occurrences.
    const toArray = (v: any): string[] =>
      Array.isArray(v) ? (v as string[]) : v ? [v as string] : []

    const group1 = resolveCategory(toArray(queryObject.category1))
    const group2 = resolveCategory(toArray(queryObject.category2))

    if (group1.length > 0 && group2.length > 0) {
      selectedCategories.push(...group1)
      selectedCategories2.push(...group2)
    } else {
      // Only one group present — treat as a flat union (backwards compat)
      selectedCategories.push(...group1, ...group2)
    }
    categoryMode = SetOperator.Union
  }

  return { categoryMode, selectedCategories, selectedCategories2 }
}

export const parseMonitoringLocation = (queryObject: any, monitoringLocations: MonitoringLocation[]) => {
  const locationName = queryObject.monitoringLocation as string || ''

  if (locationName) {
    return monitoringLocations.find(x => x.name.toLowerCase() === locationName.toLowerCase()) ?? null
  }

  return null
}

/**
 * flows=true is either kind (Ingress and Egress both on), flows=both is both kinds,
 * flows=false is neither. Values are the FlowFilter names in nodeFlowFilter.ts.
 */
export const parseFlows = (queryObject: any): FlowFilter[] => {
  const flows = (queryObject.flows as string || '').toLowerCase()

  if (flows === 'true') {
    return ['Ingress', 'Egress']
  } else if (flows === 'ingress') {
    return ['Ingress']
  } else if (flows === 'egress') {
    return ['Egress']
  } else if (flows === 'both') {
    return ['Both']
  } else if (flows === 'false') {
    return ['No Flows']
  }

  return []
}

// Whether some value up to `max` matches a well-formed iplike segment: one of its numbers or ranges, or *.
const segmentCanMatch = (segment: string, radix: number, max: number): boolean =>
  segment === '*' || segment.split(',').some((part) => {
    const bounds = part.split('-').map(n => parseInt(n, radix))

    return bounds[0] <= max && bounds[0] <= bounds[bounds.length - 1]
  })

/**
 * Returns true if value looks like an IPv4 or IPv6 iplike pattern (wildcard, range, or list).
 *
 * IPv4: 4 dot-separated segments, each being * | N | N-M | N,M | N-M,P-Q,...
 *   Examples: 192.168.1.*, 10.9.1-3.*, 10.0.0.1-255, 192.168.0,1,2.*
 * IPv6: 8 colon-separated hextets, each being * | H | H-H | H,H,...  (hex values)
 *   Examples: 2001:db8:*:*:*:*:*:*, fe80:*:*:*:*:*:*:*, 2001:0-ffff:*:*:*:*:*:*
 *
 * Returns false for plain exact IPs (use isIP() for those), for garbage, and for a pattern with a segment
 * that no value can match, such as 300 or 5-1: the server answers those with 400.
 * Compressed IPv6 notation (::) is not supported in patterns — only in exact addresses.
 * Ranges are per-segment only; cross-segment notation like 10.0.0.1-10.0.0.255 is invalid.
 */
export const isIplikePattern = (value: string): boolean => {
  // Normalize spaces around commas so "1, 2, 3" is treated the same as "1,2,3"
  const v = value.replace(/\s*,\s*/g, ',')
  // Must contain at least one pattern character to be an iplike pattern (not a plain IP)
  if (!v.includes('*') && !v.includes('-') && !v.includes(',')) {
    return false
  }
  if (v.includes('.')) {
    // IPv4: each octet is * | N | N-M | list of those
    const seg = '(\\*|\\d+(?:-\\d+)?(?:,\\d+(?:-\\d+)?)*)'
    return new RegExp(`^${seg}(\\.${seg}){3}$`).test(v) && v.split('.').every(s => segmentCanMatch(s, 10, 255))
  }
  if (v.includes(':')) {
    // IPv6: each hextet is * | H | H-H | list of those (hex digits only)
    const seg = '(\\*|[0-9a-fA-F]{1,4}(?:-[0-9a-fA-F]{1,4})?(?:,[0-9a-fA-F]{1,4}(?:-[0-9a-fA-F]{1,4})?)*)'
    return new RegExp(`^${seg}(:${seg}){7}$`).test(v) && v.split(':').every(s => segmentCanMatch(s, 16, 0xffff))
  }
  return false
}

// Whether the server takes this as an IP match: an address or an IPLIKE pattern, an IPv6 one optionally
// with a numeric scope. It answers anything else with 400.
export const isValidIpMatch = (ipMatch: string): boolean => {
  const address = ipMatch.includes(':') ? ipMatch.replace(/%[1-9]\d{0,8}$/, '') : ipMatch
  return !address.includes('%') && (isIP(address) || isIplikePattern(address))
}

/**
 * Parses an IP address or iplike pattern from a URL query object. Accepts what isValidIpMatch does.
 * Priority: `iplike` param over `ipAddress` param.
 */
export const parseIplike = (queryObject: any) => {
  const ip = queryObject.iplike as string || queryObject.ipAddress as string || ''

  if (!ip) {
    return null
  }

  if (isValidIpMatch(ip)) {
    return ip
  }

  return null
}

export const parseForeignSource = (queryObject: any) => {
  const foreignSource = queryObject.foreignSource || queryObject.foreignsource || ''
  const foreignId = queryObject.foreignId || ''
  const foreignSourceId = queryObject.foreignSourceId || queryObject.fsfid || ''

  if (foreignSource || foreignId || foreignSourceId) {
    return {
      foreignSource,
      foreignId,
      foreignSourceId
    } as NodeQueryForeignSourceParams
  }

  return null
}

export const parseSnmpParams = (queryObject: any) => {
  const snmpIfAlias = queryObject.snmpifalias as string || ''
  const snmpIfDescription = queryObject.snmpifdescription as string || ''
  const snmpIfIndex = queryObject.snmpifindex as string || ''
  const snmpIfName = queryObject.snmpifname as string || ''
  const snmpIfType = queryObject.snmpiftype as string || ''
  const snmpMatchType = (queryObject.snmpMatchType as string) === 'contains' ? MatchType.Contains : MatchType.Equals

  if (snmpIfAlias || snmpIfDescription || snmpIfIndex || snmpIfName || snmpIfType) {
    return {
      snmpIfAlias,
      snmpIfDescription,
      snmpIfIndex,
      snmpIfName,
      snmpIfType,
      snmpMatchType
    } as NodeQuerySnmpParams
  }

  return null
}

export const parseSysParams = (queryObject: any) => {
  const sysContact = queryObject.sysContact as string || ''
  const sysDescription = queryObject.sysDescription as string || ''
  const sysLocation = queryObject.sysLocation as string || ''
  const sysName = queryObject.sysName as string || ''
  const sysObjectId = queryObject.sysObjectId as string || ''

  if (sysContact || sysDescription || sysLocation || sysName || sysObjectId) {
    return {
      sysContact,
      sysDescription,
      sysLocation,
      sysName,
      sysObjectId
    } as NodeQuerySysParams
  }

  return null
}

const snmpParmToFieldMap: Record<string, keyof NodeQuerySnmpParams> = {
  ifAlias: 'snmpIfAlias',
  ifName: 'snmpIfName',
  ifDescr: 'snmpIfDescription'
}

/**
 * Maps legacy snmpParm/snmpParmValue/snmpParmMatchType params to NodeQuerySnmpParams.
 * snmpParm must be one of: ifAlias, ifName, ifDescr.
 * snmpParmMatchType=contains applies wildcard matching; default is exact match.
 */
export const parseSnmpParmParams = (queryObject: any): NodeQuerySnmpParams | null => {
  const parm = queryObject.snmpParm as string || ''
  const value = queryObject.snmpParmValue as string || ''
  const matchTypeStr = (queryObject.snmpParmMatchType as string || '').toLowerCase()

  if (!parm || !value || !snmpParmToFieldMap[parm]) {
    return null
  }

  const snmpMatchType = matchTypeStr === 'contains' ? MatchType.Contains : MatchType.Equals

  return {
    snmpIfAlias: '',
    snmpIfDescription: '',
    snmpIfIndex: '',
    snmpIfName: '',
    snmpIfType: '',
    snmpMatchType,
    [snmpParmToFieldMap[parm]]: value
  } as NodeQuerySnmpParams
}

/**
 * Maps the legacy mib2Parm/mib2ParmValue/mib2ParmMatchType params to NodeQuerySysParams.
 * mib2Parm must be one of: sysDescription, sysObjectId, sysContact, sysName, sysLocation.
 */
export const parseMib2Params = (queryObject: any): NodeQuerySysParams | null => {
  const parm = queryObject.mib2Parm as string || ''
  const value = queryObject.mib2ParmValue as string || ''
  const matchTypeStr = (queryObject.mib2ParmMatchType as string || '').toLowerCase()

  const validParms: Array<keyof NodeQuerySysParams> = [
    'sysContact', 'sysDescription', 'sysLocation', 'sysName', 'sysObjectId'
  ]

  if (!parm || !value || !validParms.includes(parm as keyof NodeQuerySysParams)) {
    return null
  }

  const sysMatchType = matchTypeStr === 'equals' ? MatchType.Equals : MatchType.Contains

  return {
    sysContact: '',
    sysDescription: '',
    sysLocation: '',
    sysName: '',
    sysObjectId: '',
    sysMatchType,
    [parm]: value
  } as NodeQuerySysParams
}

/**
 * Maps legacy maclike/snmpphysaddr params to a stripped, lowercase MAC address string
 * suitable for matching against snmpInterface.physAddr.
 * All non-hex characters (separators like ':' and '-', plus any stray FIQL characters such as
 * ',' or ';') are stripped, both to match the format stored in the database and to keep the value
 * safe for the FIQL expression.
 */
export const parseMaclike = (queryObject: any): string | null => {
  const mac = queryObject.maclike as string || queryObject.snmpphysaddr as string || ''

  if (!mac) {
    return null
  }

  return mac.replace(/[^0-9a-fA-F]/g, '').toLowerCase()
}

/**
 * OnmsAssetRecord string columns curated as the "Featured Fields" set for the Asset Filter panel
 * dropdown UI (AssetFilterPanel.vue), with human-readable labels. This is intentionally a small
 * subset of ASSET_COLUMN_FIQL_MAP (below) — every value here must also be a key in
 * ASSET_COLUMN_FIQL_MAP. When the panel's "Featured Fields Only" toggle is off, the dropdown uses
 * ALL_ASSET_COLUMN_OPTIONS instead, which covers every ASSET_COLUMN_FIQL_MAP key.
 */
export const ASSET_COLUMN_OPTIONS: { value: string, label: string }[] = [
  { value: 'building', label: 'Building' },
  { value: 'floor', label: 'Floor' },
  { value: 'room', label: 'Room' },
  { value: 'rack', label: 'Rack' },
  { value: 'region', label: 'Region' },
  { value: 'division', label: 'Division' },
  { value: 'department', label: 'Department' },
  { value: 'category', label: 'Category' },
  { value: 'displayCategory', label: 'Display Category' },
  { value: 'circuitId', label: 'Circuit ID' }
]

/**
 * Maps every filterable OnmsAssetRecord string column (i.e. every STRING-typed property under
 * `assetRecord.` in SearchProperties.java's ASSET_RECORD_PROPERTIES) to the FIQL property name
 * used in an `assetRecord.<property>` query. This is the full whitelist of columns accepted from
 * inbound `assetColumn`/`assetValue` query params (e.g. site-status-view drill-down links), which
 * can reference any OnmsAssetRecord column, not just the curated ASSET_COLUMN_OPTIONS dropdown
 * list above.
 *
 * Most entries are identity mappings — the column name is already the FIQL property name.
 * The geolocation-backed columns (address1, address2, city, state, zip, country) are exceptions:
 * they map to their nested `geolocation.<field>` FIQL property, matching the legacy OnmsAssetRecord
 * bean property names used by legacy site-status filtering.
 *
 * Excluded (non-STRING search properties per SearchProperties.java): `id` (INTEGER) and
 * `lastModifiedDate` (TIMESTAMP). Everything else STRING-typed is included here, including
 * `password`/`enable`/`username`/`connection`/`snmpcommunity`: this map (and ALLOWED_ASSET_COLUMNS
 * below) is the whitelist for INBOUND `assetColumn`/`assetValue` query params — i.e. URL
 * drill-down parity, such as site-status-view links — not the UI-facing dropdown, so these columns
 * still need to be valid/queryable here. UI_HIDDEN_ASSET_COLUMNS (below) is what keeps them out of
 * the dropdown itself: advertising an exact-match filter UI on a credential-ish column would turn
 * the Asset Filter panel into a guessing oracle against stored secrets.
 */
export const ASSET_COLUMN_FIQL_MAP: Record<string, string> = {
  additionalhardware: 'additionalhardware',
  address1: 'geolocation.address1',
  address2: 'geolocation.address2',
  admin: 'admin',
  assetNumber: 'assetNumber',
  autoenable: 'autoenable',
  building: 'building',
  category: 'category',
  circuitId: 'circuitId',
  city: 'geolocation.city',
  comment: 'comment',
  connection: 'connection',
  country: 'geolocation.country',
  cpu: 'cpu',
  dateInstalled: 'dateInstalled',
  department: 'department',
  description: 'description',
  displayCategory: 'displayCategory',
  division: 'division',
  enable: 'enable',
  floor: 'floor',
  hdd1: 'hdd1',
  hdd2: 'hdd2',
  hdd3: 'hdd3',
  hdd4: 'hdd4',
  hdd5: 'hdd5',
  hdd6: 'hdd6',
  inputpower: 'inputpower',
  lastModifiedBy: 'lastModifiedBy',
  lease: 'lease',
  leaseExpires: 'leaseExpires',
  maintcontract: 'maintcontract',
  maintContractExpiration: 'maintContractExpiration',
  managedObjectInstance: 'managedObjectInstance',
  managedObjectType: 'managedObjectType',
  manufacturer: 'manufacturer',
  modelNumber: 'modelNumber',
  notifyCategory: 'notifyCategory',
  numpowersupplies: 'numpowersupplies',
  operatingSystem: 'operatingSystem',
  password: 'password',
  pollerCategory: 'pollerCategory',
  port: 'port',
  rack: 'rack',
  rackunitheight: 'rackunitheight',
  ram: 'ram',
  region: 'region',
  room: 'room',
  serialNumber: 'serialNumber',
  slot: 'slot',
  snmpcommunity: 'snmpcommunity',
  state: 'geolocation.state',
  storagectrl: 'storagectrl',
  supportPhone: 'supportPhone',
  thresholdCategory: 'thresholdCategory',
  username: 'username',
  vendor: 'vendor',
  vendorAssetNumber: 'vendorAssetNumber',
  vendorFax: 'vendorFax',
  vendorPhone: 'vendorPhone',
  zip: 'geolocation.zip'
}

/** Set of allowed asset column keys, used to validate inbound `assetColumn` params. */
export const ALLOWED_ASSET_COLUMNS = new Set(Object.keys(ASSET_COLUMN_FIQL_MAP))

/**
 * Human-readable title for every ASSET_COLUMN_FIQL_MAP key, taken verbatim from the display-name
 * strings in `SearchProperties.java`'s `ASSET_RECORD_PROPERTIES` (server-side search-property
 * registry — the source of truth, since it correctly handles abbreviations/oddities like "CPU",
 * "HDD 1", "RAM", "SNMP Community" that a runtime camelCase-to-Title-Case
 * conversion would get wrong). Every key in ASSET_COLUMN_FIQL_MAP must have an entry here.
 */
export const ASSET_COLUMN_TITLES: Record<string, string> = {
  additionalhardware: 'Additional Hardware',
  address1: 'Address 1',
  address2: 'Address 2',
  admin: 'Admin',
  assetNumber: 'Asset Number',
  autoenable: 'Auto-enable',
  building: 'Building',
  category: 'Category',
  circuitId: 'Circuit ID',
  city: 'City',
  comment: 'Comment',
  connection: 'Connection',
  country: 'Country',
  cpu: 'CPU',
  dateInstalled: 'Date Installed',
  department: 'Department',
  description: 'Description',
  displayCategory: 'Display Category',
  division: 'Division',
  enable: 'Enable',
  floor: 'Floor',
  hdd1: 'HDD 1',
  hdd2: 'HDD 2',
  hdd3: 'HDD 3',
  hdd4: 'HDD 4',
  hdd5: 'HDD 5',
  hdd6: 'HDD 6',
  inputpower: 'Input Power',
  lastModifiedBy: 'Last Modified By',
  lease: 'Lease',
  leaseExpires: 'Lease Expires',
  maintcontract: 'Maintenance Contract',
  maintContractExpiration: 'Maintenance Contract Expiration',
  managedObjectInstance: 'Managed Object Instance',
  managedObjectType: 'Managed Object Type',
  manufacturer: 'Manufacturer',
  modelNumber: 'Model Number',
  notifyCategory: 'Notify Category',
  numpowersupplies: 'Number of Power Supplies',
  operatingSystem: 'Operating System',
  password: 'Password',
  pollerCategory: 'Poller Category',
  port: 'Port',
  rack: 'Rack',
  rackunitheight: 'Rack Unit Height',
  ram: 'RAM',
  region: 'Region',
  room: 'Room',
  serialNumber: 'Serial Number',
  slot: 'Slot',
  snmpcommunity: 'SNMP Community',
  state: 'State or Province',
  storagectrl: 'Storage Controller',
  supportPhone: 'Support Phone',
  thresholdCategory: 'Threshold Category',
  username: 'Username',
  vendor: 'Vendor',
  vendorAssetNumber: 'Vendor Asset Number',
  vendorFax: 'Vendor Fax',
  vendorPhone: 'Vendor Phone',
  zip: 'Postal Code'
}

/**
 * Asset columns kept queryable (ASSET_COLUMN_FIQL_MAP/ALLOWED_ASSET_COLUMNS) and labelable
 * (ASSET_COLUMN_TITLES) for URL drill-down parity, but hidden from the UI-facing dropdown options
 * below (ALL_ASSET_COLUMN_OPTIONS; ASSET_COLUMN_OPTIONS's curated "Featured Fields" set already
 * excludes them by simply never having included them). Advertising an exact-match filter control
 * for these in the Asset Filter panel would let a user brute-force-probe a node's stored
 * credentials (SNMP community string, device password, etc.) column-by-value, since a FIQL
 * `assetRecord.<column>==<guess>` filter is itself an oracle: it tells the caller whether the
 * guessed value is an exact match. These columns are already readable/writable via the Asset page
 * and the v2 REST API, but that's a very different exposure than a searchable filter UI.
 */
export const UI_HIDDEN_ASSET_COLUMNS = new Set(['password', 'enable', 'username', 'connection', 'snmpcommunity'])

/**
 * Every ASSET_COLUMN_FIQL_MAP column (except UI_HIDDEN_ASSET_COLUMNS -- see its comment) as a
 * dropdown option, titled from ASSET_COLUMN_TITLES and sorted alphabetically by title. Used by the
 * Asset Filter panel dropdown when its "Featured Fields Only" toggle is off (see
 * AssetFilterPanel.vue).
 */
export const ALL_ASSET_COLUMN_OPTIONS: { value: string, label: string }[] = Object.keys(ASSET_COLUMN_FIQL_MAP)
  .filter(value => !UI_HIDDEN_ASSET_COLUMNS.has(value))
  .map(value => ({ value, label: ASSET_COLUMN_TITLES[value] ?? value }))
  .sort((a, b) => a.label.localeCompare(b.label))

/** Display label for an asset column key (falls back to the key itself). Resolves from the full
 * ASSET_COLUMN_TITLES registry regardless of the panel's "Featured Fields Only" toggle state, so
 * chip labels (NodesTable.vue) show a proper title even for non-featured columns. */
export const getAssetColumnLabel = (column: string): string =>
  ASSET_COLUMN_TITLES[column] ?? column

/** Maps an asset column key to its FIQL property under `assetRecord.` (identity if not in the map). */
export const getAssetColumnFiqlProperty = (column: string): string => ASSET_COLUMN_FIQL_MAP[column] ?? column

/**
 * Returns true if the `nodesWithDownAggregateStatus` query param requests down-only nodes.
 */
export const parseDownAggregateStatus = (queryObject: any): boolean => {
  return String(queryObject.nodesWithDownAggregateStatus ?? '').toLowerCase() === 'true'
}

/**
 * Returns true if the `nodesWithAssets` query param requests only nodes that have asset info.
 */
export const parseNodesWithAssets = (queryObject: any): boolean => {
  return String(queryObject.nodesWithAssets ?? '').toLowerCase() === 'true'
}

/**
 * Returns true if the `nodesWithOutages` query param requests only nodes with current outages.
 */
export const parseNodesWithOutages = (queryObject: any): boolean => {
  return String(queryObject.nodesWithOutages ?? '').toLowerCase() === 'true'
}

/**
 * Parses asset-field filters from `assetColumn` + `assetValue` query params.
 * Each param may be a single value (vue-router string) or repeated (array); the two are paired
 * by index. Pairs with an empty value or a column not in ALLOWED_ASSET_COLUMNS are skipped, and
 * duplicate columns keep the last value. Returns [] when none are valid.
 */
export const parseAssetFilters = (queryObject: any): AssetFilter[] => {
  const toArray = (v: any): string[] =>
    Array.isArray(v) ? (v as string[]) : v ? [v as string] : []

  const columns = toArray(queryObject.assetColumn)
  const values = toArray(queryObject.assetValue)

  const byColumn = new Map<string, string>()
  const count = Math.min(columns.length, values.length)
  for (let i = 0; i < count; i++) {
    const column = columns[i]
    const value = values[i]
    if (column && value && ALLOWED_ASSET_COLUMNS.has(column)) {
      byColumn.set(column, value)
    }
  }

  return Array.from(byColumn, ([column, value]) => ({ column, value }))
}

/**
 * Maps monitoredService or service query params to canonical service names for FIQL filtering.
 * Resolves by exact or case-insensitive name match, or by numeric ID lookup via serviceTypes.
 * monitoredService takes precedence over service when both are present.
 */
export const parseMonitoredServices = (
  queryObject: any,
  serviceTypes: ServiceType[]
): string[] => {
  const raw = queryObject.monitoredService ?? queryObject.service
  if (!raw) {
    return []
  }

  const resolve = (val: string): string | null => {
    if (/^\d+$/.test(val)) {
      const found = serviceTypes.find(s => s.id === parseInt(val))
      return found ? found.name : null
    }
    const lower = val.toLowerCase()
    const found = serviceTypes.find(s => s.name.toLowerCase() === lower)
    return found ? found.name : null
  }

  const values: string[] = Array.isArray(raw) ? raw : [raw as string]
  return values.map(v => resolve(v)).filter((n): n is string => n !== null)
}
