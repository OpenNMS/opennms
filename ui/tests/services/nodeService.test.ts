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

import { beforeEach, describe, expect, it, vi } from 'vitest'
import { getNodeAlarmStatus, getNodeIdsByIpAddress, getNodeIdsInCategory, getNodeAvailabilityPercentage, getNodeCriticalPath, getNodeNotificationStatus, lookupNodeById, resolveNodeId } from '@/services/nodeService'
import { rest, v2 } from '@/services/axiosInstances'

vi.mock('@/services/axiosInstances', () => ({
  rest: { get: vi.fn() },
  v2: { get: vi.fn() }
}))

describe('nodeService.getNodeCriticalPath', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('asks v2 for the node\'s critical path', async () => {
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: { criticalPathIp: '10.0.0.3', criticalPathServiceName: 'ICMP' }})

    const result = await getNodeCriticalPath('144')

    expect(v2.get).toHaveBeenCalledWith('/nodes/144/criticalPath')
    expect(result).toEqual(expect.objectContaining({
      success: true,
      payload: { criticalPathIp: '10.0.0.3', criticalPathServiceName: 'ICMP' }
    }))
  })

  // 204: the node has no critical path of its own, which is not a failure.
  it('answers a successful null for a node with none', async () => {
    vi.mocked(v2.get).mockResolvedValue({ status: 204, data: '' })

    expect(await getNodeCriticalPath('161')).toEqual(expect.objectContaining({ success: true, payload: null }))
  })

  it('answers a failed result when the request fails', async () => {
    vi.mocked(v2.get).mockRejectedValue(new Error('boom'))

    expect((await getNodeCriticalPath('161')).success).toBe(false)
  })
})

describe('nodeService.getNodeAlarmStatus', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('asks v2 for the node\'s alarm summary', async () => {
    const status = { severity: 'MAJOR', unacknowledgedCount: 1, unacknowledgedBySeverity: { CRITICAL: 0, MAJOR: 1, MINOR: 0, WARNING: 0 }}
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: status })

    const result = await getNodeAlarmStatus('144')

    expect(v2.get).toHaveBeenCalledWith('/nodes/144/alarmStatus')
    expect(result).toEqual(expect.objectContaining({ success: true, payload: status }))
  })

  it('answers a failed result when the request fails', async () => {
    vi.mocked(v2.get).mockRejectedValue(new Error('boom'))

    expect((await getNodeAlarmStatus('144')).success).toBe(false)
  })
})

describe('nodeService.getNodeNotificationStatus', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('asks v2 for the node\'s notification counts', async () => {
    const status = { user: 'admin', yourOutstanding: 2, allOutstanding: 5, total: 40 }
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: status })

    const result = await getNodeNotificationStatus('144')

    expect(v2.get).toHaveBeenCalledWith('/nodes/144/notificationStatus')
    expect(result).toEqual(expect.objectContaining({ success: true, payload: status }))
  })

  it('answers a failed result when the request fails', async () => {
    vi.mocked(v2.get).mockRejectedValue(new Error('boom'))

    expect((await getNodeNotificationStatus('144')).success).toBe(false)
  })
})

describe('nodeService.getNodeAvailabilityPercentage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(rest.get).mockResolvedValue({ data: { ipinterfaces: [] }})
  })

  it('sends no parameters for the plain rolling roster', async () => {
    await getNodeAvailabilityPercentage('144')

    expect(rest.get).toHaveBeenCalledWith('/availability/nodes/144', undefined)
  })

  it('sends the window and the page', async () => {
    await getNodeAvailabilityPercentage('144', 1000, 2000, { limit: 10, offset: 20 })

    expect(rest.get).toHaveBeenCalledWith('/availability/nodes/144', { params: { start: 1000, end: 2000, limit: 10, offset: 20 }})
  })

  it('asks for monitored interfaces only when told to', async () => {
    await getNodeAvailabilityPercentage('144', 1000, 2000, { limit: 10, offset: 0, withServices: true })

    expect(rest.get).toHaveBeenCalledWith('/availability/nodes/144', {
      params: { start: 1000, end: 2000, limit: 10, offset: 0, withServices: true }
    })
  })

  it('limits the roster to one interface when given its address', async () => {
    await getNodeAvailabilityPercentage('144', 1000, 2000, { limit: 1, offset: 0 }, 'fe80::1%5')

    expect(rest.get).toHaveBeenCalledWith('/availability/nodes/144', {
      params: { start: 1000, end: 2000, limit: 1, offset: 0, ipAddress: 'fe80::1%5' }
    })
  })

  it('answers false when the request fails', async () => {
    vi.mocked(rest.get).mockRejectedValue(new Error('boom'))

    expect(await getNodeAvailabilityPercentage('144')).toBe(false)
  })
})

describe('nodeService.resolveNodeId', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('asks v2 for a numeric id', async () => {
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: { id: 42, label: 'n' }})

    const result = await resolveNodeId('42')

    expect(v2.get).toHaveBeenCalledWith('/nodes/42')
    expect(rest.get).not.toHaveBeenCalled()
    expect(result.success).toBe(true)
    expect(result.payload).toBe('42')
  })

  it('answers null for a numeric id that does not exist', async () => {
    vi.mocked(v2.get).mockRejectedValue({ response: { status: 404 }})

    const result = await resolveNodeId('999')

    expect(result.success).toBe(true)
    expect(result.payload).toBeNull()
  })

  it('fails when the numeric lookup fails', async () => {
    vi.mocked(v2.get).mockRejectedValue({ response: { status: 500 }})

    const result = await resolveNodeId('42')

    expect(result.success).toBe(false)
  })

  it('resolves a foreign id with a slash through query parameters', async () => {
    vi.mocked(rest.get).mockResolvedValue({ status: 200, data: { node: [{ id: '163', foreignSource: 'slashtest', foreignId: 'a/b' }], totalCount: 1 }})

    const result = await resolveNodeId('slashtest:a/b')

    expect(rest.get).toHaveBeenCalledWith('/nodes', { params: { foreignSource: 'slashtest', foreignId: 'a/b', limit: 1 }})
    expect(v2.get).not.toHaveBeenCalled()
    expect(result.success).toBe(true)
    expect(result.payload).toBe('163')
  })

  it('splits at the first colon only', async () => {
    vi.mocked(rest.get).mockResolvedValue({ status: 200, data: { node: [{ id: 7, foreignSource: 'FS', foreignId: 'a:b' }] }})

    const result = await resolveNodeId('FS:a:b')

    expect(rest.get).toHaveBeenCalledWith('/nodes', { params: { foreignSource: 'FS', foreignId: 'a:b', limit: 1 }})
    expect(result.payload).toBe('7')
  })

  it('handles a single node object', async () => {
    vi.mocked(rest.get).mockResolvedValue({ status: 200, data: { node: { id: '12', foreignSource: 'FS', foreignId: 'x' }}})

    const result = await resolveNodeId('FS:x')

    expect(result.success).toBe(true)
    expect(result.payload).toBe('12')
  })

  it.each([
    ['an empty node array', { status: 200, data: { node: [], totalCount: 0 }}],
    ['a missing node', { status: 200, data: { totalCount: 0 }}],
    ['a 204', { status: 204, data: '' }],
    ['an empty body', { status: 200, data: '' }]
  ])('answers null for %s', async (_name, resp) => {
    vi.mocked(rest.get).mockResolvedValue(resp)

    const result = await resolveNodeId('FS:none')

    expect(result.success).toBe(true)
    expect(result.payload).toBeNull()
  })

  // v1 turns a value of null or notnull into an IS NULL or IS NOT NULL filter, so it can return a
  // node whose foreign id differs from the request.
  it('answers null when the v1 node has a different foreign id', async () => {
    vi.mocked(rest.get).mockResolvedValue({ status: 200, data: { node: [{ id: '9', foreignSource: 'FS', foreignId: 'other' }] }})

    const result = await resolveNodeId('FS:wanted')

    expect(result.success).toBe(true)
    expect(result.payload).toBeNull()
  })

  it('uses v2 for the foreign id null, which v1 would read as IS NULL', async () => {
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: { id: 31, foreignSource: 'nulltest', foreignId: 'null' }})

    const result = await resolveNodeId('nulltest:null')

    expect(v2.get).toHaveBeenCalledWith('/nodes/nulltest%3Anull')
    expect(rest.get).not.toHaveBeenCalled()
    expect(result.success).toBe(true)
    expect(result.payload).toBe('31')
  })

  it('uses v2 for the foreign id NOTNULL in any case', async () => {
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: { id: 32, foreignSource: 'nulltest', foreignId: 'NOTNULL' }})

    const result = await resolveNodeId('nulltest:NOTNULL')

    expect(v2.get).toHaveBeenCalledWith('/nodes/nulltest%3ANOTNULL')
    expect(rest.get).not.toHaveBeenCalled()
    expect(result.payload).toBe('32')
  })

  it('uses v2 for the foreign source null', async () => {
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: { id: 33, foreignSource: 'Null', foreignId: 'x' }})

    const result = await resolveNodeId('Null:x')

    expect(rest.get).not.toHaveBeenCalled()
    expect(result.payload).toBe('33')
  })

  it('answers null when the v2 node has a different foreign id', async () => {
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: { id: 34, foreignSource: 'nulltest', foreignId: 'x' }})

    const result = await resolveNodeId('nulltest:null')

    expect(result.success).toBe(true)
    expect(result.payload).toBeNull()
  })

  it('fails when the foreign id request fails', async () => {
    vi.mocked(rest.get).mockRejectedValue(new Error('boom'))

    const result = await resolveNodeId('FS:1')

    expect(result.success).toBe(false)
    expect(result.message).toBe('Failed to look up the node.')
  })
})

describe('nodeService.lookupNodeById', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('answers the node, encoding the id as one path segment', async () => {
    const node = { id: '153', label: 'something-226' }
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: node })

    const result = await lookupNodeById('My Source:a b#c')

    expect(v2.get).toHaveBeenCalledWith('/nodes/My%20Source%3Aa%20b%23c')
    expect(result.success).toBe(true)
    expect(result.payload).toEqual(node)
  })

  it('answers a successful null on a 404', async () => {
    vi.mocked(v2.get).mockRejectedValue({ response: { status: 404 }})

    const result = await lookupNodeById('42')

    expect(result.success).toBe(true)
    expect(result.payload).toBeNull()
  })

  it('fails on any other error', async () => {
    vi.mocked(v2.get).mockRejectedValue({ response: { status: 500 }})

    const result = await lookupNodeById('42')

    expect(result.success).toBe(false)
  })
})

describe('nodeService node id lookups', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('getNodeIdsInCategory searches by category name and returns numeric ids', async () => {
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: { node: [{ id: 3 }, { id: '7' }, { id: null }] }})

    expect(await getNodeIdsInCategory('Routers')).toEqual([3, 7])
    expect(v2.get).toHaveBeenCalledWith('/nodes?_s=category.name==Routers&limit=0')
  })

  it('getNodeIdsByIpAddress searches by interface address', async () => {
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: { node: [{ id: 5 }] }})

    expect(await getNodeIdsByIpAddress('10.0.0.1')).toEqual([5])
    expect(v2.get).toHaveBeenCalledWith('/nodes?_s=ipInterface.ipAddress==10.0.0.1&limit=0')
  })

  // the value is encoded twice (see lib/fiql), so the server's split on , ; ( ) can't see it
  it('getNodeIdsInCategory encodes FIQL and URL characters in the category name', async () => {
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: { node: [] }})

    await getNodeIdsInCategory('Routers,Switches;(Core) & Edge')

    expect(v2.get).toHaveBeenCalledWith('/nodes?_s=category.name==Routers%252CSwitches%253B%2528Core%2529%2520%2526%2520Edge&limit=0')
  })

  it('getNodeIdsByIpAddress keeps * as a wildcard and encodes the rest', async () => {
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: { node: [] }})

    await getNodeIdsByIpAddress('10.0.*.1,2')

    expect(v2.get).toHaveBeenCalledWith('/nodes?_s=ipInterface.ipAddress==10.0.*.1%252C2&limit=0')
  })

  it('both reject when the request fails', async () => {
    vi.mocked(v2.get).mockRejectedValue(new Error('boom'))

    await expect(getNodeIdsInCategory('Routers')).rejects.toThrow('boom')
    await expect(getNodeIdsByIpAddress('10.0.0.1')).rejects.toThrow('boom')
  })

  it('both answer no ids for an empty body', async () => {
    vi.mocked(v2.get).mockResolvedValue({ status: 204, data: '' })

    expect(await getNodeIdsInCategory('Routers')).toEqual([])
    expect(await getNodeIdsByIpAddress('10.0.0.1')).toEqual([])
  })
})
