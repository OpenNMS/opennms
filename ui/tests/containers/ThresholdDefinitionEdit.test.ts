import ThresholdDefinitionEdit from '@/containers/ThresholdDefinitionEdit.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import PageHelpDialog from '@/components/Layout/PageHelpDialog.vue'
import ThresholdHelpText from '@/components/ThresholdConfiguration/Common/ThresholdHelpText.vue'
import { THRESHOLD_DEFINITION_HELP } from '@/lib/thresholdHelpText'
import { ThresholdDefinitionKind } from '@/lib/thresholdValidator'
import { getDefaultExpression, getDefaultThreshold, useThresholdGroupStore } from '@/stores/thresholdGroupStore'
import type { ThresholdGroup } from '@/types/thresholdConfig'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub, VueWrapper } from '@vue/test-utils'
import { setActivePinia } from 'pinia'
import PrimeVue from 'primevue/config'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { pageItemName } from '@/composables/usePageTitle'

const { showSnackBarMock, pushMock, route } = vi.hoisted(() => ({
  showSnackBarMock: vi.fn(),
  pushMock: vi.fn(),
  route: { params: {} as Record<string, string> }
}))

vi.mock('@/composables/useSnackbar', () => ({
  default: () => ({ showSnackBar: showSnackBarMock })
}))

vi.mock('vue-router', () => ({
  useRoute: () => route,
  useRouter: () => ({ push: pushMock })
}))

describe('ThresholdDefinitionEdit.vue', () => {
  let store: ReturnType<typeof useThresholdGroupStore>
  let wrapper: VueWrapper<any>

  const ok = { success: true, message: '' }

  const group = (overrides: Partial<ThresholdGroup> = {}): ThresholdGroup => ({
    name: 'mib2',
    rrdRepository: '/rrd',
    thresholds: [{ ...getDefaultThreshold(), dsName: 'cpu', value: '90', rearm: '80', trigger: '3' }],
    expressions: [{ ...getDefaultExpression(), expression: 'a + b' }],
    ...overrides
  })

  const mountComponent = async () => {
    wrapper = mount(ThresholdDefinitionEdit, {
      global: {
        plugins: [PrimeVue],
        stubs: { ThresholdDefinitionForm: true, ResourceFilterEditor: true, RouterLink: RouterLinkStub }
      }
    })
    await flushPromises()
    return wrapper
  }

  beforeEach(() => {
    vi.clearAllMocks()
    route.params = { name: 'mib2', kind: 'threshold', index: '0' }
    setActivePinia(createTestingPinia({ stubActions: true }))
    store = useThresholdGroupStore()
    store.fetchGroup = vi.fn().mockImplementation(async () => {
      store.currentGroup = group()
      return ok
    })
    store.fetchMetadata = vi.fn().mockResolvedValue(ok)
    // The real lookup: the page must edit a copy of what the store holds.
    store.definitionAt = vi.fn().mockImplementation((kind: ThresholdDefinitionKind, index: number | null) => {
      if (index === null) {
        return kind === ThresholdDefinitionKind.Threshold ? getDefaultThreshold() : getDefaultExpression()
      }
      const definitions = kind === ThresholdDefinitionKind.Threshold ? store.currentGroup?.thresholds : store.currentGroup?.expressions
      return definitions?.[index] ? { ...definitions[index] } : null
    })
    store.saveDefinition = vi.fn().mockResolvedValue(ok)
  })

  afterEach(() => {
    wrapper?.unmount()
  })

  it('edits the definition the route points at', async () => {
    await mountComponent()

    expect(store.fetchGroup).toHaveBeenCalledWith('mib2')
    expect(wrapper.get('[data-test="page-title"]').text()).toBe('Edit Threshold Details')
    expect(wrapper.findComponent({ name: 'ThresholdDefinitionForm' }).props('modelValue')).toMatchObject({ dsName: 'cpu' })
  })

  it('names expression thresholds in create mode', async () => {
    route.params = { name: 'mib2', kind: 'expression' }

    await mountComponent()

    expect(wrapper.get('[data-test="page-title"]').text()).toBe('Create New Expression Threshold')
    expect(wrapper.find('[data-test="threshold-edit-save"]').text()).toBe('Create Expression Threshold')
  })

  it('has Back to the group, then the trail down to this page', async () => {
    await mountComponent()

    const header = wrapper.findComponent(PageHeader)
    const groupLocation = { name: 'Threshold Group Detail', params: { name: 'mib2' }}
    expect(header.props('back')).toEqual({ label: 'mib2', to: groupLocation })
    expect(header.props('crumbs')).toEqual([
      { label: 'Threshold Configuration', to: { name: 'Threshold Configuration', query: { tab: 'groups' }}},
      { label: 'mib2', to: groupLocation },
      { label: 'Edit' }
    ])
  })

  it('ends the trail with Create when creating', async () => {
    route.params = { name: 'mib2', kind: 'expression' }

    await mountComponent()

    expect(wrapper.findComponent(PageHeader).props('crumbs')?.[2]).toEqual({ label: 'Create' })
  })

  it('offers the thresholds help as page help in the header toolstrip', async () => {
    await mountComponent()

    expect(wrapper.find('[data-test="threshold-definition-info-icon"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="page-help-button"]').attributes('aria-label')).toBe('About Thresholds')
    expect(wrapper.findComponent(PageHelpDialog).props('page')).toEqual({
      title: 'Thresholds',
      component: ThresholdHelpText,
      props: { text: THRESHOLD_DEFINITION_HELP }
    })
  })

  it('saves at the index and returns to the group', async () => {
    await mountComponent()
    await wrapper.find('[data-test="threshold-edit-save"]').trigger('click')
    await flushPromises()

    expect(store.saveDefinition).toHaveBeenCalledWith(ThresholdDefinitionKind.Threshold, 0, expect.objectContaining({ dsName: 'cpu' }))
    expect(pushMock).toHaveBeenCalledWith({ name: 'Threshold Group Detail', params: { name: 'mib2' }})
  })

  it('stays on the page when the save fails', async () => {
    store.saveDefinition = vi.fn().mockResolvedValue({ success: false, message: 'conflict' })

    await mountComponent()
    await wrapper.find('[data-test="threshold-edit-save"]').trigger('click')
    await flushPromises()

    expect(showSnackBarMock).toHaveBeenCalledWith({ msg: 'conflict', error: true })
    expect(pushMock).not.toHaveBeenCalled()
  })

  it('returns to the group when an edit is rejected with a 412', async () => {
    // The reloaded group may have shifted, so the index may now address another threshold.
    store.saveDefinition = vi.fn().mockResolvedValue({ success: false, message: 'changed', status: 412 })

    await mountComponent()
    await wrapper.find('[data-test="threshold-edit-save"]').trigger('click')
    await flushPromises()

    expect(showSnackBarMock).toHaveBeenCalledWith({ msg: 'changed', error: true })
    expect(pushMock).toHaveBeenCalledWith({ name: 'Threshold Group Detail', params: { name: 'mib2' }})
  })

  it('keeps a new definition open when its save is rejected with a 412', async () => {
    route.params = { name: 'mib2', kind: 'threshold' }
    store.saveDefinition = vi.fn().mockResolvedValue({ success: false, message: 'changed', status: 412 })

    await mountComponent()
    await wrapper.find('[data-test="threshold-edit-save"]').trigger('click')
    await flushPromises()

    expect(pushMock).not.toHaveBeenCalled()
  })

  it('shows a not-found state for an index the group does not have', async () => {
    route.params = { name: 'mib2', kind: 'threshold', index: '7' }

    await mountComponent()

    expect(wrapper.find('[data-test="threshold-edit-not-found"]').exists()).toBe(true)
  })

  it('refuses to edit a read-only group', async () => {
    store.fetchGroup = vi.fn().mockImplementation(async () => {
      store.currentGroup = group({ readOnly: true })
      return ok
    })

    await mountComponent()

    expect(wrapper.find('[data-test="threshold-edit-not-found"]').text()).toContain('read only')
  })

  describe('page title', () => {
    // A definition has no short name of its own, and the group's name would read as the definition's.
    it('has no item name when editing', async () => {
      await mountComponent()

      expect(pageItemName.value).toBeNull()
    })

    it('has no item name when creating', async () => {
      route.params = { name: 'mib2', kind: 'threshold' }
      await mountComponent()

      expect(pageItemName.value).toBeNull()
    })
  })
})
