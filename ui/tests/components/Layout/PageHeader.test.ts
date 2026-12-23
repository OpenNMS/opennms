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

import { enableAutoUnmount, mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { defineComponent, h, markRaw, nextTick, ref } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'

import { OnmsIconButton, OnmsMenu } from '@opennms/onms-ui'
import PageHeader from '@/components/Layout/PageHeader.vue'
import PageHelpDialog from '@/components/Layout/PageHelpDialog.vue'
import { providePageHelp } from '@/composables/usePageHelp'
import type { PageBack, PageCrumb, PageHelpEntry } from '@/types'

// captures the trail's resize callback, so a test can resize the trail
const resize = vi.hoisted(() => ({ callbacks: [] as Array<() => void> }))
vi.mock('@vueuse/core', async importOriginal => ({
  ...await importOriginal<typeof import('@vueuse/core')>(),
  useResizeObserver: (_target: unknown, callback: () => void) => {
    resize.callbacks.push(callback)
  }
}))

enableAutoUnmount(afterEach)
afterEach(() => {
  vi.restoreAllMocks()
})

const Help = defineComponent({ render: () => h('p', 'help text') })
const pageHelp: PageHelpEntry = { title: 'Nodes', component: markRaw(Help) }

// records the tooltip text on the element, so that a test can read it
const tooltipStub = {
  mounted: (el: HTMLElement, binding: { value: string }) => el.setAttribute('data-tooltip', String(binding.value)),
  updated: (el: HTMLElement, binding: { value: string }) => el.setAttribute('data-tooltip', String(binding.value))
}

// BackButton injects the router; the routes are never navigated here
const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:rest(.*)*', component: { render: () => null }}] })

interface Options {
  title?: string
  crumbs?: PageCrumb[]
  back?: PageBack
  help?: PageHelpEntry
  provide?: boolean
  slots?: Record<string, () => unknown>
  stubTooltip?: boolean
}

const mountHeader = ({ title = 'Nodes', crumbs, back, help, provide = false, slots, stubTooltip = false }: Options = {}) => {
  const Wrapper = defineComponent({
    setup() {
      if (provide) {
        providePageHelp(help)
      }
      return () => h(PageHeader, { title, crumbs, back }, slots as never)
    }
  })
  return mount(Wrapper, {
    global: {
      plugins: [PrimeVue, router],
      stubs: { RouterLink: RouterLinkStub },
      ...(stubTooltip ? { directives: { 'onms-tooltip': tooltipStub }} : {})
    }
  })
}

const trail: PageCrumb[] = [
  { label: 'Nodes', to: { name: 'Nodes' }},
  { label: 'node-01', to: { name: 'Node', params: { id: 1 }}},
  { label: '10.0.0.1' }
]

describe('PageHeader', () => {
  it('renders only the title when there are no crumbs and no back', () => {
    const wrapper = mountHeader({ title: 'Manage Users' })
    expect(wrapper.find('.page-header-bar').exists()).toBe(false)
    expect(wrapper.get('h1[data-test=page-title]').text()).toBe('Manage Users')
  })

  it('renders a trail with links and a current item', () => {
    const wrapper = mountHeader({ crumbs: trail })
    expect(wrapper.find('.page-header-bar').exists()).toBe(true)
    expect(wrapper.findAllComponents(RouterLinkStub)).toHaveLength(2)
    const items = wrapper.findAll('[data-test=page-trail] li')
    const current = items[items.length - 1]!
    expect(current.find('[aria-current=page]').exists()).toBe(true)
    expect(current.find('a').exists()).toBe(false)
    expect(wrapper.find('[data-test=back-button]').exists()).toBe(false)
  })

  it('renders an href crumb as a plain anchor', () => {
    const wrapper = mountHeader({ crumbs: [{ label: 'Legacy', href: 'foo.jsp' }, { label: 'Here' }] })
    expect(wrapper.get('a[href="foo.jsp"]').text()).toBe('Legacy')
  })

  it('renders a non-last crumb with no target as plain text, not an anchor', () => {
    const wrapper = mountHeader({ crumbs: [{ label: 'Admin' }, { label: 'Here' }] })
    const first = wrapper.findAll('[data-test=page-trail] li')[0]!
    expect(first.find('a').exists()).toBe(false)
    expect(first.get('span.crumb').text()).toBe('Admin')
  })

  it('renders only the back button when there are no crumbs', () => {
    const wrapper = mountHeader({ back: { label: 'Users', to: { name: 'Users' }}})
    expect(wrapper.find('[data-test=back-button]').exists()).toBe(true)
    expect(wrapper.find('[data-test=page-trail]').exists()).toBe(false)
    expect(wrapper.find('.page-header-divider').exists()).toBe(false)
  })

  it('renders the back button, a divider and the trail together', () => {
    const wrapper = mountHeader({ back: { label: 'Users', to: { name: 'Users' }}, crumbs: trail })
    expect(wrapper.find('[data-test=back-button]').exists()).toBe(true)
    expect(wrapper.find('[data-test=page-trail]').exists()).toBe(true)
    expect(wrapper.find('.page-header-divider').exists()).toBe(true)
  })

  it('shows the full label as a tooltip only on a crumb its width cuts off', async () => {
    // Happy-DOM has no layout: the wide crumb reports more content than its box. Twenty wide letters
    // overflow the crumb's width, though a character count would call them short.
    const long = 'W'.repeat(20)
    vi.spyOn(Element.prototype, 'scrollWidth', 'get').mockImplementation(function (this: Element) {
      return this.textContent === long ? 300 : 50
    })
    vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockImplementation(function (this: HTMLElement) {
      return this.tagName === 'OL' ? 1000 : (this.textContent === long ? 200 : 50)
    })
    const wrapper = mountHeader({ crumbs: [{ label: 'Nodes', to: { name: 'Nodes' }}, { label: long }], stubTooltip: true })
    resize.callbacks.forEach(callback => callback())
    await nextTick()

    const items = wrapper.findAll('[data-test=page-trail] li')
    expect(items[items.length - 1]!.find('[aria-current=page]').attributes('data-tooltip')).toBe(long)
    expect(items[0]!.find('.crumb').attributes('data-tooltip')).toBe('undefined')
    vi.restoreAllMocks()
  })

  it('shows no toolstrip without a help provider', () => {
    expect(mountHeader().find('[data-test=page-toolstrip]').exists()).toBe(false)
  })

  it('shows no toolstrip when the provider has no entries', () => {
    expect(mountHeader({ provide: true }).find('[data-test=page-toolstrip]').exists()).toBe(false)
  })

  it('opens the help dialog from the help button', async () => {
    const wrapper = mountHeader({ title: 'Nodes', provide: true, help: pageHelp })
    const button = wrapper.get('[data-test=page-help-button]')
    expect(button.attributes('aria-label')).toBe('About Nodes')
    expect(wrapper.findComponent(PageHelpDialog).props('visible')).toBe(false)
    await button.trigger('click')
    expect(wrapper.findComponent(PageHelpDialog).props('visible')).toBe(true)
  })

  it('does not reopen the help dialog by itself when the help goes away and comes back', async () => {
    const help = ref<PageHelpEntry | undefined>(pageHelp)
    const wrapper = mount(defineComponent({
      setup() {
        providePageHelp(help)
        return () => h(PageHeader, { title: 'Nodes' })
      }
    }), { global: { plugins: [PrimeVue, router], stubs: { RouterLink: RouterLinkStub }}})
    await wrapper.get('[data-test=page-help-button]').trigger('click')
    expect(wrapper.findComponent(PageHelpDialog).props('visible')).toBe(true)

    help.value = undefined
    await nextTick()
    help.value = pageHelp
    await nextTick()
    expect(wrapper.findComponent(PageHelpDialog).props('visible')).toBe(false)
  })

  it('opens the help button tooltip away from the page edge, with and without the bar', () => {
    const titleOnly = mountHeader({ provide: true, help: pageHelp })
    expect(titleOnly.findComponent(OnmsIconButton).props('tooltipPosition')).toBe('left')

    const withBar = mountHeader({ provide: true, help: pageHelp, back: { label: 'Users', to: { name: 'Users' }}})
    expect(withBar.findComponent(OnmsIconButton).props('tooltipPosition')).toBe('left')
  })

  it('renders the controls slot, with a divider when help is also present', () => {
    const slots = { controls: () => h('button', { class: 'my-control' }, 'Add') }
    const without = mountHeader({ slots })
    expect(without.find('.my-control').exists()).toBe(true)
    expect(without.find('.page-header-divider').exists()).toBe(false)

    const withHelp = mountHeader({ slots, provide: true, help: pageHelp })
    expect(withHelp.find('.my-control').exists()).toBe(true)
    expect(withHelp.find('.page-header-divider').exists()).toBe(true)
  })

  it('renders the subtitle prop under the title', () => {
    const wrapper = mount(PageHeader, { props: { title: 'Nodes', subtitle: 'All monitored nodes.' }, global: { plugins: [PrimeVue, router] }})
    expect(wrapper.get('[data-test="page-subtitle"]').text()).toBe('All monitored nodes.')
  })

  it('lets the subtitle slot replace the subtitle prop, and renders no subtitle without either', () => {
    const withSlot = mount(PageHeader, {
      props: { title: 'Nodes', subtitle: 'prop text' },
      slots: { subtitle: () => h('a', { href: '#x' }, 'slot text') },
      global: { plugins: [PrimeVue, router] }
    })
    expect(withSlot.get('[data-test="page-subtitle"] a').text()).toBe('slot text')
    expect(withSlot.text()).not.toContain('prop text')

    const without = mount(PageHeader, { props: { title: 'Nodes' }, global: { plugins: [PrimeVue, router] }})
    expect(without.find('[data-test="page-subtitle"]').exists()).toBe(false)
  })

  it('drops its bottom margin only when flush', () => {
    const flush = mount(PageHeader, { props: { title: 'Nodes', flush: true }, global: { plugins: [PrimeVue, router] }})
    expect(flush.get('[data-test="page-header"]').classes()).toContain('page-header-flush')
    const normal = mount(PageHeader, { props: { title: 'Nodes' }, global: { plugins: [PrimeVue, router] }})
    expect(normal.get('[data-test="page-header"]').classes()).not.toContain('page-header-flush')
  })

  it('publishes its measured height, margin included, on its page element, and removes it on unmount', () => {
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockReturnValue({ height: 80 } as DOMRect)
    const style = { marginBottom: '16px' } as CSSStyleDeclaration
    vi.spyOn(window, 'getComputedStyle').mockReturnValue(style)
    const wrapper = mount(
      defineComponent({ setup: () => () => h('div', { class: 'page' }, [h(PageHeader, { title: 'Nodes' })]) }),
      { global: { plugins: [PrimeVue, router] }}
    )
    resize.callbacks.forEach(callback => callback())
    const page = wrapper.get('.page').element as HTMLElement
    expect(page.style.getPropertyValue('--onms-page-header-height')).toBe('96px')

    wrapper.unmount()
    expect(page.style.getPropertyValue('--onms-page-header-height')).toBe('')
  })

  it('lets the title slot override the title prop inside the h1', () => {
    const wrapper = mountHeader({ title: 'Plain', slots: { title: () => h('em', 'Rich') }})
    expect(wrapper.get('h1').find('em').text()).toBe('Rich')
    expect(wrapper.get('h1').text()).not.toContain('Plain')
  })

  describe('folding', () => {
    const longTrail: PageCrumb[] = [
      { label: 'A', to: { name: 'A' }},
      { label: 'B', to: { name: 'B' }},
      { label: 'C', to: { name: 'C' }},
      { label: 'D', to: { name: 'D' }},
      { label: 'E' }
    ]

    // Happy-DOM has no layout: control the measured widths (restored after each test)
    let scrollWidth = 500
    let clientWidth = 100
    beforeEach(() => {
      scrollWidth = 500
      clientWidth = 100
      vi.spyOn(Element.prototype, 'scrollWidth', 'get').mockImplementation(() => scrollWidth)
      vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockImplementation(() => clientWidth)
    })
    afterEach(() => {
      vi.restoreAllMocks()
    })

    const settle = async () => {
      await nextTick()
      await nextTick()
      await nextTick()
    }

    const mountWithCrumbs = (crumbs: ReturnType<typeof ref<PageCrumb[]>>) => mount(
      defineComponent({ setup: () => () => h(PageHeader, { title: 'T', crumbs: crumbs.value }) }),
      { global: { plugins: [PrimeVue, router], stubs: { RouterLink: RouterLinkStub }}}
    )

    it('lets a trail too short to fold shrink its crumbs instead', async () => {
      const crumbs = ref<PageCrumb[]>([{ label: 'A', to: { name: 'A' }}, { label: 'B', to: { name: 'B' }}, { label: 'C' }])
      const wrapper = mountWithCrumbs(crumbs)
      await settle()
      expect(wrapper.find('.crumb-fold').exists()).toBe(false)
      expect(wrapper.get('[data-test="page-trail"] ol').classes()).toContain('trail-shrink')
    })

    it('keeps a foldable trail\'s crumbs whole until it folds, then lets them shrink', async () => {
      scrollWidth = 100
      const crumbs = ref<PageCrumb[]>(longTrail)
      const wrapper = mountWithCrumbs(crumbs)
      await settle()
      expect(wrapper.find('.crumb-fold').exists()).toBe(false)
      expect(wrapper.get('[data-test="page-trail"] ol').classes()).not.toContain('trail-shrink')

      scrollWidth = 500
      crumbs.value = [...longTrail, { label: 'F' }]
      await settle()
      expect(wrapper.find('.crumb-fold').exists()).toBe(true)
      expect(wrapper.get('[data-test="page-trail"] ol').classes()).toContain('trail-shrink')
    })

    it('re-measures and folds when the crumbs change after mount', async () => {
      const crumbs = ref<PageCrumb[]>([{ label: 'A', to: { name: 'A' }}, { label: 'B' }])
      const wrapper = mountWithCrumbs(crumbs)
      crumbs.value = longTrail
      await settle()
      expect(wrapper.find('.crumb-fold').exists()).toBe(true)
    })

    it('does not unfold when an equal-content array is passed again', async () => {
      const crumbs = ref<PageCrumb[]>([{ label: 'A', to: { name: 'A' }}, { label: 'B' }])
      const wrapper = mountWithCrumbs(crumbs)
      crumbs.value = longTrail
      await settle()
      expect(wrapper.find('.crumb-fold').exists()).toBe(true)

      // an identity-keyed watch would reset and re-measure to unfolded here
      scrollWidth = 100
      crumbs.value = longTrail.map(c => ({ ...c }))
      await settle()
      expect(wrapper.find('.crumb-fold').exists()).toBe(true)
    })

    it('names the fold for assistive tech and lists the hidden crumbs in its tooltip', async () => {
      const crumbs = ref<PageCrumb[]>([{ label: 'A', to: { name: 'A' }}, { label: 'B' }])
      const wrapper = mount(
        defineComponent({ setup: () => () => h(PageHeader, { title: 'T', crumbs: crumbs.value }) }),
        { global: { plugins: [PrimeVue, router], stubs: { RouterLink: RouterLinkStub }, directives: { 'onms-tooltip': tooltipStub }}}
      )
      crumbs.value = longTrail
      await settle()
      const fold = wrapper.get('.crumb-fold')
      expect(fold.attributes('aria-label')).toBe('2 more: B › C')
      expect(fold.attributes('data-tooltip')).toBe('B › C')
    })

    it('makes the fold a button opening a menu of the hidden crumbs, each a real link', async () => {
      const crumbs = ref<PageCrumb[]>([{ label: 'A', to: '/a' }, { label: 'B' }])
      // the real RouterLink, so the menu's links get their router hrefs, and the real transition,
      // whose hooks open and close the menu
      const wrapper = mount(
        defineComponent({ setup: () => () => h(PageHeader, { title: 'T', crumbs: crumbs.value }) }),
        { attachTo: document.body, global: { plugins: [PrimeVue, router], stubs: { transition: false }}}
      )
      crumbs.value = [
        { label: 'A', to: '/a' },
        { label: 'B', to: '/b' },
        { label: 'C', href: '/opennms/c.jsp' },
        { label: 'D' },
        { label: 'E', to: '/e' },
        { label: 'F' }
      ]
      await settle()
      const fold = wrapper.get('[data-test="page-trail-fold"]')
      expect(fold.element.tagName).toBe('BUTTON')
      expect(fold.attributes('aria-haspopup')).toBe('menu')
      expect(fold.attributes('aria-expanded')).toBe('false')

      await fold.trigger('click')
      await settle()
      expect(fold.attributes('aria-expanded')).toBe('true')
      const items = Array.from(document.body.querySelectorAll<HTMLElement>('.p-menu-item'))
      expect(items.map(i => i.textContent?.trim())).toEqual(['B', 'C', 'D'])
      expect(items[0].querySelector('a')?.getAttribute('href')).toBe('/b')
      expect(items[1].querySelector('a')?.getAttribute('href')).toBe('/opennms/c.jsp')
      expect(items[2].getAttribute('data-p-disabled')).toBe('true')

      const push = vi.spyOn(router, 'push').mockResolvedValue(undefined)
      items[0].querySelector('a')?.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, button: 0 }))
      expect(push).toHaveBeenCalledWith('/b')

      wrapper.findComponent(OnmsMenu).vm.hide()
      await settle()
      expect(fold.attributes('aria-expanded')).toBe('false')
      wrapper.unmount()
    })

    it('unfolds when the trail widens enough for the full trail', async () => {
      const crumbs = ref<PageCrumb[]>([{ label: 'A', to: { name: 'A' }}, { label: 'B' }])
      const wrapper = mountWithCrumbs(crumbs)
      crumbs.value = longTrail
      await settle()
      expect(wrapper.find('.crumb-fold').exists()).toBe(true)

      // the folded trail is narrower than the full one: only the box width decides
      scrollWidth = 200
      clientWidth = 499
      resize.callbacks.forEach(callback => callback())
      await settle()
      expect(wrapper.find('.crumb-fold').exists()).toBe(true)

      clientWidth = 500
      resize.callbacks.forEach(callback => callback())
      await settle()
      expect(wrapper.find('.crumb-fold').exists()).toBe(false)
    })

    it('unfolds when different crumbs fit', async () => {
      const crumbs = ref<PageCrumb[]>([{ label: 'A', to: { name: 'A' }}, { label: 'B' }])
      const wrapper = mountWithCrumbs(crumbs)
      crumbs.value = longTrail
      await settle()
      expect(wrapper.find('.crumb-fold').exists()).toBe(true)

      scrollWidth = 100
      crumbs.value = [...longTrail, { label: 'F' }]
      await settle()
      expect(wrapper.find('.crumb-fold').exists()).toBe(false)
    })
  })
})
