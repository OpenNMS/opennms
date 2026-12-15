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

import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { pathToFileURL } from 'node:url'
import * as sass from 'sass'
import { expect } from 'vitest'
import { parse } from 'vue/compiler-sfc'

// happy-dom cannot compute CSS custom properties, so the stylesheets are compiled with sass, as
// the build does, and the custom properties are resolved here through their var() chains.
const SRC = resolve(__dirname, '../../src')

const options = {
  importers: [{
    findFileUrl: (url: string) => url.startsWith('@/') ? new URL(pathToFileURL(resolve(SRC, url.slice(2)))) : null
  }],
  logger: sass.Logger.silent
}

export const compile = (file: string): string => sass.compile(resolve(SRC, file), options).css

// A component's <style> blocks, compiled as the build does except for scoping, which adds only an
// attribute selector.
export const compileStyles = (file: string): string => parse(readFileSync(resolve(SRC, file), 'utf8')).descriptor.styles
  .map(style => sass.compileString(style.content, { ...options, syntax: style.lang === 'scss' ? 'scss' : 'css' }).css)
  .join('\n')

// The declarations of the first rule with exactly this selector (after a rule or a comment).
export const rule = (css: string, selector: string): string => {
  const match = new RegExp(`(^|\\}|\\*/)\\s*${selector.replaceAll('.', '\\.')}\\s*\\{([^}]*)\\}`).exec(css)

  expect(match, `${selector} rule`).not.toBeNull()

  return match![2]!
}

export const customProperties = (declarations: string): Map<string, string> =>
  new Map([...declarations.matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)].map(m => [m[1]!, m[2]!.trim()]))
