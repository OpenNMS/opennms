///
/// Licensed to The OpenNMS Group, Inc (TOG) under one or more
/// contributor license agreements. See the LICENSE.md file
/// distributed with this work for additional information
/// regarding copyright ownership.
///
/// TOG licenses this file to You under the GNU Affero General
/// Public License Version 3 (the "License") or (at your option)
/// any later version. You may not use this file except in
/// compliance with the License. You may obtain a copy of the
/// License at:
///
/// https://www.gnu.org/licenses/agpl-3.0.txt
///
/// Unless required by applicable law or agreed to in writing,
/// software distributed under the License is distributed on an
/// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
/// either express or implied. See the License for the specific
/// language governing permissions and limitations under the
/// License.
///

import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import NodeSearchHelp from '@/components/Nodes/NodeList/NodeSearchHelp.vue'

describe('NodeSearchHelp.vue', () => {
  it('describes the * wildcard, drops the old underscore/percent claims, and no longer lists disallowed characters', () => {
    const text = mount(NodeSearchHelp).text()

    expect(text).toContain('multiple-character wildcard')
    expect(text).not.toContain('are not allowed in searches')
    expect(text).not.toContain('underscore character acts as a single character wildcard')
    expect(text).not.toContain('percent character acts as a multiple character wildcard')
  })
})
