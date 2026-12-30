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
  createSnmpInterfaceLinkGroups,
  SNMP_INTERFACE_DELETE_ITEM,
  SNMP_INTERFACE_FLOWS_ITEM,
  SNMP_INTERFACE_INFO_ITEM,
  SnmpInterfaceLinkContext
} from '@/components/Nodes/SnmpInterfaces/snmpInterfaceLinkGroups'
import { graphsLocation } from '@/lib/resourceGraphLinks'
import { describe, expect, it } from 'vitest'

const SNMP = 'node[5].interfaceSnmp[en4-0050568d1234]'

const context = (over: Partial<SnmpInterfaceLinkContext> = {}): SnmpInterfaceLinkContext => ({
  nodeId: '5',
  ifIndex: 11,
  hasFlows: true,
  isAdmin: true,
  snmpResourceId: SNMP,
  ...over
})

const shape = (ctx: SnmpInterfaceLinkContext) =>
  createSnmpInterfaceLinkGroups(ctx).map(group => [group.label, group.items.map(item => item.label)])

const item = (ctx: SnmpInterfaceLinkContext, name: string) =>
  createSnmpInterfaceLinkGroups(ctx).flatMap(group => group.items).find(i => i.name === name)

describe('createSnmpInterfaceLinkGroups', () => {
  it('gives an admin four groups, in order', () => {
    expect(shape(context())).toEqual([
      ['Inventory', ['Info']],
      ['Monitoring', ['View Events by ifIndex']],
      ['Graphs', ['SNMP Interface Data', 'Flow Graphs']],
      ['Admin', ['Delete']]
    ])
  })

  it('gives Inventory only when there is nothing else to show', () => {
    expect(shape(context({ isAdmin: false, snmpResourceId: undefined, hasFlows: false, ifIndex: undefined })))
      .toEqual([['Inventory', ['Info']]])
  })

  it('gives anyone but an admin no Admin group', () => {
    expect(shape(context({ isAdmin: false })).map(([label]) => label)).toEqual(['Inventory', 'Monitoring', 'Graphs'])
  })

  it('leaves out each graph without its own data', () => {
    expect(shape(context({ snmpResourceId: undefined }))).toContainEqual(['Graphs', ['Flow Graphs']])
    expect(shape(context({ hasFlows: false }))).toContainEqual(['Graphs', ['SNMP Interface Data']])
  })

  it('leaves out events and both graphs without a valid ifIndex', () => {
    expect(shape(context({ ifIndex: undefined }))).toEqual([['Inventory', ['Info']], ['Admin', ['Delete']]])
  })

  it('links the events and the graph of this interface', () => {
    expect(item(context(), 'events-by-ifindex')!.link).toBe('event/list?filter=node%3D5&filter=ifindex%3D11')
    expect(item(context(), 'snmp-interface')!.to).toEqual(graphsLocation([SNMP]))
  })

  it('names Info, Flow Graphs and Delete for the page to handle, with no target', () => {
    expect(item(context(), SNMP_INTERFACE_INFO_ITEM)).toEqual({ name: 'info', label: 'Info' })
    expect(item(context(), SNMP_INTERFACE_FLOWS_ITEM)).toEqual({ name: 'flow-graphs', label: 'Flow Graphs' })
    expect(item(context(), SNMP_INTERFACE_DELETE_ITEM)).toEqual({ name: 'delete', label: 'Delete' })
  })
})
