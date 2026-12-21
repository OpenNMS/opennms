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

import { test as base, expect, type APIRequestContext } from '@playwright/test'
import { provisionNode, removeProvisioned } from './api'
import { backendUrl, credentials } from './env'

type Fixtures = {
  /** REST client for the OpenNMS stack, logged in with basic auth. */
  api: APIRequestContext
  /**
   * Adds a node through provisioning and waits until it exists. After the test, the node
   * and its requisition are removed, so a stack that stays up doesn't fill with test data.
   */
  createNode: (opts: { label: string }) => ReturnType<typeof provisionNode>
}

export const test = base.extend<Fixtures>({
  api: async ({ playwright }, use) => {
    const api = await playwright.request.newContext({
      baseURL: backendUrl,
      httpCredentials: { ...credentials, send: 'always' }
    })
    await use(api)
    await api.dispose()
  },

  createNode: async ({ api }, use) => {
    const foreignSources: string[] = []
    await use(async (opts) => {
      // provisionNode uses the label as the foreign source. Recorded first: a node that
      // fails to come up still leaves a requisition to remove.
      foreignSources.push(opts.label)
      return provisionNode(api, opts)
    })
    for (const foreignSource of foreignSources) {
      await removeProvisioned(api, foreignSource)
    }
  }
})

export { expect }
