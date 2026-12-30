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

import { ref } from 'vue'
import { useRouter } from 'vue-router'
import useSnackbar from '@/composables/useSnackbar'
import { flowGraphsHash } from '@/lib/flowGraphs'
import { getFlowGraphUrl } from '@/services/flowService'
import { useMenuStore } from '@/stores/menuStore'
import { MessageSeverity } from '@/types'

/**
 * Opens the flow graphs of an SNMP interface: the external tool when the server has a flowGraphUrl
 * (Grafana, typically), and the Flow Graphs page of this UI when it has none, which is the default.
 *
 * Resolving a flow graph URL is one request per interface, and the server runs a flow count for
 * each one, so the URLs are fetched when a user asks for one rather than for every row up front.
 * Nothing is kept afterwards: `pendingIfIndex`, the interface being looked up, is the whole of the
 * flows state.
 *
 * Call it from `setup`.
 */
export const useOpenFlowGraphs = () => {
  const menuStore = useMenuStore()
  const router = useRouter()
  const { showSnackBar } = useSnackbar()

  const pendingIfIndex = ref<number | undefined>(undefined)

  const openFlowGraphs = async (nodeId: string, ifIndex: number): Promise<void> => {
    if (pendingIfIndex.value !== undefined) {
      showSnackBar({
        msg: `The flow graphs of ifIndex ${pendingIfIndex.value} are still opening. Try again in a moment.`,
        severity: MessageSeverity.Info
      })
      return
    }

    // Opened here rather than once the URL arrives: by then the click that authorised it has
    // expired and the browser blocks the tab. Deliberately without 'noopener', which would sever
    // the handle needed to navigate it (window.open returns null with that flag) -- the opener is
    // dropped below instead, while the tab is still about:blank and same-origin.
    const tab = window.open('', '_blank')

    if (tab) {
      tab.opener = null
    }

    pendingIfIndex.value = ifIndex
    const from = router.currentRoute.value.fullPath

    try {
      const url = await getFlowGraphUrl(nodeId, ifIndex)

      if (!url) {
        const hash = flowGraphsHash(nodeId, ifIndex)

        // With no tab (the browser blocked it), the page opens in this one: it is a page of this
        // UI, so the router can go there, unless the user has gone elsewhere during the lookup.
        if (tab) {
          tab.location.href = `${menuStore.mainMenu.baseHref}ui/index.html${hash}`
        } else if (router.currentRoute.value.fullPath === from) {
          router.push(hash.slice(1))
        }

        return
      }

      if (!tab) {
        showSnackBar({
          msg: 'The browser blocked the new tab. Allow pop-ups for this site to open flow graphs.',
          error: true
        })
        return
      }

      // An absolute URL into a separate tool (Grafana, typically), not an OpenNMS page.
      tab.location.href = url
    } catch {
      tab?.close()
      showSnackBar({ msg: 'Could not look up the flow graph URL.', error: true })
    } finally {
      pendingIfIndex.value = undefined
    }
  }

  return { pendingIfIndex, openFlowGraphs }
}
