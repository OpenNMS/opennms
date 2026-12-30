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
  createIpInterfaceLinkGroups,
  IP_INTERFACE_DELETE_ITEM,
  IP_INTERFACE_INFO_ITEM,
  IpInterfaceLinkContext
} from '@/components/Nodes/IpInterfaces/ipInterfaceLinkGroups'
import { graphsLocation } from '@/lib/resourceGraphLinks'
import { describe, expect, it } from 'vitest'

const RT = 'node[5].responseTime[10.0.0.44]'
const SNMP = 'node[5].interfaceSnmp[eth0-0050568d1234]'

const context = (over: Partial<IpInterfaceLinkContext> = {}): IpInterfaceLinkContext => ({
  nodeId: '5',
  ipAddress: '10.0.0.44',
  ifIndex: 3,
  isAdmin: true,
  responseTimeResourceId: RT,
  snmpResourceId: SNMP,
  ...over
})

const shape = (ctx: IpInterfaceLinkContext) =>
  createIpInterfaceLinkGroups(ctx).map(group => [group.label, group.items.map(item => item.name)])

const item = (ctx: IpInterfaceLinkContext, name: string) =>
  createIpInterfaceLinkGroups(ctx).flatMap(group => group.items).find(i => i.name === name)

describe('createIpInterfaceLinkGroups', () => {
  it('gives an admin four groups, in order', () => {
    expect(shape(context())).toEqual([
      ['Inventory', [IP_INTERFACE_INFO_ITEM, 'metadata']],
      ['Monitoring', ['events-by-ip', 'events-by-ifindex']],
      ['Graphs', ['response-time', 'snmp-interface']],
      ['Admin', [IP_INTERFACE_DELETE_ITEM, 'rescan', 'schedule-outage']]
    ])
  })

  it('gives anyone else no Admin group', () => {
    expect(shape(context({ isAdmin: false })).map(([label]) => label)).toEqual(['Inventory', 'Monitoring', 'Graphs'])
  })

  // Provisiond finds the interface to delete by node and address, which fails for one of several
  // 0.0.0.0 interfaces after the REST call has answered 202.
  it('leaves out Delete for 0.0.0.0, keeping the other Admin items', () => {
    const admin = shape(context({ ipAddress: '0.0.0.0' })).find(([label]) => label === 'Admin')

    expect(admin).toEqual(['Admin', ['rescan', 'schedule-outage']])
  })

  it('leaves out events by address for 0.0.0.0', () => {
    expect(item(context({ ipAddress: '0.0.0.0' }), 'events-by-ip')).toBeUndefined()
    expect(item(context({ ipAddress: '0.0.0.0' }), 'events-by-ifindex')).toBeDefined()
  })

  it('leaves out events by ifIndex without one', () => {
    expect(item(context({ ifIndex: undefined }), 'events-by-ifindex')).toBeUndefined()
  })

  it('drops an empty Monitoring group', () => {
    expect(shape(context({ ipAddress: '0.0.0.0', ifIndex: undefined })).map(([label]) => label)).not.toContain('Monitoring')
  })

  it('leaves out Graphs without resources, and each graph without its own', () => {
    expect(shape(context({ responseTimeResourceId: undefined, snmpResourceId: undefined })).map(([label]) => label)).not.toContain('Graphs')
    expect(item(context({ snmpResourceId: undefined }), 'snmp-interface')).toBeUndefined()
    expect(item(context({ snmpResourceId: undefined }), 'response-time')).toBeDefined()
  })

  it('points each graph at its resource on the Resource Graphs page', () => {
    expect(item(context(), 'response-time')!.to).toEqual(graphsLocation([RT]))
    expect(item(context(), 'snmp-interface')!.to).toEqual(graphsLocation([SNMP]))
  })

  it('links the legacy pages, with the address encoded', () => {
    const ctx = context({ ipAddress: 'fe80::1%5' })

    expect(item(ctx, 'metadata')!.link).toBe('element/interface-metadata.jsp?node=5&ipAddr=fe80%3A%3A1%255')
    expect(item(ctx, 'rescan')!.link).toBe('element/rescan.jsp?node=5&ipaddr=fe80%3A%3A1%255')
    expect(item(ctx, 'schedule-outage')!.link)
      .toBe('admin/sched-outages/editoutage.jsp?newName=fe80%3A%3A1%255&addNew=true&ipAddr=fe80%3A%3A1%255')
    expect(item(ctx, 'events-by-ip')!.link).toBe('event/list?filter=node%3D5&filter=interface%3Dfe80%3A%3A1%255')
    expect(item(ctx, 'events-by-ifindex')!.link).toBe('event/list?filter=node%3D5&filter=ifindex%3D3')
  })

  it('names Info and Delete for the page to handle, with no target', () => {
    expect(item(context(), IP_INTERFACE_INFO_ITEM)).toEqual({ name: 'info', label: 'Info' })
    expect(item(context(), IP_INTERFACE_DELETE_ITEM)).toEqual({ name: 'delete', label: 'Delete' })
  })
})
