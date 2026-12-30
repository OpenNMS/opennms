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

import SnmpInterfaceDetails from '@/containers/SnmpInterfaceDetails.vue'
import {
  createSnmpInterfaceLinkGroups,
  SnmpInterfaceLinkContext
} from '@/components/Nodes/SnmpInterfaces/snmpInterfaceLinkGroups'
import { pageItemName } from '@/composables/usePageTitle'
import { SNMP_INTERFACE_PATH, SNMP_INTERFACE_ROUTE_NAME, snmpInterfaceRoute } from '@/lib/snmpInterfaceRoute'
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
    getNodeSnmpInterface: vi.fn(),
    deleteSnmpInterface: vi.fn(),
    getGraphResourcesForNode: vi.fn()
  }
}))

const showSnackBar = vi.fn()
vi.mock('@/composables/useSnackbar', () => ({
  default: () => ({ showSnackBar })
}))

const openFlowGraphs = vi.fn()
vi.mock('@/components/Nodes/hooks/useOpenFlowGraphs', () => ({
  useOpenFlowGraphs: () => ({ openFlowGraphs })
}))

const getInterface = vi.mocked(API.getNodeSnmpInterface)
const resolveNodeId = vi.mocked(API.resolveNodeId)
const deleteInterface = vi.mocked(API.deleteSnmpInterface)
const getGraphResources = vi.mocked(API.getGraphResourcesForNode)

// The node's resources as /rest/graphs/fornode gives them, with one interface's SNMP data.
const graphTree = (nodeId: string, ifIndex: number) => ({
  resource: {
    id: `node[${nodeId}]`,
    parentId: null,
    children: {
      resource: [{
        id: `node[${nodeId}].interfaceSnmp[en4]`,
        name: 'en4',
        parentId: `node[${nodeId}]`,
        externalValueAttributes: { ifIndex: String(ifIndex) },
        graphNames: ['some-graph']
      }]
    }
  },
  prefabGraphs: []
}) as any

const stub = (name: string, props: string[]) => ({ name, props, template: `<div data-test="${name}"></div>` })

const STUBS = {
  SnmpInterfaceBadges: stub('SnmpInterfaceBadges', ['snmpInterface']),
  DetailsLinks: stub('DetailsLinks', ['baseHref', 'groups', 'availableWidth', 'label']),
  SnmpInterfaceInfoPanel: stub('SnmpInterfaceInfoPanel', ['node', 'snmpInterface']),
  SnmpInterfaceIpAddresses: stub('SnmpInterfaceIpAddresses', ['nodeId', 'ifIndex']),
  EventsTable: stub('EventsTable', ['ipAddress', 'ifIndex', 'title']),
  NodeLookupMessage: true,
  SnmpInterfaceDeleteDialog: stub('SnmpInterfaceDeleteDialog', ['visible', 'name', 'nodeLabel']),
  RouterLink: RouterLinkStub
}

const snmpInterface = (over: Record<string, unknown> = {}) => ({
  id: 10,
  ifIndex: 11,
  ifName: 'en4',
  ifDescr: 'Ethernet 4',
  hasFlows: false,
  ...over
}) as any

const found = (over: Record<string, unknown> = {}) => ({ kind: 'found' as const, snmpInterface: snmpInterface(over) })

// The menus of that interface, for an admin.
const linkGroups = (over: Partial<SnmpInterfaceLinkContext> = {}) =>
  createSnmpInterfaceLinkGroups({ nodeId: '5', ifIndex: 11, hasFlows: false, isAdmin: true, ...over })

const deferred = <T>() => {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((r) => {
    resolve = r
  })

  return { promise, resolve }
}

const Page = { template: '<div />' }

const mountPage = async (path: string, roles = ['ROLE_ADMIN']) => {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: Page },
      { path: '/nodes', name: 'Nodes', component: Page },
      { path: '/node/:id', name: 'Node Details', component: Page },
      { path: SNMP_INTERFACE_PATH, name: SNMP_INTERFACE_ROUTE_NAME, component: SnmpInterfaceDetails, props: true }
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
  useAuthStore(pinia).whoAmI = { roles } as any

  const App = defineComponent({ render: () => h(RouterView) })
  const wrapper = mount(App, {
    global: { plugins: [router, pinia, PrimeVue], stubs: STUBS }
  })
  await flushPromises()

  return { wrapper, router, nodeStore }
}

const panel = (wrapper: any, name: string) => wrapper.findComponent({ name })
const heading = (wrapper: any) => wrapper.get('[data-test=page-title]').text()
const lookupMessage = (wrapper: any) => wrapper.get('[data-test="snmp-interface-lookup-message"]').text()

describe('SnmpInterfaceDetails.vue', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    getInterface.mockResolvedValue(found())
    getGraphResources.mockResolvedValue(null)
  })

  it('shows the interface page for a node and ifIndex', async () => {
    const { wrapper } = await mountPage('/node/5/snmpinterface/11')

    expect(getInterface).toHaveBeenCalledTimes(1)
    expect(getInterface).toHaveBeenCalledWith('5', 11)
    expect(wrapper.find('.onms-snmp-interface-details').exists()).toBe(true)
    expect(heading(wrapper)).toBe('SNMP Interface: en4')
    expect(panel(wrapper, 'PageHeader').props('crumbs')).toEqual([
      { label: 'Nodes', to: '/nodes' },
      { label: 'web-01', to: { name: 'Node Details', params: { id: '5' }}},
      { label: 'SNMP Interface 11' }
    ])
    expect(pageItemName.value).toBe('en4')

    expect(panel(wrapper, 'SnmpInterfaceBadges').props('snmpInterface')).toEqual(snmpInterface())
    expect(panel(wrapper, 'DetailsLinks').props()).toMatchObject({ baseHref: '/opennms/', label: 'SNMP interface links', groups: linkGroups() })
    expect(panel(wrapper, 'DetailsLinks').attributes('data-test')).toBe('snmp-interface-links')
    expect(panel(wrapper, 'SnmpInterfaceIpAddresses').props()).toEqual({ nodeId: '5', ifIndex: 11 })
    expect(panel(wrapper, 'EventsTable').props()).toEqual({ ipAddress: undefined, ifIndex: 11, title: 'Recent Events (ifIndex: 11)' })
  })

  it.each([
    ['the ifDescr without an ifName', { ifName: null }, 'SNMP Interface: Ethernet 4'],
    ['the ifIndex without either', { ifName: '', ifDescr: null }, 'SNMP Interface: 11']
  ])('names the interface by %s', async (_name, over, expected) => {
    getInterface.mockResolvedValue(found(over))
    const { wrapper } = await mountPage('/node/5/snmpinterface/11')

    expect(heading(wrapper)).toBe(expected)
  })

  it('shows the page for ifIndex 0, without what needs a valid ifIndex', async () => {
    getInterface.mockResolvedValue(found({ ifIndex: 0, hasIngressFlows: true }))
    const { wrapper } = await mountPage('/node/5/snmpinterface/0')

    expect(getInterface).toHaveBeenCalledWith('5', 0)
    expect(getGraphResources).not.toHaveBeenCalled()
    expect(panel(wrapper, 'SnmpInterfaceBadges').exists()).toBe(true)
    expect(panel(wrapper, 'SnmpInterfaceIpAddresses').props()).toEqual({ nodeId: '5', ifIndex: 0 })
    expect(panel(wrapper, 'EventsTable').exists()).toBe(false)
    expect(panel(wrapper, 'DetailsLinks').props('groups').map((group: any) => group.label)).toEqual(['Inventory', 'Admin'])
  })

  it('shows nothing of the previous interface while the next one loads', async () => {
    const { wrapper, router } = await mountPage('/node/5/snmpinterface/11')
    const next = deferred<any>()
    getInterface.mockReturnValueOnce(next.promise)

    await router.push(snmpInterfaceRoute(5, 12))
    await flushPromises()

    for (const name of ['SnmpInterfaceBadges', 'DetailsLinks', 'SnmpInterfaceIpAddresses', 'EventsTable']) {
      expect(panel(wrapper, name).exists()).toBe(false)
    }
    expect(wrapper.find('[data-test="snmp-interface-loading"]').exists()).toBe(true)
    expect(heading(wrapper)).toBe('SNMP Interface: 12')
    expect(pageItemName.value).toBeNull()

    next.resolve(found({ ifIndex: 12, ifName: 'en5' }))
    await flushPromises()
    expect(heading(wrapper)).toBe('SNMP Interface: en5')
    expect(panel(wrapper, 'SnmpInterfaceIpAddresses').props('ifIndex')).toBe(12)
  })

  it('opens the info panel from the toggle and from Info', async () => {
    const { wrapper, nodeStore } = await mountPage('/node/5/snmpinterface/11')
    expect(panel(wrapper, 'SnmpInterfaceInfoPanel').exists()).toBe(false)

    await wrapper.get('[data-test="snmp-interface-info-toggle"]').trigger('click')
    expect(panel(wrapper, 'SnmpInterfaceInfoPanel').props()).toEqual({ node: nodeStore.node, snmpInterface: snmpInterface() })

    nodeStore.setSnmpInterfaceInfoExpanded(false)
    await flushPromises()
    panel(wrapper, 'DetailsLinks').vm.$emit('action', 'info')
    await flushPromises()
    expect(panel(wrapper, 'SnmpInterfaceInfoPanel').exists()).toBe(true)
  })

  // The panel needs the node, so until it has loaded there is nothing for the toggle to control.
  it('says the info panel is expanded only while it is shown', async () => {
    const { wrapper, nodeStore } = await mountPage('/node/5/snmpinterface/11')
    const toggle = () => wrapper.get('[data-test="snmp-interface-info-toggle"]').attributes()
    nodeStore.setSnmpInterfaceInfoExpanded(true)
    nodeStore.nodeLoaded = false
    await flushPromises()

    expect(toggle()['aria-expanded']).toBe('false')
    expect(toggle()).not.toHaveProperty('aria-controls')

    nodeStore.nodeLoaded = true
    await flushPromises()
    expect(toggle()['aria-expanded']).toBe('true')
    expect(toggle()['aria-controls']).toBe('snmp-interface-info')
    expect(wrapper.find('#snmp-interface-info').exists()).toBe(true)
  })

  it('offers Delete to admins only', async () => {
    const { wrapper } = await mountPage('/node/5/snmpinterface/11', ['ROLE_USER'])

    expect(panel(wrapper, 'DetailsLinks').props('groups')).toEqual(linkGroups({ isAdmin: false }))
  })

  describe('Graphs', () => {
    it('links the interface\'s graph resource', async () => {
      getGraphResources.mockResolvedValue(graphTree('5', 11))
      const { wrapper } = await mountPage('/node/5/snmpinterface/11')

      expect(getGraphResources).toHaveBeenCalledWith('5')
      expect(panel(wrapper, 'DetailsLinks').props('groups')).toEqual(linkGroups({ snmpResourceId: 'node[5].interfaceSnmp[en4]' }))
    })

    it('leaves out only SNMP Interface Data when the graph resources cannot be loaded', async () => {
      getInterface.mockResolvedValue(found({ hasIngressFlows: true }))
      const { wrapper } = await mountPage('/node/5/snmpinterface/11')

      expect(panel(wrapper, 'DetailsLinks').props('groups')).toEqual(linkGroups({ hasFlows: true }))
      expect(panel(wrapper, 'SnmpInterfaceIpAddresses').exists()).toBe(true)
      expect(panel(wrapper, 'EventsTable').exists()).toBe(true)
      expect(showSnackBar).not.toHaveBeenCalled()
    })

    it('drops the resources of a node the page has left', async () => {
      const first = deferred<any>()
      getGraphResources.mockReturnValueOnce(first.promise)
      const { wrapper, router } = await mountPage('/node/5/snmpinterface/11')
      getGraphResources.mockResolvedValueOnce(graphTree('6', 11))

      await router.push(snmpInterfaceRoute(6, 11))
      await flushPromises()
      first.resolve(graphTree('5', 11))
      await flushPromises()

      expect(panel(wrapper, 'DetailsLinks').props('groups'))
        .toEqual(linkGroups({ nodeId: '6', snmpResourceId: 'node[6].interfaceSnmp[en4]' }))
    })

    it('opens the flow graphs of the interface', async () => {
      getInterface.mockResolvedValue(found({ hasIngressFlows: true }))
      const { wrapper } = await mountPage('/node/5/snmpinterface/11')

      panel(wrapper, 'DetailsLinks').vm.$emit('action', 'flow-graphs')

      expect(openFlowGraphs).toHaveBeenCalledExactlyOnceWith('5', 11)
    })
  })

  describe('Flows', () => {
    // The server's hasFlows can require both directions; the SNMP Interfaces table needs either.
    it.each(['hasIngressFlows', 'hasEgressFlows'])('offers Flow Graphs for an interface with %s only', async (direction) => {
      getInterface.mockResolvedValue(found({ [direction]: true }))
      const { wrapper } = await mountPage('/node/5/snmpinterface/11')

      expect(panel(wrapper, 'DetailsLinks').props('groups')).toEqual(linkGroups({ hasFlows: true }))
    })
  })

  describe('Route', () => {
    it('resolves a foreign id to the canonical route, keeping the ifIndex', async () => {
      resolveNodeId.mockResolvedValue({ success: true, message: '', payload: '5' } as any)
      const { router } = await mountPage('/node/FS:web-01/snmpinterface/11')

      expect(resolveNodeId).toHaveBeenCalledWith('FS:web-01')
      expect(router.currentRoute.value.params).toEqual({ id: '5', ifIndex: '11' })
      expect(getInterface).toHaveBeenCalledExactlyOnceWith('5', 11)
    })

    it('replaces an ifIndex with leading zeros', async () => {
      const { wrapper, router } = await mountPage('/node/5/snmpinterface/011')

      expect(router.currentRoute.value.params).toEqual({ id: '5', ifIndex: '11' })
      expect(getInterface).toHaveBeenCalledExactlyOnceWith('5', 11)
      expect(panel(wrapper, 'SnmpInterfaceIpAddresses').props('ifIndex')).toBe(11)
    })

    it('leaves no history entry for the ifIndex with leading zeros', async () => {
      const { router } = await mountPage('/nodes')
      await router.push('/node/5/snmpinterface/011')
      await flushPromises()
      expect(router.currentRoute.value.path).toBe('/node/5/snmpinterface/11')

      router.back()
      await flushPromises()

      expect(router.currentRoute.value.path).toBe('/nodes')
    })

    it('does not bring back a user who left while a foreign id was looked up', async () => {
      const lookup = deferred<any>()
      resolveNodeId.mockReturnValue(lookup.promise)
      const { router } = await mountPage('/node/FS:web-01/snmpinterface/11')

      await router.push('/nodes')
      lookup.resolve({ success: true, message: '', payload: '5' })
      await flushPromises()

      expect(router.currentRoute.value.path).toBe('/nodes')
    })

    it('keeps the query when it replaces the ifIndex', async () => {
      const { router } = await mountPage('/node/5/snmpinterface/011?from=map')

      expect(router.currentRoute.value.fullPath).toBe('/node/5/snmpinterface/11?from=map')
    })

    it('replaces a foreign id and an ifIndex with leading zeros together', async () => {
      resolveNodeId.mockResolvedValue({ success: true, message: '', payload: '5' } as any)
      const { router } = await mountPage('/node/FS:web-01/snmpinterface/011')

      expect(router.currentRoute.value.params).toEqual({ id: '5', ifIndex: '11' })
      expect(getInterface).toHaveBeenCalledExactlyOnceWith('5', 11)
    })
  })

  describe('Lookup messages', () => {
    it('says an ifIndex is not valid, and asks for nothing', async () => {
      const { wrapper } = await mountPage('/node/5/snmpinterface/abc')

      expect(lookupMessage(wrapper)).toContain('Invalid ifIndex')
      expect(lookupMessage(wrapper)).toContain('\'abc\' is not a valid ifIndex.')
      expect(getInterface).not.toHaveBeenCalled()
      expect(getGraphResources).not.toHaveBeenCalled()
    })

    it('says the node has no such interface, with a link to the node', async () => {
      getInterface.mockResolvedValue({ kind: 'notFound' })
      const { wrapper } = await mountPage('/node/5/snmpinterface/99')

      expect(lookupMessage(wrapper)).toContain('SNMP Interface Not Found')
      expect(lookupMessage(wrapper)).toContain('Node web-01 has no SNMP interface with ifIndex 99.')
      expect(wrapper.find('[data-test="snmp-interface-retry"]').exists()).toBe(false)
      expect(wrapper.findAllComponents(RouterLinkStub).at(-1)!.props('to')).toEqual({ name: 'Node Details', params: { id: '5' }})
      expect(panel(wrapper, 'SnmpInterfaceIpAddresses').exists()).toBe(false)
    })

    it('offers to try again after a failure', async () => {
      getInterface.mockResolvedValueOnce({ kind: 'failed' })
      const { wrapper } = await mountPage('/node/5/snmpinterface/11')
      expect(lookupMessage(wrapper)).toContain('SNMP interface 11 could not be loaded. Try again later.')

      const retry = wrapper.get('[data-test="snmp-interface-retry"]')
      expect(retry.text()).toBe('Try Again')
      await retry.trigger('click')
      await flushPromises()

      expect(panel(wrapper, 'SnmpInterfaceIpAddresses').exists()).toBe(true)
    })

    it('shows the node lookup message when the node does not exist', async () => {
      const { wrapper, nodeStore } = await mountPage('/node/5/snmpinterface/11')
      nodeStore.nodeLoadError = 'notFound'
      await flushPromises()

      expect(panel(wrapper, 'NodeLookupMessage').props('state')).toBe('notFound')
      expect(panel(wrapper, 'SnmpInterfaceIpAddresses').exists()).toBe(false)
    })
  })

  // Admin -> Delete: confirmed, then the v2 DELETE, which has finished when it answers.
  describe('Delete', () => {
    const dialog = (wrapper: any) => panel(wrapper, 'SnmpInterfaceDeleteDialog')

    const askToDelete = async () => {
      const page = await mountPage('/node/5/snmpinterface/11')
      panel(page.wrapper, 'DetailsLinks').vm.$emit('action', 'delete')
      await flushPromises()

      return page
    }

    it('asks first, naming the interface and the node', async () => {
      const { wrapper } = await askToDelete()

      expect(dialog(wrapper).props()).toEqual({ visible: true, name: 'en4', nodeLabel: 'web-01' })
      expect(deleteInterface).not.toHaveBeenCalled()
    })

    it.each([
      ['deleted', 'SNMP interface en4 deleted.'],
      ['notFound', 'SNMP interface en4 is already gone.']
    ] as const)('goes to the node when the answer is %s', async (answer, msg) => {
      deleteInterface.mockResolvedValue(answer)
      const { wrapper, router } = await askToDelete()

      dialog(wrapper).vm.$emit('ok')
      await flushPromises()

      expect(deleteInterface).toHaveBeenCalledExactlyOnceWith('5', 11)
      expect(showSnackBar).toHaveBeenCalledExactlyOnceWith({ msg })
      expect(router.currentRoute.value.name).toBe('Node Details')
      expect(router.currentRoute.value.params.id).toBe('5')
    })

    it('stays and shows an error when the delete fails', async () => {
      deleteInterface.mockResolvedValue('failed')
      const { wrapper, router } = await askToDelete()

      dialog(wrapper).vm.$emit('ok')
      await flushPromises()

      expect(showSnackBar).toHaveBeenCalledExactlyOnceWith({ msg: 'Unable to delete SNMP interface en4.', error: true })
      expect(router.currentRoute.value.name).toBe(SNMP_INTERFACE_ROUTE_NAME)
      expect(dialog(wrapper).props('visible')).toBe(false)
    })

    it('does not delete when cancelled', async () => {
      const { wrapper, router } = await askToDelete()

      dialog(wrapper).vm.$emit('cancel')
      await flushPromises()

      expect(deleteInterface).not.toHaveBeenCalled()
      expect(dialog(wrapper).props('visible')).toBe(false)
      expect(router.currentRoute.value.name).toBe(SNMP_INTERFACE_ROUTE_NAME)
    })

    it('closes the dialog when the page moves to another interface, so OK cannot delete that one', async () => {
      const { wrapper, router } = await askToDelete()
      getInterface.mockResolvedValue(found({ ifIndex: 12, ifName: 'en5' }))

      await router.push(snmpInterfaceRoute('5', 12))
      await flushPromises()

      expect(dialog(wrapper).props()).toMatchObject({ visible: false, name: 'en5' })
      dialog(wrapper).vm.$emit('ok')
      await flushPromises()
      expect(deleteInterface).not.toHaveBeenCalled()
    })

    it.each(['deleted', 'notFound'] as const)('leaves the user where they went while the delete was pending (%s)', async (answer) => {
      const deletion = deferred<typeof answer>()
      deleteInterface.mockReturnValue(deletion.promise)
      const { wrapper, router } = await askToDelete()

      dialog(wrapper).vm.$emit('ok')
      await flushPromises()
      await router.push('/')
      deletion.resolve(answer)
      await flushPromises()

      expect(showSnackBar).toHaveBeenCalledTimes(1)
      expect(router.currentRoute.value.path).toBe('/')
    })

    it('leaves the user on another interface of the node they went to while the delete was pending', async () => {
      const deletion = deferred<'deleted'>()
      deleteInterface.mockReturnValue(deletion.promise)
      const { wrapper, router } = await askToDelete()

      dialog(wrapper).vm.$emit('ok')
      await flushPromises()
      getInterface.mockResolvedValue(found({ ifIndex: 12, ifName: 'en5' }))
      await router.push(snmpInterfaceRoute(5, 12))
      await flushPromises()
      deletion.resolve('deleted')
      await flushPromises()

      expect(deleteInterface).toHaveBeenCalledExactlyOnceWith('5', 11)
      expect(showSnackBar).toHaveBeenCalledExactlyOnceWith({ msg: 'SNMP interface en4 deleted.' })
      expect(router.currentRoute.value.params).toEqual({ id: '5', ifIndex: '12' })
      expect(heading(wrapper)).toBe('SNMP Interface: en5')
    })
  })
})
