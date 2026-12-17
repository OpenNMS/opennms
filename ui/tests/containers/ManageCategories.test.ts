import PageHeader from '@/components/Layout/PageHeader.vue'
import ManageCategories from '@/containers/ManageCategories.vue'
import { useCategoryAdminStore } from '@/stores/categoryAdminStore'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { defineComponent } from 'vue'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const route = { query: {} as Record<string, string> }
const replace = vi.fn()
vi.mock('vue-router', () => ({
  useRoute: () => route,
  useRouter: () => ({ replace })
}))

// stands in for the table and its editor dialog, exposing what the page header's Add button calls
const openCreate = vi.fn()
const CategoriesTableStub = defineComponent({
  setup(_, { expose }) {
    expose({ openCreate })
    return () => null
  }
})

const mountPage = () => mount(ManageCategories, {
  global: {
    plugins: [PrimeVue, createTestingPinia({ createSpy: vi.fn, stubActions: true })],
    stubs: { CategoriesTable: CategoriesTableStub, RouterLink: RouterLinkStub, NodeCategoriesDialog: true }
  }
})

describe('ManageCategories.vue (container)', () => {
  beforeEach(() => {
    route.query = {}
    replace.mockClear()
    openCreate.mockClear()
  })

  it('puts Add New Category in the page header, opening the table editor for a new category', async () => {
    const wrapper = mountPage()
    const button = wrapper.findComponent(PageHeader).get('[data-test="add-category-button"]')
    expect(button.text()).toBe('Add New Category')
    await button.trigger('click')
    expect(openCreate).toHaveBeenCalledOnce()
  })

  it('loads categories on mount and renders the page title', async () => {
    const wrapper = mountPage()
    const store = useCategoryAdminStore()
    vi.mocked(store.getCategories).mockResolvedValue(true)
    await flushPromises()
    expect(store.getCategories).toHaveBeenCalled()
    expect(wrapper.findComponent(PageHeader).props('title')).toBe('Surveillance Categories')
  })

  it('offers the categories help from the page header', async () => {
    const wrapper = mountPage()
    await flushPromises()
    expect(wrapper.find('[data-test="page-help-button"]').attributes('aria-label')).toBe('About Surveillance Categories')
  })

  it('opens the node dialog for ?node=<id> and drops the param on close', async () => {
    route.query = { node: '42', other: 'x' }
    const wrapper = mountPage()
    await flushPromises()
    const dialog = wrapper.findComponent({ name: 'NodeCategoriesDialog' })
    expect(dialog.props('visible')).toBe(true)
    expect(dialog.props('nodeId')).toBe(42)

    dialog.vm.$emit('update:visible', false)
    expect(replace).toHaveBeenCalledWith({ query: { other: 'x' }})
  })

  it('ignores a non-numeric node param', async () => {
    route.query = { node: 'abc' }
    const wrapper = mountPage()
    await flushPromises()
    expect(wrapper.findComponent({ name: 'NodeCategoriesDialog' }).props('visible')).toBe(false)
  })
})
