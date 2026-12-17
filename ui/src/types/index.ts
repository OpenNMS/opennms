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

import type { Component } from 'vue'
import type { RouteLocationRaw } from 'vue-router'

// Vendored from FeatherDS (Phase 6 de-Feather): SORT enum (was @featherds/table)
// and the loose Select/Autocomplete item shapes (were @featherds/select /
// @featherds/autocomplete). SORT's string values are preserved exactly — they
// are compared and stored at runtime. The item interfaces are kept as an index
// signature (matching FeatherDS) so existing {_text,_value} casts still hold.
export enum SORT {
  ASCENDING = 'asc',
  DESCENDING = 'desc',
  NONE = 'none'
}

export interface ISelectItemType {
  [k: string]: unknown
}

export interface IAutocompleteItemType {
  [k: string]: unknown
}

export type UpdateModelFunction = (_value: any) => any

// String values match PrimeVue's Toast/Message severities exactly, so a value
// can be emitted straight to the toast event bus (see useSnackbar).
export enum MessageSeverity {
  Error = 'error',
  Info = 'info',
  Success = 'success',
  Warn = 'warn'
}

export interface SnackbarProps {
  msg: string
  center?: boolean
  error?: boolean
  severity?: MessageSeverity
  timeout?: number
}

export interface SearchResultResponse {
  label?: string
  context: {
    name: string
    weight: number
  }
  empty: boolean
  more: boolean
  results: SearchResultMatch[]
}

export interface SearchResultMatch {
  label: string
  value: string
}

export interface SearchResultItem {
  identifier: string
  icon: string
  label: string
  url: string
  properties: any
  matches: SearchResultMatch[]
  weight: number
}

export type SearchResultsByContext = Array<{ label: string; results: SearchResultResponse[] }>

export interface ApiResponse {
  count: number
  offset: number
  totalCount: number
}

export interface CategoryApiResponse extends ApiResponse {
  category: Category[]
}
export interface NodeApiResponse extends ApiResponse {
  node: Node[]
}
export interface EventApiResponse extends ApiResponse {
  event: Event[]
}

export interface AlarmApiResponse extends ApiResponse {
  alarm: Alarm[]
}
export interface GraphNodesApiResponse {
  vertices: Vertice[]
  edges: Edge[]
}

export interface SnmpInterfaceApiResponse extends ApiResponse {
  snmpInterface: SnmpInterface[]
}

export interface IpInterfaceApiResponse extends ApiResponse {
  ipInterface: IpInterface[]
}

export interface OutagesApiResponse extends ApiResponse {
  outage: Outage[]
}

export interface IfServiceApiResponse extends ApiResponse {
  'monitored-service': IfService[]
}

export interface MonitoringLocationApiResponse extends ApiResponse {
  location: MonitoringLocation[]
}

export interface MonitoringSystemMainResponse {
  id: string
  label: string
  location: string
  type: string
}

export interface NodeAssetRecord {
  address1?: string | null
  address2?: string | null
  additionalhardware?: string | null
  admin?: string | null
  assetNumber?: string | null
  autoenable?: string | null
  building?: string | null
  category?: string | null
  circuitId?: string | null
  city?: string | null
  comment?: string | null
  connection?: string | null
  cpu?: string | null
  dateInstalled?: string | null
  department?: string | null
  description?: string | null
  displayCategory?: string | null
  division?: string | null
  enable?: string | null
  floor?: string | null
  hdd1?: string | null
  hdd2?: string | null
  hdd3?: string | null
  hdd4?: string | null
  hdd5?: string | null
  hdd6?: string | null
  inputpower?: string | null
  latitude?: number | null
  lease?: string | null
  leaseExpires?: string | null
  longitude?: number | null
  maintcontract?: string | null
  maintContractExpires?: string | null
  manufacturer?: string | null
  modelNumber?: string | null
  notifyCategory?: string | null
  numpowersupplies?: string | null
  operatingSystem?: string | null
  password?: string | null
  pollerCategory?: string | null
  port?: string | null
  rack?: string | null
  rackunitheight?: string | null
  ram?: string | null
  region?: string | null
  room?: string | null
  serialNumber?: string | null
  slot?: string | null
  snmpcommunity?: string | null
  state?: string | null
  storagectrl?: string | null
  supportPhone?: string | null
  thresholdCategory?: string | null
  username?: string | null
  vendor?: string | null
  vendorAssetNumber?: string | null
  vendorFax?: string | null
  vendorPhone?: string | null
  zip?: string | null
}

export interface Node {
  location: string
  type: string
  label: string
  id: string
  assetRecord: NodeAssetRecord
  categories: Category[]
  createTime: number
  foreignId: string
  foreignSource: string
  lastEgressFlow: number // timestamp
  lastIngressFlow: number
  labelSource: string
  lastCapabilitiesScan: string
  primaryInterface: number
  sysObjectId: string
  sysDescription: string
  sysName: string
  sysContact: string
  sysLocation: string
}

/**
 * Outcome of a filter-rule node lookup. `invalid` is the server rejecting the rule
 * itself (HTTP 400), which the caller shows as such; `too-many` is a rule that
 * matched more nodes than the caller asked to receive, with the count; `failed`
 * is anything else.
 */
export type NodeFilterRuleResult =
  | { nodes: Node[] }
  | { error: 'invalid' | 'failed' }
  | { error: 'too-many', count: number }

export interface NodeColumnSelectionItem {
  id: string
  label: string
  selected: boolean
  order: number // 0-based
}

export interface MapNode {
  id: string
  coordinates: [number, number]
  foreignSource: string
  foreignId: string
  label: string
  labelSource: any
  lastCapabilitiesScan: string
  primaryInterface: number
  sysObjectId: string
  sysDescription: string
  sysName: string
  sysContact: any
  sysLocation: any
  alarm: Alarm[]
}

export interface Alarm {
  id: string
  severity: string
  nodeId: number
  nodeLabel: string
  uei: string
  count: number
  lastEventTime: number
  logMessage: string
  // Both absent while the alarm is unacknowledged: the REST API omits null fields.
  ackTime?: number
  ackUser?: string
}

export interface Event {
  createTime: number
  description: string
  display: string
  id: number
  label: string
  location: string
  log: string
  logMessage: string
  nodeId: number
  nodeLabel: string
  parameters: Array<any>
  severity: string
  source: string
  time: number
  uei: string
}

export interface MonitoringLocation {
  tags: string[]
  geolocation: string | null
  longitude: number
  latitude: number
  priority: number
  'location-name': string
  'monitoring-area': string
  name: string // mapped from 'location-name' after API GET call response
  area: string // mapped from 'monitoring-area' after API GET call response
}

export interface DrawerState {
  visible: boolean
  isAdvanceFilterModal: boolean
}

/**
 * IF-MIB ifAdminStatus / ifOperStatus values. ifAdminStatus only ever takes the
 * first three; ifOperStatus uses the full range.
 */
export enum SnmpIfStatus {
  UP = 1,
  DOWN = 2,
  TESTING = 3,
  UNKNOWN = 4,
  DORMANT = 5,
  NOT_PRESENT = 6,
  LOWER_LAYER_DOWN = 7
}

export interface SnmpInterface {
  collect: boolean
  collectFlag: string
  collectionUserSpecified: boolean
  hasEgressFlows: boolean
  hasFlows: boolean
  hasIngressFlows: boolean
  id: number
  ifAdminStatus: number
  ifAlias: any
  ifDescr: any
  ifIndex: number
  ifName: any
  ifOperStatus: number
  ifSpeed: number
  ifType: number
  lastCapsdPoll: number
  lastEgressFlow: any
  lastIngressFlow: any
  lastSnmpPoll: number
  nodeId: number
  physAddr: any
  poll: boolean
}

export interface ServiceType {
  id: number
  name: string
}

export interface IpInterface {
  ifIndex: string
  isManaged: null | string
  id: string
  ipAddress: string
  isDown: boolean
  lastCapsdPoll: number
  lastEgressFlow: any
  lastIngressFlow: any
  monitoredServiceCount: number
  nodeId: number
  snmpInterface: SnmpInterface
  snmpPrimary: string
  hostName: string
}
// One monitored service of an IP interface, from /api/v2/ifservices: its name, whether it is polled
// (status A), and whether it has an open outage. For the IP Interface page's status banner.
export interface IpInterfaceService {
  name: string
  polled: boolean
  down: boolean
}

// GET /api/v2/nodes/{node}/ipinterfaces/{ip}/pollingPackages: a poller package that includes the
// interface, with the interface's services it defines and enables.
export interface PollingPackage {
  name: string
  services: string[]
}

// The packages, or why there are none to show: `forbidden` is a user who is not an admin.
export type PollingPackagesResult =
  | { kind: 'ok', packages: PollingPackage[] }
  | { kind: 'forbidden' }
  | { kind: 'failed', message: string }

// A monitored service on a node and the address it runs on, from /api/v2/ifservices: what the
// Node Details Services menu links to.
export interface NodeLinkService {
  serviceName: string
  ipAddress: string
}

// GET /api/v2/nodes/{id}/criticalPath: the node's own row in the pathoutage table.
// GET /api/v2/nodes/{id}/alarmStatus: the node's unacknowledged problem alarms (above Normal), counted
// on the server.
export interface NodeAlarmStatus {
  // Highest unacknowledged problem severity, as an OnmsSeverity name; NORMAL when there is none.
  severity: string
  unacknowledgedCount: number
  // Unacknowledged problem alarms at each severity above Normal (CRITICAL, MAJOR, MINOR and WARNING,
  // each present, 0 when there are none).
  unacknowledgedBySeverity: Record<string, number>
}

// GET /api/v2/nodes/{id}/notificationStatus: the node's notifications, counted on the server.
export interface NodeNotificationStatus {
  // The user `yourOutstanding` counts for: the one logged in.
  user: string
  // Outstanding (not acknowledged) and sent to that user; one sent by several methods counts once.
  yourOutstanding: number
  allOutstanding: number
  // Outstanding and acknowledged.
  total: number
}

export interface NodeCriticalPath {
  criticalPathIp: string | null
  criticalPathServiceName: string | null
}

export interface MonitoredService {
  id: number
  /** The service's IP interface's database id. */
  ipInterfaceId?: number
  lastGood?: Date | null
  lastFail?: Date | null
  qualifier?: string
  status?: string
  source?: string
  notify?: string
  serviceType?: ServiceType
  ipInterface?: IpInterface
}

// Mirrors what /api/v2/outages actually returns. It sends no hostname and no serviceName --
// OnmsOutage has neither -- so the service name is resolved from serviceId by the caller.
// perspective is the monitoring location NAME, not the location: OnmsOutage.getPerspective
// returns an OnmsMonitoringLocation, but MonitoringLocationJsonSerializer writes it out as
// just getLocationName() (and the XML adapter does the same).
export interface Outage {
  id: number
  ifLostService: Date | null
  ifRegainedService: Date | null
  ipAddress: string
  locationName: string
  monitoredService?: MonitoredService
  nodeId: number
  nodeLabel: string
  perspective?: string
  serviceId: number
  suppressTime?: Date | null
  suppressedBy?: string | null
}

export interface IfService {
  id: string
  ipAddress: string
  ipInterfaceId: number
  isDown: false
  isMonitored: boolean
  node: string
  serviceName: string
  status: string
  statusCode: string
}

export interface Category {
  authorizedGroups: string[]
  id: number
  name: string
}

// The page a node slice holds: what its query asked for. A limit of 0 is every row.
export interface NodePage {
  offset: number
  limit: number
}

export interface QueryParameters {
  limit?: number
  offset?: number
  _s?: string
  orderBy?: string
  order?: SORT
  search?: string
  groupBy?: string
  groupByValue?: string
  [x: string]: any
}

export interface ISortObject {
  property: string
  value: SORT | any
}

export interface SortProps extends ISortObject {
  filters: Record<string, unknown>
  first: number
  multiSortMeta: Record<string, unknown>
  originalEvent: MouseEvent
  rows: number
  sortField: string
  sortOrder: 1 | -1
}

export interface NodeAvailabilityService {
  /** The monitored service (ifservices) id, which the outage timeline joins on. */
  id: number
  name: string
  /** The service *type* id, for building a service detail link. */
  serviceId: number
  availability: number
  up?: boolean
  // The ifservices status code. Absent from an older server, which returns every service and gives
  // -1 to one that is not managed. Null in JSON when the server has no status for it.
  status?: string | null
}

export interface NodeAvailabilityInterface {
  address: string
  availability: number
  id: number
  // The ipinterface.ismanaged code (M managed, F forced unmanaged, ...). Only a managed interface has
  // a figure. Absent from an older server; null in JSON when the interface has no code.
  'is-managed'?: string | null
  services: NodeAvailabilityService[]
}

export interface NodeAvailability {
  availability: number
  id: number
  ipinterfaces: NodeAvailabilityInterface[]
  'service-count': number
  'service-down-count': number
  // The node's total interfaces, when `ipinterfaces` may hold only a page of them.
  ipinterfaceCount?: number
  // Managed services on managed interfaces, over every interface, whatever page of them
  // `ipinterfaces` holds. Null in JSON (absent in XML) when the server did not count them.
  'managed-service-count'?: number | null
  // From categories.xml. When the category does not define them both are null in JSON and absent in
  // XML; an older server sends neither.
  'normal-threshold'?: number | null
  'warning-threshold'?: number | null
}

export interface FileEditorResponseLog {
  success: boolean
  msg: string
}

export interface BreadCrumb {
  label: string
  to: string
  position?: string
  isAbsoluteLink?: boolean
}

// A crumb in a page header trail. `to` is for SPA routes, `href` for absolute links. The last
// crumb of a trail is the current page and is never rendered as a link.
export interface PageCrumb {
  label: string
  to?: RouteLocationRaw
  href?: string
}

export interface PageBack {
  label: string
  to: RouteLocationRaw
}

export interface PageHelpEntry {
  title: string
  component: Component
  props?: Record<string, unknown>
}

export interface Vertice {
  tooltipText: string
  namespace: string
  ipAddress: string
  x: string
  y: string
  id: string
  label: string
  iconKey: string
  nodeId: string
}

export interface Edge {
  source: { namespace: string; id: number }
  target: { namespace: string; id: number }
}

export interface Coordinates {
  latitude: number | string
  longitude: number | string
}

export interface AlarmQueryParameters {
  ack?: boolean
  clear?: boolean
  escalate?: boolean
}

export interface AlarmModificationQueryVariable {
  pathVariable: string
  queryParameters: AlarmQueryParameters
}
export interface WhoAmIResponse {
  fullName: string
  id: string
  internal: boolean
  roles: string[]
}

export interface AppInfo {
  datetimeformatConfig: {
    zoneId: string
    datetimeformat: string
  }
  displayVersion: string
  packageDescription: string
  packageName: string
  services: object
  ticketerConfig: {
    plugin: string | null
    enabled: boolean
  }
  version: string
}

/**
 * A window anchored to "now" rather than to fixed instants — the thing a user
 * actually picks when they choose "Last two days". Carried alongside the resolved
 * timestamps so the window can be recomputed later: a bookmarked link, or a
 * Refresh minutes after the selection, both need the LATEST two days, not the two
 * days that were current when the choice was made.
 */
export interface RelativeTimeRange {
  unit: 'minutes' | 'hours' | 'days' | 'weeks' | 'months' | 'years'
  amount: number
}

export interface StartEndTime {
  startTime: string | number
  endTime: string | number
  format: string
  /** Present when the window came from a relative range and can be re-resolved. */
  range?: RelativeTimeRange
}

export interface ResourceDefinitionsApiResponse extends ApiResponse {
  name: string[]
}

export interface ResourcesApiResponse extends ApiResponse {
  resource: Resource[]
}

export interface Resource {
  children?: ResourcesApiResponse
  externalValueAttributes: Record<string, unknown>
  id: string
  label: string
  link: string
  name: string
  parentId: string | null
  rrdGraphAttributes: Record<string, unknown>
  stringPropertyAttributes: Record<string, unknown>
  typeLabel: string
}

/** A resource as `/graphs/fornode` gives it: with the names of the graphs that apply to it. */
export interface GraphResource extends Omit<Resource, 'children'> {
  graphNames: string[]
  children?: { resource: GraphResource[] }
}

/** A node's resource tree and the prefab definitions of every graph named in it. */
export interface NodeGraphResources {
  resource: GraphResource
  prefabGraphs: PreFabGraph[]
}

export interface PreFabGraph {
  columns: string[]
  command: string
  description: string | null
  externalValues: string[]
  height: number | null
  name: string
  order: number
  propertiesValues: string[]
  suppress: string[]
  title: string
  types: string[]
  width: number | null
}

export interface Metric {
  expression?: string
  aggregation: string
  attribute: string
  label?: string
  name?: string
  datasource?: string
  resourceId: string
  transient?: true | false
}

/** A measurements filter parameter; every value is sent as a string, even numbers. */
export interface FilterParamDef {
  key: string
  value: string
}

/** A measurements filter (e.g. Outlier, HoltWinters, Trend, Chomp) and its parameters. */
export interface FilterDef {
  name: string
  parameter: FilterParamDef[]
}

export interface GraphMetricsPayload {
  end: number
  start: number
  step: number
  source: Metric[]
  expression?: { label: string; transient: boolean; value: string }[]
  /** Server-side filter chain (JSON key is singular "filter", matching QueryRequest). */
  filter?: FilterDef[]
  /** Cap on returned rows; the server downsamples further if the step would exceed it. */
  maxrows?: number
  /** When true a missing/unknown source yields NaNs instead of failing the whole query. */
  relaxed?: boolean
}

export interface GraphDefinition {
  id: string
  definitions: string[]
  label: string
}

export interface GraphMetricsResponse {
  columns: { values: number[] }[]
  constants: Record<string, any>[]
  end: number
  labels: string[]
  metadata: {
    nodes: {
      id: number
      label: string
      'foreign-source': string
      'foreign-id': string
    }[]
    resources: {
      id: string
      label: string
      name: string
      'node-id': number
      'parent-id': string
    }[]
  }
  start: number
  step: number
  timestamps: number[]
  formattedTimestamps: string[]
  formattedLabels: { name: string; statement: string }[]
}

export interface ConvertedGraphData {
  title: string
  metrics: Metric[]
  printStatements: PrintStatement[]
  series: Series[]
  properties: Record<string, unknown>
  values: ConvertedGraphValue[]
  verticalLabel: string
}

export interface PrintStatement {
  format: string
  header?: string
  text?: string
  metric: string
  value: number | typeof NaN
  // 'ok' when the value is a finite number, 'nodata' when the source had no
  // valid samples, 'invalid' when it had samples but the result is non-finite
  dataState?: 'ok' | 'nodata' | 'invalid'
}

export interface Series {
  color: string
  metric: string
  name: string
  type: string
  title: string
  legend?: string
}

export interface ConvertedGraphValue {
  name: string
  expression: Expression
}

export interface Expression {
  argument: string | typeof NaN
  consolidate: (metrics: GraphMetricsResponse) => any
  functionName: string
  metricName: string
}

export interface Plugin {
  extensionClass?: string
  extensionId: string
  menuEntry: string
  moduleFileName: string
  resourceRootPath: string
}

export enum SetOperator {
  Union = 1,
  Intersection = 2
}

export enum MatchType {
  Equals = 1,
  Contains = 2
}

export interface NodeQueryForeignSourceParams {
  foreignId: string
  foreignSource: string
  foreignSourceId: string
}

export interface NodeQuerySnmpParams {
  snmpIfAlias: string
  snmpIfDescription: string
  snmpIfIndex: string | number
  snmpIfName: string
  snmpIfType: string
  snmpMatchType: MatchType
  physAddr?: string
}

export interface NodeQuerySysParams {
  sysContact: string
  sysDescription: string
  sysLocation: string
  sysName: string
  sysObjectId: string
  sysMatchType?: MatchType
}

export interface NodeQueryExtendedSearchParams {
  foreignSourceParams?: NodeQueryForeignSourceParams
  snmpParams?: NodeQuerySnmpParams
  sysParams?: NodeQuerySysParams
}

export interface ExtendedSearchValue {
  name: string
  value: string
  group: keyof NodeQueryExtendedSearchParams
  key: string
}

/** A single asset-record field filter (column + exact-match value). */
export interface AssetFilter {
  column: string
  value: string
}

/**
 * A choice of the Node List's Flows filter. Ingress and Egress together mean either kind; Both and
 * No Flows each stand alone (see lib/nodeFlowFilter.ts).
 */
export type FlowFilter = 'Ingress' | 'Egress' | 'Both' | 'No Flows'

/** All components of a node list query */
export interface NodeQueryFilter {
  searchTerm: string
  categoryMode: SetOperator
  selectedCategories: Category[]
  selectedCategories2?: Category[]
  selectedServices?: string[]
  selectedFlows: FlowFilter[]
  selectedMonitoringLocations: MonitoringLocation[]
  ipAddress?: string
  macAddress?: string
  topology?: string
  nodesWithDownAggregateStatus?: boolean
  nodesWithAssets?: boolean
  nodesWithOutages?: boolean
  assetFilters?: AssetFilter[]
  extendedSearch: NodeQueryExtendedSearchParams
}

export interface NodePreferences {
  nodeColumns?: NodeColumnSelectionItem[]
  nodeFilter?: NodeQueryFilter
}

export interface OpenNmsPreferences {
  nodePreferences: NodePreferences
  isSideMenuExpanded?: boolean
}

export interface IpInterfaceInfo {
  label: string
  managed: boolean
  primaryLabel: string
  primaryType: string
  /** The interface's ifIndex, when it has a valid one: a 0.0.0.0 interface is linked by it. */
  ifIndex?: number
}

export enum FilterTypeEnum {
  Category = 'category',
  Category2 = 'category2',
  Flow = 'flow',
  MonitoringLocation = 'location',
  MonitoredService = 'monitoredService'
}

export enum Direction {
  Left = 'left',
  Right = 'right'
}

export type Pagination = {
  page: number
  pageSize: number
  total: number
}

export type Sorting = {
  sortOrder: string
  sortKey: string
}

export enum CreateEditMode {
  None = 0,
  Create = 1,
  Edit = 2
}

export interface GeolocationConfigOptions {
  attribution?: string
}

export interface GeolocationConfigItem {
  options?: GeolocationConfigOptions
  tileServerUrl?: string
}

export interface TileProviderItem {
  name: string
  url: string
  attribution: string
  visible?: boolean
}
