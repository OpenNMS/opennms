///
/// Licensed to The OpenNMS Group, Inc (TOG) under one or more
/// contributor license agreements.  See the LICENSE.md file
/// distributed with this work for additional information
/// regarding copyright ownership.
///
/// TOG licenses this file to You under the GNU Affero General
/// Public License Version 3 (the "License") or (at your option)
/// any later version.  You may not use this file except in
/// compliance with the License.  You may obtain a copy of the
/// License at:
///
///      https://www.gnu.org/licenses/agpl-3.0.txt
///
/// Unless required by applicable law or agreed to in writing,
/// software distributed under the License is distributed on an
/// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
/// either express or implied.  See the License for the specific
/// language governing permissions and limitations under the
/// License.
///

import { flushPromises, mount } from '@vue/test-utils'
import { createTestingPinia } from '@pinia/testing'
import PrimeVue from 'primevue/config'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { pageItemName } from '@/composables/usePageTitle'
import PageHeader from '@/components/Layout/PageHeader.vue'
import GraphCollections from '@/containers/GraphCollections.vue'
import GraphCollectionView from '@/containers/GraphCollectionView.vue'
import { useGraphStore } from '@/stores/graphStore'

// hoisted: the service index pulls in modules that call useSnackbar at import time, before this
// file's own constants would otherwise exist
const {
  getGraphCollections, deleteGraphCollection, reloadGraphCollections, createGraphCollection, getResolvedGraphCollection,
  getResolvedSyntheticGraphCollection, getGraphCollectionTimespans, showSnackBar, startSpinner, push, replace, role, query
} = vi.hoisted(() => ({
  getGraphCollections: vi.fn(),
  deleteGraphCollection: vi.fn(),
  reloadGraphCollections: vi.fn(),
  createGraphCollection: vi.fn(),
  getResolvedGraphCollection: vi.fn(),
  getResolvedSyntheticGraphCollection: vi.fn(),
  getGraphCollectionTimespans: vi.fn(),
  showSnackBar: vi.fn(),
  startSpinner: vi.fn(),
  push: vi.fn(),
  replace: vi.fn(),
  role: { readOnly: false },
  query: {} as Record<string, string>
}))

// partial: the service index re-exports every function of the module
vi.mock(import('@/services/graphCollectionsService'), async importOriginal => ({
  ...await importOriginal(),
  getGraphCollections: () => getGraphCollections(),
  deleteGraphCollection: (...a: unknown[]) => deleteGraphCollection(...a),
  reloadGraphCollections: () => reloadGraphCollections(),
  createGraphCollection: (...a: unknown[]) => createGraphCollection(...a),
  getResolvedGraphCollection: (...a: unknown[]) => getResolvedGraphCollection(...a),
  getResolvedSyntheticGraphCollection: (...a: unknown[]) => getResolvedSyntheticGraphCollection(...a),
  getGraphCollectionTimespans: () => getGraphCollectionTimespans()
}))

vi.mock('@/composables/useSnackbar', () => ({ default: () => ({ showSnackBar }) }))
vi.mock('@/composables/useSpinner', () => ({ default: () => ({ startSpinner, stopSpinner: vi.fn() }) }))

vi.mock('@/composables/useRole', () => ({
  default: () => ({
    readOnlyRole: { get value() {
      return role.readOnly
    } },
    rolesAreLoaded: { value: true }
  })
}))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push, replace }),
  useRoute: () => ({ query })
}))

const collection = (id: number, title: string, graphs = 1) => ({
  id, title, showTimespanButton: id % 2 === 1, showGraphtypeButton: false, graphsPerLine: 0,
  graphs: Array.from({ length: graphs }, (_, i) => ({ title: `g${i}`, resourceId: 'node[1].nodeSnmp[]', graphtype: 'x', timespan: '7_day' }))
})

const mountList = async () => {
  const wrapper = mount(GraphCollections, {
    global: {
      plugins: [createTestingPinia({ stubActions: false }), PrimeVue],
      stubs: {
        'router-link': { props: ['to'], template: '<a :href="to"><slot /></a>' },
        NodeCollectionPicker: true,
        // the real dialog teleports to <body>, out of the wrapper's reach
        OnmsConfirmationDialog: {
          props: ['visible'],
          emits: ['ok', 'cancel'],
          template: '<div v-if="visible" data-test="confirm"><slot name="content" /><button data-test="confirm-ok" @click="$emit(\'ok\')">OK</button></div>'
        }
      }
    }
  })
  await flushPromises()
  return wrapper
}

describe('GraphCollections.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    role.readOnly = false
    getGraphCollections.mockResolvedValue({
      success: true, message: '', payload: [collection(1, 'Core', 2), collection(2, 'Edge', 0)]
    })
  })

  it('lists every collection with its graph count and a link to its view', async () => {
    const wrapper = await mountList()
    const titles = wrapper.findAll('[data-test="collection-title"]')
    expect(titles.map(t => t.text())).toEqual(['Core', 'Edge'])
    expect(titles[0].attributes('href')).toBe('/graph-collections/1')
    expect(wrapper.findAll('[data-test="collection-graphs"]').map(t => t.text())).toEqual(['2', '0'])
    expect(wrapper.findAll('[data-test="collection-overrides"]').map(t => t.text())).toEqual(['Timespan', 'None'])
  })

  it('hides the write actions from a read-only user', async () => {
    role.readOnly = true
    const wrapper = await mountList()
    expect(wrapper.findAll('[data-test="view-collection"]')).toHaveLength(2)
    expect(wrapper.findAll('[data-test="delete-collection"]')).toHaveLength(0)
    expect(wrapper.findAll('[data-test="duplicate-collection"]')).toHaveLength(0)
    expect(wrapper.findAll('[data-test="edit-collection"]')).toHaveLength(0)
    expect(wrapper.find('[data-test="create-collection"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="reload-collections"]').exists()).toBe(false)
  })

  it('re-reads the configuration file on request and shows what it holds now', async () => {
    reloadGraphCollections.mockResolvedValue({ success: true, message: '' })
    const wrapper = await mountList()
    getGraphCollections.mockResolvedValue({ success: true, message: '', payload: [collection(7, 'Hand-edited')] })
    await wrapper.find('[data-test="reload-collections"]').trigger('click')
    await flushPromises()
    expect(reloadGraphCollections).toHaveBeenCalledTimes(1)
    expect(getGraphCollections).toHaveBeenCalledTimes(2)
    expect(showSnackBar).toHaveBeenCalledWith({ msg: 'Reloaded the graph collections from the configuration file.' })
    expect(wrapper.findAll('[data-test="collection-title"]').map(t => t.text())).toEqual(['Hand-edited'])
  })

  it('reports a failed reload and keeps the list it has', async () => {
    reloadGraphCollections.mockResolvedValue({ success: false, message: 'Failed to reload the graph collections from disk.' })
    const wrapper = await mountList()
    await wrapper.find('[data-test="reload-collections"]').trigger('click')
    await flushPromises()
    expect(showSnackBar).toHaveBeenCalledWith({ msg: 'Failed to reload the graph collections from disk.', error: true })
    expect(getGraphCollections).toHaveBeenCalledTimes(1)
    expect(wrapper.findAll('[data-test="collection-title"]').map(t => t.text())).toEqual(['Core', 'Edge'])
  })

  it('deletes after confirmation and reloads the list', async () => {
    deleteGraphCollection.mockResolvedValue({ success: true, message: '' })
    const wrapper = await mountList()
    await wrapper.findAll('[data-test="delete-collection"]')[0].trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="confirm"]').text()).toContain('delete the graph collection Core and its 2 graphs')
    await wrapper.find('[data-test="confirm-ok"]').trigger('click')
    await flushPromises()
    expect(deleteGraphCollection).toHaveBeenCalledWith(1)
    expect(getGraphCollections).toHaveBeenCalledTimes(2)
    expect(showSnackBar).toHaveBeenCalledWith({ msg: 'Deleted graph collection "Core".' })
  })

  it('deletes the collection with id 0, which is a real id', async () => {
    getGraphCollections.mockResolvedValue({ success: true, message: '', payload: [collection(0, 'First')] })
    deleteGraphCollection.mockResolvedValue({ success: true, message: '' })
    const wrapper = await mountList()
    await wrapper.find('[data-test="delete-collection"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="confirm-ok"]').trigger('click')
    await flushPromises()
    expect(deleteGraphCollection).toHaveBeenCalledWith(0)
    expect(showSnackBar).toHaveBeenCalledWith({ msg: 'Deleted graph collection "First".' })
  })

  it('opens the editor for create, edit and duplicate', async () => {
    const wrapper = await mountList()
    await wrapper.find('[data-test="create-collection"]').trigger('click')
    expect(push).toHaveBeenLastCalledWith('/graph-collections/new')
    await wrapper.findAll('[data-test="edit-collection"]')[1].trigger('click')
    expect(push).toHaveBeenLastCalledWith('/graph-collections/2/edit')
    await wrapper.findAll('[data-test="duplicate-collection"]')[0].trigger('click')
    expect(push).toHaveBeenLastCalledWith({ path: '/graph-collections/new', query: { from: '1' }})
  })

  it('shows the failure and keeps the empty state away when the list cannot be read', async () => {
    getGraphCollections.mockResolvedValue({ success: false, message: 'Failed to load the graph collections.' })
    const wrapper = await mountList()
    expect(wrapper.find('[data-test="load-error"]').text()).toBe('Failed to load the graph collections.')
    expect(wrapper.find('[data-test="empty-list"]').exists()).toBe(false)
  })

  it('reports a refused delete without touching the list', async () => {
    deleteGraphCollection.mockResolvedValue({ success: false, message: 'You do not have permission to change graph collections.' })
    const wrapper = await mountList()
    await wrapper.findAll('[data-test="delete-collection"]')[1].trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="confirm-ok"]').trigger('click')
    await flushPromises()
    expect(showSnackBar).toHaveBeenCalledWith({ msg: 'You do not have permission to change graph collections.', error: true })
    expect(getGraphCollections).toHaveBeenCalledTimes(1)
  })
})

const deferred = <T>() => {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((r) => {
    resolve = r
  })
  return { promise, resolve }
}

const resolved = (over: Record<string, unknown> = {}) => ({
  id: 1, type: 'custom', title: 'Core', showTimespanButton: true, showGraphtypeButton: true, graphsPerLine: 2,
  timespan: null, graphtype: null, graphTypes: ['mib2.bits', 'mib2.errors'],
  graphs: [{
    index: 0, kind: 'prefab', title: 'Uplink', timespan: '7_day', graphtype: 'mib2.bits',
    resourceId: 'node[1].nodeSnmp[]', resource: { id: 'node[1].nodeSnmp[]', label: 'rtr', typeName: 'node', typeLabel: 'Node', link: null },
    valid: true, start: 0, end: 3600000
  }],
  ...over
})

const mountView = async (props: Record<string, string>) => {
  const wrapper = mount(GraphCollectionView, {
    props,
    global: {
      plugins: [createTestingPinia({ stubActions: false }), PrimeVue],
      stubs: {
        'router-link': { props: ['to'], template: '<a :href="typeof to === \'string\' ? to : to.path"><slot /></a>' },
        GraphCollectionGrid: { props: ['collection'], template: '<div data-test="grid" :data-count="collection.graphs.length" />' }
      }
    }
  })
  await flushPromises()
  return wrapper
}

describe('GraphCollectionView.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    for (const key of Object.keys(query)) {
      delete query[key]
    }
    getGraphCollectionTimespans.mockResolvedValue({ success: true, message: '', payload: [{ id: '1_day', label: '1 day' }, { id: '7_day', label: '7 day' }] })
  })

  it('puts the collection actions in the page header once it loads, and shows no empty row before', async () => {
    getResolvedGraphCollection.mockReturnValue(new Promise(() => {}))
    const loading = await mountView({ id: '1' })
    expect(loading.findComponent(PageHeader).find('.page-header-controls').exists()).toBe(false)
    expect(loading.find('.header').exists()).toBe(false)

    getResolvedGraphCollection.mockResolvedValue({ success: true, message: '', payload: { collection: resolved(), etag: '"e"' }})
    const loaded = await mountView({ id: '1' })
    const controls = loaded.findComponent(PageHeader).get('.page-header-controls')
    expect(controls.find('[data-test="gc-pdf-download"]').exists()).toBe(true)
    expect(controls.find('[data-test="gc-customize"]').exists()).toBe(true)
  })

  it('resolves a stored collection with the overrides from the route query', async () => {
    query.timespan = '1_day'
    getResolvedGraphCollection.mockResolvedValue({ success: true, message: '', payload: { collection: resolved({ timespan: '1_day' }), etag: '"e"' }})
    const wrapper = await mountView({ id: '1' })
    expect(getResolvedGraphCollection).toHaveBeenCalledWith(1, { timespan: '1_day', graphtype: null })
    expect(wrapper.get('[data-test=page-title]').text()).toBe('Core')
    expect(wrapper.find('[data-test="grid"]').attributes('data-count')).toBe('1')
    // the trail leads back to the list; there is no separate button for it
    expect(wrapper.findComponent(PageHeader).props('crumbs')).toEqual([
      { label: 'Graph Collections', to: { name: 'GraphCollections' }},
      { label: 'Core' }
    ])
    expect(wrapper.findComponent(PageHeader).props('back')).toBeUndefined()
    // data-test sits on the button inside the link
    expect(wrapper.find('[data-test="gc-customize"]').element.closest('a')?.getAttribute('href')).toBe('/graph-collections/1/edit')
    expect(wrapper.find('[data-test="gc-save-as"]').exists()).toBe(false)
    // the timespan list is only fetched for a collection that offers the override
    expect(getGraphCollectionTimespans).toHaveBeenCalledTimes(1)
  })

  it('asks for the graph definitions afresh, as the graphs view does on each load', async () => {
    getResolvedGraphCollection.mockResolvedValue({ success: true, message: '', payload: { collection: resolved(), etag: null }})
    await mountView({ id: '1' })
    expect(useGraphStore().forgetDefinitions).toHaveBeenCalledTimes(1)
  })

  it('asks for the graph definitions afresh on each five-minute refresh', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] })
    try {
      getResolvedGraphCollection.mockResolvedValue({ success: true, message: '', payload: { collection: resolved(), etag: null }})
      const wrapper = await mountView({ id: '1' })
      const { forgetDefinitions } = useGraphStore()
      expect(forgetDefinitions).toHaveBeenCalledTimes(1)
      await vi.advanceTimersByTimeAsync(5 * 60 * 1000)
      await flushPromises()
      expect(forgetDefinitions).toHaveBeenCalledTimes(2)
      wrapper.unmount()
    } finally {
      vi.useRealTimers()
    }
  })

  it('puts a chosen override into the route query instead of local state', async () => {
    getResolvedGraphCollection.mockResolvedValue({ success: true, message: '', payload: { collection: resolved(), etag: null }})
    const wrapper = await mountView({ id: '1' })
    const select = wrapper.findComponent({ name: 'OnmsSelect' })
    select.vm.$emit('update:modelValue', '7_day')
    expect(replace).toHaveBeenCalledWith({ query: { timespan: '7_day' }})
    select.vm.$emit('update:modelValue', 'none')
    expect(replace).toHaveBeenLastCalledWith({ query: {}})
  })

  it('re-resolves the collection every five minutes while shown, as the legacy refresh header did', async () => {
    // only the interval is faked: flushPromises needs the real scheduler
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] })
    try {
      getResolvedGraphCollection.mockResolvedValue({ success: true, message: '', payload: { collection: resolved(), etag: null }})
      const wrapper = await mountView({ id: '1' })
      expect(getResolvedGraphCollection).toHaveBeenCalledTimes(1)
      await vi.advanceTimersByTimeAsync(5 * 60 * 1000)
      await flushPromises()
      expect(getResolvedGraphCollection).toHaveBeenCalledTimes(2)
      expect(getResolvedGraphCollection).toHaveBeenLastCalledWith(1, { timespan: null, graphtype: null })
      // a refresh is quiet: the spinner is for what the user asked for
      expect(startSpinner).toHaveBeenCalledTimes(1)
      wrapper.unmount()
      await vi.advanceTimersByTimeAsync(5 * 60 * 1000)
      await flushPromises()
      expect(getResolvedGraphCollection).toHaveBeenCalledTimes(2)
    } finally {
      vi.useRealTimers()
    }
  })

  it('keeps the last good collection when a refresh fails, and recovers on a later tick', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] })
    try {
      getResolvedGraphCollection.mockResolvedValueOnce({ success: true, message: '', payload: { collection: resolved(), etag: null }})
      const wrapper = await mountView({ id: '1' })
      expect(wrapper.find('[data-test="grid"]').exists()).toBe(true)

      // a wall display must not go blank over one failed refresh
      getResolvedGraphCollection.mockResolvedValueOnce({ success: false, message: 'Network Error' })
      await vi.advanceTimersByTimeAsync(5 * 60 * 1000)
      await flushPromises()
      expect(wrapper.find('[data-test="grid"]').exists()).toBe(true)
      expect(wrapper.find('[data-test="load-error"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="gc-stale"]').text()).toContain('The last refresh failed')

      // and the timer keeps going, so the next good answer clears the note
      getResolvedGraphCollection.mockResolvedValueOnce({ success: true, message: '', payload: { collection: resolved(), etag: null }})
      await vi.advanceTimersByTimeAsync(5 * 60 * 1000)
      await flushPromises()
      expect(getResolvedGraphCollection).toHaveBeenCalledTimes(3)
      expect(wrapper.find('[data-test="gc-stale"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="grid"]').exists()).toBe(true)
    } finally {
      vi.useRealTimers()
    }
  })

  it('recovers a page left showing a load error once the server answers again', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] })
    try {
      getResolvedGraphCollection.mockResolvedValueOnce({ success: false, message: 'Network Error' })
      const wrapper = await mountView({ id: '1' })
      expect(wrapper.find('[data-test="load-error"]').text()).toContain('Network Error')

      getResolvedGraphCollection.mockResolvedValueOnce({ success: true, message: '', payload: { collection: resolved(), etag: null }})
      await vi.advanceTimersByTimeAsync(5 * 60 * 1000)
      await flushPromises()
      expect(wrapper.find('[data-test="load-error"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="gc-stale"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="grid"]').exists()).toBe(true)
    } finally {
      vi.useRealTimers()
    }
  })

  it('builds a node collection on the fly, offering to save it rather than customize it', async () => {
    getResolvedSyntheticGraphCollection.mockResolvedValue({
      success: true, message: '', payload: resolved({ id: null, type: 'node', title: 'Node 7', showTimespanButton: false, showGraphtypeButton: false })
    })
    const wrapper = await mountView({ kind: 'node', source: '7' })
    expect(getResolvedSyntheticGraphCollection).toHaveBeenCalledWith('node', '7', { timespan: null, graphtype: null })
    expect(wrapper.get('[data-test=page-title]').text()).toBe('Node 7')
    expect(wrapper.findComponent(PageHeader).props('crumbs')).toEqual([
      { label: 'Graph Collections', to: { name: 'GraphCollections' }},
      { label: 'Node 7' }
    ])
    expect(wrapper.find('[data-test="gc-customize"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="gc-save-as"]').exists()).toBe(true)
    expect(getGraphCollectionTimespans).not.toHaveBeenCalled()
  })

  it('shows the collection asked for last when an earlier load answers late', async () => {
    const first = deferred<unknown>()
    const second = deferred<unknown>()
    getResolvedGraphCollection.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)
    const wrapper = await mountView({ id: '1' })
    await wrapper.setProps({ id: '2' })
    second.resolve({ success: true, message: '', payload: { collection: resolved({ id: 2, title: 'Edge' }), etag: null }})
    await flushPromises()
    first.resolve({ success: true, message: '', payload: { collection: resolved({ id: 1, title: 'Core' }), etag: null }})
    await flushPromises()
    expect(wrapper.get('[data-test=page-title]').text()).toBe('Edge')
  })

  it('drops the previous collection when a navigation to another one fails', async () => {
    getResolvedGraphCollection.mockResolvedValueOnce({ success: true, message: '', payload: { collection: resolved(), etag: null }})
    const wrapper = await mountView({ id: '1' })
    expect(wrapper.find('[data-test="grid"]').exists()).toBe(true)

    getResolvedGraphCollection.mockResolvedValueOnce({ success: false, message: 'Graph collection 99 was not found.' })
    await wrapper.setProps({ id: '99' })
    await flushPromises()
    expect(wrapper.find('[data-test="load-error"]').text()).toContain('Graph collection 99 was not found.')
    expect(wrapper.find('[data-test="grid"]').exists()).toBe(false)
    expect(wrapper.get('[data-test=page-title]').text()).toBe('Graph Collection')
  })

  it('says when the collection has no graphs, and shows a load failure with a retry', async () => {
    getResolvedGraphCollection.mockResolvedValueOnce({ success: true, message: '', payload: { collection: resolved({ graphs: [] }), etag: null }})
    const wrapper = await mountView({ id: '1' })
    expect(wrapper.find('[data-test="gc-no-graphs"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="grid"]').exists()).toBe(false)

    getResolvedGraphCollection.mockResolvedValueOnce({ success: false, message: 'Graph collection 9 does not exist.' })
    const failed = await mountView({ id: '9' })
    expect(failed.find('[data-test="load-error"]').text()).toContain('Graph collection 9 does not exist.')
    expect(failed.get('[data-test=page-title]').text()).toBe('Graph Collection')
    getResolvedGraphCollection.mockResolvedValueOnce({ success: true, message: '', payload: { collection: resolved(), etag: null }})
    await failed.find('[data-test="gc-retry"]').trigger('click')
    await flushPromises()
    expect(failed.find('[data-test="load-error"]').exists()).toBe(false)
  })

  describe('page title', () => {
    it('puts the collection title in the page title', async () => {
      getResolvedGraphCollection.mockResolvedValue({ success: true, message: '', payload: { collection: resolved(), etag: null }})
      const wrapper = await mountView({ id: '1' })

      expect(pageItemName.value).toBe('Core')

      wrapper.unmount()
      expect(pageItemName.value).toBeNull()
    })

    it('drops the old collection title while another collection loads', async () => {
      getResolvedGraphCollection.mockResolvedValue({ success: true, message: '', payload: { collection: resolved(), etag: null }})
      const wrapper = await mountView({ id: '1' })
      getResolvedGraphCollection.mockReturnValue(new Promise(() => {}))
      await wrapper.setProps({ id: '2' })
      await flushPromises()

      expect(pageItemName.value).toBeNull()

      wrapper.unmount()
    })
  })
})
