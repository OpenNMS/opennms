import ThresholdServiceEdit from '@/containers/ThresholdServiceEdit.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import { getDefaultThreshdPackage, useThreshdConfigurationStore } from '@/stores/threshdConfigurationStore'
import { useThresholdGroupStore } from '@/stores/thresholdGroupStore'
import type { ThreshdPackage } from '@/types/thresholdConfig'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub, VueWrapper } from '@vue/test-utils'
import { setActivePinia } from 'pinia'
import PrimeVue from 'primevue/config'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { pageItemName } from '@/composables/usePageTitle'
import { backLinkTo } from '../utils'

const { showSnackBarMock, pushMock, route, leaveGuard } = vi.hoisted(() => ({
  showSnackBarMock: vi.fn(),
  pushMock: vi.fn(),
  route: { params: {} as Record<string, string> },
  leaveGuard: { value: undefined as undefined | ((to: unknown) => void) }
}))

vi.mock('@/composables/useSnackbar', () => ({
  default: () => ({ showSnackBar: showSnackBarMock })
}))

vi.mock('vue-router', () => ({
  useRoute: () => route,
  useRouter: () => ({ push: pushMock }),
  onBeforeRouteLeave: (guard: (to: unknown) => void) => {
    leaveGuard.value = guard
  }
}))

describe('ThresholdServiceEdit.vue', () => {
  let store: ReturnType<typeof useThreshdConfigurationStore>
  let wrapper: VueWrapper<any>

  const ok = { success: true, message: '' }

  const pkg = (): ThreshdPackage => ({
    ...getDefaultThreshdPackage(),
    name: 'example1',
    filter: 'IPADDR != \'0.0.0.0\'',
    services: [{ name: 'SNMP', interval: 300000, userDefined: false, status: 'on', parameters: [{ key: 'thresholding-group', value: 'mib2' }] }]
  })

  const selectGroup = async (name: string) => {
    (wrapper.findComponent('[data-test="package-service-group"]') as VueWrapper<any>).vm.$emit('update:modelValue', name)
    await flushPromises()
  }

  const mountComponent = async () => {
    wrapper = mount(ThresholdServiceEdit, { global: { plugins: [PrimeVue], stubs: { ParameterListEditor: true, RouterLink: RouterLinkStub }}})
    await flushPromises()
    return wrapper
  }

  beforeEach(() => {
    vi.clearAllMocks()
    leaveGuard.value = undefined
    route.params = { name: 'example1', index: '0' }
    setActivePinia(createTestingPinia({ stubActions: true }))
    store = useThreshdConfigurationStore()
    store.fetchPackage = vi.fn().mockImplementation(async (name: string) => {
      store.currentPackage = pkg()
      store.loadedPackageName = name
      return ok
    })
    store.saveService = vi.fn().mockResolvedValue(ok)
    const groupStore = useThresholdGroupStore()
    groupStore.groups = [{ name: 'mib2', rrdRepository: '/rrd', thresholdCount: 0, expressionCount: 0 }]
    groupStore.fetchGroups = vi.fn().mockResolvedValue(ok)
  })

  afterEach(() => {
    wrapper?.unmount()
  })

  it('loads the package on a direct visit and edits the service at the index', async () => {
    await mountComponent()

    expect(store.fetchPackage).toHaveBeenCalledWith('example1')
    expect(wrapper.get('[data-test="page-title"]').text()).toBe('Edit Service Details')
    expect((wrapper.find('[data-test="package-service-name"]').element as HTMLInputElement).value).toBe('SNMP')
  })

  it('keeps a package the package page already holds, unsaved edits included', async () => {
    store.currentPackage = { ...pkg(), filter: 'edited but not saved' }
    store.loadedPackageName = 'example1'

    await mountComponent()

    expect(store.fetchPackage).not.toHaveBeenCalled()
    expect(store.currentPackage?.filter).toBe('edited but not saved')
  })

  it('creates a service and returns to the package', async () => {
    route.params = { name: 'example1' }

    await mountComponent()
    expect(wrapper.find('[data-test="threshold-edit-save"]').text()).toBe('Create Service')

    await wrapper.find('[data-test="package-service-name"]').setValue('ICMP')
    await selectGroup('mib2')
    await wrapper.find('[data-test="threshold-edit-save"]').trigger('click')
    await flushPromises()

    expect(store.saveService).toHaveBeenCalledWith(null, expect.objectContaining({
      name: 'ICMP',
      parameters: [{ key: 'thresholding-group', value: 'mib2' }]
    }))
    expect(pushMock).toHaveBeenCalledWith({ name: 'Threshold Package Detail', params: { name: 'example1' }})
  })

  it('does not save a new service until a threshold group is chosen', async () => {
    // The form seeds thresholding-group with '', which the server would reject.
    route.params = { name: 'example1' }

    await mountComponent()
    await wrapper.find('[data-test="package-service-name"]').setValue('ICMP')

    expect(wrapper.text()).toContain('Threshold group is required.')
    expect(wrapper.find('[data-test="threshold-edit-save"]').attributes('disabled')).toBeDefined()
  })

  it('follows a rename the save wrote along', async () => {
    store.saveService = vi.fn().mockImplementation(async () => {
      store.loadedPackageName = 'renamed'
      return ok
    })

    await mountComponent()
    await wrapper.find('[data-test="threshold-edit-save"]').trigger('click')
    await flushPromises()

    expect(pushMock).toHaveBeenCalledWith({ name: 'Threshold Package Detail', params: { name: 'renamed' }})

    // the header's Back and trail follow the package to its new name as well
    const header = wrapper.findComponent(PageHeader)
    expect(header.props('back')).toEqual({ label: 'renamed', to: { name: 'Threshold Package Detail', params: { name: 'renamed' }}})
    expect((header.props('crumbs') as Array<{ label: string }>).map(crumb => crumb.label)).toEqual(['Threshold Configuration', 'renamed', 'Edit'])
  })

  it('stays on the page when the save fails', async () => {
    store.saveService = vi.fn().mockResolvedValue({ success: false, message: 'conflict' })

    await mountComponent()
    await wrapper.find('[data-test="threshold-edit-save"]').trigger('click')
    await flushPromises()

    expect(showSnackBarMock).toHaveBeenCalledWith({ msg: 'conflict', error: true })
    expect(pushMock).not.toHaveBeenCalled()
  })

  it('returns to the package when an edit is rejected with a 412', async () => {
    // The reloaded package may have shifted, so the index may now address another service.
    store.saveService = vi.fn().mockResolvedValue({ success: false, message: 'changed', status: 412 })

    await mountComponent()
    await wrapper.find('[data-test="threshold-edit-save"]').trigger('click')
    await flushPromises()

    expect(showSnackBarMock).toHaveBeenCalledWith({ msg: 'changed', error: true })
    expect(pushMock).toHaveBeenCalledWith({ name: 'Threshold Package Detail', params: { name: 'example1' }})
  })

  it('keeps a new service open when its save is rejected with a 412', async () => {
    route.params = { name: 'example1' }
    store.saveService = vi.fn().mockResolvedValue({ success: false, message: 'changed', status: 412 })

    await mountComponent()
    await wrapper.find('[data-test="package-service-name"]').setValue('ICMP')
    await selectGroup('mib2')
    await wrapper.find('[data-test="threshold-edit-save"]').trigger('click')
    await flushPromises()

    expect(store.saveService).toHaveBeenCalled()
    expect(pushMock).not.toHaveBeenCalled()
  })

  it('shows a not-found state for an index the package does not have', async () => {
    route.params = { name: 'example1', index: '4' }

    await mountComponent()

    expect(wrapper.find('[data-test="threshold-edit-not-found"]').exists()).toBe(true)
  })

  it('has Back to the package, then the trail down to this page', async () => {
    await mountComponent()

    const header = wrapper.findComponent(PageHeader)
    const packageLocation = { name: 'Threshold Package Detail', params: { name: 'example1' }}
    expect(header.props('back')).toEqual({ label: 'example1', to: packageLocation })
    expect(header.props('crumbs')).toEqual([
      { label: 'Threshold Configuration', to: { name: 'Threshold Configuration', query: { tab: 'packages' }}},
      { label: 'example1', to: packageLocation },
      { label: 'Edit' }
    ])
  })

  it('ends the trail with Create when creating', async () => {
    route.params = { name: 'example1' }

    await mountComponent()

    expect(wrapper.findComponent(PageHeader).props('crumbs')?.[2]).toEqual({ label: 'Create' })
  })

  it('keeps unsaved package edits when the header Back returns to the package', async () => {
    await mountComponent()

    const to = backLinkTo(wrapper)
    expect(to).toEqual({ name: 'Threshold Package Detail', params: { name: 'example1' }})

    // the leave guard sees the location Back links to as the package page
    leaveGuard.value?.(to)
    expect(store.clearCurrentPackage).not.toHaveBeenCalled()
  })

  it('drops unsaved package edits unless it goes back to the package', async () => {
    await mountComponent()

    leaveGuard.value?.({ name: 'Threshold Package Detail', params: { name: 'example1' }})
    expect(store.clearCurrentPackage).not.toHaveBeenCalled()

    leaveGuard.value?.({ name: 'Threshold Configuration', params: {}})
    expect(store.clearCurrentPackage).toHaveBeenCalled()
  })

  describe('page title', () => {
    it('puts the saved service name in the page title when editing', async () => {
      await mountComponent()
      await wrapper.find('[data-test="package-service-name"]').setValue('Typed')

      expect(pageItemName.value).toBe('SNMP')
    })

    it('has no item name when creating', async () => {
      route.params = { name: 'example1' }
      await mountComponent()

      expect(pageItemName.value).toBeNull()
    })

    it('has no item name for a service that does not exist', async () => {
      route.params = { name: 'example1', index: '5' }
      await mountComponent()

      expect(pageItemName.value).toBeNull()
    })
  })
})
