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

import { uniqueName } from '../../support/api'
import { expect, test } from '../../support/fixtures'

test('searching the node list by label shows only the matching node', async ({ page, createNode }) => {
  // two nodes, so the unfiltered list can never satisfy the assertions below
  const prefix = uniqueName('e2e-node')
  const wanted = `${prefix}-a`
  await createNode({ label: wanted })
  await createNode({ label: `${prefix}-b` })

  // Wait for the first, unfiltered list before searching: the page doesn't discard an
  // out-of-date response, so if the unfiltered one arrives after the search results it
  // replaces them (found by this test; reported separately).
  const firstList = page.waitForResponse(r => new URL(r.url()).pathname.endsWith('/api/v2/nodes'))
  await page.goto('/opennms/ui/#/nodes')
  await firstList
  await page.getByPlaceholder('Search node label or full IP address').fill(wanted)

  const dataRows = page.getByRole('row').filter({ has: page.getByRole('cell') })
  await expect(dataRows).toHaveCount(1)
  await expect(dataRows).toContainText(wanted)
})
