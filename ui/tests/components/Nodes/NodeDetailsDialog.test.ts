// ui/tests/components/Nodes/NodeDetailsDialog.test.ts
import { mount, RouterLinkStub } from '@vue/test-utils'
import { createTestingPinia } from '@pinia/testing'
import { describe, expect, it, vi } from 'vitest'
import PrimeVue from 'primevue/config'
import NodeDetailsDialog from '@/components/Nodes/NodeDetailsDialog.vue'
import { ipInterfaceRoute } from '@/lib/ipInterfaceRoute'
import { useMenuStore } from '@/stores/menuStore'
import { useNodeStore } from '@/stores/nodeStore'

vi.mock('vue-router', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-router')>()),
  useRouter: () => ({ push: vi.fn(), replace: vi.fn(), resolve: (to: { params: { id: string }}) => ({ href: `/opennms/ui#/node/${to.params.id}` }) })
}))

// Stub the teleporting PrimeVue Dialog so its slots render inline and can be
// queried directly, consistent with the established pattern in this codebase.
const DialogStub = {
  name: 'Dialog',
  template: '<div class="dialog-stub" v-if="visible"><slot></slot></div>',
  props: ['visible', 'header', 'modal', 'style'],
  emits: ['update:visible']
}

const node = {
  id: 7, label: 'srv-7', location: 'Default', foreignSource: 'fs', foreignId: 'fid',
  sysContact: '', sysDescription: '', sysLocation: '', sysName: '', sysObjectId: '',
  assetRecord: {}, ipInterfaces: []
} as any

// The dialog builds its own links off menuStore now, rather than taking computeNodeLink /
// computeNodeIpInterfaceLink props from NodesTable.
const mountIt = (visible: boolean, nodeProp = node) => {
  const pinia = createTestingPinia({ createSpy: vi.fn })
  useMenuStore(pinia).mainMenu = { baseHref: '/opennms/', baseNodeUrl: 'element/node.jsp?node=' } as never

  return mount(NodeDetailsDialog, {
    props: { visible, node: nodeProp },
    global: {
      plugins: [PrimeVue, pinia],
      stubs: { Dialog: DialogStub, RouterLink: RouterLinkStub }
    }
  })
}

describe('NodeDetailsDialog.vue', () => {
  it('renders the node detail rows when visible', () => {
    const wrapper = mountIt(true)
    // Assert via wrapper.text() since Dialog is stubbed inline (not teleported)
    expect(wrapper.text()).toContain('Node ID')
    expect(wrapper.text()).toContain('Node Label')
  })

  it('links the node id and label to the Vue Node Details page', () => {
    const wrapper = mountIt(true)
    const links = wrapper.findAllComponents(RouterLinkStub)

    expect(links.map(l => l.props('to'))).toEqual([
      { name: 'Node Details', params: { id: '7' }},
      { name: 'Node Details', params: { id: '7' }}
    ])
  })

  it('links the IP address to the Vue interface page, only when there is one', () => {
    const pinia = createTestingPinia({ createSpy: vi.fn })
    useNodeStore(pinia).nodeToIpInterfaceMap = new Map([['7', [{ ipAddress: 'fe80::1%5', isManaged: 'M', snmpPrimary: 'P' }]]]) as any
    const wrapper = mount(NodeDetailsDialog, {
      // The map is keyed by the node id as a string.
      props: { visible: true, node: { ...node, id: '7' }},
      global: { plugins: [PrimeVue, pinia], stubs: { Dialog: DialogStub, RouterLink: RouterLinkStub }}
    })

    expect(wrapper.findAllComponents(RouterLinkStub).map(l => l.props('to'))[2]).toEqual(ipInterfaceRoute(7, 'fe80::1%5'))
    expect(mountIt(true).findAllComponents(RouterLinkStub)).toHaveLength(2)
  })

  describe('a 0.0.0.0 interface', () => {
    const mountWith = (ipInterface: Record<string, unknown>) => {
      const pinia = createTestingPinia({ createSpy: vi.fn })
      useMenuStore(pinia).mainMenu = { baseHref: '/opennms/' } as never
      useNodeStore(pinia).nodeToIpInterfaceMap = new Map([['7', [{ isManaged: 'M', snmpPrimary: 'P', ...ipInterface }]]]) as any

      return mount(NodeDetailsDialog, {
        props: { visible: true, node: { ...node, id: '7' }},
        global: { plugins: [PrimeVue, pinia], stubs: { Dialog: DialogStub, RouterLink: RouterLinkStub }}
      })
    }

    // The address route would show the node's first 0.0.0.0 interface, which may be another.
    it('links it to its SNMP interface page by ifIndex', () => {
      const wrapper = mountWith({ ipAddress: '0.0.0.0', ifIndex: '4' })

      expect(wrapper.findAllComponents(RouterLinkStub)).toHaveLength(2)
      const link = wrapper.findAll('a').find(a => a.text() === '0.0.0.0')
      expect(link?.attributes('href')).toBe('/opennms/element/snmpinterface.jsp?node=7&ifindex=4')
    })

    it('shows it as text without an ifIndex', () => {
      const wrapper = mountWith({ ipAddress: '0.0.0.0' })

      expect(wrapper.findAllComponents(RouterLinkStub)).toHaveLength(2)
      expect(wrapper.findAll('a').some(a => a.text() === '0.0.0.0')).toBe(false)
      expect(wrapper.text()).toContain('0.0.0.0')
    })
  })

  // On the Node Details page these links point at the current route, so following them does
  // nothing; the dialog has to close itself.
  it('emits close when a node link is clicked', async () => {
    const wrapper = mountIt(true)
    await wrapper.findAllComponents(RouterLinkStub)[0].trigger('click')

    expect(wrapper.emitted('close')).toHaveLength(1)
  })

  it('emits close when the dialog requests hide', async () => {
    const wrapper = mountIt(true)
    // Simulate PrimeVue Dialog update:visible(false)
    await (wrapper.findComponent({ name: 'Dialog' }) as any).vm.$emit('update:visible', false)
    expect(wrapper.emitted('close')).toBeTruthy()
  })

  describe('identity rows', () => {
    // The value shown beside a label.
    const value = (overrides: object, label: string) =>
      mountIt(true, { ...node, ...overrides }).findAll('.onms-row')
        .map(r => r.text().trim())
        .find(r => r.startsWith(label))
        ?.slice(label.length).trim()

    it('labels the location as the monitoring location', () => {
      expect(value({}, 'Monitoring Location')).toBe('Default')
    })

    it('shows the foreign source and foreign id', () => {
      expect(value({}, 'FS:FID')).toBe('fs:fid')
    })

    // A node that is not from a requisition has neither, and the dialog showed 'null:null'.
    it.each([
      ['both are null', { foreignSource: null, foreignId: null }, '--:--'],
      ['both are empty', { foreignSource: '', foreignId: '' }, '--:--'],
      ['only the foreign id is missing', { foreignId: null }, 'fs:--'],
      ['only the foreign source is missing', { foreignSource: undefined }, '--:fid']
    ])('shows -- for each missing part when %s', (_, overrides, expected) => {
      expect(value(overrides, 'FS:FID')).toBe(expected)
    })
  })

  // The legacy node page's Asset Information box showed the description and comments.
  describe('asset rows', () => {
    const rows = (assetRecord: object) => {
      const wrapper = mountIt(true, { ...node, assetRecord })

      return wrapper.findAll('.onms-row').map(row => row.text().replace(/\s+/g, ' ').trim())
    }

    it('shows the asset comments right after the asset description', () => {
      const all = rows({ description: 'Core router', comment: 'Rack 4, top shelf' })
      const description = all.findIndex(r => r.startsWith('Asset Description'))

      expect(all[description]).toContain('Core router')
      expect(all[description + 1]).toMatch(/^Asset Comments\s*Rack 4, top shelf$/)
    })

    it('shows the empty marker when the node has no asset comments', () => {
      const comments = rows({ comment: null }).find(r => r.startsWith('Asset Comments'))

      expect(comments).toMatch(/^Asset Comments\s*--$/)
    })
  })
})
