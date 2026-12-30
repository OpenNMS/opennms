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

import { expect, test as setup } from '@playwright/test'
import { credentials, STORAGE_STATE } from '../../support/env'

// Logs in once; the chromium project reuses this session (storageState) in every test.
setup('log in', async ({ page }) => {
  await page.goto('/opennms/ui/')
  await expect(page).toHaveURL(/login\.jsp/)
  await page.locator('#input_j_username').fill(credentials.username)
  await page.locator('#input_j_password').fill(credentials.password)
  await page.getByRole('button', { name: 'Login' }).click()
  // isVisible() below checks once, without waiting, so wait for the page after the login here:
  // click() waits for the navigation it starts only until Playwright makes noWaitAfter the default
  await expect(page).not.toHaveURL(/login\.jsp/)
  await page.waitForLoadState()

  // each admin/admin login first shows a page that asks to change that default password
  const skip = page.getByRole('button', { name: 'Skip' })
  // eslint-disable-next-line playwright/no-conditional-in-test -- only shown for the default admin password
  if (await skip.isVisible()) {
    await skip.click()
  }

  await page.goto('/opennms/ui/')
  await expect(page).toHaveURL(/\/opennms\/ui\//)
  await page.context().storageState({ path: STORAGE_STATE })
})
