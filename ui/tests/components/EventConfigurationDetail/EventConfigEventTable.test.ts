import EventConfigEventTable from '@/components/EventConfigurationDetail/EventConfigEventTable.vue'
import { VENDOR_OPENNMS } from '@/lib/utils'
import { useEventConfigDetailStore } from '@/stores/eventConfigDetailStore'
import { useEventModificationStore } from '@/stores/eventModificationStore'
import { CreateEditMode } from '@/types'
import { EventConfigEvent, EventConfigSource } from '@/types/eventConfig'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, VueWrapper } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'

const mockPush = vi.fn()
const routeLeaveGuards: Array<(...args: unknown[]) => unknown> = []
const showSnackBarMock = vi.hoisted(() => vi.fn())
vi.mock('@/composables/useSnackbar', () => ({
  default: () => ({ showSnackBar: showSnackBarMock })
}))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: mockPush }),
  onBeforeRouteLeave: (guard: (...args: unknown[]) => unknown) => routeLeaveGuards.push(guard)
}))

const mockConfirmLeave = vi.fn()
const stubs = {
  DeleteEventConfigEventDialog: { name: 'DeleteEventConfigEventDialog', template: '<div class="delete-event-dialog-stub"></div>' },
  ChangeEventConfigEventStatusDialog: { name: 'ChangeEventConfigEventStatusDialog', template: '<div class="change-status-dialog-stub"></div>' },
  StagedReorderList: {
    name: 'StagedReorderList',
    props: ['items', 'itemNoun', 'saving', 'refetch'],
    template: '<div class="staged-reorder-stub"></div>',
    methods: { confirmLeave: (...args: unknown[]) => mockConfirmLeave(...args) }
  }
}

describe('EventConfigEventTable.vue', () => {
  let wrapper: VueWrapper<any>
  let store: ReturnType<typeof useEventConfigDetailStore>
  let modificationStore: ReturnType<typeof useEventModificationStore>
  let mockEvent: EventConfigEvent
  let disabledEvent: EventConfigEvent
  let mockSource: EventConfigSource

  const mountTable = () => mount(EventConfigEventTable, {
    global: {
      plugins: [createTestingPinia({ createSpy: vi.fn, stubActions: false }), PrimeVue],
      stubs
    }
  })

  beforeEach(async () => {
    vi.clearAllMocks()
    vi.useFakeTimers()
    routeLeaveGuards.length = 0

    mockEvent = {
      id: 1,
      uei: 'uei.opennms.org/test',
      eventLabel: 'Test Event',
      severity: 'Major',
      enabled: true,
      eventOrder: 7,
      description: '<p>An event description</p>'
    } as any
    disabledEvent = { ...mockEvent, id: 2, eventLabel: 'Disabled Event', enabled: false } as any
    mockSource = { id: 1, name: 'Src', vendor: 'Cisco', enabled: true } as any

    wrapper = mountTable()
    store = useEventConfigDetailStore()
    store.events = []
    store.eventsSearchTerm = ''
    store.eventsPagination = { page: 1, pageSize: 10, total: 0 }
    store.eventsSorting = { sortKey: 'eventOrder', sortOrder: 'asc' }
    store.selectedSource = mockSource
    store.refreshEventConfigEvents = vi.fn().mockResolvedValue(undefined)
    store.onChangeEventsSearchTerm = vi.fn().mockResolvedValue(undefined)
    store.onEventsPageChange = vi.fn().mockResolvedValue(undefined)
    store.onEventsPageSizeChange = vi.fn().mockResolvedValue(undefined)
    store.onEventsSortChange = vi.fn().mockResolvedValue(undefined)
    store.showChangeEventConfigEventStatusDialog = vi.fn()
    store.showDeleteEventConfigEventDialog = vi.fn()
    store.startEventsReorder = vi.fn().mockResolvedValue({ success: true, message: '' })
    store.stopEventsReorder = vi.fn()

    modificationStore = useEventModificationStore()
    modificationStore.setSelectedEventConfigSource = vi.fn()

    await flushPromises()
    await nextTick()
  })

  afterEach(() => {
    vi.restoreAllMocks()
    vi.useRealTimers()
  })

  describe('Initial Rendering', () => {
    it('renders the container and header controls', () => {
      expect(wrapper.find('.event-config-event-table').exists()).toBe(true)
      expect(wrapper.find('[data-test="search-input"]').exists()).toBe(true)
      expect(wrapper.find('[data-test="refresh-button"]').exists()).toBe(true)
      expect(wrapper.find('[data-test="reorder-events-button"]').exists()).toBe(true)
    })

    it('renders the child dialogs', () => {
      expect(wrapper.findComponent({ name: 'DeleteEventConfigEventDialog' }).exists()).toBe(true)
      expect(wrapper.findComponent({ name: 'ChangeEventConfigEventStatusDialog' }).exists()).toBe(true)
    })
  })

  describe('Reorder mode', () => {
    it('offers the evaluation-order explanation on the Order header', async () => {
      store.events = [mockEvent]
      await nextTick()
      expect(wrapper.find('[data-test="order-info"]').exists()).toBe(true)
    })

    it('the header button enters the events reorder mode', async () => {
      await wrapper.find('[data-test="reorder-events-button"]').trigger('click')
      expect(store.startEventsReorder).toHaveBeenCalled()
    })

    it('disables the header button until the source has loaded', async () => {
      store.selectedSource = null
      await nextTick()
      expect(wrapper.find('[data-test="reorder-events-button"]').attributes('disabled')).toBeDefined()
    })

    it('shows the failure when the event order cannot be loaded', async () => {
      vi.mocked(store.startEventsReorder).mockResolvedValue({ success: false, message: 'Failed to load the event order. Try again.' })
      await wrapper.find('[data-test="reorder-events-button"]').trigger('click')
      await flushPromises()
      expect(showSnackBarMock).toHaveBeenCalledWith({ msg: 'Failed to load the event order. Try again.', error: true })
    })

    it('stays quiet when the event order loads', async () => {
      await wrapper.find('[data-test="reorder-events-button"]').trigger('click')
      await flushPromises()
      expect(showSnackBarMock).not.toHaveBeenCalled()
    })

    it('the list refetch shows the failure when the order cannot be reloaded', async () => {
      store.events = [mockEvent]
      store.eventsReorderMode = true
      store.fetchOrderedEvents = vi.fn().mockResolvedValue({ success: false, message: 'Failed to load the event order. Try again.' })
      await nextTick()
      await wrapper.findComponent({ name: 'StagedReorderList' }).props('refetch')()
      expect(store.fetchOrderedEvents).toHaveBeenCalled()
      expect(showSnackBarMock).toHaveBeenCalledWith({ msg: 'Failed to load the event order. Try again.', error: true })
    })

    it('replaces the table with the staged reorder list and hides search/refresh', async () => {
      store.events = [mockEvent]
      store.eventsReorderMode = true
      await nextTick()

      expect(wrapper.find('.staged-reorder-stub').exists()).toBe(true)
      expect(wrapper.find('[data-test="event-config-event-table"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="search-input"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="refresh-button"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="reorder-events-button"]').exists()).toBe(false)
      // the reorder list carries its own intro
      expect(wrapper.find('[data-test="order-info"]').exists()).toBe(false)
    })

    it('leaving the route outside reorder mode passes without asking', async () => {
      expect(routeLeaveGuards.length).toBe(1)
      expect(await routeLeaveGuards[0]()).toBe(true)
      expect(mockConfirmLeave).not.toHaveBeenCalled()
    })

    it('leaving the route in reorder mode passes the reorder list answer through', async () => {
      store.eventsReorderMode = true
      await nextTick()
      mockConfirmLeave.mockResolvedValue(false)
      expect(await routeLeaveGuards[0]()).toBe(false)
      expect(store.stopEventsReorder).not.toHaveBeenCalled()

      mockConfirmLeave.mockResolvedValue(true)
      expect(await routeLeaveGuards[0]()).toBe(true)
      // an allowed leave ends the mode so the page does not reopen mid-reorder
      expect(store.stopEventsReorder).toHaveBeenCalled()
    })
  })

  describe('Empty State', () => {
    it('shows EmptyList and no table when there are no events', async () => {
      store.events = []
      await nextTick()
      expect(wrapper.find('[data-test="event-config-event-table"]').exists()).toBe(false)
      expect(wrapper.findComponent({ name: 'EmptyList' }).exists()).toBe(true)
      expect(wrapper.text()).toContain('No results found.')
    })
  })

  describe('Table Rendering with Data', () => {
    beforeEach(async () => {
      store.events = [mockEvent, disabledEvent]
      store.eventsPagination = { page: 1, pageSize: 10, total: 2 }
      await nextTick()
    })

    it('renders the DataTable with a row per event', () => {
      expect(wrapper.find('[data-test="event-config-event-table"]').exists()).toBe(true)
      expect(wrapper.findAll('tbody tr').length).toBe(2)
    })

    it('renders uei, label and severity', () => {
      expect(wrapper.text()).toContain('uei.opennms.org/test')
      expect(wrapper.text()).toContain('Test Event')
      expect(wrapper.text()).toContain('Major')
    })

    it('keeps the help button\'s Enter and Space from sorting, but lets Escape reach its popover', async () => {
      const header = wrapper.get('[data-test="order-header"]')
      const keys: string[] = []
      header.element.addEventListener('keydown', e => keys.push((e as KeyboardEvent).key))
      const button = header.get('[data-test="order-info"] button')
      await button.trigger('keydown', { key: 'Enter' })
      await button.trigger('keydown', { key: ' ' })
      await button.trigger('keydown', { key: 'Escape' })
      expect(keys).toEqual(['Escape'])
    })

    it('renders a sortable Order column showing eventOrder', () => {
      const header = wrapper.find('[data-test="order-header"]')
      expect(header.exists()).toBe(true)
      expect(header.text()).toBe('Order')
      expect(header.find('[data-test="order-info"]').exists()).toBe(true)
      // a real button, reachable by keyboard, opening its help in a popover
      expect(header.get('[data-test="order-info"] button').attributes('aria-label')).toBe('About Order')
      expect(wrapper.findAll('tbody tr')[0].text()).toContain('7')
    })

    it('applies the severity color class to the severity tag', () => {
      expect(wrapper.find('.major-color').exists()).toBe(true)
    })

    it.each([
      { enabled: true, expectedText: 'Enabled', expectedClass: 'enabled-tag' },
      { enabled: false, expectedText: 'Disabled', expectedClass: 'disabled-tag' }
    ])('renders a $expectedText status tag', async ({ enabled, expectedText, expectedClass }) => {
      store.events = [{ ...mockEvent, enabled }]
      await nextTick()
      const tag = wrapper.find('[data-test="status-tag"]')
      expect(tag.text()).toBe(expectedText)
      expect(tag.classes()).toContain(expectedClass)
    })
  })

  describe('Row expansion', () => {
    beforeEach(async () => {
      store.events = [mockEvent]
      store.eventsPagination = { page: 1, pageSize: 10, total: 1 }
      await nextTick()
    })

    it('renders the description in the expansion slot', async () => {
      wrapper.vm.expandedRows = { [mockEvent.id]: true }
      await nextTick()
      const expanded = wrapper.find('.expanded-content')
      expect(expanded.exists()).toBe(true)
      expect(expanded.html()).toContain('An event description')
    })
  })

  describe('Search', () => {
    it('updates the store term immediately and debounces the fetch', () => {
      wrapper.vm.onChangeSearchTerm('  uei  ')
      expect(store.eventsSearchTerm).toBe('  uei  ')
      expect(store.onChangeEventsSearchTerm).not.toHaveBeenCalled()

      vi.advanceTimersByTime(500)
      expect(store.onChangeEventsSearchTerm).toHaveBeenCalledWith('uei')
    })

    it('debounces rapid changes to a single trailing call', () => {
      wrapper.vm.onChangeSearchTerm('a')
      wrapper.vm.onChangeSearchTerm('ab')
      vi.advanceTimersByTime(500)
      expect(store.onChangeEventsSearchTerm).toHaveBeenCalledTimes(1)
      expect(store.onChangeEventsSearchTerm).toHaveBeenCalledWith('ab')
    })
  })

  describe('Refresh / edit', () => {
    it('refreshes events on the refresh button', async () => {
      await wrapper.get('[data-test="refresh-button"]').trigger('click')
      expect(store.refreshEventConfigEvents).toHaveBeenCalledTimes(1)
    })

    it('navigates to the create flow in edit mode', () => {
      wrapper.vm.onEditEvent(mockEvent)
      expect(modificationStore.setSelectedEventConfigSource).toHaveBeenCalledWith(mockSource, CreateEditMode.Edit, mockEvent)
      expect(mockPush).toHaveBeenCalledWith({ name: 'Event Configuration Create' })
    })
  })

  describe('Lazy sort and pagination', () => {
    it('maps a sort event to onEventsSortChange', () => {
      wrapper.vm.onSort({ sortField: 'uei', sortOrder: 1 })
      expect(store.onEventsSortChange).toHaveBeenCalledWith('uei', 'asc')

      wrapper.vm.onSort({ sortField: 'severity', sortOrder: -1 })
      expect(store.onEventsSortChange).toHaveBeenCalledWith('severity', 'desc')
    })

    it('falls back to default sort when no field is present', () => {
      wrapper.vm.onSort({ sortField: null, sortOrder: 1 })
      expect(store.onEventsSortChange).toHaveBeenCalledWith('eventOrder', 'asc')
    })

    it('maps a page event to onEventsPageChange (1-based)', () => {
      store.eventsPagination = { page: 1, pageSize: 10, total: 50 }
      wrapper.vm.onPage({ page: 2, rows: 10, first: 20, pageCount: 5 })
      expect(store.onEventsPageChange).toHaveBeenCalledWith(3)
    })

    it('maps a page-size change to onEventsPageSizeChange', () => {
      store.eventsPagination = { page: 1, pageSize: 10, total: 50 }
      wrapper.vm.onPage({ page: 0, rows: 20, first: 0, pageCount: 3 })
      expect(store.onEventsPageSizeChange).toHaveBeenCalledWith(20)
    })
  })

  describe('Row action menu', () => {
    it('builds enable/disable + delete items for a non-OpenNMS source', () => {
      store.selectedSource = { ...mockSource, vendor: 'Cisco' }
      wrapper.vm.rowMenuTarget = mockEvent
      const labels = wrapper.vm.rowMenuItems.map((i: any) => i.label)
      expect(labels).toEqual(['Disable Event', 'Delete Event'])
    })

    it('shows Enable label when the event is disabled', () => {
      wrapper.vm.rowMenuTarget = disabledEvent
      const labels = wrapper.vm.rowMenuItems.map((i: any) => i.label)
      expect(labels).toContain('Enable Event')
    })

    it('omits Delete when the source is OpenNMS-vendor', () => {
      store.selectedSource = { ...mockSource, vendor: VENDOR_OPENNMS }
      wrapper.vm.rowMenuTarget = mockEvent
      const labels = wrapper.vm.rowMenuItems.map((i: any) => i.label)
      expect(labels).not.toContain('Delete Event')
    })

    it('change-status command opens the change-status dialog', () => {
      wrapper.vm.rowMenuTarget = mockEvent
      wrapper.vm.rowMenuItems.find((i: any) => i.label === 'Disable Event').command()
      expect(store.showChangeEventConfigEventStatusDialog).toHaveBeenCalledWith(mockEvent)
    })

    it('delete command opens the delete dialog', () => {
      store.selectedSource = { ...mockSource, vendor: 'Cisco' }
      wrapper.vm.rowMenuTarget = mockEvent
      wrapper.vm.rowMenuItems.find((i: any) => i.label === 'Delete Event').command()
      expect(store.showDeleteEventConfigEventDialog).toHaveBeenCalledWith(mockEvent)
    })
  })
})
