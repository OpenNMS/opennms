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

vi.mock('@/services/axiosInstances', () => ({
  v2: { get: vi.fn() },
  rest: { delete: vi.fn() }
}))

import { rest, v2 } from '@/services/axiosInstances'
import {
  deleteIpInterface,
  getIpInterfaceById,
  getIpInterfacePollingPackages,
  getIpInterfaceServices,
  getNodeIpInterface,
  getNodeIpInterfaceCount
} from '@/services/ipInterfaceDetailsService'

const get = vi.mocked(v2.get)
const del = vi.mocked(rest.delete)

const httpError = (status: number, data: unknown = '') => Object.assign(new Error(`HTTP ${status}`), { response: { status, data }})

const SCOPED = 'fe80::1%5'

describe('ipInterfaceDetailsService', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  describe('getNodeIpInterface', () => {
    it('asks for the address as one encoded path segment', async () => {
      get.mockResolvedValue({ status: 200, data: { id: '9', ipAddress: SCOPED }})

      const result = await getNodeIpInterface('5', SCOPED)

      expect(get).toHaveBeenCalledWith('/nodes/5/ipinterfaces/fe80%3A%3A1%255')
      expect(result).toEqual({ kind: 'found', ipInterface: { id: '9', ipAddress: SCOPED }})
    })

    it.each([
      [400, 'invalid'],
      [404, 'notFound'],
      [500, 'failed']
    ])('answers %s as %s', async (status, kind) => {
      get.mockRejectedValue(httpError(status))

      expect(await getNodeIpInterface('5', '10.0.0.44')).toEqual({ kind })
    })

    it('keeps the server\'s message for an ambiguous IPv6 address', async () => {
      const message = 'fe80::1 matches 2 interfaces of node 5 (fe80::1%2, fe80::1%3). Add the scope to name one, sending its % as %25.'
      get.mockRejectedValue(httpError(404, `${message}\n`))

      expect(await getNodeIpInterface('5', 'fe80::1')).toEqual({ kind: 'notFound', message })
    })

    it('leaves out a 404 body that is not a plain message', async () => {
      get.mockRejectedValue(httpError(404, '<html><body>Not Found</body></html>'))

      expect(await getNodeIpInterface('5', '10.0.0.44')).toEqual({ kind: 'notFound' })
    })

    it('answers a request that never reached the server as failed', async () => {
      get.mockRejectedValue(new Error('network'))

      expect(await getNodeIpInterface('5', '10.0.0.44')).toEqual({ kind: 'failed' })
    })
  })

  describe('getIpInterfaceById', () => {
    it('finds the node, address and ifIndex of an interface id', async () => {
      get.mockResolvedValue({ status: 200, data: { ipInterface: [{ id: '77', nodeId: 5, ipAddress: SCOPED, ifIndex: 3 }], totalCount: 1 }})

      const result = await getIpInterfaceById('77')

      expect(get).toHaveBeenCalledWith('/ipinterfaces?limit=1&_s=id==77')
      expect(result.success).toBe(true)
      expect(result.payload).toEqual({ nodeId: '5', ipAddress: SCOPED, ifIndex: 3 })
    })

    it('answers no content as not found', async () => {
      get.mockResolvedValue({ status: 204, data: '' })

      const result = await getIpInterfaceById('77')

      expect(result.success).toBe(true)
      expect(result.payload).toBeNull()
    })

    it('answers a failed request as failed', async () => {
      get.mockRejectedValue(httpError(500))

      expect((await getIpInterfaceById('77')).success).toBe(false)
    })
  })

  describe('getIpInterfaceServices', () => {
    it('asks for the interface services that are not deleted, by its stored address', async () => {
      get.mockResolvedValue({ status: 200, data: { service: [] }})

      await getIpInterfaceServices('5', SCOPED)

      expect(get).toHaveBeenCalledWith(
        '/ifservices?limit=0&_s=node.id==5;ipInterface.ipAddress==fe80%253A%253A1%25255;status!=D')
    })

    it('answers the service names, whether each is polled and whether it is down, sorted by name', async () => {
      get.mockResolvedValue({
        status: 200,
        data: {
          service: [
            { serviceType: { name: 'SSH' }, status: 'A', down: false },
            { serviceType: { name: 'HTTP' }, status: 'A', down: true },
            { serviceType: { name: 'ICMP' }, status: 'A', down: false }
          ]
        }
      })

      expect((await getIpInterfaceServices('5', '10.0.0.44')).payload).toEqual([
        { name: 'HTTP', polled: true, down: true },
        { name: 'ICMP', polled: true, down: false },
        { name: 'SSH', polled: true, down: false }
      ])
    })

    it.each(['U', 'F', 'N', 'S', 'R', undefined])('answers a service of status %s as not polled', async (status) => {
      get.mockResolvedValue({ status: 200, data: { service: [{ serviceType: { name: 'HTTP' }, status, down: false }] }})

      expect((await getIpInterfaceServices('5', '10.0.0.44')).payload).toEqual([{ name: 'HTTP', polled: false, down: false }])
    })

    it('answers no content as no services', async () => {
      get.mockResolvedValue({ status: 204, data: '' })

      const result = await getIpInterfaceServices('5', '10.0.0.44')

      expect(result.success).toBe(true)
      expect(result.payload).toEqual([])
    })

    it('answers false when the request fails', async () => {
      get.mockRejectedValue(httpError(500))

      expect((await getIpInterfaceServices('5', '10.0.0.44')).success).toBe(false)
    })
  })

  describe('getIpInterfacePollingPackages', () => {
    it('answers the packages', async () => {
      get.mockResolvedValue({ status: 200, data: [{ name: 'example1', services: ['ICMP'] }] })

      const result = await getIpInterfacePollingPackages('5', SCOPED)

      expect(get).toHaveBeenCalledWith('/nodes/5/ipinterfaces/fe80%3A%3A1%255/pollingPackages')
      expect(result).toEqual({ kind: 'ok', packages: [{ name: 'example1', services: ['ICMP'] }] })
    })

    it('answers a 403 as forbidden, not as a failure', async () => {
      get.mockRejectedValue(httpError(403, 'User user does not have access.'))

      expect(await getIpInterfacePollingPackages('5', '10.0.0.44')).toEqual({ kind: 'forbidden' })
    })

    it('answers another refusal as failed, with the server message', async () => {
      get.mockRejectedValue(httpError(404, 'Node 5 has no interface 10.0.0.44.'))

      expect(await getIpInterfacePollingPackages('5', '10.0.0.44'))
        .toEqual({ kind: 'failed', message: 'Node 5 has no interface 10.0.0.44.' })
    })

    it('answers a server error as failed, with a message of its own', async () => {
      get.mockRejectedValue(httpError(500, '<html>Cannot load the poller configuration</html>'))

      expect(await getIpInterfacePollingPackages('5', '10.0.0.44'))
        .toEqual({ kind: 'failed', message: 'Unable to load polling packages.' })
    })
  })

  describe('deleteIpInterface', () => {
    it('asks the v1 API to delete the interface, which only sends the event', async () => {
      del.mockResolvedValue({ status: 202 })

      expect(await deleteIpInterface('5', SCOPED)).toBe(true)
      expect(del).toHaveBeenCalledWith('/nodes/5/ipinterfaces/fe80%3A%3A1%255')
    })

    it('answers false when the request fails', async () => {
      del.mockRejectedValue(httpError(404))

      expect(await deleteIpInterface('5', '10.0.0.44')).toBe(false)
    })
  })

  describe('getNodeIpInterfaceCount', () => {
    it('counts every interface of the node, as Provisiond does, those marked deleted included', async () => {
      get.mockResolvedValue({ status: 200, data: { ipInterface: [{}], totalCount: 3 }})

      expect((await getNodeIpInterfaceCount('5')).payload).toBe(3)
      expect(get).toHaveBeenCalledWith('/nodes/5/ipinterfaces?limit=1')
    })

    it('answers no content as none', async () => {
      get.mockResolvedValue({ status: 204, data: '' })

      expect((await getNodeIpInterfaceCount('5')).payload).toBe(0)
    })

    it('answers false when the request fails', async () => {
      get.mockRejectedValue(httpError(500))

      expect((await getNodeIpInterfaceCount('5')).success).toBe(false)
    })
  })
})
