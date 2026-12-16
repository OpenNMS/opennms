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

import { mount, flushPromises } from '@vue/test-utils'
import { createTestingPinia } from '@pinia/testing'
import PrimeVue from 'primevue/config'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import About from '@/containers/About.vue'

const about = {
  displayVersion: '37.0.1-SNAPSHOT',
  copyrightDates: '2002-2026',
  serverTime: 'Fri Oct 30 12:00:00 EDT 2026',
  javaVersion: '21.0.12 (Ubuntu)',
  javaRuntime: 'OpenJDK Runtime Environment (21.0.12)',
  javaSpecification: 'Java Platform API Specification (Oracle Corporation, 21)',
  javaVirtualMachine: 'OpenJDK 64-Bit Server VM (Ubuntu, 21.0.12)',
  javaVirtualMachineSpecification: 'Java Virtual Machine Specification (Oracle Corporation, 21)',
  operatingSystem: 'Linux 7.0.0 (amd64)',
  osgiContainer: 'Apache Karaf 4.4.8',
  servletContainer: 'jetty/9.4.58 (Servlet Spec 3.1)',
  databaseType: 'PostgreSQL',
  databaseVersion: '16.4',
  timeSeriesStrategy: 'RRD',
  ipcStrategy: 'Sink: OSGI; RPC: OSGI'
}

const getAbout = vi.fn()
const getInfo = vi.fn()
vi.mock('@/services', () => ({
  default: {
    getAbout: (...a: unknown[]) => getAbout(...a),
    getInfo: (...a: unknown[]) => getInfo(...a)
  }
}))

const mountPage = (mainMenu: object = { product: 'horizon', docsVersion: 'latest', copyrightDates: '2002-2026' }) =>
  mount(About, {
    global: {
      plugins: [createTestingPinia({ stubActions: false, initialState: { menuStore: { mainMenu, mainMenuLoaded: true }}}), PrimeVue],
      stubs: ['router-link', 'BreadCrumbs']
    }
  })

const detail = (wrapper: ReturnType<typeof mountPage>, label: string) => {
  const dts = wrapper.findAll('[data-test="version-details"] dt')
  const index = dts.findIndex(dt => dt.text() === label)
  return index < 0 ? undefined : wrapper.findAll('[data-test="version-details"] dd')[index]
}

describe('About', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    getAbout.mockResolvedValue({ success: true, message: '', payload: { ...about }})
    getInfo.mockResolvedValue({ services: { Trapd: 'running', Syslogd: 'stopped', Eventd: 'running' }})
  })

  it('shows the server details and links the version to its release notes', async () => {
    const wrapper = mountPage()
    await flushPromises()

    expect(detail(wrapper, 'Database Type')?.text()).toBe('PostgreSQL')
    expect(detail(wrapper, 'IPC Strategy')?.text()).toBe('Sink: OSGI; RPC: OSGI')
    expect(wrapper.find('.product').text()).toBe('OpenNMS Horizon')
    expect(wrapper.find('[data-test="version"]').text()).toBe('37.0.1-SNAPSHOT')
    expect(wrapper.find('[data-test="release-notes"]').attributes('href'))
      .toBe('https://docs.opennms.com/horizon/latest/releasenotes/whatsnew.html')
    expect(wrapper.find('[data-test="load-error"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="license"]').text()).toContain('copyright © 2002-2026 The OpenNMS Group')
    expect(detail(wrapper, 'Home Directory')).toBeUndefined()
    expect(getInfo).not.toHaveBeenCalled()
  })

  it('shows the instance configuration when the server includes it', async () => {
    getAbout.mockResolvedValue({ success: true, message: '', payload: { ...about, configuration: {
      homeDirectory: '/opt/opennms',
      reportsDirectory: '/opt/opennms/share/reports',
      storeByGroup: true,
      storeByForeignSource: false,
      jettyHttpHost: null,
      jettyHttpPort: '8980',
      jettyHttpsHost: null,
      jettyHttpsPort: null,
      syslogPort: 10514
    }}})
    const wrapper = mountPage()
    await flushPromises()

    expect(detail(wrapper, 'Home Directory')?.text()).toBe('/opt/opennms')
    expect(detail(wrapper, 'RRD Store by Group')?.text()).toBe('Enabled')
    expect(detail(wrapper, 'RRD Store by Foreign Source')?.text()).toBe('Disabled')
    expect(detail(wrapper, 'Jetty HTTP Host')?.text()).toBe('Unspecified')
    expect(detail(wrapper, 'Jetty HTTP Port')?.text()).toBe('8980')
    expect(detail(wrapper, 'Jetty HTTPS Port')?.text()).toBe('Unspecified')
    expect(detail(wrapper, 'Syslog Port')?.text()).toBe('10514')
    expect(detail(wrapper, 'Running Services')?.text()).toBe('Eventd, Trapd')
  })

  it('loads the running services apart from the rest of the page', async () => {
    const configuration = { homeDirectory: '/opt/opennms', reportsDirectory: null, storeByGroup: false, storeByForeignSource: false,
      jettyHttpHost: null, jettyHttpPort: null, jettyHttpsHost: null, jettyHttpsPort: null, syslogPort: null }
    getAbout.mockResolvedValue({ success: true, message: '', payload: { ...about, configuration }})

    let resolveInfo: (info: object) => void = () => undefined
    getInfo.mockReturnValue(new Promise((resolve) => {
      resolveInfo = resolve
    }))
    let wrapper = mountPage()
    await flushPromises()
    expect(detail(wrapper, 'Home Directory')?.text()).toBe('/opt/opennms')
    expect(detail(wrapper, 'Running Services')?.text()).toBe('Loading...')

    resolveInfo({ services: { Trapd: 'stopped' }})
    await flushPromises()
    expect(detail(wrapper, 'Running Services')?.text()).toBe('None')

    // /rest/info reports no services when the status lookup fails, and
    // the info service resolves to an empty object when its request fails
    for (const info of [{ services: {}}, {}]) {
      getInfo.mockResolvedValue(info)
      wrapper = mountPage()
      await flushPromises()
      expect(detail(wrapper, 'Running Services')?.text()).toBe('Unknown')
    }
  })

  it('hides the release notes link when the product or docs version is unknown', async () => {
    const wrapper = mountPage({ product: 'horizon', docsVersion: null })
    await flushPromises()

    expect(wrapper.find('[data-test="release-notes"]').exists()).toBe(false)
    expect(wrapper.find('.product').text()).toBe('OpenNMS Horizon')
  })

  it('still shows the client-side details and an error when the server details fail to load', async () => {
    getAbout.mockResolvedValue({ success: false, message: 'Unable to load the system details.' })
    const wrapper = mountPage()
    await flushPromises()

    expect(wrapper.find('[data-test="load-error"]').text()).toBe('Unable to load the system details.')
    expect(detail(wrapper, 'Client Time')).toBeDefined()
    expect(detail(wrapper, 'User Agent')).toBeDefined()
    expect(detail(wrapper, 'Database Type')).toBeUndefined()
    // the menu's server-side copy of the dates still fills the copyright line
    expect(wrapper.find('[data-test="copyright-dates"]').text()).toBe('2002-2026')
  })
})
