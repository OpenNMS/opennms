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

import { useOpenFlowGraphs } from '@/components/Nodes/hooks/useOpenFlowGraphs'
import { useMenuStore } from '@/stores/menuStore'
import { MessageSeverity } from '@/types'
import { createTestingPinia } from '@pinia/testing'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

// Hoisted: vi.mock is lifted above these declarations, and useSnackbar is pulled in at module
// init by services/index, so a plain const would be read before it exists.
const { showSnackBar, getFlowGraphUrl, routerPush, currentRoute } = vi.hoisted(() => ({
  routerPush: vi.fn(),
  currentRoute: { value: { fullPath: '' }},
  showSnackBar: vi.fn(),
  getFlowGraphUrl: vi.fn()
}))

vi.mock('@/composables/useSnackbar', () => ({
  default: () => ({ showSnackBar, hideSnackbar: vi.fn() })
}))

vi.mock('@/services/flowService', async importOriginal => ({
  ...await importOriginal<typeof import('@/services/flowService')>(),
  getFlowGraphUrl: (...args: unknown[]) => getFlowGraphUrl(...args)
}))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: routerPush, currentRoute })
}))

const GRAFANA_URL = 'https://grafana:3000/d/flows?node=42&interface=14'

describe('useOpenFlowGraphs', () => {
  let tab: { location: { href: string }, close: ReturnType<typeof vi.fn>, opener: unknown }

  const blockTab = () => vi.stubGlobal('open', vi.fn().mockReturnValue(null))

  beforeEach(() => {
    vi.resetAllMocks()
    currentRoute.value = { fullPath: '/node/42' }
    useMenuStore(createTestingPinia({ createSpy: vi.fn })).mainMenu = { baseHref: '/opennms/' } as any
    tab = { location: { href: '' }, close: vi.fn(), opener: {}}
    vi.stubGlobal('open', vi.fn().mockReturnValue(tab))
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  // The tab is opened inside the click, before the await -- a tab opened afterwards is
  // blocked, the user gesture having expired.
  it('opens the tab before it asks for the URL', async () => {
    getFlowGraphUrl.mockResolvedValue(GRAFANA_URL)

    await useOpenFlowGraphs().openFlowGraphs('42', 14)

    expect(window.open).toHaveBeenCalledWith('', '_blank')
    expect(getFlowGraphUrl).toHaveBeenCalledWith('42', 14)
    expect(vi.mocked(window.open).mock.invocationCallOrder[0]).toBeLessThan(getFlowGraphUrl.mock.invocationCallOrder[0])
  })

  it('navigates the tab to the external URL once it arrives', async () => {
    getFlowGraphUrl.mockResolvedValue(GRAFANA_URL)

    await useOpenFlowGraphs().openFlowGraphs('42', 14)

    expect(tab.opener).toBeNull()
    expect(tab.location.href).toBe(GRAFANA_URL)
    expect(tab.close).not.toHaveBeenCalled()
    expect(showSnackBar).not.toHaveBeenCalled()
  })

  // flowGraphUrl is unset by default, and the endpoint then answers 204 with no body.
  it('opens the Flow Graphs page of this UI for that interface when no flowGraphUrl is configured', async () => {
    getFlowGraphUrl.mockResolvedValue('')

    await useOpenFlowGraphs().openFlowGraphs('42', 14)

    expect(tab.location.href).toBe('/opennms/ui/index.html#/flowgraphs/42?ifIndex=14')
    expect(tab.close).not.toHaveBeenCalled()
    expect(showSnackBar).not.toHaveBeenCalled()
  })

  // The page is a route of this UI, so a blocked tab is not a dead end.
  it('opens the Flow Graphs page in this tab when the new tab was blocked', async () => {
    blockTab()
    getFlowGraphUrl.mockResolvedValue('')

    await useOpenFlowGraphs().openFlowGraphs('42', 14)

    expect(routerPush).toHaveBeenCalledWith('/flowgraphs/42?ifIndex=14')
    expect(showSnackBar).not.toHaveBeenCalled()
  })

  it('leaves a user who went elsewhere during the lookup where they are', async () => {
    blockTab()
    getFlowGraphUrl.mockImplementation(async () => {
      currentRoute.value = { fullPath: '/nodes' }

      return ''
    })

    await useOpenFlowGraphs().openFlowGraphs('42', 14)

    expect(routerPush).not.toHaveBeenCalled()
  })

  // Nothing at all happens otherwise: the blank tab never appeared to explain itself.
  it('reports a blocked pop-up for an external URL', async () => {
    blockTab()
    getFlowGraphUrl.mockResolvedValue(GRAFANA_URL)

    await useOpenFlowGraphs().openFlowGraphs('42', 14)

    expect(showSnackBar).toHaveBeenCalledWith({
      msg: 'The browser blocked the new tab. Allow pop-ups for this site to open flow graphs.',
      error: true
    })
  })

  // Distinct from the unconfigured case: the flows feature may be absent altogether.
  it('reports a failed lookup, closes the tab and can be used again', async () => {
    getFlowGraphUrl.mockRejectedValue(new Error('404'))
    const { openFlowGraphs, pendingIfIndex } = useOpenFlowGraphs()

    await openFlowGraphs('42', 14)

    expect(tab.close).toHaveBeenCalled()
    expect(showSnackBar).toHaveBeenCalledWith({ msg: 'Could not look up the flow graph URL.', error: true })
    expect(pendingIfIndex.value).toBeUndefined()
  })

  // The tab that is open belongs to the first interface, so the second click says why it opens nothing.
  it('reports a click while a lookup is already running, and opens no second tab', async () => {
    let resolve: (url: string) => void = () => undefined
    getFlowGraphUrl.mockReturnValue(new Promise<string>((r) => {
      resolve = r
    }))
    const { openFlowGraphs, pendingIfIndex } = useOpenFlowGraphs()

    const firstClick = openFlowGraphs('42', 14)
    expect(pendingIfIndex.value).toBe(14)
    await openFlowGraphs('42', 15)

    expect(window.open).toHaveBeenCalledTimes(1)
    expect(getFlowGraphUrl).toHaveBeenCalledTimes(1)
    expect(pendingIfIndex.value).toBe(14)
    expect(showSnackBar).toHaveBeenCalledExactlyOnceWith({
      msg: 'The flow graphs of ifIndex 14 are still opening. Try again in a moment.',
      severity: MessageSeverity.Info
    })

    resolve(GRAFANA_URL)
    await firstClick
    expect(pendingIfIndex.value).toBeUndefined()
  })
})
