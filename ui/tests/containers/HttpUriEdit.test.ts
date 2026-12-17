import HttpUriEdit from '@/containers/HttpUriEdit.vue'
import { getDefaultUri, useHttpCollectionStore } from '@/stores/httpCollectionStore'
import type { HttpUri } from '@/types/httpCollectionConfig'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, VueWrapper } from '@vue/test-utils'
import { setActivePinia } from 'pinia'
import PrimeVue from 'primevue/config'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const { showSnackBarMock, pushMock, route } = vi.hoisted(() => ({
  showSnackBarMock: vi.fn(),
  pushMock: vi.fn(),
  route: { name: 'HTTP Collection URI Edit', params: {} as Record<string, string> }
}))

vi.mock('@/composables/useSnackbar', () => ({
  default: () => ({ showSnackBar: showSnackBarMock })
}))

vi.mock('vue-router', () => ({
  useRoute: () => route,
  useRouter: () => ({ push: pushMock })
}))

const storedUri = (): HttpUri => {
  const uri = getDefaultUri()
  uri.name = 'document-counts'
  uri.url.path = '/test.html'
  uri.url.matches = 'Count: ([0-9]+)'
  uri.url.headers = [{ name: 'Accept', value: 'text/html' }]
  uri.attributes = [{ alias: 'documentCount', matchGroup: 1, type: 'counter' }]
  return uri
}

describe('HttpUriEdit.vue', () => {
  let store: ReturnType<typeof useHttpCollectionStore>
  let wrapper: VueWrapper<any>

  const ok = { success: true, message: '' }

  const mountComponent = async () => {
    wrapper = mount(HttpUriEdit, { global: { plugins: [PrimeVue] }})
    await flushPromises()
    return wrapper
  }

  const save = () => wrapper.find('[data-test="threshold-edit-save"]')

  /** The input of a field: data-test sits on the input of a text field, but on the wrapper of a password field. */
  const input = (dataTest: string): HTMLInputElement => {
    const field = wrapper.find(`[data-test="${dataTest}"]`)
    return (field.element.tagName === 'INPUT' ? field.element : field.find('input').element) as HTMLInputElement
  }

  beforeEach(() => {
    vi.clearAllMocks()
    route.name = 'HTTP Collection URI Edit'
    route.params = { name: 'doc-count', index: '0' }
    setActivePinia(createTestingPinia({ stubActions: true }))
    store = useHttpCollectionStore()
    store.fetchMetadata = vi.fn().mockResolvedValue(ok)
    store.fetchCollection = vi.fn().mockImplementation(async () => {
      store.currentCollection = { name: 'doc-count', rrd: { step: 300, rras: ['RRA:AVERAGE:0.5:1:10'] }, uris: [storedUri()] }
      return ok
    })
    store.uriAt = vi.fn().mockImplementation((index: number | null) => (index === null ? getDefaultUri() : index === 0 ? storedUri() : null))
    store.saveUri = vi.fn().mockResolvedValue(ok)
  })

  afterEach(() => {
    wrapper?.unmount()
  })

  it('shows the stored uri', async () => {
    await mountComponent()

    expect((wrapper.find('[data-test="http-uri-name"]').element as HTMLInputElement).value).toBe('document-counts')
    expect((wrapper.find('[data-test="http-uri-path"]').element as HTMLInputElement).value).toBe('/test.html')
    expect((wrapper.find('[data-test="http-uri-header-key-0"]').element as HTMLInputElement).value).toBe('Accept')
    expect((wrapper.find('[data-test="http-attrib-alias-0"]').element as HTMLInputElement).value).toBe('documentCount')
  })

  it('saves the changed uri at its index and goes back to the collection', async () => {
    await mountComponent()
    await wrapper.find('[data-test="http-uri-path"]').setValue('/other.html ')
    await wrapper.find('[data-test="http-uri-query"]').setValue('')
    await save().trigger('click')
    await flushPromises()

    expect(store.saveUri).toHaveBeenCalledWith(0, expect.objectContaining({
      name: 'document-counts',
      url: expect.objectContaining({ path: '/other.html', query: null })
    }))
    expect(pushMock).toHaveBeenCalledWith('/http-collection-config/collection/doc-count')
  })

  it('blocks the save while an attribute refers to a missing group', async () => {
    await mountComponent()
    await wrapper.find('[data-test="http-uri-matches"]').setValue('no groups here')

    expect(wrapper.text()).toContain('does not exist; the expression has 0 groups')
    expect(save().attributes('disabled')).toBeDefined()
  })

  it('adds a header row', async () => {
    await mountComponent()
    await wrapper.find('[data-test="http-uri-header-add"]').trigger('click')

    expect(wrapper.find('[data-test="http-uri-header-key-1"]').exists()).toBe(true)
    // An empty header blocks the save until it is filled in or removed.
    expect(save().attributes('disabled')).toBeDefined()
  })

  it('creates a uri from the defaults', async () => {
    route.name = 'HTTP Collection URI Create'
    route.params = { name: 'doc-count' }
    await mountComponent()

    expect(wrapper.find('[data-test="threshold-edit-title"]').text()).toBe('Create New URI')
    await wrapper.find('[data-test="http-uri-name"]').setValue('status')
    await save().trigger('click')
    await flushPromises()

    expect(store.saveUri).toHaveBeenCalledWith(null, expect.objectContaining({ name: 'status' }))
  })

  it('shows user and masked password apart and in a password field for a secret header', async () => {
    store.uriAt = vi.fn().mockImplementation(() => {
      const uri = storedUri()
      uri.url.userInfo = 'admin:******'
      uri.url.headers = [{ name: 'Authorization', value: '******' }, { name: 'Accept', value: 'text/html' }]
      return uri
    })
    await mountComponent()

    expect(input('http-uri-user').value).toBe('admin')
    expect(input('http-uri-password').type).toBe('password')
    expect(input('http-uri-password').value).toBe('******')
    expect(input('http-uri-header-value-0').type).toBe('password')
    expect(input('http-uri-header-value-1').type).toBe('text')
  })

  it('sends the unchanged mask back and joins a changed user with it', async () => {
    store.uriAt = vi.fn().mockImplementation(() => {
      const uri = storedUri()
      uri.url.userInfo = 'admin:******'
      return uri
    })
    await mountComponent()
    await wrapper.find('[data-test="http-uri-user"]').setValue('root')
    await save().trigger('click')
    await flushPromises()

    expect(store.saveUri).toHaveBeenCalledWith(0, expect.objectContaining({
      url: expect.objectContaining({ userInfo: 'root:******' })
    }))
  })

  it('says so when there is no uri at the index', async () => {
    route.params = { name: 'doc-count', index: '7' }
    await mountComponent()

    expect(wrapper.find('[data-test="threshold-edit-not-found"]').text()).toContain('has no URI at position 7')
  })
})
