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

import { rest, v2 } from './axiosInstances'
import { serverErrorMessage } from './serviceHelpers'
import { IpInterface, IpInterfaceService, PollingPackagesResult } from '@/types'
import { createResultWithPayload, ValidationResultWithPayload } from '@/types/validation'

// The REST calls of the IP Interface page. Each takes the interface's stored address (scope
// included) and encodes it here as one path segment, or its database id.

const statusOf = (err: unknown): number => Number((err as { response?: { status?: number }})?.response?.status ?? 0)

const interfacePath = (nodeId: string, ipAddress: string) => `/nodes/${nodeId}/ipinterfaces/${encodeURIComponent(ipAddress)}`

export type IpInterfaceLookup =
  | { kind: 'found', ipInterface: IpInterface }
  | { kind: 'invalid' }
  /** `message` is the server's, when it says why, as for an ambiguous IPv6 address. */
  | { kind: 'notFound', message?: string }
  | { kind: 'failed' }

// The server's plain-text reason in an error body; undefined for an empty one or an HTML page.
const plainMessage = (err: unknown): string | undefined => {
  const body = (err as { response?: { data?: unknown }})?.response?.data
  const message = typeof body === 'string' ? body.trim() : ''

  return message && !/[<>]/.test(message) ? message : undefined
}

/**
 * One interface of a node, by its address. The node-scoped v2 GET is the only lookup by address
 * that cannot be ambiguous: an address can be on several nodes. 400 is an address the server
 * cannot read; 404 is no such node, or no such interface on it, and comes with a message when an
 * unscoped IPv6 address matches several of the node's interfaces (it lists their scopes).
 */
export const getNodeIpInterface = async (nodeId: string, ipAddress: string): Promise<IpInterfaceLookup> => {
  try {
    const resp = await v2.get(interfacePath(nodeId, ipAddress))

    return resp.data ? { kind: 'found', ipInterface: resp.data as IpInterface } : { kind: 'notFound' }
  } catch (err) {
    switch (statusOf(err)) {
      case 400:
        return { kind: 'invalid' }
      case 404: {
        const message = plainMessage(err)

        return message ? { kind: 'notFound', message } : { kind: 'notFound' }
      }
      default:
        return { kind: 'failed' }
    }
  }
}

export interface IpInterfaceAddress {
  nodeId: string
  ipAddress: string
  /** As the server has it: a number, or absent without an SNMP interface. */
  ifIndex?: number | string | null
}

/**
 * The node, address and ifIndex of an IP interface database id, for the legacy `?ipinterfaceid=`
 * links: a 0.0.0.0 interface is found by its ifIndex, as the address names none of a node's.
 * The payload is null when there is no such interface.
 */
export const getIpInterfaceById = async (id: string): Promise<ValidationResultWithPayload<IpInterfaceAddress | null>> => {
  try {
    const resp = await v2.get(`/ipinterfaces?limit=1&_s=id==${id}`)
    const found = resp.status === 204 ? undefined : (resp.data?.ipInterface ?? [])[0] as IpInterface | undefined

    return createResultWithPayload<IpInterfaceAddress | null>(true, '',
      found ? { nodeId: String(found.nodeId), ipAddress: found.ipAddress, ifIndex: found.ifIndex } : null)
  } catch (_err) {
    return createResultWithPayload<IpInterfaceAddress | null>(false, `Unable to look up IP interface ${id}.`)
  }
}

/**
 * The interface's monitored services, by name: whether each is polled (status A; unmanaged, not
 * monitored and suspended ones are not) and whether it has an open outage, which only a polled
 * service can have. Deleted services (status D) are left out, as the polling packages endpoint
 * leaves them out. Asks by the interface's database id: a filter on an IPv6 address without a scope
 * would add the services of the same address on every scope, and so show the wrong status.
 */
export const getIpInterfaceServices = async (interfaceId: string): Promise<ValidationResultWithPayload<IpInterfaceService[]>> => {
  try {
    const resp = await v2.get(`/ifservices?limit=0&_s=ipInterface.id==${interfaceId};status!=D`)

    if (resp.status === 204 || !resp.data) {
      return createResultWithPayload<IpInterfaceService[]>(true, '', [])
    }

    const services = ((resp.data.service ?? []) as { serviceType?: { name?: string }, status?: string, down?: boolean }[])
      .filter(service => service.serviceType?.name)
      .map(service => ({ name: service.serviceType!.name as string, polled: service.status === 'A', down: !!service.down }))
      .sort((a, b) => a.name.localeCompare(b.name))

    return createResultWithPayload(true, '', services)
  } catch (_err) {
    return createResultWithPayload<IpInterfaceService[]>(false, 'Unable to load the services of the interface.')
  }
}

/**
 * The poller packages that include the interface. Admin-only on the server: a 403 is not a failure
 * but a user who may not see them, so it has a result of its own.
 */
export const getIpInterfacePollingPackages = async (nodeId: string, ipAddress: string): Promise<PollingPackagesResult> => {
  try {
    const resp = await v2.get(`${interfacePath(nodeId, ipAddress)}/pollingPackages`)

    return { kind: 'ok', packages: resp.data ?? [] }
  } catch (err) {
    if (statusOf(err) === 403) {
      return { kind: 'forbidden' }
    }

    return { kind: 'failed', message: serverErrorMessage(err, 'Unable to load polling packages.') }
  }
}

/**
 * Asks for the interface to be deleted. The v1 endpoint only sends a deleteInterface event, as the
 * legacy page did: Provisiond then deletes it, sends the *Deleted events the daemons follow, and
 * deletes the node too if it was its last interface. The v2 DELETE skips all of that.
 */
export const deleteIpInterface = async (nodeId: string, ipAddress: string): Promise<boolean> => {
  try {
    await rest.delete(interfacePath(nodeId, ipAddress))

    return true
  } catch (_err) {
    return false
  }
}

/**
 * How many interfaces the node has, those marked deleted included: Provisiond deletes the node with
 * an interface only when it was the node's one interface of any kind.
 */
export const getNodeIpInterfaceCount = async (nodeId: string): Promise<ValidationResultWithPayload<number>> => {
  try {
    const resp = await v2.get(`/nodes/${nodeId}/ipinterfaces?limit=1`)

    return createResultWithPayload(true, '', resp.status === 204 || !resp.data ? 0 : Number(resp.data.totalCount ?? 0))
  } catch (_err) {
    return createResultWithPayload<number>(false, `Unable to count the interfaces of node ${nodeId}.`)
  }
}
