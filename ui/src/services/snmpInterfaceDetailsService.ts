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

import { v2 } from './axiosInstances'
import { IpInterface, SnmpInterface } from '@/types'
import { createResultWithPayload, ValidationResultWithPayload } from '@/types/validation'

// The REST calls of the SNMP Interface page. Each names the interface by its node and ifIndex.

const statusOf = (err: unknown): number => Number((err as { response?: { status?: number }})?.response?.status ?? 0)

const interfacePath = (nodeId: string, ifIndex: number) => `/nodes/${nodeId}/snmpinterfaces/${ifIndex}`

export type SnmpInterfaceLookup =
  | { kind: 'found', snmpInterface: SnmpInterface }
  | { kind: 'notFound' }
  | { kind: 'failed' }

export type SnmpInterfaceDeletion = 'deleted' | 'notFound' | 'failed'

/** One interface of a node, by its ifIndex. 404 is no such node, or no such interface on it. */
export const getNodeSnmpInterface = async (nodeId: string, ifIndex: number): Promise<SnmpInterfaceLookup> => {
  try {
    const resp = await v2.get(interfacePath(nodeId, ifIndex))

    return resp.data ? { kind: 'found', snmpInterface: resp.data as SnmpInterface } : { kind: 'notFound' }
  } catch (err) {
    return statusOf(err) === 404 ? { kind: 'notFound' } : { kind: 'failed' }
  }
}

/** The node's IP interfaces on the SNMP interface: none, one or several. */
export const getSnmpInterfaceIpInterfaces = async (nodeId: string, ifIndex: number): Promise<ValidationResultWithPayload<IpInterface[]>> => {
  try {
    const resp = await v2.get(`/nodes/${nodeId}/ipinterfaces?limit=0&_s=snmpInterface.ifIndex==${ifIndex}`)

    return createResultWithPayload<IpInterface[]>(true, '', resp.status === 204 || !resp.data ? [] : resp.data.ipInterface ?? [])
  } catch (_err) {
    return createResultWithPayload<IpInterface[]>(false, 'Unable to load the IP interfaces of the SNMP interface.')
  }
}

export const deleteSnmpInterface = async (nodeId: string, ifIndex: number): Promise<SnmpInterfaceDeletion> => {
  try {
    await v2.delete(interfacePath(nodeId, ifIndex))

    return 'deleted'
  } catch (err) {
    return statusOf(err) === 404 ? 'notFound' : 'failed'
  }
}
