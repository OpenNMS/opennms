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

import { findInterfaceGraphResources } from '@/components/Nodes/interfaceGraphResources'
import { GraphResource, NodeGraphResources } from '@/types'
import { describe, expect, it } from 'vitest'

// The shape of /rest/graphs/fornode/{node}?depth=1, from a live instance: a child's type is only in
// its id, after the parent's ('node[143].responseTime[10.0.0.1]'), and the parent may be a foreign
// id ('node[selfmonitor:152]'). An SNMP interface's ifIndex is an external value, as a string.
const child = (parentId: string, type: string, name: string, externalValueAttributes: Record<string, string> = {}): GraphResource => ({
  id: `${parentId}.${type}[${name}]`,
  label: name,
  name,
  link: '',
  typeLabel: type,
  parentId,
  stringPropertyAttributes: {},
  externalValueAttributes,
  rrdGraphAttributes: {},
  graphNames: ['some-graph']
})

const resources = (parentId: string, children: GraphResource[]): NodeGraphResources => ({
  resource: { ...child('', '', ''), id: parentId, parentId: null, children: { resource: children }},
  prefabGraphs: []
})

const NODE = 'node[FS:web-01]'

const tree = resources(NODE, [
  child(NODE, 'responseTime', '10.0.0.1'),
  child(NODE, 'status', 'fe80:0000:0000:0000:0000:0000:0000:0001%5'),
  child(NODE, 'responseTime', 'fe80:0000:0000:0000:0000:0000:0000:0001%5'),
  child(NODE, 'interfaceSnmp', 'eth0-0050568d1234', { nodeId: '5', ifIndex: '2' }),
  child(NODE, 'interfaceSnmp', 'eth1-0050568d5678', { nodeId: '5', ifIndex: '3' })
])

describe('findInterfaceGraphResources', () => {
  it('finds the response time resource by the stored address', () => {
    expect(findInterfaceGraphResources(tree, '10.0.0.1').responseTimeResourceId).toBe('node[FS:web-01].responseTime[10.0.0.1]')
    expect(findInterfaceGraphResources(tree, 'fe80:0000:0000:0000:0000:0000:0000:0001%5').responseTimeResourceId).toBe('node[FS:web-01].responseTime[fe80:0000:0000:0000:0000:0000:0000:0001%5]')
    expect(findInterfaceGraphResources(tree, '10.0.0.9').responseTimeResourceId).toBeUndefined()
  })

  it('finds the SNMP resource by ifIndex', () => {
    expect(findInterfaceGraphResources(tree, '10.0.0.1', 3).snmpResourceId).toBe('node[FS:web-01].interfaceSnmp[eth1-0050568d5678]')
  })

  it('ignores an SNMP resource of another ifIndex', () => {
    expect(findInterfaceGraphResources(tree, '10.0.0.1', 7).snmpResourceId).toBeUndefined()
  })

  it('finds nothing without an ifIndex', () => {
    expect(findInterfaceGraphResources(tree, '10.0.0.1').snmpResourceId).toBeUndefined()
  })

  it('does not take another type\'s resource of the same name', () => {
    const statusOnly = resources(NODE, [child(NODE, 'status', '10.0.0.1')])

    expect(findInterfaceGraphResources(statusOnly, '10.0.0.1').responseTimeResourceId).toBeUndefined()
  })

  it('leaves out a resource that has no graphs', () => {
    const noGraphs = resources(NODE, [
      { ...child(NODE, 'responseTime', '10.0.0.1'), graphNames: [] },
      { ...child(NODE, 'interfaceSnmp', 'eth0-0050568d1234', { ifIndex: '2' }), graphNames: [] }
    ])

    expect(findInterfaceGraphResources(noGraphs, '10.0.0.1', 2)).toEqual({})
  })

  // An SNMP interface may have no IP address at all.
  it('finds only the SNMP resource without an address', () => {
    expect(findInterfaceGraphResources(tree, undefined, 3)).toEqual({ snmpResourceId: 'node[FS:web-01].interfaceSnmp[eth1-0050568d5678]' })
  })

  it('finds nothing in a node with no children', () => {
    expect(findInterfaceGraphResources({ ...tree, resource: { ...tree.resource, children: undefined }}, '10.0.0.1', 3)).toEqual({})
  })
})
