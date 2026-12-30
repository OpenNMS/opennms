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

import { rest } from './axiosInstances'
import { serverMessage } from './serverMessage'
import { FlowDimension, FlowExporter, FlowExporterNode, FlowQuery, FlowSeriesResponse, FlowSummaryResponse } from '@/types/flow'
import { createResultWithPayload, ValidationResultWithPayload } from '@/types/validation'

// The external flow-graph URL for one SNMP interface, from the legacy
// GET /rest/flows/flowGraphUrl?exporterNode=&ifIndex=.
//
// The URL is a template configured server-side (org.opennms.netmgt.flows.rest / flowGraphUrl,
// e.g. 'http://grafana:3000/dashboard/flows?node=$nodeId&interface=$ifIndex') with $nodeId,
// $ifIndex, $start and $end substituted per request. It points at a separate tool, so it is
// absolute and must NOT be prefixed with the OpenNMS baseHref.
//
// There is no bulk form: the endpoint takes one interface at a time and runs a flow count for
// it, so callers resolve a URL when the user asks for one rather than for every row up front.
export interface FlowGraphUrlInfo {
  flowGraphUrl: string
  flowCount: number
}

/**
 * Resolves the flow graph URL for one interface, or '' when the server has no flowGraphUrl
 * configured -- the default, in which case the endpoint answers 204 with no body.
 *
 * Request failures propagate: "not configured" and "the lookup failed" are different things to
 * tell the user about.
 */
export const getFlowGraphUrl = async (nodeId: string | number, ifIndex: string | number) => {
  const resp = await rest.get<FlowGraphUrlInfo>('/flows/flowGraphUrl', {
    params: { exporterNode: nodeId, ifIndex }
  })

  if (resp.status === 204) {
    return ''
  }

  return resp.data?.flowGraphUrl ?? ''
}

// ---- Flow data: GET /rest/flows/... ----
//
// These calls give the data of the Flow Graphs page. They are the same calls that the flow
// datasource of the OpenNMS plugin for Grafana makes. The server answers with status 500 when it
// cannot query the flow repository (Elasticsearch is not available, for example).

// Repeat an array parameter as dscp=0&dscp=8. The default of axios, dscp[]=0, is not read by JAX-RS.
const paramsSerializer = { indexes: null }

const failure = <T>(err: unknown, fallback: string): ValidationResultWithPayload<T> => {
  const result = createResultWithPayload<T>(false, serverMessage(err, fallback))
  const status = (err as { response?: { status?: unknown }})?.response?.status

  if (typeof status === 'number') {
    result.status = status
  }

  return result
}

// The dscp dimension has no ranking, and the others refuse a request that has no N.
const queryParams = (dimension: FlowDimension, query: FlowQuery) => ({
  exporterNode: query.exporterNode,
  ifIndex: query.ifIndex,
  start: query.start,
  end: query.end,
  dscp: query.dscp?.length ? query.dscp : undefined,
  ...(dimension === 'dscp' ? {} : { N: query.topN, includeOther: query.includeOther || undefined }),
  // A host as "address [hostname]". The default of the server is the hostname alone, and then
  // two addresses that have one hostname cannot be told apart.
  ...(dimension === 'conversations' || dimension === 'hosts' ? { hostname_mode: 'append' } : {})
})

/** The nodes that have flows. */
export const getFlowExporters = async (): Promise<ValidationResultWithPayload<FlowExporterNode[]>> => {
  try {
    const resp = await rest.get<FlowExporterNode[]>('/flows/exporters')
    // A response with no list is read as no nodes.
    return createResultWithPayload(true, '', Array.isArray(resp.data) ? resp.data : [])
  } catch (err) {
    return failure(err, 'Could not load the nodes that have flows.')
  }
}

/**
 * The SNMP interfaces of a node that have flows. A node that is not an exporter, or does not
 * exist, gives an empty list and not an error.
 */
export const getFlowExporter = async (nodeId: number | string): Promise<ValidationResultWithPayload<FlowExporter>> => {
  try {
    const resp = await rest.get<FlowExporter>(`/flows/exporters/${encodeURIComponent(String(nodeId))}`)
    return createResultWithPayload(true, '', resp.data)
  } catch (err) {
    return failure(err, 'Could not load the interfaces that have flows.')
  }
}

/** Bytes for each entry of the dimension in buckets of `step` milliseconds. */
export const getFlowSeries = async (
  dimension: FlowDimension,
  query: FlowQuery,
  step: number
): Promise<ValidationResultWithPayload<FlowSeriesResponse>> => {
  try {
    const resp = await rest.get<FlowSeriesResponse>(`/flows/${dimension}/series`, {
      params: { ...queryParams(dimension, query), step },
      paramsSerializer
    })
    return createResultWithPayload(true, '', resp.data)
  } catch (err) {
    return failure(err, 'Could not load the flow series.')
  }
}

/** Total bytes for each entry of the dimension in the time range. */
export const getFlowSummary = async (
  dimension: FlowDimension,
  query: FlowQuery
): Promise<ValidationResultWithPayload<FlowSummaryResponse>> => {
  try {
    const resp = await rest.get<FlowSummaryResponse>(`/flows/${dimension}`, {
      params: queryParams(dimension, query),
      paramsSerializer
    })
    return createResultWithPayload(true, '', resp.data)
  } catch (err) {
    return failure(err, 'Could not load the flow summary.')
  }
}

/** The DSCP values that occur in the flows of a node and interface in the time range. */
export const getFlowDscpValues = async (
  query: Pick<FlowQuery, 'exporterNode' | 'ifIndex' | 'start' | 'end'>
): Promise<ValidationResultWithPayload<number[]>> => {
  try {
    const resp = await rest.get<number[]>('/flows/dscp/enumerate', { params: query })
    return createResultWithPayload(true, '', resp.data ?? [])
  } catch (err) {
    return failure(err, 'Could not load the DSCP values.')
  }
}
