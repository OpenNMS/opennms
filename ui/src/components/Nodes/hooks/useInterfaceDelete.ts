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

import { shallowRef, watch } from 'vue'
import { RouteLocationRaw, useRouter } from 'vue-router'
import useActionFeedback from '@/composables/useActionFeedback'

/**
 * Admin → Delete on an interface's page (IP or SNMP): what its dialog asks to delete, and the
 * delete once confirmed.
 *
 * The target is kept whole, so the request is for the interface the dialog named even if the page
 * has moved; it is undefined while the dialog is closed.
 *
 * @param panelKey names the interface the page shows
 */
export const useInterfaceDelete = <Target>(panelKey: () => string) => {
  const router = useRouter()
  const { withSpinner } = useActionFeedback()

  const deleteTarget = shallowRef<Target>()

  // A move to another interface closes the dialog: it was about the last one.
  watch(panelKey, () => {
    deleteTarget.value = undefined
  })

  /**
   * Closes the dialog and deletes its target.
   *
   * @param request sends the delete
   * @param report tells the user the result, and gives the page to go to, or undefined to stay
   */
  const confirmDelete = async <Result>(
    request: (target: Target) => Promise<Result>,
    report: (result: Result, target: Target) => RouteLocationRaw | undefined
  ) => {
    const target = deleteTarget.value
    deleteTarget.value = undefined

    if (!target) {
      return
    }

    const from = router.currentRoute.value.fullPath
    const result = await withSpinner(() => request(target))
    const next = report(result, target)

    // The user went elsewhere while the request was pending (Back, another link): they stay there.
    if (next && router.currentRoute.value.fullPath === from) {
      router.push(next)
    }
  }

  return { deleteTarget, confirmDelete }
}
