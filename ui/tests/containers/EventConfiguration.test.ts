import EventConfigTabContainer from '@/components/EventConfiguration/EventConfigTabContainer.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import EventConfiguration from '@/containers/EventConfiguration.vue'
import { useEventConfigStore } from '@/stores/eventConfigStore'
import { useEventModificationStore } from '@/stores/eventModificationStore'
import { useMenuStore } from '@/stores/menuStore'
import { CreateEditMode } from '@/types'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, VueWrapper, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const showSnackBarMock = vi.hoisted(() => vi.fn())
vi.mock('@/composables/useSnackbar', () => ({
  default: () => ({ showSnackBar: showSnackBarMock })
}))

const mockPush = vi.fn()
vi.mock('vue-router', () => ({
  useRouter: () => ({ push: mockPush })
}))

describe('EventConfiguration.vue (container)', () => {
  let wrapper: VueWrapper<any>
  let store: ReturnType<typeof useEventConfigStore>
  let modificationStore: ReturnType<typeof useEventModificationStore>

  const mountContainer = () => mount(EventConfiguration, {
    global: {
      plugins: [PrimeVue],
      stubs: {
        EventConfigTabContainer: true,
        CreateEventConfigurationDialog: true,
        RouterLink: RouterLinkStub,
        OnmsMenu: { name: 'OnmsMenu', props: ['items'], template: '<div class="menu-stub"></div>' }
      }
    }
  })

  beforeEach(() => {
    vi.clearAllMocks()
    setActivePinia(createTestingPinia({ createSpy: vi.fn, stubActions: false }))
    store = useEventConfigStore()
    store.showCreateEventConfigSourceDialog = vi.fn()
    store.startSourcesReorder = vi.fn().mockResolvedValue({ success: true, message: '' })
    useMenuStore().mainMenu = { homeUrl: '/opennms' } as any
    modificationStore = useEventModificationStore()
    modificationStore.openCreateWithoutSource = vi.fn()
    wrapper = mountContainer()
  })

  it('renders the heading and tab container', () => {
    expect(wrapper.get('[data-test=page-title]').text()).toBe('Manage Event Configurations')
    expect(wrapper.findComponent(EventConfigTabContainer).exists()).toBe(true)
  })

  it('renders the Reorder Sources button and the single Create menu button', () => {
    expect(wrapper.find('[data-test="reorder-sources-button"]').text()).toContain('Reorder Sources')
    expect(wrapper.find('[data-test="create-menu-button"]').text()).toContain('Create')
  })

  it('enters the sources reorder mode from the header button', async () => {
    await wrapper.find('[data-test="reorder-sources-button"]').trigger('click')
    expect(store.startSourcesReorder).toHaveBeenCalled()
  })

  it('shows the failure when the source order cannot be loaded', async () => {
    vi.mocked(store.startSourcesReorder).mockResolvedValue({ success: false, message: 'Failed to load the source order. Try again.' })
    await wrapper.find('[data-test="reorder-sources-button"]').trigger('click')
    await flushPromises()
    expect(showSnackBarMock).toHaveBeenCalledWith({ msg: 'Failed to load the source order. Try again.', error: true })
  })

  it('stays quiet when the source order loads', async () => {
    await wrapper.find('[data-test="reorder-sources-button"]').trigger('click')
    await flushPromises()
    expect(showSnackBarMock).not.toHaveBeenCalled()
  })

  it('reorder from the Upload tab switches to the View tab first', async () => {
    store.activeTab = 1
    await wrapper.vm.$nextTick()
    await wrapper.find('[data-test="reorder-sources-button"]').trigger('click')
    expect(store.activeTab).toBe(0)
    expect(store.startSourcesReorder).toHaveBeenCalled()
  })

  it('disables both header buttons during reorder mode so nothing is added mid-edit', async () => {
    store.sourcesReorderMode = true
    await wrapper.vm.$nextTick()
    expect(wrapper.find('[data-test="reorder-sources-button"]').attributes('disabled')).toBeDefined()
    expect(wrapper.find('[data-test="create-menu-button"]').attributes('disabled')).toBeDefined()
  })

  it('the Create menu opens the create-source dialog and the create-event flow', () => {
    const items = wrapper.vm.createMenuItems
    expect(items.map((i: any) => i.label)).toEqual(['New Event Source', 'New Event Config'])

    items[0].command()
    expect(store.showCreateEventConfigSourceDialog).toHaveBeenCalled()

    items[1].command()
    expect(modificationStore.openCreateWithoutSource).toHaveBeenCalledWith(CreateEditMode.Create, expect.any(Object))
    expect(mockPush).toHaveBeenCalledWith({ name: 'Event Configuration Create' })
  })

  it('is a top-level page: a title with no trail or back', () => {
    const header = wrapper.findComponent(PageHeader)
    expect(header.props('title')).toBe('Manage Event Configurations')
    expect(header.props('crumbs')).toBeUndefined()
    expect(header.props('back')).toBeUndefined()
  })
})
