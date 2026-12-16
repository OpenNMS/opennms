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
  IP_INTERFACE_LOOKUP_PATH,
  IP_INTERFACE_LOOKUP_ROUTE_NAME,
  IP_INTERFACE_PATH,
  IP_INTERFACE_ROUTE_NAME,
  ipInterfaceByIdRoute,
  ipInterfaceRoute
} from '@/lib/ipInterfaceRoute'
import { createMemoryHistory, createRouter } from 'vue-router'
import { describe, expect, it } from 'vitest'

const Page = { template: '<div />' }

const makeRouter = () => createRouter({
  history: createMemoryHistory(),
  routes: [
    { path: '/', component: Page },
    { path: IP_INTERFACE_PATH, name: IP_INTERFACE_ROUTE_NAME, component: Page, props: true },
    { path: IP_INTERFACE_LOOKUP_PATH, name: IP_INTERFACE_LOOKUP_ROUTE_NAME, component: Page, props: true }
  ]
})

describe('ipInterfaceRoute', () => {
  it('names the page and passes the node id and address as given', () => {
    expect(ipInterfaceRoute(5, '10.0.0.1')).toEqual({ name: 'IP Interface Details', params: { id: '5', ip: '10.0.0.1' }})
  })

  it('encodes a scoped IPv6 address in the path', () => {
    expect(makeRouter().resolve(ipInterfaceRoute(5, 'fe80::1%5')).path).toBe('/node/5/interface/fe80::1%255')
  })

  it('gives the address back unencoded', async () => {
    const router = makeRouter()
    await router.push(ipInterfaceRoute(5, 'fe80::1%5'))

    expect(router.currentRoute.value.params.ip).toBe('fe80::1%5')
    expect(router.currentRoute.value.params.id).toBe('5')
  })

  it('round-trips an IPv4 address', async () => {
    const router = makeRouter()
    await router.push('/node/5/interface/10.0.0.44')

    expect(router.currentRoute.value.name).toBe(IP_INTERFACE_ROUTE_NAME)
    expect(router.currentRoute.value.params.ip).toBe('10.0.0.44')
  })

  // The server builds this URL (ElementConstants.ipInterfaceUri, NodeResourceType.ipInterfaceLink),
  // for the legacy interface.jsp redirect and for JSP and Java links: the route must read it back.
  it('reads the URL the server builds for a scoped IPv6 address', async () => {
    const router = makeRouter()
    await router.push('/node/SmokeTests:TestMachine1/interface/fe80:0000:0000:0000:0000:0000:0000:0001%255')

    expect(router.currentRoute.value.params.id).toBe('SmokeTests:TestMachine1')
    expect(router.currentRoute.value.params.ip).toBe('fe80:0000:0000:0000:0000:0000:0000:0001%5')
  })
})

describe('ipInterfaceByIdRoute', () => {
  it('names the lookup page with the interface id', () => {
    expect(ipInterfaceByIdRoute(349)).toEqual({ name: 'IP Interface Lookup', params: { ipInterfaceId: '349' }})
    expect(makeRouter().resolve(ipInterfaceByIdRoute(349)).path).toBe('/interface/349')
  })
})
