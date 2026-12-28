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
  v2: { get: vi.fn(), delete: vi.fn() }
}))

import { v2 } from '@/services/axiosInstances'
import {
  deleteSnmpInterface,
  getNodeSnmpInterface,
  getSnmpInterfaceIpInterfaces
} from '@/services/snmpInterfaceDetailsService'

const get = vi.mocked(v2.get)
const del = vi.mocked(v2.delete)

const httpError = (status: number) => Object.assign(new Error(`HTTP ${status}`), { response: { status }})

describe('snmpInterfaceDetailsService', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  describe('getNodeSnmpInterface', () => {
    it('asks for the interface by node and ifIndex', async () => {
      get.mockResolvedValue({ status: 200, data: { id: 9, ifIndex: 0 }})

      const result = await getNodeSnmpInterface('5', 0)

      expect(get).toHaveBeenCalledWith('/nodes/5/snmpinterfaces/0')
      expect(result).toEqual({ kind: 'found', snmpInterface: { id: 9, ifIndex: 0 }})
    })

    it('answers an empty body as notFound', async () => {
      get.mockResolvedValue({ status: 204, data: '' })

      expect(await getNodeSnmpInterface('5', 11)).toEqual({ kind: 'notFound' })
    })

    it.each([
      [404, 'notFound'],
      [500, 'failed']
    ])('answers %s as %s', async (status, kind) => {
      get.mockRejectedValue(httpError(status))

      expect(await getNodeSnmpInterface('5', 11)).toEqual({ kind })
    })
  })

  describe('getSnmpInterfaceIpInterfaces', () => {
    it('asks for all the node\'s IP interfaces on the ifIndex', async () => {
      get.mockResolvedValue({ status: 200, data: { ipInterface: [{ id: '1' }] }})

      const result = await getSnmpInterfaceIpInterfaces('5', 11)

      expect(get).toHaveBeenCalledWith('/nodes/5/ipinterfaces?limit=0&_s=snmpInterface.ifIndex==11')
      expect(result).toMatchObject({ success: true, payload: [{ id: '1' }] })
    })

    it('answers no content as an empty list', async () => {
      get.mockResolvedValue({ status: 204, data: '' })

      expect(await getSnmpInterfaceIpInterfaces('5', 11)).toMatchObject({ success: true, payload: [] })
    })

    it('answers an error as a failure', async () => {
      get.mockRejectedValue(httpError(500))

      expect(await getSnmpInterfaceIpInterfaces('5', 11)).toMatchObject({ success: false })
    })
  })

  describe('deleteSnmpInterface', () => {
    it('deletes by node and ifIndex', async () => {
      del.mockResolvedValue({ status: 204 })

      expect(await deleteSnmpInterface('5', 11)).toBe('deleted')
      expect(del).toHaveBeenCalledWith('/nodes/5/snmpinterfaces/11')
    })

    it.each([
      [404, 'notFound'],
      [500, 'failed']
    ])('answers %s as %s', async (status, deletion) => {
      del.mockRejectedValue(httpError(status))

      expect(await deleteSnmpInterface('5', 11)).toBe(deletion)
    })
  })
})
