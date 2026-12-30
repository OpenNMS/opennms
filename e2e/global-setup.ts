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

import { backendUrl } from './support/env'

// Fails the run within seconds, with a hint, when the OpenNMS stack isn't up,
// rather than letting every test time out.
export default async function globalSetup() {
  const url = `${backendUrl}/opennms/login.jsp`
  let status: string
  try {
    const res = await fetch(url, { signal: AbortSignal.timeout(5_000) })
    if (res.ok) {
      return
    }
    status = `HTTP ${res.status}`
  } catch (e) {
    status = e instanceof Error ? e.message : String(e)
  }
  throw new Error(`OpenNMS e2e stack is not reachable at ${backendUrl} (${status}). Start it with: pnpm stack:up`)
}
