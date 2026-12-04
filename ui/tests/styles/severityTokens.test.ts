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
import { describe, expect, it } from 'vitest'
import { parse } from 'vue/compiler-sfc'
import OpenNMSPreset from '@/theme/opennms-preset'

// happy-dom cannot compute CSS custom properties, so the stylesheets are compiled with sass, as
// the build does, and the custom properties are resolved here through their var() chains.
const SRC = resolve(__dirname, '../../src')

const options = {
  importers: [{
    findFileUrl: (url: string) => url.startsWith('@/') ? new URL(pathToFileURL(resolve(SRC, url.slice(2)))) : null
  }],
  logger: sass.Logger.silent
}

const compile = (file: string): string => sass.compile(resolve(SRC, file), options).css

// A component's <style> blocks, compiled as the build does except for scoping, which adds only an
// attribute selector.
const compileStyles = (file: string): string => parse(readFileSync(resolve(SRC, file), 'utf8')).descriptor.styles
  .map(style => sass.compileString(style.content, { ...options, syntax: style.lang === 'scss' ? 'scss' : 'css' }).css)
  .join('\n')

// The declarations of the first rule with exactly this selector (after a rule or a comment).
const rule = (css: string, selector: string): string => {
  const match = new RegExp(`(^|\\}|\\*/)\\s*${selector.replaceAll('.', '\\.')}\\s*\\{([^}]*)\\}`).exec(css)

  expect(match, `${selector} rule`).not.toBeNull()

  return match![2]!
}

const customProperties = (declarations: string): Map<string, string> =>
  new Map([...declarations.matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)].map(m => [m[1]!, m[2]!.trim()]))

// A theme's value for a custom property, following var() through the theme block and then :root.
// Every --onms-* token must be defined here; another one (PrimeVue's --p-*) is set at runtime, so
// it resolves to itself.
const resolver = (css: string, themeSelector: string) => {
  const props = new Map([...customProperties(rule(css, ':root')), ...customProperties(rule(css, themeSelector))])

  const value = (name: string, seen: string[] = []): string => {
    expect(seen, `var() cycle at ${name}`).not.toContain(name)
    const raw = props.get(name)

    if (raw === undefined && !name.startsWith('--onms-')) {
      return `var(${name})`
    }

    expect(raw, `${name} in ${themeSelector}`).toBeDefined()

    const ref = /^var\((--[\w-]+)\)$/.exec(raw!)

    return ref ? value(ref[1]!, [...seen, name]) : raw!
  }

  return value
}

// The SPA's stylesheet entry (src/main/main.ts); the menu bundle loads onms-theme.scss on its own.
const spa = compile('styles/themes.scss')
const menu = compile('styles/onms-theme.scss')
const themes = [['light', '.open-light'], ['dark', '.open-dark']] as const

describe('severity theme tokens', () => {
  it.each(themes)('%s theme draws Normal in the success green, icon and availability figure alike', (_name, selector) => {
    const value = resolver(spa, selector)

    expect(value('--onms-severity-normal-bg')).toBe(value('--onms-success'))
    expect(value('--onms-availability-normal-text')).toBe(value('--onms-success'))
  })

  it('draws Critical in the error red in light, and the red error icon colour in dark', () => {
    const light = resolver(spa, '.open-light')
    const dark = resolver(spa, '.open-dark')

    expect(light('--onms-severity-critical-bg')).toBe(light('--onms-error'))
    expect(dark('--onms-severity-critical-bg')).toBe(dark('--onms-error-icon'))
    expect(dark('--onms-severity-critical-bg')).not.toBe(dark('--onms-error'))
  })

  it.each(themes)('%s theme draws Indeterminate in its own colour and Cleared in grey', (_name, selector) => {
    const value = resolver(spa, selector)

    expect(value('--onms-severity-indeterminate-bg')).toBe(value('--onms-indeterminate'))
    expect(value('--onms-severity-none-bg')).toBe(value('--onms-cleared'))
    expect(value('--onms-severity-indeterminate-bg')).not.toBe(value('--onms-severity-none-bg'))
  })

  it.each(['critical', 'major', 'minor', 'warning', 'normal', 'indeterminate', 'none'])('defines the %s icon colours in both themes, for the SPA and the menu bundle', (key) => {
    for (const css of [spa, menu]) {
      for (const [, selector] of themes) {
        const value = resolver(css, selector)

        expect(value(`--onms-severity-${key}-bg`)).not.toBe('')
        expect(value(`--onms-severity-${key}-fg`)).not.toBe('')
      }
    }
  })

  // PrimeVue sets its own tokens at runtime, so a value that stops at one is read from the preset:
  // a palette shade (--p-red-400) from Aura's primitives, which definePreset merges in, or the
  // content background from the scheme. definePreset types its result as Aura's preset, which
  // declares neither our overrides nor the merge.
  const preset = OpenNMSPreset as unknown as {
    primitive: Record<string, Record<string, string>>
    semantic: { colorScheme: Record<string, { content: { background: string }}> }
  }

  const fromPrimeVue = (raw: string, scheme: string): string => {
    const shade = /^var\(--p-([a-z]+)-(\d+)\)$/.exec(raw)

    if (shade) {
      return preset.primitive[shade[1]!]![shade[2]!]!.toLowerCase()
    }

    if (raw === 'var(--p-content-background)') {
      return preset.semantic.colorScheme[scheme]!.content.background.toLowerCase()
    }

    return raw.toLowerCase()
  }

  // The rule onms-theme.scss states: each glyph is whichever of white and near-black contrasts more
  // with its circle.
  const GLYPHS = ['#ffffff', '#0a0c1b']

  const luminance = (hex: string): number => {
    const [r, g, b] = [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255)
      .map(c => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4))

    return 0.2126 * r! + 0.7152 * g! + 0.0722 * b!
  }

  const contrast = (a: string, b: string): number => {
    const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x)

    return (hi! + 0.05) / (lo! + 0.05)
  }

  it.each(themes)('%s theme draws each severity glyph in the higher-contrast of white and near-black', (name, selector) => {
    const value = resolver(spa, selector)

    for (const key of ['critical', 'major', 'minor', 'warning', 'normal', 'indeterminate', 'none']) {
      const bg = fromPrimeVue(value(`--onms-severity-${key}-bg`), name)

      expect(bg, `${key} circle`).toMatch(/^#[0-9a-f]{6}$/i)

      const best = [...GLYPHS].sort((a, b) => contrast(bg, b) - contrast(bg, a))[0]

      expect(value(`--onms-severity-${key}-fg`).toLowerCase(), `${key} glyph on ${bg}`).toBe(best)
    }
  })

  // AvailabilityBadge draws a figure in --onms-availability-<level>-text on --onms-availability-<level>-chip,
  // a color-mix() of a severity colour into the surface. The chip is computed here from the
  // expression as written in onms-theme.scss, the way the browser mixes it, and the text must hold
  // body-text contrast on it, and on the bare surface, so the text tokens also work without a chip.
  const MIX = /^color-mix\(in srgb, var\((--[\w-]+)\) (\d+(?:\.\d+)?)%, var\((--[\w-]+)\)\)$/
  const hexChannels = (hex: string): number[] => [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16))
  const mix = (top: string, bottom: string, share: number): string => {
    const [t, b] = [hexChannels(top), hexChannels(bottom)]

    return '#' + t.map((c, i) => Math.round(c * share + b[i]! * (1 - share)).toString(16).padStart(2, '0')).join('')
  }

  it.each(themes)('%s theme draws each availability figure at 4.5:1 or better, on its chip and on the bare surface', (name, selector) => {
    const value = resolver(spa, selector)
    const hexOf = (token: string): string => fromPrimeVue(value(token), name)
    const surface = hexOf('--onms-surface')

    for (const key of ['critical', 'warning', 'normal']) {
      const expression = value(`--onms-availability-${key}-chip`)
      const parts = MIX.exec(expression)

      expect(parts, `${key} chip is a color-mix() of two tokens: ${expression}`).not.toBeNull()

      const [, top, share, bottom] = parts!
      const chip = mix(hexOf(top!), hexOf(bottom!), Number(share) / 100)
      const text = hexOf(`--onms-availability-${key}-text`)

      for (const colour of [text, chip, surface]) {
        expect(colour, `${key} colours resolve to hex`).toMatch(/^#[0-9a-f]{6}$/)
      }

      expect(contrast(text, chip), `${key} text ${text} on chip ${chip}`).toBeGreaterThanOrEqual(4.5)
      expect(contrast(text, surface), `${key} text ${text} on ${surface}`).toBeGreaterThanOrEqual(4.5)
    }
  })

  it('colours each availability level from its own tokens in AvailabilityBadge', () => {
    const badge = compileStyles('components/Common/AvailabilityBadge.vue')

    // The level's own rule, not the one it shares with the other levels for the chip's shape.
    for (const key of ['critical', 'warning', 'normal']) {
      const declarations = rule(badge, `.availability-badge--${key}`)

      expect(declarations).toContain(`color: var(--onms-availability-${key}-text)`)
      expect(declarations).toContain(`background: var(--onms-availability-${key}-chip)`)
    }
  })
})

describe('severity classes', () => {
  it('colours .critical and .normal with the severity tokens', () => {
    const severities = compile('styles/_severities.scss')

    expect(rule(severities, '.critical')).toContain('var(--onms-critical)')
    expect(rule(severities, '.normal')).toContain('var(--onms-normal)')
  })

  it.each([
    ['critical', 'critical'], ['major', 'major'], ['minor', 'minor'], ['warning', 'warning'],
    ['normal', 'normal'], ['indeterminate', 'indeterminate'], ['cleared', 'none']
  ])('ships .severity-tint--%s in the SPA stylesheet, from the %s severity token', (severity, key) => {
    expect(rule(spa, `.severity-tint--${severity}`)).toContain(`var(--onms-severity-${key}-bg)`)
  })

  it.each(['critical', 'major', 'minor', 'warning', 'normal', 'indeterminate', 'none'])('ships .severity-edge--%s and its badge in the SPA stylesheet', (key) => {
    expect(rule(spa, `.severity-edge--${key}`)).toContain(`var(--onms-severity-${key}-bg)`)

    const badge = rule(spa, `.severity-badge--${key}`)

    expect(badge).toContain(`var(--onms-severity-${key}-bg)`)
    expect(badge).toContain(`var(--onms-severity-${key}-fg)`)
  })

  it.each(['critical', 'major', 'minor', 'warning', 'normal', 'indeterminate', 'none'])('ships the .severity-marker--%s SVG marker rules in the SPA stylesheet', (key) => {
    const body = rule(spa, `.severity-marker--${key} .marker-body`)

    expect(body).toContain(`fill: var(--onms-severity-${key}-bg)`)
    expect(body).toContain(`stroke: var(--onms-severity-${key}-fg)`)
    expect(rule(spa, `.severity-marker--${key} .marker-dot`)).toContain(`fill: var(--onms-severity-${key}-fg)`)
  })
  // The cluster badge's size and centring come from its iconSize (lib/mapMarkers), which Leaflet sets inline
  // on that icon alone, so no stylesheet rule sizes or moves anything in the marker pane, where the SVG node
  // markers are divs too.
  it('draws the cluster badge solid, without overriding Leaflet\'s size or position', () => {
    const cluster = rule(spa, '.map-cluster-icon')

    expect(cluster).toContain('border-radius: 15px')
    expect(cluster).not.toMatch(/width|height|margin|!important/)
    expect(spa).not.toContain('.leaflet-marker-pane')
    expect(rule(spa, '.map-cluster-icon span')).not.toContain('opacity')
  })
})
