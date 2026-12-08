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

import { describe, expect, it } from 'vitest'
import { compile, compileStyles, customProperties, rule } from './styleTestUtils'

// RapiDoc 15 is themed through custom properties set on its host element, which inherit into its
// shadow DOM. Each one is mapped to an app token, so the docs follow the app's light/dark theme.
const mapping = () => customProperties(rule(compileStyles('containers/OpenAPI.vue'), '.doc'))

describe('OpenAPI RapiDoc theme mapping', () => {
  // RapiDoc ignores a property it does not read, so a renamed one would quietly bring back its
  // default colours. Each mapped name must still be read by RapiDoc's own stylesheet.
  it('maps only properties RapiDoc reads', async () => {
    await import('rapidoc')
    const styles = (customElements.get('rapi-doc') as unknown as { elementStyles: { cssText: string }[] }).elementStyles
    const css = styles.map(style => style.cssText).join('\n')
    const names = [...mapping().keys()]

    expect(names.length).toBeGreaterThan(0)
    expect(names.filter(name => !new RegExp(`var\\(\\s*${name}\\s*[,)]`).test(css))).toEqual([])
  })

  // An undefined var() resolves to nothing, which RapiDoc would draw as transparent or black.
  it.each(['.open-light', '.open-dark'])('references only app tokens defined in %s', (theme) => {
    const css = compile('styles/onms-theme.scss')
    const defined = new Set([...customProperties(rule(css, ':root')).keys(), ...customProperties(rule(css, theme)).keys()])
    const referenced = [...mapping().values()].flatMap(value => [...value.matchAll(/var\((--onms-[\w-]+)\)/g)].map(m => m[1]))

    expect(referenced.length).toBeGreaterThan(0)
    expect(referenced.filter(name => !defined.has(name!))).toEqual([])
  })
})
