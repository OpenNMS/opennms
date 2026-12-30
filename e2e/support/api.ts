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

import { expect, type APIRequestContext, type APIResponse } from '@playwright/test'

/**
 * A name no other test or earlier run has used. Tests run in parallel against one
 * long-lived stack, so they must not depend on fixed names or global counts.
 */
export const uniqueName = (prefix: string): string => {
  const suffix = Math.random().toString(36).slice(2, 6).padEnd(4, '0')
  return `${prefix}-${Date.now()}-${suffix}`
}

const escapeXml = (s: string) => s.replace(/[<>&"']/g, c => `&#${c.charCodeAt(0)};`)

/**
 * Adds a node through provisioning and waits until it exists. Tests use the createNode
 * fixture (fixtures.ts), which also removes the node again.
 *
 * Each node gets its own requisition (foreign source = label): posting a requisition
 * replaces it, so tests sharing one would delete each other's nodes on import.
 */
export const provisionNode = async (
  api: APIRequestContext,
  opts: { label: string }
): Promise<{ foreignSource: string, foreignId: string, nodeId: number }> => {
  const foreignSource = opts.label
  const foreignId = opts.label
  const requisition = `<model-import xmlns="http://xmlns.opennms.org/xsd/config/model-import" foreign-source="${escapeXml(foreignSource)}">
  <node foreign-id="${escapeXml(foreignId)}" node-label="${escapeXml(opts.label)}"/>
</model-import>`

  const created = await api.post('/opennms/rest/requisitions', {
    headers: { 'Content-Type': 'application/xml' },
    data: requisition
  })
  expect(created.ok(), `create requisition: HTTP ${created.status()}`).toBe(true)

  const imported = await api.put(`/opennms/rest/requisitions/${encodeURIComponent(foreignSource)}/import?rescanExisting=false`)
  expect(imported.ok(), `import requisition: HTTP ${imported.status()}`).toBe(true)

  let nodeId = 0
  await expect.poll(async () => {
    const res = await api.get('/opennms/rest/nodes', {
      params: { label: opts.label },
      headers: { Accept: 'application/json' }
    })
    const body = await res.json()
    nodeId = body.node?.[0]?.id ? Number(body.node[0].id) : 0
    return body.totalCount
  }, { message: `node ${opts.label} to be provisioned`, timeout: 60_000 }).toBe(1)

  return { foreignSource, foreignId, nodeId }
}

const expectOk = (res: APIResponse, what: string) => {
  expect(res.ok(), `${what}: HTTP ${res.status()}`).toBe(true)
}

/**
 * Removes what provisionNode added for this foreign source: its nodes (OpenNMS deletes them
 * a little later), its requisition, pending and deployed, and the foreign source that
 * posting the requisition created. Parts that don't exist are skipped.
 */
export const removeProvisioned = async (api: APIRequestContext, foreignSource: string): Promise<void> => {
  const res = await api.get('/opennms/rest/nodes', {
    params: { foreignSource, limit: 0 },
    headers: { Accept: 'application/json' }
  })
  expectOk(res, `find the nodes of ${foreignSource}`)
  const nodes: { id: string }[] = (await res.json()).node ?? []
  for (const node of nodes) {
    expectOk(await api.delete(`/opennms/rest/nodes/${node.id}`), `delete node ${node.id}`)
  }

  const fs = encodeURIComponent(foreignSource)
  for (const path of [`requisitions/${fs}`, `requisitions/deployed/${fs}`, `foreignSources/${fs}`]) {
    expectOk(await api.delete(`/opennms/rest/${path}`), `delete ${path}`)
  }
}
