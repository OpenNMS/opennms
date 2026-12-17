import PageHeader from '@/components/Layout/PageHeader.vue'
import FileEditor from '@/containers/FileEditor.vue'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { describe, expect, it, vi } from 'vitest'

const mountPage = () => mount(FileEditor, {
  global: {
    plugins: [PrimeVue, createTestingPinia({ createSpy: vi.fn, stubActions: true })],
    stubs: { Editor: true, FileSidebar: true, Help: true, TopBar: true, RouterLink: RouterLinkStub }
  }
})

describe('FileEditor.vue (container)', () => {
  it('renders the page title', async () => {
    const wrapper = mountPage()
    await flushPromises()
    expect(wrapper.findComponent(PageHeader).props('title')).toBe('File Editor')
  })

  it('offers the file editor help from the page header', async () => {
    const wrapper = mountPage()
    await flushPromises()
    expect(wrapper.find('[data-test="page-help-button"]').attributes('aria-label')).toBe('About File Editor')
  })
})
