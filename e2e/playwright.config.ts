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

import { defineConfig, devices } from '@playwright/test'
import { backendUrl, DEV_SERVER_PORT, isDevMode, STORAGE_STATE, uiBaseUrl } from './support/env'

const CI = !!process.env.CI

export default defineConfig({
  testDir: 'tests',
  fullyParallel: true,
  forbidOnly: CI,
  retries: CI ? 1 : 0,
  // a test's own data setup (createNode waits up to 60s for provisioning) counts against its timeout
  timeout: 120_000,
  reporter: CI
    ? [['list'], ['junit', { outputFile: 'test-results/junit.xml' }], ['html', { open: 'never' }]]
    : [['list'], ['html', { open: 'never' }]],
  globalSetup: './global-setup.ts',
  use: {
    baseURL: uiBaseUrl,
    // the UI's test hooks are data-test attributes, shared with the Vitest suite
    testIdAttribute: 'data-test',
    trace: 'retain-on-failure'
  },
  projects: [
    { name: 'setup', testMatch: /.*\.setup\.ts/ },
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'], storageState: STORAGE_STATE },
      dependencies: ['setup']
    }
  ],
  // Dev mode: serve the current ui/ source, proxied to the stack (see ui/vite.config.ts)
  webServer: isDevMode
    ? {
      command: `pnpm --dir ../ui exec vite --port ${DEV_SERVER_PORT} --strictPort`,
      url: `http://localhost:${DEV_SERVER_PORT}/opennms/ui/`,
      reuseExistingServer: true,
      env: { VITE_DEV_PROXY_TARGET: backendUrl },
      timeout: 60_000
    }
    : undefined
})
