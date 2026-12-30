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

import GenerateEventsDialog from '@/components/MibCompiler/Dialog/GenerateEventsDialog.vue'
import { DOMWrapper, flushPromises, mount, VueWrapper } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const mockGenerateEvents = vi.fn()
const mockFindEventConflicts = vi.fn()
vi.mock('@/services/mibCompilerService', () => ({
  generateEvents: (...args: unknown[]) => mockGenerateEvents(...args),
  findEventConflicts: (...args: unknown[]) => mockFindEventConflicts(...args)
}))

// happy-dom's DOMParser never reports parse errors, so the well-formedness
// check is mocked: XML containing 'malformed' is treated as broken.
vi.mock('@/components/MibCompiler/mibFilesValidator', async importOriginal => ({
  ...(await importOriginal<object>()),
  isWellFormedXml: (xml: string) => !xml.includes('malformed')
}))

const mockUploadEventConfigFiles = vi.fn()
const mockGetOrderedEventConfigSources = vi.fn()
vi.mock('@/services/eventConfigService', () => ({
  uploadEventConfigFiles: (...args: unknown[]) => mockUploadEventConfigFiles(...args),
  getOrderedEventConfigSources: (...args: unknown[]) => mockGetOrderedEventConfigSources(...args)
}))

const mockShowSnackBar = vi.fn()
vi.mock('@/composables/useSnackbar', () => ({
  default: () => ({ showSnackBar: mockShowSnackBar })
}))

const mockRouterPush = vi.fn()
vi.mock('vue-router', () => ({
  useRouter: () => ({ push: mockRouterPush })
}))

// OnmsDialog teleports to body; a passthrough stub keeps the content queryable.
const OnmsDialogStub = {
  name: 'OnmsDialog',
  template: '<div v-if="visible"><slot /><slot name="footer" /></div>',
  props: ['visible', 'header', 'width']
}

const enabled = (...names: string[]) => names.map(name => ({ name, enabled: true }))

// the [UEI, sources] cell texts of the conflict table rows in a container
const rowsOf = (container: DOMWrapper<Element>) =>
  container.findAll('[data-test="conflict-row"]')
    .map(row => row.findAll('td').map(cell => cell.text().replace(/\s+/g, ' ').trim()))

const eventsXml = '<events><event><uei>uei.opennms.org/traps/IF-MIB/linkDown</uei></event></events>'
const preview = {
  success: true,
  mibName: 'IF-MIB',
  ueiBase: 'uei.opennms.org/traps/IF-MIB',
  eventCount: 2,
  suggestedFileName: 'IF-MIB.events.xml',
  eventsXml
}

describe('GenerateEventsDialog', () => {
  let wrapper: VueWrapper

  const createWrapper = async () => {
    const mounted = mount(GenerateEventsDialog, {
      props: {
        visible: false,
        fileName: 'IF-MIB.mib'
      },
      global: {
        plugins: [PrimeVue],
        stubs: { OnmsDialog: OnmsDialogStub }
      }
    })
    // the dialog resets its state on the false -> true transition
    await mounted.setProps({ visible: true })
    await flushPromises()
    return mounted
  }

  beforeEach(() => {
    vi.clearAllMocks()
    // no existing source by default: saving needs no confirmation
    mockGetOrderedEventConfigSources.mockResolvedValue([])
    // by default the save-time check agrees with the preview
    mockFindEventConflicts.mockImplementation(async () => (await mockGenerateEvents.mock.results.at(-1)?.value)?.conflicts ?? {})
  })

  afterEach(() => {
    wrapper?.unmount()
  })

  it('prefills the UEI base from the file name', async () => {
    wrapper = await createWrapper()
    const input = wrapper.find('[data-test="uei-base-input"]').element as HTMLInputElement
    expect(input.value).toBe('uei.opennms.org/traps/IF-MIB')
  })

  it('generates a preview and shows the events XML', async () => {
    mockGenerateEvents.mockResolvedValue(preview)
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()

    expect(mockGenerateEvents).toHaveBeenCalledWith('IF-MIB.mib', 'uei.opennms.org/traps/IF-MIB')
    expect(wrapper.find('[data-test="event-count"]').text()).toContain('2')
    const textarea = wrapper.find('[data-test="events-xml"]').element as HTMLTextAreaElement
    expect(textarea.value).toBe(eventsXml)
  })

  it('shows no conflict warning when no other source defines the UEIs or traps', async () => {
    mockGenerateEvents.mockResolvedValue({ ...preview, conflicts: {}})
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()

    expect(wrapper.find('[data-test="conflicts"]').exists()).toBe(false)
  })

  it('warns about UEIs that other event sources already define', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: { 'uei.opennms.org/traps/IF-MIB/linkDown': enabled('acme.events', 'vendor.events') }
    })
    mockUploadEventConfigFiles.mockResolvedValue({ success: [{ file: 'IF-MIB.events' }], errors: [] })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()

    const warning = wrapper.find('[data-test="conflicts"]')
    expect(warning.exists()).toBe(true)
    expect(warning.text()).toContain('1 UEI conflicts with definitions in other event sources')
    expect(rowsOf(warning)).toEqual([['uei.opennms.org/traps/IF-MIB/linkDown', 'acme.events vendor.events']])
    expect(warning.find('[data-test="disabled-tag"]').exists()).toBe(false)
    expect(warning.find('[data-test="disabled-conflicts-hint"]').exists()).toBe(false)
  })

  it('shows the UEI of a definition that matches the same traps under another UEI', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: {
        'uei.opennms.org/traps/IF-MIB/linkDown': [
          { name: 'acme.events', enabled: true, uei: 'uei.opennms.org/traps/IF-MIB/linkDown', partial: false },
          { name: 'vendor.events', enabled: true, uei: 'uei.opennms.org/vendor/acme/linkDown', partial: false }
        ]
      }
    })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()

    const warning = wrapper.find('[data-test="conflicts"]')
    expect(warning.text()).toContain('match the same traps under another UEI')
    // the same UEI is not repeated; another UEI is shown with its source
    expect(rowsOf(warning)).toEqual([[
      'uei.opennms.org/traps/IF-MIB/linkDown',
      'acme.events vendor.events as uei.opennms.org/vendor/acme/linkDown'
    ]])
    expect(warning.findAll('[data-test="existing-uei"]').map(item => item.text()))
      .toEqual(['as uei.opennms.org/vendor/acme/linkDown'])
    expect(warning.find('[data-test="partial-tag"]').exists()).toBe(false)
    expect(warning.find('[data-test="partial-matches-hint"]').exists()).toBe(false)
  })

  it('tags definitions that match only some instances of the traps', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: {
        'uei.opennms.org/traps/IF-MIB/linkDown': [
          { name: 'vendor.events', enabled: true, uei: 'uei.opennms.org/vendor/acme/linkDownPort1', partial: true },
          { name: 'vendor.events', enabled: true, uei: 'uei.opennms.org/vendor/acme/linkDown', partial: false }
        ]
      }
    })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()

    const warning = wrapper.find('[data-test="conflicts"]')
    const sources = warning.findAll('[data-test="conflict-source"]')
    expect(sources.map(source => source.find('[data-test="existing-uei"]').text())).toEqual([
      'as uei.opennms.org/vendor/acme/linkDownPort1',
      'as uei.opennms.org/vendor/acme/linkDown'
    ])
    expect(sources[0].find('[data-test="partial-tag"]').text()).toBe('some traps')
    expect(sources[0].find('[data-test="partial-tag"]').exists()).toBe(true)
    expect(sources[1].find('[data-test="partial-tag"]').exists()).toBe(false)
    expect(warning.find('[data-test="partial-matches-hint"]').text())
      .toContain('matches only some instances of the trap')
  })

  it('asks for confirmation before a new source takes over the traps of another UEI', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: {
        'uei.opennms.org/traps/IF-MIB/linkDown': [
          { name: 'vendor.events', enabled: true, uei: 'uei.opennms.org/vendor/acme/linkDown', partial: false }
        ]
      }
    })
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'vendor.events' }])
    mockUploadEventConfigFiles.mockResolvedValue({ success: [{ file: 'IF-MIB.events' }], errors: [] })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(mockUploadEventConfigFiles).not.toHaveBeenCalled()
    const overridden = wrapper.find('[data-test="confirm-overridden-ueis"]')
    expect(rowsOf(overridden)).toEqual([[
      'uei.opennms.org/traps/IF-MIB/linkDown',
      'vendor.events as uei.opennms.org/vendor/acme/linkDown'
    ]])
    expect(wrapper.find('[data-test="confirm-save-button"]').text()).toBe('Save Anyway')
  })

  it('asks for confirmation before a new source overrides the definitions of other sources', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: { 'uei.opennms.org/traps/IF-MIB/linkDown': enabled('acme.events', 'vendor.events') }
    })
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'acme.events' }, { name: 'vendor.events' }])
    mockUploadEventConfigFiles.mockResolvedValue({ success: [{ file: 'IF-MIB.events' }], errors: [] })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    // nothing is uploaded until the user confirms
    expect(mockUploadEventConfigFiles).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="confirm-replace"]').exists()).toBe(false)
    const overridden = wrapper.find('[data-test="confirm-overridden-ueis"]')
    expect(overridden.text()).toContain('evaluated before all existing sources')
    expect(rowsOf(overridden)).toEqual([['uei.opennms.org/traps/IF-MIB/linkDown', 'acme.events vendor.events']])
    expect(overridden.find('[data-test="confirm-no-alarm-data"]').text())
      .toBe('The new definition does not contain alarm data. If an existing definition creates or clears alarms, that trap will no longer do that.')
    const confirmButton = wrapper.find('[data-test="confirm-save-button"]')
    expect(confirmButton.text()).toBe('Save Anyway')

    await confirmButton.trigger('click')
    await flushPromises()
    expect(mockUploadEventConfigFiles).toHaveBeenCalledTimes(1)
    expect(wrapper.find('[data-test="events-saved"]').exists()).toBe(true)
  })

  it('leaves out the alarm-data warning when the edited definitions contain alarm data', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: { 'uei.opennms.org/traps/IF-MIB/linkDown': enabled('acme.events') }
    })
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'acme.events' }])
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="events-xml"]').setValue('<events><event><uei>uei.opennms.org/traps/IF-MIB/linkDown</uei>'
      + '<alarm-data reduction-key="%uei%" alarm-type="1"/></event></events>')
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(wrapper.find('[data-test="confirm-overridden-ueis"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="confirm-no-alarm-data"]').exists()).toBe(false)
  })

  it('counts the overridden UEIs whose edited definitions lack alarm data', async () => {
    const conflicts = {
      'uei.opennms.org/traps/IF-MIB/linkDown': enabled('acme.events'),
      'uei.opennms.org/traps/IF-MIB/linkUp': enabled('acme.events')
    }
    mockGenerateEvents.mockResolvedValue({ ...preview, conflicts })
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'acme.events' }])
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    // linkDown gets alarm data; linkUp keeps none
    await wrapper.find('[data-test="events-xml"]').setValue('<events>'
      + '<event><uei>uei.opennms.org/traps/IF-MIB/linkDown</uei><alarm-data reduction-key="%uei%" alarm-type="1"/></event>'
      + '<event><uei> uei.opennms.org/traps/IF-MIB/linkUp </uei></event></events>')
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(wrapper.find('[data-test="confirm-no-alarm-data"]').text())
      .toContain('The new definition of 1 of these UEIs does not contain alarm data.')
  })

  it('returns to the preview from the conflict confirmation', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: { 'uei.opennms.org/traps/IF-MIB/linkDown': enabled('acme.events') }
    })
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'acme.events' }])
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="confirm-overridden-ueis"]').exists()).toBe(true)

    await wrapper.find('[data-test="back-button"]').trigger('click')
    expect(wrapper.find('[data-test="confirm-save"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="events-xml"]').exists()).toBe(true)
    expect(mockUploadEventConfigFiles).not.toHaveBeenCalled()
  })

  it('splits conflicts by the position of an existing source', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      eventsXml: '<events><event><uei>uei.opennms.org/traps/IF-MIB/linkDown</uei></event>'
        + '<event><uei>uei.opennms.org/traps/IF-MIB/linkUp</uei></event></events>',
      conflicts: {
        'uei.opennms.org/traps/IF-MIB/linkDown': enabled('early.events'),
        'uei.opennms.org/traps/IF-MIB/linkUp': enabled('late.events')
      }
    })
    // evaluation order: early.events, then the existing IF-MIB.events, then late.events
    mockGetOrderedEventConfigSources.mockResolvedValue([
      { name: 'early.events' }, { name: 'IF-MIB.events' }, { name: 'late.events' }
    ])
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="conflicts"]').text()).toContain('2 UEIs conflict with definitions in other event sources')
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(wrapper.find('[data-test="confirm-replace"]').exists()).toBe(true)
    const overridden = wrapper.find('[data-test="confirm-overridden-ueis"]')
    expect(overridden.text()).toContain('IF-MIB.events is evaluated before the listed sources')
    expect(overridden.text()).toContain('their definitions for the 1 UEI below')
    expect(rowsOf(overridden)).toEqual([['uei.opennms.org/traps/IF-MIB/linkUp', 'late.events']])
    const shadowed = wrapper.find('[data-test="confirm-shadowed-ueis"]')
    expect(rowsOf(shadowed)).toEqual([['uei.opennms.org/traps/IF-MIB/linkDown', 'early.events']])
  })

  it('only asks to replace when the conflicting sources are all evaluated first', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: { 'uei.opennms.org/traps/IF-MIB/linkDown': enabled('early.events') }
    })
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'early.events' }, { name: 'IF-MIB.events' }])
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(wrapper.find('[data-test="confirm-overridden-ueis"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="confirm-shadowed-ueis"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="confirm-save-button"]').text()).toBe('Replace Events')
  })

  it('lists the takeovers after an existing source when the definitions before it match only some traps', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: {
        'uei.opennms.org/traps/IF-MIB/linkDown': [
          { name: 'vendor-a.events', enabled: true, uei: 'uei.opennms.org/vendor/a/linkDown', partial: true },
          { name: 'vendor-b.events', enabled: true, uei: 'uei.opennms.org/vendor/b/linkDown', partial: false }
        ]
      }
    })
    // evaluation order: vendor-a.events, then the existing IF-MIB.events, then vendor-b.events
    mockGetOrderedEventConfigSources.mockResolvedValue([
      { name: 'vendor-a.events' }, { name: 'IF-MIB.events' }, { name: 'vendor-b.events' }
    ])
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    // the existing definitions each group lists, by their UEI
    const conflictsIn = (container: DOMWrapper<Element>) =>
      container.findAll('[data-test="existing-uei"]').map(element => element.text())
    const shadowed = wrapper.find('[data-test="confirm-shadowed-ueis"]')
    expect(conflictsIn(shadowed)).toEqual(['as uei.opennms.org/vendor/a/linkDown'])
    expect(shadowed.find('[data-test="confirm-shadowed-partial"]').exists()).toBe(true)
    const overridden = wrapper.find('[data-test="confirm-overridden-ueis"]')
    expect(conflictsIn(overridden)).toEqual(['as uei.opennms.org/vendor/b/linkDown'])
    expect(wrapper.find('[data-test="confirm-no-alarm-data"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="confirm-save-button"]').text()).toBe('Save Anyway')
  })

  it('lists the takeovers after an existing source when a same-UEI definition before it matches only some traps', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: {
        'uei.opennms.org/traps/IF-MIB/linkDown': [
          { name: 'acme.events', enabled: true, uei: 'uei.opennms.org/traps/IF-MIB/linkDown', partial: true },
          { name: 'vendor.events', enabled: true, uei: 'uei.opennms.org/vendor/acme/linkDown', partial: false }
        ]
      }
    })
    // evaluation order: acme.events, then the existing IF-MIB.events, then vendor.events
    mockGetOrderedEventConfigSources.mockResolvedValue([
      { name: 'acme.events' }, { name: 'IF-MIB.events' }, { name: 'vendor.events' }
    ])
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    const shadowed = wrapper.find('[data-test="confirm-shadowed-ueis"]')
    expect(rowsOf(shadowed)).toEqual([['uei.opennms.org/traps/IF-MIB/linkDown', 'acme.events some traps']])
    expect(shadowed.find('[data-test="partial-tag"]').exists()).toBe(true)
    expect(shadowed.find('[data-test="confirm-shadowed-partial"]').exists()).toBe(true)
    const overridden = wrapper.find('[data-test="confirm-overridden-ueis"]')
    expect(overridden.findAll('[data-test="existing-uei"]').map(element => element.text()))
      .toEqual(['as uei.opennms.org/vendor/acme/linkDown'])
    expect(wrapper.find('[data-test="confirm-save-button"]').text()).toBe('Save Anyway')
  })

  it('leaves out the partial note when a full match before an existing source keeps the other traps', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: {
        'uei.opennms.org/traps/IF-MIB/linkDown': [
          { name: 'vendor-a.events', enabled: true, uei: 'uei.opennms.org/vendor/a/linkDown/lab', partial: true },
          { name: 'vendor-a.events', enabled: true, uei: 'uei.opennms.org/vendor/a/linkDown', partial: false }
        ]
      }
    })
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'vendor-a.events' }, { name: 'IF-MIB.events' }])
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(wrapper.find('[data-test="confirm-shadowed-ueis"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="confirm-shadowed-partial"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="confirm-overridden-ueis"]').exists()).toBe(false)
  })

  it('keeps a definition with a priority in use before a new source', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: {
        'uei.opennms.org/traps/IF-MIB/linkDown': [
          { name: 'vendor.events', enabled: true, uei: 'uei.opennms.org/vendor/acme/linkDown', partial: false, priority: 10 }
        ]
      }
    })
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'vendor.events' }])
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="priority-tag"]').text()).toBe('priority 10')
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    // OpenNMS tries it before all sources, so the new source does not take the trap over
    expect(mockUploadEventConfigFiles).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="confirm-overridden-ueis"]').exists()).toBe(false)
    const shadowed = wrapper.find('[data-test="confirm-shadowed-ueis"]')
    expect(shadowed.text()).toContain('have a priority')
    expect(shadowed.findAll('[data-test="existing-uei"]').map(element => element.text()))
      .toEqual(['as uei.opennms.org/vendor/acme/linkDown'])
    expect(wrapper.find('[data-test="confirm-save-button"]').text()).toBe('Save Anyway')
  })

  it('keeps a definition with a priority in use before an existing source that is evaluated first', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: {
        'uei.opennms.org/traps/IF-MIB/linkDown': [
          { name: 'vendor.events', enabled: true, uei: 'uei.opennms.org/vendor/acme/linkDown', partial: false, priority: 10 }
        ]
      }
    })
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'IF-MIB.events' }, { name: 'vendor.events' }])
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(wrapper.find('[data-test="confirm-overridden-ueis"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="confirm-shadowed-ueis"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="confirm-save-button"]').text()).toBe('Replace Events')
  })

  it('saves without confirmation when a conflicting source was deleted after the preview', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: { 'uei.opennms.org/traps/IF-MIB/linkDown': enabled('deleted.events') }
    })
    mockUploadEventConfigFiles.mockResolvedValue({ success: [{ file: 'IF-MIB.events' }], errors: [] })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(mockUploadEventConfigFiles).toHaveBeenCalledTimes(1)
  })

  it('tags disabled definitions in the warning', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: {
        'uei.opennms.org/traps/IF-MIB/linkDown': [{ name: 'acme.events', enabled: true }, { name: 'old.events', enabled: false }]
      }
    })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()

    const warning = wrapper.find('[data-test="conflicts"]')
    const sources = warning.findAll('[data-test="conflict-source"]')
    expect(sources.map(source => source.text().replace(/\s+/g, ' ').trim())).toEqual(['acme.events', 'old.events disabled'])
    expect(sources[0].find('[data-test="disabled-tag"]').exists()).toBe(false)
    expect(sources[1].find('[data-test="disabled-tag"]').exists()).toBe(true)
    expect(warning.find('[data-test="disabled-conflicts-hint"]').exists()).toBe(true)
  })

  it('leaves disabled definitions out of the confirmation', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: {
        'uei.opennms.org/traps/IF-MIB/linkDown': [{ name: 'acme.events', enabled: true }, { name: 'old.events', enabled: false }]
      }
    })
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'acme.events' }, { name: 'old.events' }])
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(rowsOf(wrapper.find('[data-test="confirm-overridden-ueis"]')))
      .toEqual([['uei.opennms.org/traps/IF-MIB/linkDown', 'acme.events']])
  })

  it('saves without confirmation when only disabled definitions share the UEIs', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: { 'uei.opennms.org/traps/IF-MIB/linkDown': [{ name: 'old.events', enabled: false }] }
    })
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'old.events' }])
    mockUploadEventConfigFiles.mockResolvedValue({ success: [{ file: 'IF-MIB.events' }], errors: [] })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="conflicts"]').exists()).toBe(true)

    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="confirm-save"]').exists()).toBe(false)
    expect(mockUploadEventConfigFiles).toHaveBeenCalledTimes(1)
  })

  it('checks the UEIs of the edited XML again when saving', async () => {
    mockGenerateEvents.mockResolvedValue({ ...preview, conflicts: {}})
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'acme.events' }])
    // the edit renames the UEI to one that acme.events already defines
    mockFindEventConflicts.mockResolvedValue({ 'uei.opennms.org/vendor/acme/linkDown': enabled('acme.events') })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="conflicts"]').exists()).toBe(false)

    await wrapper.find('[data-test="events-xml"]').setValue(
      '<events><event><uei>uei.opennms.org/vendor/acme/linkDown</uei></event></events>')
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    // the check names the target source; it does not need the compiled MIB
    expect(mockFindEventConflicts).toHaveBeenCalledWith('IF-MIB.events',
      '<events><event><uei>uei.opennms.org/vendor/acme/linkDown</uei></event></events>')
    expect(mockUploadEventConfigFiles).not.toHaveBeenCalled()
    expect(rowsOf(wrapper.find('[data-test="confirm-overridden-ueis"]')))
      .toEqual([['uei.opennms.org/vendor/acme/linkDown', 'acme.events']])

    // back in the preview, the warning shows the conflict found on save
    await wrapper.find('[data-test="back-button"]').trigger('click')
    expect(rowsOf(wrapper.find('[data-test="conflicts"]')))
      .toEqual([['uei.opennms.org/vendor/acme/linkDown', 'acme.events']])
  })

  it('saves without confirmation when a conflict is gone by the time of the save', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: { 'uei.opennms.org/traps/IF-MIB/linkDown': enabled('acme.events') }
    })
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'acme.events' }])
    mockFindEventConflicts.mockResolvedValue({})
    mockUploadEventConfigFiles.mockResolvedValue({ success: [{ file: 'IF-MIB.events' }], errors: [] })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(wrapper.find('[data-test="confirm-save"]').exists()).toBe(false)
    expect(mockUploadEventConfigFiles).toHaveBeenCalledTimes(1)
  })

  it('blocks saving when the conflict check fails', async () => {
    mockGenerateEvents.mockResolvedValue(preview)
    mockFindEventConflicts.mockRejectedValue(new Error('boom'))
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(mockUploadEventConfigFiles).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="validation-error"]').text()).toContain('conflicting definitions')
  })

  it('drops a conflict from the warning once its UEI is edited away', async () => {
    mockGenerateEvents.mockResolvedValue({
      ...preview,
      conflicts: { 'uei.opennms.org/traps/IF-MIB/linkDown': enabled('acme.events') }
    })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="conflicts"]').exists()).toBe(true)

    await wrapper.find('[data-test="events-xml"]').setValue(
      '<events><event><uei>uei.opennms.org/traps/IF-MIB/linkDownRenamed</uei></event></events>')
    // the XML is parsed only once the typing pauses
    expect(wrapper.find('[data-test="conflicts"]').exists()).toBe(true)
    await new Promise(resolve => setTimeout(resolve, 350))
    expect(wrapper.find('[data-test="conflicts"]').exists()).toBe(false)
  })

  it('emits failed when the parse is unsuccessful', async () => {
    const failure = { success: false, errors: 'parse error', missingDependencies: ['FOO-MIB'] }
    mockGenerateEvents.mockResolvedValue(failure)
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('failed')?.[0]).toEqual([failure])
  })

  it('saves the edited XML through the eventconf upload endpoint', async () => {
    mockGenerateEvents.mockResolvedValue(preview)
    mockUploadEventConfigFiles.mockResolvedValue({ success: [{ file: 'IF-MIB.events' }], errors: [] })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(mockUploadEventConfigFiles).toHaveBeenCalledTimes(1)
    const uploaded = mockUploadEventConfigFiles.mock.calls[0][0] as File[]
    expect(uploaded[0].name).toBe('IF-MIB.events.xml')
    expect(wrapper.find('[data-test="events-saved"]').exists()).toBe(true)
    expect(mockShowSnackBar).toHaveBeenCalled()
  })

  it('asks for confirmation when the event source already exists', async () => {
    mockGenerateEvents.mockResolvedValue(preview)
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'IF-MIB.events' }])
    mockUploadEventConfigFiles.mockResolvedValue({ success: [{ file: 'IF-MIB.events' }], errors: [] })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    // nothing is uploaded until the user confirms the replacement
    expect(mockUploadEventConfigFiles).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="confirm-replace"]').text()).toContain('IF-MIB.events')

    await wrapper.find('[data-test="confirm-save-button"]').trigger('click')
    await flushPromises()
    expect(mockUploadEventConfigFiles).toHaveBeenCalledTimes(1)
    expect(wrapper.find('[data-test="events-saved"]').exists()).toBe(true)
  })

  it('returns to the preview from the replace confirmation', async () => {
    mockGenerateEvents.mockResolvedValue(preview)
    mockGetOrderedEventConfigSources.mockResolvedValue([{ name: 'IF-MIB.events' }])
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="confirm-replace"]').exists()).toBe(true)

    await wrapper.find('[data-test="back-button"]').trigger('click')
    expect(wrapper.find('[data-test="confirm-replace"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="events-xml"]').exists()).toBe(true)
    expect(mockUploadEventConfigFiles).not.toHaveBeenCalled()
  })

  it('blocks saving when the source check fails', async () => {
    mockGenerateEvents.mockResolvedValue(preview)
    mockGetOrderedEventConfigSources.mockRejectedValue(new Error('boom'))
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(mockUploadEventConfigFiles).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="validation-error"]').text()).toContain('existing event source')
  })

  it('rejects malformed XML before uploading', async () => {
    mockGenerateEvents.mockResolvedValue(preview)
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="events-xml"]').setValue('<events>malformed</events>')
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()

    expect(mockUploadEventConfigFiles).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="validation-error"]').exists()).toBe(true)
  })

  it('navigates to the event configuration page after saving', async () => {
    mockGenerateEvents.mockResolvedValue(preview)
    mockUploadEventConfigFiles.mockResolvedValue({ success: [{ file: 'IF-MIB.events' }], errors: [] })
    wrapper = await createWrapper()
    await wrapper.find('[data-test="generate-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="save-button"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="go-to-event-config-button"]').trigger('click')

    expect(mockRouterPush).toHaveBeenCalledWith('/event-config')
  })
})
