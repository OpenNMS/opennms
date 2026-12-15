import NodeCategoriesDialog from '@/components/ManageCategories/NodeCategoriesDialog.vue'
import API from '@/services'
import { useCategoryAdminStore } from '@/stores/categoryAdminStore'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub, VueWrapper } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/services', () => ({
  default: {
    getNodeById: vi.fn(),
    addNodeToCategory: vi.fn(),
    removeNodeFromCategory: vi.fn()
  }
}))

const DialogStub = {
  name: 'Dialog',
  props: ['visible', 'header', 'modal'],
  template: '<div v-if="visible"><slot /><slot name="footer" /></div>'
}
const ToggleStub = {
  name: 'ToggleSwitch',
  props: ['modelValue', 'disabled'],
  emits: ['update:modelValue'],
  template: '<button class="toggle-stub" :disabled="disabled" @click="$emit(\'update:modelValue\', !modelValue)" />'
}
const CheckboxStub = {
  name: 'Checkbox',
  props: ['modelValue'],
  emits: ['update:modelValue'],
  template: '<input type="checkbox" class="cb-stub" @change="$emit(\'update:modelValue\', !modelValue)" />'
}

const node = (over: Record<string, any> = {}) => ({
  id: '42', label: 'edge-1', foreignSource: null, categories: [{ id: 1, name: 'Routers' }], ...over
})

describe('NodeCategoriesDialog.vue (one node, every category)', () => {
  let wrapper: VueWrapper<any>

  const mountDialog = async () => {
    wrapper = mount(NodeCategoriesDialog, {
      props: { visible: true, nodeId: 42 },
      global: {
        plugins: [PrimeVue, createTestingPinia({ createSpy: vi.fn, stubActions: true })],
        stubs: { Dialog: DialogStub, ToggleSwitch: ToggleStub, Checkbox: CheckboxStub, RouterLink: RouterLinkStub }
      }
    })
    useCategoryAdminStore().categories = [{ id: 1, name: 'Routers' }, { id: 2, name: 'Servers' }]
    await flushPromises()
  }

  const toggle = (name: string) => wrapper.find(`[data-test="category-toggle-${name}"]`)

  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(API.getNodeById).mockResolvedValue(node())
    vi.mocked(API.addNodeToCategory).mockResolvedValue(true)
    vi.mocked(API.removeNodeFromCategory).mockResolvedValue(true)
  })

  it('lists every category with the node\'s memberships switched on', async () => {
    await mountDialog()
    expect(API.getNodeById).toHaveBeenCalledWith('42')
    const toggles = wrapper.findAllComponents(ToggleStub)
    expect(toggles.map(t => t.props('modelValue'))).toEqual([true, false])
    expect(wrapper.find('.hint').text()).toContain('is in 1 of 2 categories')
  })

  it('adds and removes the node through the category membership calls', async () => {
    await mountDialog()
    await toggle('Servers').trigger('click')
    await flushPromises()
    expect(API.addNodeToCategory).toHaveBeenCalledWith('Servers', 42)
    expect(wrapper.find('.hint').text()).toContain('is in 2 of 2 categories')

    await toggle('Routers').trigger('click')
    await flushPromises()
    expect(API.removeNodeFromCategory).toHaveBeenCalledWith('Routers', 42)
  })

  it('re-reads the node when a change fails', async () => {
    vi.mocked(API.addNodeToCategory).mockResolvedValue(false)
    await mountDialog()
    await toggle('Servers').trigger('click')
    await flushPromises()
    expect(API.getNodeById).toHaveBeenCalledTimes(2)
    expect(wrapper.find('.hint').text()).toContain('is in 1 of 2 categories')
  })

  it('locks a requisitioned node until the override is ticked', async () => {
    vi.mocked(API.getNodeById).mockResolvedValue(node({ foreignSource: 'Lab' }))
    await mountDialog()
    expect(wrapper.find('[data-test="requisitioned-warning"]').text()).toContain('Lab')
    expect(toggle('Servers').attributes('disabled')).toBeDefined()

    await wrapper.find('[data-test="allow-requisitioned"] .cb-stub').trigger('change')
    expect(toggle('Servers').attributes('disabled')).toBeUndefined()
  })

  it('says so when the node cannot be loaded', async () => {
    vi.mocked(API.getNodeById).mockResolvedValue(false)
    await mountDialog()
    expect(wrapper.find('[data-test="node-load-error"]').text()).toContain('42')
    expect(wrapper.find('[data-test="node-categories-table"]').exists()).toBe(false)
  })
})
