import { pageItemName, pageTitleOverride } from '@/composables/usePageTitle'
import EventConfigEventCreate from '@/containers/EventConfigEventCreate.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import { useEventModificationStore } from '@/stores/eventModificationStore'
import { CreateEditMode } from '@/types'
import { createTestingPinia } from '@pinia/testing'
import { mount, RouterLinkStub, VueWrapper } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const mockPush = vi.fn()
vi.mock('vue-router', () => ({
  useRouter: () => ({ push: mockPush })
}))

const mockSource = {
  id: 1,
  name: 'Test Source',
  vendor: 'Test Vendor',
  enabled: true
}

describe('EventConfigEventCreate.vue (container)', () => {
  let modificationStore: ReturnType<typeof useEventModificationStore>
  let wrapper: VueWrapper<any>

  const mountContainer = () => mount(EventConfigEventCreate, {
    global: {
      plugins: [createTestingPinia({ createSpy: vi.fn, stubActions: false }), PrimeVue],
      // Stub the heavy form so this suite focuses on the container's branching.
      stubs: {
        BasicInformation: { name: 'BasicInformation', template: '<div class="basic-information-stub"></div>' },
        RouterLink: RouterLinkStub
      }
    }
  })

  beforeEach(() => {
    vi.clearAllMocks()
    wrapper = mountContainer()
    modificationStore = useEventModificationStore()
    modificationStore.selectedSource = null as any
    modificationStore.eventModificationState = { isEditMode: CreateEditMode.None, eventConfigEvent: null } as any
  })

  it.each([
    [CreateEditMode.Create],
    [CreateEditMode.Edit]
  ])('renders BasicInformation when isEditMode is %s', async (mode) => {
    modificationStore.selectedSource = mockSource as any
    modificationStore.eventModificationState.isEditMode = mode
    await wrapper.vm.$nextTick()
    expect(wrapper.findComponent({ name: 'BasicInformation' }).exists()).toBe(true)
    expect(wrapper.text()).not.toContain('No event configuration found.')
  })

  it('renders the not-found message when isEditMode is None', async () => {
    modificationStore.eventModificationState.isEditMode = CreateEditMode.None
    await wrapper.vm.$nextTick()
    expect(wrapper.findComponent({ name: 'BasicInformation' }).exists()).toBe(false)
    expect(wrapper.text()).toContain('No event configuration found.')
    expect(wrapper.get('.not-found-container button').text()).toContain('Go Back')
  })

  it('navigates to the source detail on Go Back when a source id exists', async () => {
    modificationStore.eventModificationState.isEditMode = CreateEditMode.None
    modificationStore.selectedSource = mockSource as any
    await wrapper.vm.$nextTick()
    await wrapper.get('.not-found-container button').trigger('click')
    expect(mockPush).toHaveBeenCalledWith({ name: 'Event Configuration Detail', params: { id: mockSource.id }})
  })

  it('navigates to the list on Go Back when no source id exists', async () => {
    modificationStore.eventModificationState.isEditMode = CreateEditMode.None
    modificationStore.selectedSource = null as any
    await wrapper.vm.$nextTick()
    await wrapper.get('.not-found-container button').trigger('click')
    expect(mockPush).toHaveBeenCalledWith({ name: 'Event Configuration' })
  })

  describe('page header', () => {
    const header = () => wrapper.findComponent(PageHeader)
    const sourceLocation = { name: 'Event Configuration Detail', params: { id: mockSource.id }}

    it('titles a new event and goes Back to its source, under the full trail', async () => {
      modificationStore.selectedSource = mockSource as any
      modificationStore.eventModificationState.isEditMode = CreateEditMode.Create
      await wrapper.vm.$nextTick()

      expect(wrapper.get('[data-test="page-title"]').text()).toBe('Create New Event Configuration')
      expect(header().props('back')).toEqual({ label: 'Test Source', to: sourceLocation })
      expect(header().props('crumbs')).toEqual([
        { label: 'Event Configuration', to: { name: 'Event Configuration' }},
        { label: 'Test Source', to: sourceLocation },
        { label: 'Create Event' }
      ])
    })

    it('ends the trail with Edit Event when editing', async () => {
      modificationStore.selectedSource = mockSource as any
      modificationStore.eventModificationState.isEditMode = CreateEditMode.Edit
      await wrapper.vm.$nextTick()

      expect(wrapper.get('[data-test="page-title"]').text()).toBe('Edit Event Configuration Details')
      expect(header().props('crumbs')?.[2]).toEqual({ label: 'Edit Event' })
    })

    it('goes Back to Event Configuration, with no trail, for an event created without a source', async () => {
      modificationStore.eventModificationState.isEditMode = CreateEditMode.Create
      await wrapper.vm.$nextTick()

      expect(header().props('back')).toEqual({ label: 'Event Configuration', to: { name: 'Event Configuration' }})
      expect(header().props('crumbs')).toBeUndefined()
    })

    it('navigates to the source from the header Back', async () => {
      modificationStore.selectedSource = mockSource as any
      modificationStore.eventModificationState.isEditMode = CreateEditMode.Create
      await wrapper.vm.$nextTick()

      await wrapper.get('[data-test="back-button"]').trigger('click')
      expect(mockPush).toHaveBeenCalledWith(sourceLocation)
    })

    // the removed Go Back reset the form's state; Back is a plain navigation, so leaving the page does it
    it('clears the event being edited when the page goes away', async () => {
      modificationStore.selectedSource = mockSource as any
      modificationStore.eventModificationState.isEditMode = CreateEditMode.Edit
      await wrapper.vm.$nextTick()

      wrapper.unmount()

      expect(modificationStore.resetEventModificationState).toHaveBeenCalled()
      expect(modificationStore.selectedSource).toBeNull()
      expect(modificationStore.eventModificationState.isEditMode).toBe(CreateEditMode.None)
    })
  })

  describe('page title', () => {
    const event = (eventLabel: string) => ({ id: 7, uei: 'uei.opennms.org/test/linkDown', eventLabel }) as any

    it('says Create when creating, with no item name', async () => {
      modificationStore.eventModificationState = { isEditMode: CreateEditMode.Create, eventConfigEvent: null } as any
      await wrapper.vm.$nextTick()

      expect(pageTitleOverride.value).toBe('Create Event Configuration')
      expect(pageItemName.value).toBeNull()
    })

    it('says Edit and names the event by its label when editing', async () => {
      modificationStore.eventModificationState = { isEditMode: CreateEditMode.Edit, eventConfigEvent: event('Link Down') } as any
      await wrapper.vm.$nextTick()

      expect(pageTitleOverride.value).toBe('Edit Event Configuration')
      expect(pageItemName.value).toBe('Link Down')
    })

    it('names the event by its UEI when its label is blank', async () => {
      modificationStore.eventModificationState = { isEditMode: CreateEditMode.Edit, eventConfigEvent: event(' ') } as any
      await wrapper.vm.$nextTick()

      expect(pageItemName.value).toBe('uei.opennms.org/test/linkDown')
    })

    it('leaves the route title alone when there is no event to show', async () => {
      await wrapper.vm.$nextTick()

      expect(pageTitleOverride.value).toBeNull()
      expect(pageItemName.value).toBeNull()
    })
  })
})
