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

import { computed, ComputedRef, getCurrentInstance, inject, InjectionKey, MaybeRefOrGetter, onScopeDispose, provide, shallowRef, toValue, watch } from 'vue'
import { PageHelpEntry } from '@/types'

export interface PageHelpContext {
  page: ComputedRef<PageHelpEntry | undefined>
  section: ComputedRef<PageHelpEntry | undefined>
}

interface PageHelpRegistry extends PageHelpContext {
  register: (getter: () => PageHelpEntry | undefined) => symbol
  unregister: (id: symbol) => void
}

const PageHelpKey: InjectionKey<PageHelpRegistry> = Symbol('pageHelp')

// the component instances that called providePageHelp, to catch usePageHelp in the same component
const providers = new WeakSet<object>()

/**
 * Called by a page container: provides the help registry. `page` is the
 * page-level help entry; `section` is the entry of the most recent
 * tab/editor registration that currently has one (a registration whose
 * getter returns undefined does not hide the ones below it).
 */
export const providePageHelp = (page?: MaybeRefOrGetter<PageHelpEntry | undefined>): PageHelpContext => {
  const stack = shallowRef<symbol[]>([])
  const getters = new Map<symbol, () => PageHelpEntry | undefined>()

  const registry: PageHelpRegistry = {
    page: computed(() => toValue(page)),
    section: computed(() => {
      for (let i = stack.value.length - 1; i >= 0; i--) {
        const entry = getters.get(stack.value[i]!)?.()
        if (entry) {
          return entry
        }
      }
      return undefined
    }),
    register: (getter) => {
      const id = Symbol('pageHelpSection')
      getters.set(id, getter)
      stack.value = [...stack.value, id]
      return id
    },
    unregister: (id) => {
      getters.delete(id)
      stack.value = stack.value.filter(s => s !== id)
    }
  }

  provide(PageHelpKey, registry)
  const instance = getCurrentInstance()
  if (instance) {
    providers.add(instance)
  }
  return { page: registry.page, section: registry.section }
}

/** Used by PageHeader to read the combined help context, if a page provided one. */
export const injectPageHelp = (): PageHelpContext | undefined => inject(PageHelpKey, undefined)

/**
 * Called by tabs and in-page editors to register their help entry while
 * mounted and `active`. Does nothing when no page provides a registry, as when a
 * tab is mounted on its own. It must be called in a child of the component that
 * calls providePageHelp: in that component itself it registers nothing, and warns.
 */
const usePageHelp = (
  entry: MaybeRefOrGetter<PageHelpEntry | undefined>,
  options: { active?: MaybeRefOrGetter<boolean> } = {}
): void => {
  const instance = getCurrentInstance()
  if (import.meta.env.DEV && instance && providers.has(instance)) {
    // inject does not see the component's own provide, so this registration would be lost
    console.warn('usePageHelp: called in the component that calls providePageHelp, so it registers nothing. Pass the entry to providePageHelp, or call usePageHelp in a child component.')
  }

  const registry = inject(PageHelpKey, undefined)
  if (!registry) {
    return
  }

  let id: symbol | undefined
  const unregister = () => {
    if (id) {
      registry.unregister(id)
      id = undefined
    }
  }

  watch(
    () => toValue(options.active ?? true),
    (active) => {
      if (active && !id) {
        id = registry.register(() => toValue(entry))
      } else if (!active) {
        unregister()
      }
    },
    { immediate: true }
  )

  onScopeDispose(unregister)
}

export default usePageHelp
