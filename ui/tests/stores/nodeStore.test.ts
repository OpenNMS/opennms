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

import { describe, it, expect, beforeEach, vi } from 'vitest'
import { setActivePinia, createPinia } from 'pinia'
import { useNodeStore } from '@/stores/nodeStore'
import API from '@/services'
import { IpInterface, Node, SnmpInterface } from '@/types'
import { createResultWithPayload } from '@/types/validation'

const found = (node: unknown) => createResultWithPayload<Node | null>(true, '', node as Node)
const notFound = createResultWithPayload<Node | null>(true, '', null)
const failed = createResultWithPayload<Node | null>(false, 'Failed to look up the node.')

vi.mock('@/services', () => ({
  default: {
    getSnmpInterfaces: vi.fn(),
    getIpInterfaces: vi.fn(),
    getNodeById: vi.fn(),
    lookupNodeById: vi.fn(),
    getNodeIpInterfaces: vi.fn(),
    nodeExistsInRequisition: vi.fn(),
    getNodeCriticalPath: vi.fn(),
    getNodeServicesByName: vi.fn(),
    getNodeSnmpInterfaces: vi.fn(),
    getNodeAvailabilityPercentage: vi.fn()
  }
}))

const createMockSnmpInterface = (id: number, nodeId: number): SnmpInterface => ({
  collect: true,
  collectFlag: 'C',
  collectionUserSpecified: false,
  hasEgressFlows: false,
  hasFlows: false,
  hasIngressFlows: false,
  id,
  ifAdminStatus: 1,
  ifAlias: null,
  ifDescr: null,
  ifIndex: id,
  ifName: null,
  ifOperStatus: 1,
  ifSpeed: 0,
  ifType: 6,
  lastCapsdPoll: 0,
  lastEgressFlow: null,
  lastIngressFlow: null,
  lastSnmpPoll: 0,
  nodeId,
  physAddr: null,
  poll: true,
  pollFlag: 'P'
})

const createMockIpInterface = (id: string, nodeId: number, ipAddress: string): IpInterface => ({
  id,
  ipAddress,
  isManaged: 'M',
  ifIndex: '1',
  isDown: false,
  lastCapsdPoll: 0,
  lastEgressFlow: null,
  lastIngressFlow: null,
  monitoredServiceCount: 0,
  nodeId,
  snmpInterface: undefined,
  snmpPrimary: '',
  hostName: ''
} as unknown as IpInterface)

describe('useNodeStore', () => {
  let store: ReturnType<typeof useNodeStore>

  beforeEach(() => {
    setActivePinia(createPinia())
    store = useNodeStore()
    vi.clearAllMocks()
  })

  describe('getSnmpInterfacesForNodes', () => {
    it('groups a mocked response containing interfaces for two nodes into nodeToSnmpInterfaceMap', async () => {
      const node1Snmp1 = createMockSnmpInterface(101, 1)
      const node1Snmp2 = createMockSnmpInterface(102, 1)
      const node2Snmp1 = createMockSnmpInterface(201, 2)

      vi.mocked(API.getSnmpInterfaces).mockResolvedValue({
        snmpInterface: [node1Snmp1, node1Snmp2, node2Snmp1],
        totalCount: 3,
        count: 3,
        offset: 0
      })

      await store.getSnmpInterfacesForNodes(['1', '2'])

      expect(store.nodeToSnmpInterfaceMap.get('1')).toEqual([node1Snmp1, node1Snmp2])
      expect(store.nodeToSnmpInterfaceMap.get('2')).toEqual([node2Snmp1])
    })

    it('leaves an empty map when the service returns false', async () => {
      vi.mocked(API.getSnmpInterfaces).mockResolvedValue(false)

      await store.getSnmpInterfacesForNodes(['1', '2'])

      expect(store.nodeToSnmpInterfaceMap.size).toEqual(0)
    })

    it('leaves an empty map when the service returns an empty interface list', async () => {
      vi.mocked(API.getSnmpInterfaces).mockResolvedValue({
        snmpInterface: [],
        totalCount: 0,
        count: 0,
        offset: 0
      })

      await store.getSnmpInterfacesForNodes(['1', '2'])

      expect(store.nodeToSnmpInterfaceMap.size).toEqual(0)
    })

    it('resets the map to empty and does not call the service when nodeIds is empty', async () => {
      await store.getSnmpInterfacesForNodes([])

      expect(API.getSnmpInterfaces).not.toHaveBeenCalled()
      expect(store.nodeToSnmpInterfaceMap.size).toEqual(0)
    })

    it('ignores a stale response that resolves after a newer request (latest request wins)', async () => {
      const staleSnmp = createMockSnmpInterface(101, 1)
      const freshSnmp = createMockSnmpInterface(201, 2)

      let resolveFirst: (value: unknown) => void = () => {}
      const firstResponse = new Promise((resolve) => {
        resolveFirst = resolve
      })
      vi.mocked(API.getSnmpInterfaces)
        .mockReturnValueOnce(firstResponse as ReturnType<typeof API.getSnmpInterfaces>)
        .mockResolvedValueOnce({ snmpInterface: [freshSnmp], totalCount: 1, count: 1, offset: 0 })

      const firstCall = store.getSnmpInterfacesForNodes(['1'])
      await store.getSnmpInterfacesForNodes(['2'])

      // The first request's response arrives on the wire after the second's.
      resolveFirst({ snmpInterface: [staleSnmp], totalCount: 1, count: 1, offset: 0 })
      await firstCall

      expect(store.nodeToSnmpInterfaceMap.get('2')).toEqual([freshSnmp])
      expect(store.nodeToSnmpInterfaceMap.has('1')).toBe(false)
    })

    it('does not let an in-flight response overwrite a subsequent empty-ids reset', async () => {
      const staleSnmp = createMockSnmpInterface(101, 1)

      let resolveFirst: (value: unknown) => void = () => {}
      const firstResponse = new Promise((resolve) => {
        resolveFirst = resolve
      })
      vi.mocked(API.getSnmpInterfaces).mockReturnValueOnce(firstResponse as ReturnType<typeof API.getSnmpInterfaces>)

      const firstCall = store.getSnmpInterfacesForNodes(['1'])
      await store.getSnmpInterfacesForNodes([])

      resolveFirst({ snmpInterface: [staleSnmp], totalCount: 1, count: 1, offset: 0 })
      await firstCall

      expect(store.nodeToSnmpInterfaceMap.size).toEqual(0)
    })
  })

  // NMS-20125 PR review (B1): getIpInterfacesForNodes now REPLACES nodeToIpInterfaceMap
  // wholesale (mirroring getSnmpInterfacesForNodes) instead of mutating it in place, and is
  // sequenced the same way, so these tests mirror the getSnmpInterfacesForNodes suite above.
  describe('getIpInterfacesForNodes', () => {
    it('groups a mocked response containing interfaces for two nodes into nodeToIpInterfaceMap', async () => {
      const node1Ip1 = createMockIpInterface('101', 1, '10.0.0.1')
      const node1Ip2 = createMockIpInterface('102', 1, '10.0.0.2')
      const node2Ip1 = createMockIpInterface('201', 2, '10.0.1.1')

      vi.mocked(API.getIpInterfaces).mockResolvedValue({
        ipInterface: [node1Ip1, node1Ip2, node2Ip1],
        totalCount: 3,
        count: 3,
        offset: 0
      })

      await store.getIpInterfacesForNodes(['1', '2'], false)

      expect(store.nodeToIpInterfaceMap.get('1')).toEqual([node1Ip1, node1Ip2])
      expect(store.nodeToIpInterfaceMap.get('2')).toEqual([node2Ip1])
    })

    it('leaves an empty map when the service returns false', async () => {
      vi.mocked(API.getIpInterfaces).mockResolvedValue(false)

      await store.getIpInterfacesForNodes(['1', '2'], false)

      expect(store.nodeToIpInterfaceMap.size).toEqual(0)
    })

    it('leaves an empty map when the service returns an empty interface list', async () => {
      vi.mocked(API.getIpInterfaces).mockResolvedValue({
        ipInterface: [],
        totalCount: 0,
        count: 0,
        offset: 0
      })

      await store.getIpInterfacesForNodes(['1', '2'], false)

      expect(store.nodeToIpInterfaceMap.size).toEqual(0)
    })

    it('resets the map to empty and does not call the service when nodeIds is empty', async () => {
      await store.getIpInterfacesForNodes([], false)

      expect(API.getIpInterfaces).not.toHaveBeenCalled()
      expect(store.nodeToIpInterfaceMap.size).toEqual(0)
    })

    it('ignores a stale response that resolves after a newer request (latest request wins)', async () => {
      const staleIp = createMockIpInterface('101', 1, '10.0.0.1')
      const freshIp = createMockIpInterface('201', 2, '10.0.1.1')

      let resolveFirst: (value: unknown) => void = () => {}
      const firstResponse = new Promise((resolve) => {
        resolveFirst = resolve
      })
      vi.mocked(API.getIpInterfaces)
        .mockReturnValueOnce(firstResponse as ReturnType<typeof API.getIpInterfaces>)
        .mockResolvedValueOnce({ ipInterface: [freshIp], totalCount: 1, count: 1, offset: 0 })

      const firstCall = store.getIpInterfacesForNodes(['1'], false)
      await store.getIpInterfacesForNodes(['2'], false)

      // The first request's response arrives on the wire after the second's.
      resolveFirst({ ipInterface: [staleIp], totalCount: 1, count: 1, offset: 0 })
      await firstCall

      expect(store.nodeToIpInterfaceMap.get('2')).toEqual([freshIp])
      expect(store.nodeToIpInterfaceMap.has('1')).toBe(false)
    })

    it('does not let an in-flight response overwrite a subsequent empty-ids reset', async () => {
      const staleIp = createMockIpInterface('101', 1, '10.0.0.1')

      let resolveFirst: (value: unknown) => void = () => {}
      const firstResponse = new Promise((resolve) => {
        resolveFirst = resolve
      })
      vi.mocked(API.getIpInterfaces).mockReturnValueOnce(firstResponse as ReturnType<typeof API.getIpInterfaces>)

      const firstCall = store.getIpInterfacesForNodes(['1'], false)
      await store.getIpInterfacesForNodes([], false)

      resolveFirst({ ipInterface: [staleIp], totalCount: 1, count: 1, offset: 0 })
      await firstCall

      expect(store.nodeToIpInterfaceMap.size).toEqual(0)
    })
  })
})

describe('nodeStore getNodeById', () => {
  const node = { id: '42', label: 'srv-42' } as unknown as Node

  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('publishes the fetched node and marks it loaded', async () => {
    vi.mocked(API.lookupNodeById).mockResolvedValue(found(node))
    const store = useNodeStore()

    await store.getNodeById({ id: '42' } as Node)

    expect(store.node).toEqual(node)
    expect(store.nodeLoaded).toBe(true)
  })

  // The store is global and outlives the page. Without a reset, a second node's page renders
  // the first node's label and ids until the new fetch lands.
  it('clears the previous node before fetching another', async () => {
    vi.mocked(API.lookupNodeById).mockResolvedValue(found(node))
    const store = useNodeStore()
    await store.getNodeById({ id: '42' } as Node)

    let nodeDuringFetch: unknown
    let loadedDuringFetch: unknown
    vi.mocked(API.lookupNodeById).mockImplementation(async () => {
      nodeDuringFetch = { ...store.node }
      loadedDuringFetch = store.nodeLoaded
      return found({ id: '99', label: 'srv-99' })
    })

    await store.getNodeById({ id: '99' } as Node)

    expect(nodeDuringFetch).toEqual({})
    expect(loadedDuringFetch).toBe(false)
    expect(store.node).toEqual({ id: '99', label: 'srv-99' })
  })

  // A failed fetch must not leave the previous node's data on screen, nor claim to be loaded.
  it('leaves no node loaded when the request fails, and records the failure', async () => {
    vi.mocked(API.lookupNodeById).mockResolvedValue(found(node))
    const store = useNodeStore()
    await store.getNodeById({ id: '42' } as Node)

    vi.mocked(API.lookupNodeById).mockResolvedValue(failed)
    await store.getNodeById({ id: '99' } as Node)

    expect(store.node).toEqual({})
    expect(store.nodeLoaded).toBe(false)
    expect(store.nodeLoadError).toBe('failed')
  })

  // A 404 is an answer: the node does not exist. Every other failure leaves that open.
  it('records notFound when the lookup answers a null node', async () => {
    vi.mocked(API.lookupNodeById).mockResolvedValue(notFound)
    const store = useNodeStore()

    await store.getNodeById({ id: '99' } as Node)

    expect(store.node).toEqual({})
    expect(store.nodeLoaded).toBe(false)
    expect(store.nodeLoadError).toBe('notFound')
  })

  it('looks the node up by its id as a string', async () => {
    vi.mocked(API.lookupNodeById).mockResolvedValue(found(node))
    const store = useNodeStore()

    await store.getNodeById({ id: 42 } as unknown as Node)

    expect(API.lookupNodeById).toHaveBeenCalledWith('42')
  })

  // The interface tables fetch by node id on their own, and only replace their rows on a
  // successful response -- so a 404 for the node would otherwise leave the previous node's
  // interfaces sitting under the new id.
  it('clears the interfaces when the request fails', async () => {
    vi.mocked(API.lookupNodeById).mockResolvedValue(failed)
    const store = useNodeStore()
    store.ipInterfaces = [{ id: 'ip1' }] as never
    store.ipInterfacesTotalCount = 1
    store.snmpInterfaces = [{ id: 5 }] as never
    store.snmpInterfacesTotalCount = 1

    await store.getNodeById({ id: '99' } as Node)

    expect(store.ipInterfaces).toEqual([])
    expect(store.ipInterfacesTotalCount).toBe(0)
    expect(store.snmpInterfaces).toEqual([])
    expect(store.snmpInterfacesTotalCount).toBe(0)
  })

  it('clears the failure flag when a later fetch succeeds', async () => {
    vi.mocked(API.lookupNodeById).mockResolvedValue(failed)
    const store = useNodeStore()
    await store.getNodeById({ id: '99' } as Node)

    vi.mocked(API.lookupNodeById).mockResolvedValue(found(node))
    await store.getNodeById({ id: '42' } as Node)

    expect(store.nodeLoadError).toBeNull()
    expect(store.nodeLoaded).toBe(true)
  })
})

describe('nodeStore getNodeSnmpPrimaryInterface', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  // The node payload carries no interfaces, and the IP Interfaces table only holds its current
  // page, so the address the Update SNMP action needs is asked for directly.
  it('asks for the node SNMP-primary interface and keeps its address', async () => {
    vi.mocked(API.getNodeIpInterfaces).mockResolvedValue({
      ipInterface: [{ id: 'ip2', ipAddress: '10.0.0.44', snmpPrimary: 'P' }],
      totalCount: 1, count: 1, offset: 0
    } as never)
    const store = useNodeStore()

    await store.getNodeSnmpPrimaryInterface('42')

    expect(API.getNodeIpInterfaces).toHaveBeenCalledWith('42', {
      limit: 1,
      offset: 0,
      _s: 'snmpPrimary==P'
    })
    expect(store.snmpPrimaryIpAddress).toBe('10.0.0.44')
  })

  it('holds no address for a node with no SNMP-primary interface', async () => {
    vi.mocked(API.getNodeIpInterfaces).mockResolvedValue({
      ipInterface: [], totalCount: 0, count: 0, offset: 0
    } as never)
    const store = useNodeStore()
    store.snmpPrimaryIpAddress = '10.0.0.1'

    await store.getNodeSnmpPrimaryInterface('42')

    expect(store.snmpPrimaryIpAddress).toBeUndefined()
  })

  it('holds no address when the request fails', async () => {
    vi.mocked(API.getNodeIpInterfaces).mockResolvedValue(false as never)
    const store = useNodeStore()
    store.snmpPrimaryIpAddress = '10.0.0.1'

    await store.getNodeSnmpPrimaryInterface('42')

    expect(store.snmpPrimaryIpAddress).toBeUndefined()
  })
})

const deferred = <T>() => {
  let resolve: (value: T) => void = () => undefined
  const promise = new Promise<T>((r) => {
    resolve = r
  })

  return { promise, resolve }
}

// Moving between nodes fires these off per node id; the responses can come back in any order.
describe('nodeStore stale node responses', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('discards a node response a newer request has superseded', async () => {
    const first = deferred<unknown>()
    const second = deferred<unknown>()
    vi.mocked(API.lookupNodeById)
      .mockImplementationOnce(() => first.promise as never)
      .mockImplementationOnce(() => second.promise as never)
    const store = useNodeStore()

    const firstCall = store.getNodeById({ id: '1' } as Node)
    const secondCall = store.getNodeById({ id: '2' } as Node)

    second.resolve(found({ id: '2', label: 'node-2' }))
    await secondCall
    first.resolve(found({ id: '1', label: 'node-1' }))
    await firstCall

    expect(store.node).toEqual({ id: '2', label: 'node-2' })
    expect(store.nodeLoaded).toBe(true)
  })

  // The failure path wipes every panel's data, so a superseded failure must not fire at all.
  it('discards a superseded failure rather than clearing the node that did load', async () => {
    const first = deferred<unknown>()
    const second = deferred<unknown>()
    vi.mocked(API.lookupNodeById)
      .mockImplementationOnce(() => first.promise as never)
      .mockImplementationOnce(() => second.promise as never)
    const store = useNodeStore()
    store.ipInterfaces = [{ id: 7 }] as never

    const firstCall = store.getNodeById({ id: '1' } as Node)
    const secondCall = store.getNodeById({ id: '2' } as Node)

    second.resolve(found({ id: '2', label: 'node-2' }))
    await secondCall
    first.resolve(failed)
    await firstCall

    expect(store.node).toEqual({ id: '2', label: 'node-2' })
    expect(store.nodeLoadError).toBeNull()
    expect(store.ipInterfaces).toEqual([{ id: 7 }])
  })

  // A stale address here builds admin/updateSnmp.jsp for an address that is not the node's.
  it('discards an SNMP-primary response a newer request has superseded', async () => {
    const first = deferred<unknown>()
    const second = deferred<unknown>()
    vi.mocked(API.getNodeIpInterfaces)
      .mockImplementationOnce(() => first.promise as never)
      .mockImplementationOnce(() => second.promise as never)
    const store = useNodeStore()

    const firstCall = store.getNodeSnmpPrimaryInterface('1')
    const secondCall = store.getNodeSnmpPrimaryInterface('2')

    second.resolve({ ipInterface: [{ ipAddress: '10.0.0.2' }], totalCount: 1, count: 1, offset: 0 })
    await secondCall
    first.resolve({ ipInterface: [{ ipAddress: '10.0.0.1' }], totalCount: 1, count: 1, offset: 0 })
    await firstCall

    expect(store.snmpPrimaryIpAddress).toBe('10.0.0.2')
  })
})

// Same hazard in the panels' own fetches: they are fired per node id as the user moves between
// nodes, and per page as the paginator moves.
describe('nodeStore stale panel responses', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  interface OnceMock {
    mockImplementationOnce: (fn: () => never) => OnceMock
  }

  const racePair = <T>(mock: OnceMock) => {
    const first = deferred<T>()
    const second = deferred<T>()
    mock.mockImplementationOnce(() => first.promise as never)
      .mockImplementationOnce(() => second.promise as never)

    return { first, second }
  }

  // The details page keeps the interface tables mounted across node ids, so rows left up while a
  // new node's fetch is in flight are the PREVIOUS node's -- rendered under the new node's id.
  // An ifIndex collides across nodes, so a link built that way goes somewhere real and wrong.
  describe('clears interfaces before fetching a new node', () => {
    it('empties the SNMP rows as soon as the fetch starts', async () => {
      const pending = deferred<never>()
      vi.mocked(API.getNodeSnmpInterfaces).mockImplementationOnce(() => pending.promise as never)
      const store = useNodeStore()
      store.snmpInterfaces = [{ id: 1, ifIndex: 7 }] as never
      store.snmpInterfacesTotalCount = 1

      const inFlight = store.getNodeSnmpInterfaces({ id: '99' })

      // still in flight: the previous node's rows must already be gone
      expect(store.snmpInterfaces).toEqual([])
      expect(store.snmpInterfacesTotalCount).toBe(0)

      pending.resolve({ snmpInterface: [{ id: 2, ifIndex: 1 }], totalCount: 1 } as never)
      await inFlight

      expect(store.snmpInterfaces).toEqual([{ id: 2, ifIndex: 1 }])
    })

    it('empties the IP rows as soon as the fetch starts', async () => {
      const pending = deferred<never>()
      vi.mocked(API.getNodeIpInterfaces).mockImplementationOnce(() => pending.promise as never)
      const store = useNodeStore()
      store.ipInterfaces = [{ id: '1', ipAddress: '10.0.0.7' }] as never
      store.ipInterfacesTotalCount = 1

      const inFlight = store.getNodeIpInterfaces({ id: '99' })

      expect(store.ipInterfaces).toEqual([])
      expect(store.ipInterfacesTotalCount).toBe(0)

      pending.resolve({ ipInterface: [{ id: '2' }], totalCount: 1 } as never)
      await inFlight

      expect(store.ipInterfaces).toEqual([{ id: '2' }])
    })

    // A failed fetch leaves nothing rather than the node the user navigated away from.
    it('leaves the rows empty when the fetch fails', async () => {
      vi.mocked(API.getNodeSnmpInterfaces).mockResolvedValueOnce(false as never)
      const store = useNodeStore()
      store.snmpInterfaces = [{ id: 1, ifIndex: 7 }] as never

      await store.getNodeSnmpInterfaces({ id: '99' })

      expect(store.snmpInterfaces).toEqual([])
    })
  })

  // What the node info dialog reads to pick a node's best IP. Filled from this fetch rather than
  // a second request of its own.
  it('records the fetched IP interfaces against the node', async () => {
    vi.mocked(API.getNodeIpInterfaces).mockResolvedValueOnce(
      { ipInterface: [{ id: '1', ipAddress: '10.0.0.7', snmpPrimary: 'P' }], totalCount: 1 } as never)
    const store = useNodeStore()

    await store.getNodeIpInterfaces({ id: '42' })

    expect(store.nodeToIpInterfaceMap.get('42')).toEqual([
      { id: '1', ipAddress: '10.0.0.7', snmpPrimary: 'P' }
    ])
  })

  // Only ever one node at a time here, so the map holds that node alone -- the node list fills it
  // via getIpInterfacesForNodes instead, and the two never run on the same page.
  it('replaces the map rather than accumulating nodes', async () => {
    const store = useNodeStore()
    vi.mocked(API.getNodeIpInterfaces).mockResolvedValueOnce({ ipInterface: [{ id: '1' }], totalCount: 1 } as never)
    await store.getNodeIpInterfaces({ id: '42' })
    vi.mocked(API.getNodeIpInterfaces).mockResolvedValueOnce({ ipInterface: [{ id: '2' }], totalCount: 1 } as never)
    await store.getNodeIpInterfaces({ id: '99' })

    expect([...store.nodeToIpInterfaceMap.keys()]).toEqual(['99'])
  })

  it('discards superseded SNMP interfaces', async () => {
    const { first, second } = racePair(vi.mocked(API.getNodeSnmpInterfaces) as never)
    const store = useNodeStore()

    const firstCall = store.getNodeSnmpInterfaces({ id: '1' })
    const secondCall = store.getNodeSnmpInterfaces({ id: '2' })

    second.resolve({ snmpInterface: [{ id: 2 }], totalCount: 1 } as never)
    await secondCall
    first.resolve({ snmpInterface: [{ id: 1 }], totalCount: 9 } as never)
    await firstCall

    expect(store.snmpInterfaces).toEqual([{ id: 2 }])
    expect(store.snmpInterfacesTotalCount).toBe(1)
  })

  it('discards superseded IP interfaces', async () => {
    const { first, second } = racePair(vi.mocked(API.getNodeIpInterfaces) as never)
    const store = useNodeStore()

    const firstCall = store.getNodeIpInterfaces({ id: '1' })
    const secondCall = store.getNodeIpInterfaces({ id: '2' })

    second.resolve({ ipInterface: [{ id: 'ip2' }], totalCount: 1 } as never)
    await secondCall
    first.resolve({ ipInterface: [{ id: 'ip1' }], totalCount: 9 } as never)
    await firstCall

    expect(store.ipInterfaces).toEqual([{ id: 'ip2' }])
    expect(store.ipInterfacesTotalCount).toBe(1)
  })
})

describe('nodeStore getNodeExistsInRequisition', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('asks about the node\'s foreign source and id, and keeps the answer', async () => {
    vi.mocked(API.nodeExistsInRequisition).mockResolvedValue(true)
    const store = useNodeStore()

    await store.getNodeExistsInRequisition({ id: '7', foreignSource: 'fs', foreignId: 'fid' })

    expect(API.nodeExistsInRequisition).toHaveBeenCalledWith('fs', 'fid')
    expect(store.existsInRequisition).toBe(true)
    expect(store.existsInRequisitionNodeId).toBe('7')
  })

  it('has no answer while the check is pending', async () => {
    let resolve: (value: boolean) => void = () => undefined
    vi.mocked(API.nodeExistsInRequisition).mockImplementationOnce(() => new Promise((r) => {
      resolve = r
    }))
    const store = useNodeStore()
    store.existsInRequisitionNodeId = '6'

    const pending = store.getNodeExistsInRequisition({ id: '7', foreignSource: 'fs', foreignId: 'fid' })

    expect(store.existsInRequisitionNodeId).toBeUndefined()
    resolve(false)
    await pending
    expect(store.existsInRequisitionNodeId).toBe('7')
  })

  it('does not ask about a node with no foreign source', async () => {
    const store = useNodeStore()
    store.existsInRequisition = true

    await store.getNodeExistsInRequisition({ id: '7', foreignSource: null as never, foreignId: null as never })

    expect(API.nodeExistsInRequisition).not.toHaveBeenCalled()
    expect(store.existsInRequisition).toBe(false)
    expect(store.existsInRequisitionNodeId).toBe('7')
  })

  // null is "could not tell"; offering a link that may 404 is worse than leaving it out.
  it('treats a failed check as not in a requisition', async () => {
    vi.mocked(API.nodeExistsInRequisition).mockResolvedValue(null)
    const store = useNodeStore()

    await store.getNodeExistsInRequisition({ id: '7', foreignSource: 'fs', foreignId: 'fid' })

    expect(store.existsInRequisition).toBe(false)
    expect(store.existsInRequisitionNodeId).toBe('7')
  })

  it('discards a superseded answer', async () => {
    let resolveFirst: (value: boolean) => void = () => undefined
    vi.mocked(API.nodeExistsInRequisition)
      .mockImplementationOnce(() => new Promise((r) => {
        resolveFirst = r
      }))
      .mockResolvedValueOnce(false)
    const store = useNodeStore()

    const first = store.getNodeExistsInRequisition({ id: '1', foreignSource: 'fs', foreignId: 'one' })
    await store.getNodeExistsInRequisition({ id: '2', foreignSource: 'fs', foreignId: 'two' })
    resolveFirst(true)
    await first

    expect(store.existsInRequisition).toBe(false)
    expect(store.existsInRequisitionNodeId).toBe('2')
  })

  it('is cleared when the next node fails to load', async () => {
    vi.mocked(API.lookupNodeById).mockResolvedValue(failed)
    const store = useNodeStore()
    store.existsInRequisition = true
    store.existsInRequisitionNodeId = '98'

    await store.getNodeById({ id: '99' } as Node)

    expect(store.existsInRequisition).toBe(false)
    expect(store.existsInRequisitionNodeId).toBeUndefined()
  })
})

describe('nodeStore getNodeCriticalPath', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  const path = { criticalPathIp: '10.0.0.3', criticalPathServiceName: 'ICMP' }

  it('keeps the node\'s critical path', async () => {
    vi.mocked(API.getNodeCriticalPath).mockResolvedValue({ success: true, message: '', payload: path })
    const store = useNodeStore()

    await store.getNodeCriticalPath('144')

    expect(API.getNodeCriticalPath).toHaveBeenCalledWith('144')
    expect(store.criticalPath).toEqual(path)
  })

  it('holds none for a node without one', async () => {
    vi.mocked(API.getNodeCriticalPath).mockResolvedValue({ success: true, message: '', payload: null })
    const store = useNodeStore()
    store.criticalPath = path

    await store.getNodeCriticalPath('161')

    expect(store.criticalPath).toBeUndefined()
  })

  it('holds none when the request fails', async () => {
    vi.mocked(API.getNodeCriticalPath).mockResolvedValue({ success: false, message: 'boom' })
    const store = useNodeStore()
    store.criticalPath = path

    await store.getNodeCriticalPath('161')

    expect(store.criticalPath).toBeUndefined()
  })

  it('discards a superseded answer', async () => {
    let resolveFirst: (value: unknown) => void = () => undefined
    vi.mocked(API.getNodeCriticalPath)
      .mockImplementationOnce(() => new Promise((r) => {
        resolveFirst = r
      }) as never)
      .mockResolvedValueOnce({ success: true, message: '', payload: null })
    const store = useNodeStore()

    const first = store.getNodeCriticalPath('144')
    await store.getNodeCriticalPath('161')
    resolveFirst({ success: true, message: '', payload: path })
    await first

    expect(store.criticalPath).toBeUndefined()
  })

  it('is cleared when the next node fails to load', async () => {
    vi.mocked(API.lookupNodeById).mockResolvedValue(failed)
    const store = useNodeStore()
    store.criticalPath = path

    await store.getNodeById({ id: '99' } as Node)

    expect(store.criticalPath).toBeUndefined()
  })
})

describe('nodeStore getNodeLinkServices', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  const ssh = [{ serviceName: 'SSH', ipAddress: '10.0.0.1' }]

  it('asks for the six link services and keeps them', async () => {
    vi.mocked(API.getNodeServicesByName).mockResolvedValue({ success: true, message: '', payload: ssh })
    const store = useNodeStore()

    await store.getNodeLinkServices('152')

    expect(API.getNodeServicesByName).toHaveBeenCalledWith('152', ['Telnet', 'SSH', 'HTTP', 'HTTPS', 'Dell-OpenManage', 'MS-RDP'])
    expect(store.linkServices).toEqual(ssh)
  })

  it('holds none when the request fails', async () => {
    vi.mocked(API.getNodeServicesByName).mockResolvedValue({ success: false, message: 'boom' })
    const store = useNodeStore()
    store.linkServices = ssh

    await store.getNodeLinkServices('152')

    expect(store.linkServices).toEqual([])
  })

  it('discards a superseded answer', async () => {
    let resolveFirst: (value: unknown) => void = () => undefined
    vi.mocked(API.getNodeServicesByName)
      .mockImplementationOnce(() => new Promise((r) => {
        resolveFirst = r
      }) as never)
      .mockResolvedValueOnce({ success: true, message: '', payload: [] })
    const store = useNodeStore()

    const first = store.getNodeLinkServices('152')
    await store.getNodeLinkServices('161')
    resolveFirst({ success: true, message: '', payload: ssh })
    await first

    expect(store.linkServices).toEqual([])
  })

  it('is cleared when the next node fails to load', async () => {
    vi.mocked(API.lookupNodeById).mockResolvedValue(failed)
    const store = useNodeStore()
    store.linkServices = ssh

    await store.getNodeById({ id: '99' } as Node)

    expect(store.linkServices).toEqual([])
  })
})

// The IP Interface page's Info panel stays open from one interface to the next, as the node's does.
describe('nodeStore ipInterfaceInfoExpanded', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
  })

  it('starts closed and remembers being opened', () => {
    const store = useNodeStore()
    expect(store.ipInterfaceInfoExpanded).toBe(false)

    store.setIpInterfaceInfoExpanded(true)
    expect(store.ipInterfaceInfoExpanded).toBe(true)
  })
})

// The SNMP Interface page's Info panel stays open from one interface to the next too.
describe('nodeStore snmpInterfaceInfoExpanded', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
  })

  it('starts closed and remembers being opened', () => {
    const store = useNodeStore()
    expect(store.snmpInterfaceInfoExpanded).toBe(false)

    store.setSnmpInterfaceInfoExpanded(true)
    expect(store.snmpInterfaceInfoExpanded).toBe(true)
  })
})
