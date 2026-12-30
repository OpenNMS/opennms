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

import ManageWsman from '@/containers/ManageWsman.vue'
import { useWsmanAdminStore } from '@/stores/wsmanAdminStore'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub, VueWrapper } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const { showSnackBar, startSpinner, stopSpinner } = vi.hoisted(() => ({ showSnackBar: vi.fn(), startSpinner: vi.fn(), stopSpinner: vi.fn() }))
vi.mock('@/composables/useSnackbar', () => ({ default: () => ({ showSnackBar }) }))
vi.mock('@/composables/useSpinner', () => ({ default: () => ({ startSpinner, stopSpinner }) }))

const SETTINGS = {
  retry: 1, timeout: 30000, username: 'root', hasPassword: true, port: null, maxElements: null,
  ssl: true, strictSsl: false, path: '/wsman', productVendor: null, productVersion: null, gssAuth: null, kerberosEncryption: null
}

const CONFIG = { version: 'v1', defaults: SETTINGS, definitions: [] }

const mounted: VueWrapper<any>[] = []

// loads: what the stubbed getConfig / getDataCollection answer (both load by default)
const mountPage = async (state: Record<string, unknown>, loads = { config: true, dataCollection: true }) => {
  const pinia = createTestingPinia({ createSpy: vi.fn, stubActions: true, initialState: { wsmanAdminStore: state }})
  const store = useWsmanAdminStore(pinia)
  vi.mocked(store.getConfig).mockResolvedValue(loads.config)
  vi.mocked(store.getDataCollection).mockResolvedValue(loads.dataCollection)
  const wrapper = mount(ManageWsman, {
    global: {
      plugins: [PrimeVue, pinia],
      stubs: { WsmanReadinessBanner: true, WsmanDefaultsCard: true, WsmanDefinitionsTable: true, WsmanDataCollectionPanel: true, WsmanDefaultsDialog: true, WsmanDefinitionDialog: true, WsmanCollectionDialog: true, WsmanSystemDefinitionDialog: true, WsmanGroupDialog: true, OnmsConfirmationDialog: true, RouterLink: RouterLinkStub }
    }
  })
  await flushPromises()
  mounted.push(wrapper)
  return wrapper
}

describe('ManageWsman.vue (container)', () => {
  // PrimeVue's TabList positions its ink bar from a timer it never clears; run it
  // out under fake timers before unmounting so nothing fires after teardown
  beforeEach(() => {
    vi.clearAllMocks()
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
  })
  afterEach(() => {
    vi.runOnlyPendingTimers()
    mounted.splice(0).forEach(w => w.unmount())
    vi.useRealTimers()
  })

  it('loads the configuration on mount and renders the page title', async () => {
    const wrapper = await mountPage({ config: CONFIG, loadError: false })
    const store = useWsmanAdminStore()
    expect(store.getConfig).toHaveBeenCalled()
    expect(store.getDataCollection).toHaveBeenCalled()
    expect(wrapper.find('[data-test="page-title"]').text()).toBe('Manage WS-Man')
    // the help that used to sit inline above the tabs is the page help now
    expect(wrapper.find('[data-test="page-help-button"]').attributes('aria-label')).toBe('About WS-Man')
    expect(wrapper.find('[data-test="wsman-help-panel"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="tab-definitions"]').text()).toContain('Server Definitions (0)')
    expect(wrapper.find('[data-test="load-error"]').exists()).toBe(false)
  })

  it('keeps the tabs on screen when a table action fails, and clears the error on the next success', async () => {
    const wrapper = await mountPage({ config: { ...CONFIG, definitions: [{ ...SETTINGS, ranges: [], specifics: ['10.0.0.1'], ipMatches: [] }, { ...SETTINGS, ranges: [], specifics: ['10.0.0.2'], ipMatches: [] }] }, loadError: false })
    const store = useWsmanAdminStore()
    vi.mocked(store.saveConfig).mockResolvedValueOnce('The WS-Man configuration changed since it was loaded; reload the page and apply the change again.')
    ;(wrapper.vm as any).moveDefinition(0, 1)
    await flushPromises()
    expect(wrapper.find('[data-test="action-error"]').text()).toContain('changed since')
    expect(wrapper.find('[data-test="tab-definitions"]').exists()).toBe(true)
    // the store sends the loaded version along with the reordered definitions
    const input = vi.mocked(store.saveConfig).mock.calls[0][0]
    expect(input.version).toBe('v1')
    expect(input.definitions.map((d: any) => d.sourceIndex)).toEqual([1, 0])

    vi.mocked(store.saveConfig).mockResolvedValueOnce(null)
    ;(wrapper.vm as any).moveDefinition(1, -1)
    await flushPromises()
    expect(wrapper.find('[data-test="action-error"]').exists()).toBe(false)
  })

  it('deletes a data collection object by rewriting only its own file', async () => {
    const dc = {
      rrdRepository: '/rrd', sources: ['wsman-datacollection-config.xml', 'custom.xml'], versions: { 'wsman-datacollection-config.xml': 'r', 'custom.xml': 'c' },
      collections: [], groups: [{ name: 'g1', source: 'custom.xml', resourceType: 'node', resourceUri: 'u', dialect: null, filter: null, attributes: [] }], systemDefinitions: []
    }
    const wrapper = await mountPage({ config: CONFIG, loadError: false, dataCollection: dc, dataCollectionError: false })
    const store = useWsmanAdminStore()
    vi.mocked(store.saveDataCollectionFile).mockResolvedValueOnce(null)
    ;(wrapper.vm as any).askDeleteDataCollection('group', dc.groups[0])
    await (wrapper.vm as any).confirmDeleteDataCollection()
    await flushPromises()
    expect(store.saveDataCollectionFile).toHaveBeenCalledWith('custom.xml', expect.objectContaining({ version: 'c', groups: [] }))
    expect(wrapper.find('[data-test="action-error"]').exists()).toBe(false)
  })

  it('summarizes a sync and shows the reason when it fails', async () => {
    const wrapper = await mountPage({ config: { ...CONFIG, definitions: [{ ...SETTINGS, ranges: [], specifics: ['10.0.0.1'], ipMatches: ['10.1.*.*'], requisition: 'windows' }] }, loadError: false })
    const store = useWsmanAdminStore()
    vi.mocked(store.syncDefinition).mockResolvedValueOnce({ requisition: 'windows', addedNodes: ['10.0.0.1'], existingNodes: 0, addedRanges: [], existingRanges: 0, skippedPatterns: ['10.1.*.*'], importRequested: true, discoveryReloadRequested: false })
    await (wrapper.vm as any).syncDefinition(0)
    await flushPromises()
    const message = wrapper.find('[data-test="action-message"]').text()
    expect(message).toContain('1 server(s) added to requisition windows')
    expect(message).toContain('1 IPLIKE pattern(s) skipped')
    expect(message).toContain('import requested')

    vi.mocked(store.syncDefinition).mockResolvedValueOnce('Server definition 1 is not linked to a requisition.')
    await (wrapper.vm as any).syncDefinition(0)
    await flushPromises()
    expect(wrapper.find('[data-test="action-error"]').text()).toContain('not linked')
  })

  it('resets the data collection after confirmation and surfaces a failure', async () => {
    const wrapper = await mountPage({ config: CONFIG, loadError: false, dataCollection: { rrdRepository: null, sources: [], versions: {}, collections: [], groups: [], systemDefinitions: [] }, dataCollectionError: false })
    const store = useWsmanAdminStore()
    vi.mocked(store.resetDataCollection).mockResolvedValueOnce('Unable to reset the data collection files: boom')
    ;(wrapper.vm as any).showResetConfirm = true
    await (wrapper.vm as any).confirmReset()
    await flushPromises()
    expect(store.resetDataCollection).toHaveBeenCalledTimes(1)
    expect(wrapper.find('[data-test="action-error"]').text()).toContain('boom')
    expect((wrapper.vm as any).showResetConfirm).toBe(false)
  })

  it('shows an error instead of an empty configuration when the read fails', async () => {
    const wrapper = await mountPage({ config: null, loadError: true })
    expect(wrapper.find('[data-test="load-error"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="tab-defaults"]').exists()).toBe(false)
  })

  it('toasts each failed load on every visit, also when the last visit failed too', async () => {
    const failed = { config: null, loadError: true, dataCollectionError: true }

    await mountPage(failed, { config: false, dataCollection: false })
    expect(showSnackBar).toHaveBeenCalledTimes(2)
    expect(showSnackBar).toHaveBeenCalledWith({ msg: 'Failed to load the WS-Man configuration.', error: true })
    expect(showSnackBar).toHaveBeenCalledWith({ msg: 'Failed to load the WS-Man data collection configuration.', error: true })

    // the store kept its error flags from the last visit, so they don't change
    mounted.splice(0).forEach(w => w.unmount())
    showSnackBar.mockClear()
    await mountPage(failed, { config: false, dataCollection: false })
    expect(showSnackBar).toHaveBeenCalledTimes(2)
  })

  it('stays quiet when both load', async () => {
    await mountPage({ config: CONFIG, loadError: false, dataCollectionError: false })
    expect(showSnackBar).not.toHaveBeenCalled()
  })

  it('does not toast a failed re-read after a save; the inline error shows instead', async () => {
    const wrapper = await mountPage({ config: CONFIG, loadError: false, dataCollectionError: false })
    const store = useWsmanAdminStore()

    store.loadError = true
    await flushPromises()

    expect(showSnackBar).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="load-error"]').exists()).toBe(true)
  })

  it('wraps the initial load and its own store actions in the spinner', async () => {
    const wrapper = await mountPage({ config: CONFIG, loadError: false })
    expect(startSpinner).toHaveBeenCalledTimes(1)
    expect(stopSpinner).toHaveBeenCalledTimes(1)

    const store = useWsmanAdminStore()
    vi.mocked(store.resetDataCollection).mockResolvedValueOnce(null)
    await (wrapper.vm as any).confirmReset()
    expect(startSpinner).toHaveBeenCalledTimes(2)
    expect(stopSpinner).toHaveBeenCalledTimes(2)
  })
})
