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

// Settings shared by playwright.config.ts and the tests. All come from environment
// variables, so CI and local runs use the same code; README.md lists them.

const env = process.env

/** The OpenNMS stack started by scripts/stack.sh. Tests seed data through its REST API. */
export const backendUrl = `http://localhost:${env.E2E_OPENNMS_PORT ?? '18980'}`

/** Dev mode (the default) tests the current ui/ source through the Vite dev server. */
export const isDevMode = !env.E2E_BASE_URL

/**
 * Where the browser goes. Dev mode uses its own Vite server on 3011, never 3001, so it
 * can't reuse a developer's `pnpm dev`, which may point at a different OpenNMS.
 */
export const DEV_SERVER_PORT = 3011
export const uiBaseUrl = env.E2E_BASE_URL ?? `http://localhost:${DEV_SERVER_PORT}`

export const credentials = {
  username: env.E2E_USERNAME ?? 'admin',
  password: env.E2E_PASSWORD ?? 'admin'
}

/** The logged-in session saved by tests/setup/auth.setup.ts. */
export const STORAGE_STATE = '.auth/admin.json'
