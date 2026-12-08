import XmlTransferTab from '@/components/XmlCollectionConfiguration/XmlTransferTab.vue'
import API from '@/services'
import { useXmlCollectionConfigStore } from '@/stores/xmlCollectionConfigStore'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, VueWrapper } from '@vue/test-utils'
import { setActivePinia } from 'pinia'
import PrimeVue from 'primevue/config'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const { showSnackBarMock } = vi.hoisted(() => ({ showSnackBarMock: vi.fn() }))

vi.mock('@/composables/useSnackbar', () => ({
  default: () => ({ showSnackBar: showSnackBarMock })
}))

vi.mock('@/services', () => ({
  default: {
    uploadXmlCollectionXml: vi.fn(),
    uploadXmlCollectionConfiguration: vi.fn(),
    downloadXmlCollectionConfiguration: vi.fn()
  }
}))

const GROUPS_XML = '<xml-groups><xml-group name="g" resource-type="node" resource-xpath="/"/></xml-groups>'

describe('XmlTransferTab.vue', () => {
  let store: ReturnType<typeof useXmlCollectionConfigStore>
  let wrapper: VueWrapper<any>

  const pick = async (...files: File[]) => {
    const input = wrapper.find('[data-test="xml-upload-xml"]')
    Object.defineProperty(input.element, 'files', { value: files, configurable: true })
    await input.trigger('change')
    await flushPromises()
  }

  beforeEach(() => {
    vi.clearAllMocks()
    setActivePinia(createTestingPinia({ stubActions: false }))
    store = useXmlCollectionConfigStore()
    store.groupFiles = [{ id: 'existing', groupCount: 1, usedBy: ['c'] }]
    store.fetchAll = vi.fn().mockResolvedValue({ success: true, message: '' })
    vi.mocked(API.uploadXmlCollectionXml).mockResolvedValue({ success: true, message: '', payload: { type: 'groupFile' }})
    wrapper = mount(XmlTransferTab, { global: { plugins: [PrimeVue] }})
  })

  afterEach(() => {
    wrapper?.unmount()
    document.body.innerHTML = ''
  })

  it('imports a new group file right away', async () => {
    await pick(new File([GROUPS_XML], 'new.xml'))

    expect(API.uploadXmlCollectionXml).toHaveBeenCalledTimes(1)
    expect(wrapper.find('[data-test="xml-transfer-confirm"]').exists()).toBe(false)
  })

  it('asks before it replaces an existing group file', async () => {
    await pick(new File([GROUPS_XML], 'existing.xml'), new File([GROUPS_XML], 'new.xml'))

    expect(API.uploadXmlCollectionXml).not.toHaveBeenCalled()
    // The dialog is teleported to the body.
    const replaced = document.body.querySelector('[data-test="xml-transfer-replaced"]')?.textContent ?? ''
    expect(replaced).toContain('existing')
    expect(replaced).not.toContain('new')
  })

  it('names the files imported before the one that failed', async () => {
    vi.mocked(API.uploadXmlCollectionXml)
      .mockResolvedValueOnce({ success: true, message: '', payload: { type: 'groupFile' }})
      .mockResolvedValueOnce({ success: false, message: 'Group file \'b\': group \'g\': at least one object is required.', status: 400 })

    await pick(new File([GROUPS_XML], 'a.xml'), new File([GROUPS_XML], 'b.xml'))

    expect(showSnackBarMock).toHaveBeenCalledWith(expect.objectContaining({
      msg: expect.stringContaining('\'a.xml\' were imported before it.'),
      error: true
    }))
  })
})
