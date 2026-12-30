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

import IpInterfaceDetails from '@/containers/IpInterfaceDetails.vue'
import { createIpInterfaceLinkGroups, IpInterfaceLinkContext } from '@/components/Nodes/IpInterfaces/ipInterfaceLinkGroups'
import { pageItemName } from '@/composables/usePageTitle'
import { IP_INTERFACE_PATH, IP_INTERFACE_ROUTE_NAME, ipInterfaceRoute } from '@/lib/ipInterfaceRoute'
import API from '@/services'
import { useAuthStore } from '@/stores/authStore'
import { useMenuStore } from '@/stores/menuStore'
import { useNodeStore } from '@/stores/nodeStore'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'

vi.mock('@/services', () => ({
  default: {
    resolveNodeId: vi.fn(),
    getNodeIpInterface: vi.fn(),
    getNodeIpInterfaceCount: vi.fn(),
    deleteIpInterface: vi.fn(),
    getGraphResourcesForNode: vi.fn()
  }
}))

const showSnackBar = vi.fn()
vi.mock('@/composables/useSnackbar', () => ({
  default: () => ({ showSnackBar })
}))

const getInterface = vi.mocked(API.getNodeIpInterface)
const resolveNodeId = vi.mocked(API.resolveNodeId)
const getCount = vi.mocked(API.getNodeIpInterfaceCount)
const deleteInterface = vi.mocked(API.deleteIpInterface)
const getGraphResources = vi.mocked(API.getGraphResourcesForNode)

// Children as /rest/graphs/fornode gives them: the type only in the id.
const graphChild = (id: string, name: string, externalValueAttributes: Record<string, string> = {}) =>
  ({ id, name, parentId: 'node[5]', externalValueAttributes, graphNames: ['some-graph'] })
const graphTree = (...children: unknown[]) => ({ resource: { id: 'node[5]', parentId: null, children: { resource: children }}, prefabGraphs: [] }) as any

const stub = (name: string, props: string[]) => ({ name, props, template: `<div data-test="${name}"></div>` })

const STUBS = {
  IpInterfaceBadges: stub('IpInterfaceBadges', ['ipInterface']),
  DetailsLinks: stub('DetailsLinks', ['baseHref', 'groups', 'availableWidth', 'label']),
  IpInterfaceInfoPanel: stub('IpInterfaceInfoPanel', ['node', 'ipInterface']),
  IpInterfaceStatusBanner: stub('IpInterfaceStatusBanner', ['interfaceId', 'isManaged']),
  IpInterfaceAvailabilityPanel: stub('IpInterfaceAvailabilityPanel', ['nodeId', 'ipAddress', 'baseHref']),
  OutagesTable: stub('OutagesTable', ['ipAddress', 'title']),
  EventsTable: stub('EventsTable', ['ipAddress', 'ifIndex', 'title']),
  NodeLookupMessage: true,
  IpInterfaceDeleteDialog: stub('IpInterfaceDeleteDialog', ['visible', 'ipAddress', 'nodeLabel', 'lastInterface']),
  RouterLink: RouterLinkStub
}

const ipInterface = (over: Record<string, unknown> = {}) => ({
  id: '10',
  ipAddress: '10.0.0.44',
  hostName: 'web-01.example.com',
  isManaged: 'M',
  ifIndex: 3,
  snmpPrimary: 'P',
  ...over
}) as any

// The menus of that interface, for an admin.
const linkGroups = (over: Partial<IpInterfaceLinkContext> = {}) =>
  createIpInterfaceLinkGroups({ nodeId: '5', ipAddress: '10.0.0.44', ifIndex: 3, isAdmin: true, ...over })

const deferred = <T>() => {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((r) => {
    resolve = r
  })

  return { promise, resolve }
}

const Page = { template: '<div />' }

const mountPage = async (path: string) => {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: Page },
      { path: '/nodes', name: 'Nodes', component: Page },
      { path: '/node/:id', name: 'Node Details', component: Page },
      { path: IP_INTERFACE_PATH, name: IP_INTERFACE_ROUTE_NAME, component: IpInterfaceDetails, props: true }
    ]
  })
  await router.push(path)
  await router.isReady()

  const pinia = createTestingPinia({ stubActions: false })
  const nodeStore = useNodeStore(pinia)
  nodeStore.getNodeById = vi.fn(async (node: any) => {
    nodeStore.node = { id: Number(node.id), label: 'web-01' } as any
    nodeStore.nodeLoaded = true
  }) as any
  useMenuStore(pinia).mainMenu = { homeUrl: '/home', baseHref: '/opennms/' } as any
  useAuthStore(pinia).whoAmI = { roles: ['ROLE_ADMIN'] } as any

  const App = defineComponent({ render: () => h(RouterView) })
  const wrapper = mount(App, {
    global: { plugins: [router, pinia, PrimeVue], stubs: STUBS }
  })
  await flushPromises()

  return { wrapper, router, nodeStore }
}

const panel = (wrapper: any, name: string) => wrapper.findComponent({ name })
const panels = (wrapper: any, name: string) => wrapper.findAllComponents({ name })

describe('IpInterfaceDetails.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    getInterface.mockResolvedValue({ kind: 'found', ipInterface: ipInterface() })
    getGraphResources.mockResolvedValue(null)
  })

  it('shows Graphs links for the resources that exist', async () => {
    getGraphResources.mockResolvedValue(graphTree(
      graphChild('node[5].responseTime[10.0.0.44]', '10.0.0.44'),
      graphChild('node[5].interfaceSnmp[eth0]', 'eth0', { ifIndex: '3' })
    ))
    const { wrapper } = await mountPage('/node/5/interface/10.0.0.44')

    expect(getGraphResources).toHaveBeenCalledWith('5')
    expect(panel(wrapper, 'DetailsLinks').props('groups')).toEqual(linkGroups({
      responseTimeResourceId: 'node[5].responseTime[10.0.0.44]',
      snmpResourceId: 'node[5].interfaceSnmp[eth0]'
    }))
  })

  it('fetches the graph resources once for the interfaces of a node', async () => {
    const { router } = await mountPage('/node/5/interface/10.0.0.44')
    getInterface.mockResolvedValue({ kind: 'found', ipInterface: ipInterface({ ipAddress: '10.0.0.45' }) })

    await router.push(ipInterfaceRoute(5, '10.0.0.45'))
    await flushPromises()

    expect(getGraphResources).toHaveBeenCalledTimes(1)
  })

  it('shows no Graphs menu when the lookup fails', async () => {
    const { wrapper } = await mountPage('/node/5/interface/10.0.0.44')

    expect(panel(wrapper, 'DetailsLinks').props('groups').map((group: any) => group.label)).toEqual(['Inventory', 'Monitoring', 'Admin'])
  })

  it('shows the interface page for a node and address', async () => {
    const { wrapper } = await mountPage('/node/5/interface/10.0.0.44')

    expect(getInterface).toHaveBeenCalledWith('5', '10.0.0.44')
    expect(wrapper.get('[data-test=page-title]').text()).toBe('Interface: 10.0.0.44 (web-01.example.com)')
    expect(panel(wrapper, 'PageHeader').props('crumbs')).toEqual([
      { label: 'Nodes', to: '/nodes' },
      { label: 'web-01', to: { name: 'Node Details', params: { id: '5' }}},
      { label: '10.0.0.44' }
    ])
    expect(pageItemName.value).toBe('10.0.0.44')

    expect(panel(wrapper, 'IpInterfaceBadges').props('ipInterface').ipAddress).toBe('10.0.0.44')
    expect(panel(wrapper, 'DetailsLinks').props()).toMatchObject({ baseHref: '/opennms/', label: 'Interface links', groups: linkGroups() })
    expect(panel(wrapper, 'DetailsLinks').attributes('data-test')).toBe('ip-interface-links')
    expect(panel(wrapper, 'IpInterfaceStatusBanner').props()).toEqual({ interfaceId: '10', isManaged: 'M' })
    expect(panel(wrapper, 'IpInterfaceAvailabilityPanel').props()).toEqual({ nodeId: '5', ipAddress: '10.0.0.44', baseHref: '/opennms/' })
    expect(panel(wrapper, 'OutagesTable').props()).toEqual({ ipAddress: '10.0.0.44', title: 'Recent Outages' })
    expect(panels(wrapper, 'EventsTable').map((p: any) => p.props())).toEqual([
      { ipAddress: '10.0.0.44', ifIndex: undefined, title: 'Recent Events (IP Address: 10.0.0.44)' },
      { ipAddress: undefined, ifIndex: 3, title: 'Recent Events (ifIndex: 3)' }
    ])
  })

  it('leaves the hostname out of the heading when it is the address', async () => {
    getInterface.mockResolvedValue({ kind: 'found', ipInterface: ipInterface({ hostName: '10.0.0.44' }) })
    const { wrapper } = await mountPage('/node/5/interface/10.0.0.44')

    expect(wrapper.get('[data-test=page-title]').text()).toBe('Interface: 10.0.0.44')
  })

  it('hides the IP events panel for 0.0.0.0 and the ifIndex panel without an ifIndex', async () => {
    getInterface.mockResolvedValue({ kind: 'found', ipInterface: ipInterface({ ipAddress: '0.0.0.0', ifIndex: 4 }) })
    const noIp = await mountPage('/node/5/interface/0.0.0.0')
    expect(panels(noIp.wrapper, 'EventsTable').map((p: any) => p.props('ifIndex'))).toEqual([4])

    getInterface.mockResolvedValue({ kind: 'found', ipInterface: ipInterface({ ifIndex: -1 }) })
    const noIfIndex = await mountPage('/node/5/interface/10.0.0.44')
    expect(panels(noIfIndex.wrapper, 'EventsTable').map((p: any) => p.props('ipAddress'))).toEqual(['10.0.0.44'])
  })

  it('shows nothing of the previous interface while the next one loads', async () => {
    const { wrapper, router } = await mountPage('/node/5/interface/10.0.0.44')
    const next = deferred<any>()
    getInterface.mockReturnValueOnce(next.promise)

    await router.push(ipInterfaceRoute(5, '10.0.0.45'))
    await flushPromises()

    for (const name of ['IpInterfaceBadges', 'DetailsLinks', 'IpInterfaceStatusBanner', 'IpInterfaceAvailabilityPanel', 'OutagesTable', 'EventsTable']) {
      expect(panel(wrapper, name).exists()).toBe(false)
    }
    expect(wrapper.get('[data-test=page-title]').text()).toBe('Interface: 10.0.0.45')
    expect(pageItemName.value).toBeNull()

    next.resolve({ kind: 'found', ipInterface: ipInterface({ ipAddress: '10.0.0.45', hostName: null }) })
    await flushPromises()
    expect(panel(wrapper, 'IpInterfaceAvailabilityPanel').props('ipAddress')).toBe('10.0.0.45')
  })

  it('opens the info panel from the toggle and from Info', async () => {
    const { wrapper, nodeStore } = await mountPage('/node/5/interface/10.0.0.44')
    expect(panel(wrapper, 'IpInterfaceInfoPanel').exists()).toBe(false)

    await wrapper.get('[data-test="ip-interface-info-toggle"]').trigger('click')
    expect(panel(wrapper, 'IpInterfaceInfoPanel').exists()).toBe(true)

    nodeStore.setIpInterfaceInfoExpanded(false)
    await flushPromises()
    panel(wrapper, 'DetailsLinks').vm.$emit('action', 'info')
    await flushPromises()
    expect(panel(wrapper, 'IpInterfaceInfoPanel').exists()).toBe(true)
  })

  // The panel needs the node, so until it has loaded there is nothing for the toggle to control.
  it('says the info panel is expanded only while it is shown', async () => {
    const { wrapper, nodeStore } = await mountPage('/node/5/interface/10.0.0.44')
    const toggle = () => wrapper.get('[data-test="ip-interface-info-toggle"]').attributes()
    nodeStore.setIpInterfaceInfoExpanded(true)
    nodeStore.nodeLoaded = false
    await flushPromises()

    expect(toggle()['aria-expanded']).toBe('false')
    expect(toggle()).not.toHaveProperty('aria-controls')

    nodeStore.nodeLoaded = true
    await flushPromises()
    expect(toggle()['aria-expanded']).toBe('true')
    expect(toggle()['aria-controls']).toBe('ip-interface-info')
    expect(wrapper.find('#ip-interface-info').exists()).toBe(true)
  })

  it('resolves a foreign id to the canonical route, keeping the address', async () => {
    const stored = 'fe80:0000:0000:0000:0000:0000:0000:0001%5'
    resolveNodeId.mockResolvedValue({ success: true, message: '', payload: '5' } as any)
    getInterface.mockResolvedValue({ kind: 'found', ipInterface: ipInterface({ ipAddress: stored }) })
    const { router } = await mountPage('/node/FS:web-01/interface/fe80:0000:0000:0000:0000:0000:0000:0001%255')

    expect(resolveNodeId).toHaveBeenCalledWith('FS:web-01')
    expect(router.currentRoute.value.params).toEqual({ id: '5', ip: stored })
    expect(getInterface).toHaveBeenCalledWith('5', stored)
  })

  it('replaces another spelling of the address with the stored one', async () => {
    // The server finds an interface by any spelling of its address and answers with the stored,
    // full form (IPAddress.toDbString), as for a compressed or unscoped IPv6 address.
    const stored = 'fe80:0000:0000:0000:0000:0000:0000:0001%5'
    getInterface.mockResolvedValue({ kind: 'found', ipInterface: ipInterface({ ipAddress: stored }) })
    const { wrapper, router } = await mountPage('/node/5/interface/FE80::1%255')

    expect(router.currentRoute.value.params).toEqual({ id: '5', ip: stored })
    expect(getInterface).toHaveBeenLastCalledWith('5', stored)
    expect(wrapper.find('[data-test="ip-interface-lookup-message"]').exists()).toBe(false)
    expect(panel(wrapper, 'IpInterfaceAvailabilityPanel').props('ipAddress')).toBe(stored)
  })

  it('shows the interface-not-found message with a link to the node', async () => {
    getInterface.mockResolvedValue({ kind: 'notFound' })
    const { wrapper } = await mountPage('/node/5/interface/10.0.0.99')

    const message = wrapper.get('[data-test="ip-interface-lookup-message"]')
    expect(message.text()).toContain('Node web-01 has no interface \'10.0.0.99\'.')
    expect(wrapper.findAllComponents(RouterLinkStub).at(-1)!.props('to')).toEqual({ name: 'Node Details', params: { id: '5' }})
    expect(panel(wrapper, 'IpInterfaceStatusBanner').exists()).toBe(false)
  })

  it('shows the server\'s message for an unscoped IPv6 address several interfaces share', async () => {
    const reason = 'fe80::1 matches 2 interfaces of node 5 (fe80::1%2, fe80::1%3). Add the scope to name one, sending its % as %25.'
    getInterface.mockResolvedValue({ kind: 'notFound', message: reason })
    const { wrapper } = await mountPage('/node/5/interface/fe80::1')

    const message = wrapper.get('[data-test="ip-interface-lookup-message"]').text()
    expect(message).toContain(reason)
    expect(message).not.toContain('has no interface')
  })

  it('says an address is not valid', async () => {
    getInterface.mockResolvedValue({ kind: 'invalid' })
    const { wrapper } = await mountPage('/node/5/interface/nope')

    expect(wrapper.get('[data-test="ip-interface-lookup-message"]').text()).toContain('\'nope\' is not a valid IP address.')
  })

  it('offers to try again after a failure', async () => {
    getInterface.mockResolvedValueOnce({ kind: 'failed' })
    const { wrapper } = await mountPage('/node/5/interface/10.0.0.44')
    expect(wrapper.get('[data-test="ip-interface-lookup-message"]').text()).toContain('Interface \'10.0.0.44\' could not be loaded. Try again later.')

    await wrapper.get('[data-test="ip-interface-retry"]').trigger('click')
    await flushPromises()

    expect(panel(wrapper, 'IpInterfaceStatusBanner').exists()).toBe(true)
  })

  it('shows the node lookup message when the node does not exist', async () => {
    const { wrapper, nodeStore } = await mountPage('/node/5/interface/10.0.0.44')
    nodeStore.nodeLoadError = 'notFound'
    await flushPromises()

    const message = panel(wrapper, 'NodeLookupMessage')
    expect(message.props('state')).toBe('notFound')
    expect(panel(wrapper, 'IpInterfaceStatusBanner').exists()).toBe(false)
  })

  // Admin -> Delete: confirmed, then the v1 DELETE, which only asks Provisiond to delete it.
  describe('Delete', () => {
    const dialog = (wrapper: any) => panel(wrapper, 'IpInterfaceDeleteDialog')

    const askToDelete = async (count: number | null) => {
      getCount.mockResolvedValue(count === null ? { success: false, message: 'nope' } : { success: true, message: '', payload: count })
      const page = await mountPage('/node/5/interface/fe80::1%255')
      getInterface.mockClear()
      panel(page.wrapper, 'DetailsLinks').vm.$emit('action', 'delete')
      await flushPromises()

      return page
    }

    beforeEach(() => {
      getInterface.mockResolvedValue({ kind: 'found', ipInterface: ipInterface({ ipAddress: 'fe80::1%5' }) })
    })

    it('asks first, naming the interface and the node', async () => {
      const { wrapper } = await askToDelete(3)

      expect(getCount).toHaveBeenCalledWith('5')
      expect(dialog(wrapper).props()).toEqual({ visible: true, ipAddress: 'fe80::1%5', nodeLabel: 'web-01', lastInterface: 'no' })
      expect(deleteInterface).not.toHaveBeenCalled()
    })

    it('deletes after confirming and goes to the node', async () => {
      deleteInterface.mockResolvedValue(true)
      const { wrapper, router } = await askToDelete(3)

      dialog(wrapper).vm.$emit('ok')
      await flushPromises()

      expect(deleteInterface).toHaveBeenCalledWith('5', 'fe80::1%5')
      expect(showSnackBar).toHaveBeenCalledWith({ msg: 'Deletion of interface fe80::1%5 requested. It may still show for a moment.' })
      expect(router.currentRoute.value.name).toBe('Node Details')
      expect(router.currentRoute.value.params.id).toBe('5')
    })

    it('goes to the node list after deleting the last interface', async () => {
      deleteInterface.mockResolvedValue(true)
      const { wrapper, router } = await askToDelete(1)
      expect(dialog(wrapper).props('lastInterface')).toBe('yes')

      dialog(wrapper).vm.$emit('ok')
      await flushPromises()

      expect(router.currentRoute.value.name).toBe('Nodes')
    })

    it('still asks when the count fails, warning that the node may be deleted too', async () => {
      const { wrapper } = await askToDelete(null)

      expect(dialog(wrapper).props()).toMatchObject({ visible: true, lastInterface: 'unknown' })
    })

    it('goes to the node after deleting when the count failed', async () => {
      deleteInterface.mockResolvedValue(true)
      const { wrapper, router } = await askToDelete(null)

      dialog(wrapper).vm.$emit('ok')
      await flushPromises()

      expect(router.currentRoute.value.name).toBe('Node Details')
    })

    it('closes the dialog when the page moves to another interface, so OK cannot delete that one', async () => {
      const { wrapper, router } = await askToDelete(1)
      getInterface.mockResolvedValue({ kind: 'found', ipInterface: ipInterface({ ipAddress: '10.0.0.45' }) })

      await router.push(ipInterfaceRoute('5', '10.0.0.45'))
      await flushPromises()

      expect(dialog(wrapper).props()).toMatchObject({ visible: false, ipAddress: '10.0.0.45', lastInterface: 'no' })
      dialog(wrapper).vm.$emit('ok')
      await flushPromises()
      expect(deleteInterface).not.toHaveBeenCalled()
    })

    it('drops a count that comes back after the page has moved to another interface', async () => {
      const count = deferred<any>()
      getCount.mockReturnValue(count.promise)
      const { wrapper, router } = await mountPage('/node/5/interface/fe80::1%255')
      panel(wrapper, 'DetailsLinks').vm.$emit('action', 'delete')
      await flushPromises()

      getInterface.mockResolvedValue({ kind: 'found', ipInterface: ipInterface({ ipAddress: '10.0.0.45' }) })
      await router.push(ipInterfaceRoute('5', '10.0.0.45'))
      await flushPromises()
      count.resolve({ success: true, message: '', payload: 1 })
      await flushPromises()

      expect(dialog(wrapper).props('visible')).toBe(false)
    })

    it('leaves the user where they went while the delete was pending', async () => {
      const deletion = deferred<boolean>()
      deleteInterface.mockReturnValue(deletion.promise)
      const { wrapper, router } = await askToDelete(3)

      dialog(wrapper).vm.$emit('ok')
      await flushPromises()
      await router.push('/')
      deletion.resolve(true)
      await flushPromises()

      expect(showSnackBar).toHaveBeenCalledWith({ msg: 'Deletion of interface fe80::1%5 requested. It may still show for a moment.' })
      expect(router.currentRoute.value.path).toBe('/')
    })

    it('deletes the interface the dialog named, with its node', async () => {
      deleteInterface.mockResolvedValue(true)
      const { wrapper } = await askToDelete(2)

      dialog(wrapper).vm.$emit('ok')
      await flushPromises()

      expect(deleteInterface).toHaveBeenCalledTimes(1)
      expect(deleteInterface).toHaveBeenCalledWith('5', 'fe80::1%5')
    })

    it('stays and shows an error when the delete fails', async () => {
      deleteInterface.mockResolvedValue(false)
      const { wrapper, router } = await askToDelete(3)

      dialog(wrapper).vm.$emit('ok')
      await flushPromises()

      expect(showSnackBar).toHaveBeenCalledWith({ msg: 'Unable to delete interface fe80::1%5.', error: true })
      expect(router.currentRoute.value.name).toBe(IP_INTERFACE_ROUTE_NAME)
      expect(dialog(wrapper).props('visible')).toBe(false)
    })

    it('does not delete when cancelled', async () => {
      const { wrapper, router } = await askToDelete(3)

      dialog(wrapper).vm.$emit('cancel')
      await flushPromises()

      expect(deleteInterface).not.toHaveBeenCalled()
      expect(dialog(wrapper).props('visible')).toBe(false)
      expect(router.currentRoute.value.name).toBe(IP_INTERFACE_ROUTE_NAME)
    })
  })
})
