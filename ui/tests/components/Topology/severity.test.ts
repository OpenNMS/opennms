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

import { afterEach, describe, it, expect } from 'vitest'
import {
  DEFAULT_NODE_COLOR,
  createSeverityColors,
  severityDotBackground
} from '@/components/Topology/severity'

const root = document.documentElement

describe('topology severity utilities', () => {
  afterEach(() => {
    root.style.removeProperty('--onms-severity-major-bg')
  })

  describe('createSeverityColors', () => {
    it('reads the token for the severity', () => {
      const { colorFor } = createSeverityColors()
      root.style.setProperty('--onms-severity-major-bg', '#112233')
      expect(colorFor('MAJOR')).toBe('#112233')
      expect(colorFor('major')).toBe('#112233')
    })

    it('serves the cached value until cleared', () => {
      const { colorFor, clear } = createSeverityColors()
      root.style.setProperty('--onms-severity-major-bg', '#112233')
      expect(colorFor('MAJOR')).toBe('#112233')

      root.style.setProperty('--onms-severity-major-bg', '#445566')
      expect(colorFor('MAJOR')).toBe('#112233')

      clear()
      expect(colorFor('MAJOR')).toBe('#445566')
    })

    it('keeps a separate cache per instance', () => {
      root.style.setProperty('--onms-severity-major-bg', '#112233')
      expect(createSeverityColors().colorFor('MAJOR')).toBe('#112233')

      root.style.setProperty('--onms-severity-major-bg', '#445566')
      expect(createSeverityColors().colorFor('MAJOR')).toBe('#445566')
    })

    it('does not cache a token it could not read yet', () => {
      const { colorFor } = createSeverityColors()
      expect(colorFor('MAJOR')).toBe(DEFAULT_NODE_COLOR)

      root.style.setProperty('--onms-severity-major-bg', '#112233')
      expect(colorFor('MAJOR')).toBe('#112233')
    })

    it('returns the default node color for a missing severity', () => {
      const { colorFor } = createSeverityColors()
      expect(colorFor()).toBe('#1f5fb0')
      expect(colorFor('')).toBe('#1f5fb0')
      expect(DEFAULT_NODE_COLOR).toBe('#1f5fb0')
    })
  })

  describe('severityDotBackground', () => {
    it('is a var() reference for a severity and the default otherwise', () => {
      expect(severityDotBackground('MAJOR')).toBe('var(--onms-severity-major-bg)')
      expect(severityDotBackground(undefined)).toBe(DEFAULT_NODE_COLOR)
    })
  })
})
