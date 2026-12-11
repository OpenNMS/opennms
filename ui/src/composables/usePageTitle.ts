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


import {
  MaybeRefOrGetter,
  computed,
  getCurrentInstance,
  onActivated,
  onDeactivated,
  onScopeDispose,
  shallowRef,
  toValue,
  watch,
  watchEffect
} from 'vue'
import { Router } from 'vue-router'
import { formatPageTitle, routeTitle } from '@/lib/pageTitle'

interface PublishedName {
  owner: symbol
  name: string | null
  title: string | null
}

type Text = string | null | undefined

// Module-level, so the one title watcher sees what the current page published.
// Tagged with its publisher, so a page that unmounts after the next one has mounted
// can't clear the next page's name.
const published = shallowRef<PublishedName | null>(null)

/** The item name the current page put in the browser title, or null. */
export const pageItemName = computed<string | null>(() => published.value?.name ?? null)

/** The title the current page put in place of its route's title, or null. */
export const pageTitleOverride = computed<string | null>(() => published.value?.title ?? null)

/**
 * Puts the name of the item a page shows (a node label, a group name, ...) in front of the
 * route's title: 'router01 | Node Details | OpenNMS Web Console'. Return null or '' while the
 * name isn't known, or isn't the current route's item, and only the route's title shows.
 *
 * A route that serves more than one mode (create and edit) can pass a title, which replaces
 * the route's title while it isn't blank: 'Link Down | Edit Event Configuration | ...'.
 *
 * Call it once per page, in the setup of the route's own component: the last caller wins, so
 * a second caller, such as a shared child component, would replace the page's name. The name
 * is dropped when the page unmounts, and while KeepAlive keeps it hidden.
 */
export default function usePageTitle(itemName: MaybeRefOrGetter<Text>, title?: MaybeRefOrGetter<Text>): void {
  const owner = Symbol('usePageTitle')
  let shown = true

  const publish = (name: Text, pageTitle: Text) => {
    if (shown) {
      published.value = { owner, name: name?.trim() || null, title: pageTitle?.trim() || null }
    }
  }

  const release = () => {
    if (published.value?.owner === owner) {
      published.value = null
    }
  }

  watch([() => toValue(itemName), () => toValue(title)], ([name, pageTitle]) => {
    publish(name, pageTitle)
  }, { immediate: true })

  onScopeDispose(release)

  // Only pages get these hooks; outside a component (as in a plain effect scope) there are none.
  if (getCurrentInstance()) {
    onDeactivated(() => {
      shown = false
      release()
    })
    onActivated(() => {
      shown = true
      publish(toValue(itemName), toValue(title))
    })
  }
}

/**
 * Keeps document.title in step with the current route's title and the current page's item name.
 * Install once, in the main SPA; the menu app runs inside JSP pages, which set their own titles.
 * Runs after rendering, so an outgoing page's name is gone before the new title is written.
 */
export const installPageTitle = (router: Router) =>
  watchEffect(() => {
    document.title = formatPageTitle(pageItemName.value, pageTitleOverride.value ?? routeTitle(router.currentRoute.value))
  }, { flush: 'post' })
