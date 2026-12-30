<!--
Licensed to The OpenNMS Group, Inc (TOG) under one or more
contributor license agreements.  See the LICENSE.md file
distributed with this work for additional information
regarding copyright ownership.

TOG licenses this file to You under the GNU Affero General
Public License Version 3 (the "License") or (at your option)
any later version.  You may not use this file except in
compliance with the License.  You may obtain a copy of the
License at:

     https://www.gnu.org/licenses/agpl-3.0.txt

Unless required by applicable law or agreed to in writing,
software distributed under the License is distributed on an
"AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
either express or implied.  See the License for the specific
language governing permissions and limitations under the
License.
-->

<template>
  <div class="topology-page" :class="[store.isEditMode ? 'is-edit' : 'is-view', { 'is-dirty': isDirty }]">
    <div class="topology-toolbar">
      <div class="toolbar-start">
          <span class="topology-title">Topology (Preview)</span>
          <!-- View-source dimension (above Edit/View): Custom vs discovered.
               A compact menu button so the toolbar stays uncluttered and new
               providers slot in as submenus. Each choice navigates the route
               (/topology/:source), so every source stays bookmarkable. -->
          <OnmsButton
            variant="outlined"
            aria-haspopup="true"
            class="source-button"
            @click="sourceMenuRef?.toggle($event)"
          >
            <span>Source: {{ currentSourceShort }}</span>
            <OnmsIcon :icon="ExpandMore" />
          </OnmsButton>
          <OnmsTieredMenu ref="sourceMenuRef" :items="sourceMenuModel" />
          <!-- Custom-view management (hidden for read-only discovered sources). -->
          <template v-if="!isDiscovered">
            <OnmsSelect
              v-model="currentViewId"
              :options="store.catalog"
              option-label="name"
              option-value="id"
              placeholder="Select a view"
              class="view-chooser"
              aria-label="Choose a topology view"
            />
          </template>
          <template v-else>
            <!-- Variant picker: which representation of this discovered source
                 (Combined / a single protocol / OSPF-by-area). Bookmarkable
                 via ?variant=. -->
            <OnmsSelect
              v-if="variantOptions.length > 1"
              v-model="selectedVariant"
              :options="variantOptions"
              option-label="label"
              option-value="key"
              class="variant-chooser"
              aria-label="Topology representation"
            />
            <span class="discovered-hint">{{ discoveredHint }}</span>
          </template>
      </div>
      <div class="toolbar-controls">
          <!-- Search works in both kinds of view; what picking a result does
               differs (focus a neighborhood vs pan to the node). Focus and the
               Semantic Zoom Level below are discovered-only. -->
          <span class="topology-search-field">
            <OnmsIcon :icon="SearchIcon" class="topology-search-icon" />
            <OnmsAutoComplete
              v-model="searchModel"
              :suggestions="searchSuggestions"
              option-label="node.label"
              :complete-on-focus="true"
              placeholder="Nodes, IPs, categories"
              class="topology-search"
              :aria-label="hasFocus ? 'Focused nodes; type to search' : 'Search nodes'"
              @complete="onSearchComplete"
              @option-select="onSearchSelect"
            >
            <!-- A hit on an IP or a provider property is indistinguishable from
                 a label hit unless the matched value is shown. -->
            <template #option="{ option }">
              <span class="search-option">
                <span>{{ option.label }}</span>
                <span v-if="option.kind === 'category'" class="search-option-detail">
                  Category, {{ option.canvasIds.length }}
                  node{{ option.canvasIds.length === 1 ? '' : 's' }} here
                </span>
                <span v-else-if="option.matchedOn" class="search-option-detail">
                  {{ searchFieldLabel(option.matchedOn.key) }}: {{ option.matchedOn.value }}
                </span>
              </span>
            </template>
            </OnmsAutoComplete>
          </span>
          <template v-if="isDiscovered">
            <!-- Discovered graphs regenerate and cannot be edited. This keeps
                 what is on screen as a view that can be. -->
            <OnmsIconButton
              :icon="ContentCopy"
              title="Copy into a custom view"
              tooltip="Keep this graph, as laid out now, as an editable custom view"
              tooltip-position="bottom"
              variant="outlined"
              :disabled="store.isSaving || store.isDiscoveredLoading"
              @click="onSaveAsCustom"
            />
            <OnmsButton
              v-if="!hasFocus"
              label="Focus"
              variant="outlined"
              :disabled="selectedFocusable.length === 0"
              @click="focusOnSelection"
            />
            <span v-if="hasFocus" class="szl-control">
              <OnmsButton
                label="−"
                variant="outlined"
                :disabled="store.semanticZoomLevel <= 0"
                aria-label="Decrease zoom level"
                @click="stepSzl(-1)"
              />
              <span class="szl-value">{{ store.semanticZoomLevel }} hop{{ store.semanticZoomLevel === 1 ? '' : 's' }}</span>
              <OnmsButton
                label="+"
                variant="outlined"
                aria-label="Increase zoom level"
                @click="stepSzl(1)"
              />
              <OnmsButton label="Show all" variant="outlined" @click="showAll" />
            </span>
          </template>
          <OnmsIconButton
            :icon="RefreshIcon"
            :title="refreshLabel"
            :tooltip="refreshLabel"
            tooltip-position="bottom"
            :disabled="store.isDiscoveredLoading"
            variant="outlined"
            @click="onRefresh"
          />
          <!-- Sizes for every node and link live in a popover, not the bar. -->
          <OnmsIconButton
            :icon="Options"
            title="Appearance"
            tooltip="Node size and link width"
            tooltip-position="bottom"
            variant="outlined"
            aria-haspopup="true"
            :aria-expanded="appearanceOpen"
            @click="toggleAppearance($event)"
          />
          <OnmsPopover ref="appearanceRef" @hide="appearanceOpen = false">
            <TopologyAppearance />
          </OnmsPopover>
          <OnmsIconButton
            :icon="Fullscreen"
            title="Fit to view"
            tooltip="Fit to view"
            tooltip-position="left"
            variant="outlined"
            @click="canvasRef?.fit()"
          />
          <OnmsIconButton
            :icon="DownloadFile"
            title="Export PNG"
            tooltip="Export PNG"
            tooltip-position="left"
            variant="outlined"
            @click="onExport"
          />
          <!-- The view's own actions close the bar, set apart from the canvas
               controls: Save is pressed many times a session, the menu holds
               the less frequent New, Save As, Rename and Delete. -->
          <template v-if="!isDiscovered">
            <span class="toolbar-divider" aria-hidden="true" />
            <!-- Unsaved work shows as a red Save button; this says it to screen readers. -->
            <span v-if="isDirty" class="unsaved-badge" role="status">Unsaved changes</span>
            <OnmsIconButton
              :icon="SaveIcon"
              title="Save"
              :tooltip="isDirty ? 'Unsaved changes' : 'Save the view'"
              tooltip-position="left"
              variant="filled"
              :severity="isDirty ? 'danger' : 'primary'"
              :disabled="!canSave || store.isSaving"
              @click="onSave"
            />
            <OnmsIconButton
              :icon="MoreVert"
              title="View actions"
              tooltip="New, Save As, Rename, Delete"
              tooltip-position="left"
              variant="outlined"
              aria-haspopup="true"
              @click="viewMenuRef?.toggle($event)"
            />
            <OnmsTieredMenu ref="viewMenuRef" :items="viewMenuModel" />
          </template>
      </div>
    </div>

    <div class="topology-body">
      <!-- Palette is an Edit-mode tool (compose); hidden in View and for
           read-only discovered sources. -->
      <!-- One rail and one panel, on the left, in both modes. -->
      <TopologyToolStrip />
      <TopologySidePanel :canvas="canvasRef" />
      <div class="topology-canvas-wrap">
        <TopologyCanvas
          ref="canvasRef"
          class="topology-canvas-pane"
          @node-contextmenu="onNodeContextMenu"
          @clear-focus="showAll"
        />
        <!-- Many discovered sources (OSPF, IS-IS, Bridge, …) have no links
             unless that protocol was discovered; explain the empty canvas. -->
        <div v-if="discoveredEmpty" class="discovered-empty">
          <p>No discovered topology for <strong>{{ store.discoveredGraph?.label }}</strong>.</p>
          <p class="discovered-empty-hint">Nothing was found from current discovery data for this source.</p>
        </div>
        <div v-if="store.focusMissing" class="discovered-empty focus-missing">
          <p>
            {{ store.focusNodeIds.length > 1 ? 'None of the focused nodes are' : 'The focused node is not' }}
            part of <strong>{{ store.discoveredGraph?.label }}</strong>.
          </p>
          <p class="discovered-empty-hint">
            No links were discovered here. Try another topology above, which keeps the focus, or show this one whole.
          </p>
          <OnmsButton label="Show all" variant="outlined" @click="showAll" />
        </div>
        <!-- Large graphs are gated instead of rendered: the layout + first
             render are client-side and grow with node count, so past the
             threshold the user picks a focus (small, fast) or opts in. -->
        <div v-if="isLargeGraphGated" class="large-graph-gate">
          <p>
            <strong>{{ store.discoveredGraph?.label }}</strong> has
            {{ discoveredNodeCount.toLocaleString() }} nodes and
            {{ (store.discoveredGraph?.links.length ?? 0).toLocaleString() }} links.
          </p>
          <p class="discovered-empty-hint">
            Laying out a graph this large can take a long time in the browser.
            Start from a single node's neighborhood instead, either the most
            connected one below or any node via <em>Search nodes</em> above.
          </p>
          <div class="large-graph-gate-actions">
            <OnmsButton
              v-if="suggestedAnchor"
              :label="`Start focus at ${suggestedAnchor.label}`"
              @click="focusSuggestedAnchor"
            />
            <OnmsButton
              :label="`Render all ${discoveredNodeCount.toLocaleString()} nodes`"
              variant="outlined"
              @click="renderAllAnyway"
            />
          </div>
        </div>
      </div>
    </div>

    <!-- Bottom Explore panel: tables for the view, tied to selection. -->
    <TopologyExplorePanel @select="onExploreSelect" />

    <OnmsContextMenu ref="nodeMenuRef" :items="nodeMenuItems" />
    <ViewNameDialog
      v-model:visible="nameDialogVisible"
      :title="nameDialogConfig.title"
      :action-label="nameDialogConfig.actionLabel"
      :initial-name="nameDialogConfig.initialName"
      :taken-names="nameDialogTaken"
      @submit="onNameSubmit"
    />

    <OnmsConfirmationDialog
      :visible="discardDialogVisible"
      title="Unsaved changes"
      :action-button-text="'Discard'"
      cancel-button-text="Keep editing"
      @ok="answerDiscard(true)"
      @cancel="answerDiscard(false)"
    >
      <template #content>
        This view has unsaved changes. Discard them?
      </template>
    </OnmsConfirmationDialog>

    <OnmsConfirmationDialog
      :visible="deleteDialogVisible"
      title="Delete view"
      :action-button-text="'Delete'"
      cancel-button-text="Cancel"
      @ok="confirmDelete"
      @cancel="cancelDelete"
    >
      <template #content>
        Delete view "{{ pendingDelete?.name }}"? This cannot be undone.
      </template>
    </OnmsConfirmationDialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  OnmsAutoComplete,
  OnmsButton,
  OnmsConfirmationDialog,
  OnmsContextMenu,
  OnmsIcon,
  OnmsIconButton,
  OnmsPopover,
  OnmsSelect,
  OnmsTieredMenu,
  useOnmsToast
} from '@opennms/onms-ui'
import type { OnmsMenuItem } from '@opennms/onms-ui'
import type { SourceGroup } from '@/lib/topology/sources'
import { PLACED_PREFIX } from '@/lib/topology/nodeIds'
import ExpandMore from '@opennms/onms-ui/icons/navigation/ExpandMore.vue'
import MoreVert from '@opennms/onms-ui/icons/navigation/MoreVert.vue'
import SaveIcon from '@opennms/onms-ui/icons/action/Save.vue'
import RefreshIcon from '@opennms/onms-ui/icons/navigation/Refresh.vue'
import Fullscreen from '@opennms/onms-ui/icons/navigation/Fullscreen.vue'
import DownloadFile from '@opennms/onms-ui/icons/action/DownloadFile.vue'
import Options from '@opennms/onms-ui/icons/action/Options.vue'
import SearchIcon from '@opennms/onms-ui/icons/action/Search.vue'
import ContentCopy from '@opennms/onms-ui/icons/action/ContentCopy.vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import usePageTitle from '@/composables/usePageTitle'
import TopologyCanvas from '@/components/Topology/TopologyCanvas.vue'
import TopologyToolStrip from '@/components/Topology/TopologyToolStrip.vue'
import TopologySidePanel from '@/components/Topology/TopologySidePanel.vue'
import TopologyAppearance from '@/components/Topology/TopologyAppearance.vue'
import TopologyExplorePanel from '@/components/Topology/TopologyExplorePanel.vue'
import ViewNameDialog from '@/components/Topology/ViewNameDialog.vue'
import { useTopologyStore } from '@/stores/topologyStore'
import {
  CUSTOM_SOURCE_SLUG,
  isDiscoveredSlug,
  sourceForSlug,
  variantForKey,
  graphSourceFor
} from '@/lib/topology/sources'
import { focusIdsForNodes, highestDegreeVertexId, nodeIdsForFocus } from '@/lib/topology/focus'
import { searchFieldLabel, searchTopology, type SearchMatch } from '@/components/Topology/search'
import type { CanvasNode } from '@/types/topology'
import { nodeActionLinks } from '@/components/Topology/nodeActions'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import { pickerLocation } from '@/lib/resourceGraphLinks'

const store = useTopologyStore()
const { showToast } = useOnmsToast()
const route = useRoute()
const router = useRouter()

const canvasRef = ref<InstanceType<typeof TopologyCanvas> | null>(null)

// View-source dimension (the route's :source param). 'custom' is the
// hand-composed catalog; the rest are discovered (read-only) topologies.
const sourceSlug = computed<string>(() => (route.params.source as string) || CUSTOM_SOURCE_SLUG)
// Only the custom view the URL names, as loadFromRoute reads it: on a discovered source, or
// while another view loads, the store still names the last custom view.
usePageTitle(() => {
  const name = store.currentView?.name
  const wanted = (route.query.view as string) || 'Default'

  return sourceSlug.value === CUSTOM_SOURCE_SLUG && name === wanted ? name : null
})
const isDiscovered = computed<boolean>(() => isDiscoveredSlug(store.topologySources, sourceSlug.value))

const currentSource = computed(() => sourceForSlug(store.topologySources, sourceSlug.value))

// The focus as a query for another discovered graph: by node id, since canvas ids
// differ between graphs. Focus vertices with no node behind them stay behind.
const carriedFocus = (): Record<string, string> => {
  const nodeIds = nodeIdsForFocus(store.discoveredGraph, store.focusNodeIds)
  return nodeIds.length > 0 ? { nodes: nodeIds.join(','), szl: String(store.semanticZoomLevel) } : {}
}

// Navigate to a source via the route so every source stays bookmarkable.
// The query is rebuilt, which resets the variant to the group's default.
// The route-update guard asks about unsaved changes on the way.
const goToSource = (slug: string) => {
  if (slug !== sourceSlug.value) {
    const query = isDiscoveredSlug(store.topologySources, slug) ? carriedFocus() : {}
    router.push({ name: 'Topology', params: { source: slug }, query })
  }
}

// Compact label for the source button.
const currentSourceShort = computed<string>(() => currentSource.value?.label ?? 'Custom')

// --- Discovered-source variant (representation) ----------------------------
// The variant (Combined / a single protocol / OSPF-by-area …) is a bookmarkable
// `?variant=<key>` query; absent => the group's default (variants[0]).
const variantKey = computed<string | undefined>(() => {
  const v = route.query.variant
  return typeof v === 'string' ? v : undefined
})
const variantOptions = computed(() => currentSource.value?.variants ?? [])
const selectedVariant = computed<string>({
  get: () => variantForKey(currentSource.value, variantKey.value)?.key ?? '',
  set: (key) => {
    const variants = currentSource.value?.variants
    if (!variants) {
      return
    }
    // Clean URL for the default variant; explicit ?variant otherwise.
    const query = { ...(key === variants[0].key ? {} : { variant: key }), ...carriedFocus() }
    router.push({ name: 'Topology', params: { source: sourceSlug.value }, query })
  }
})

// Grouped source menu: Custom as a leaf, discovered sources under a submenu
// (new providers slot in as further submenus). Each command navigates the
// route. The active source is marked.
const viewMenuRef = ref<{ toggle: (event: Event) => void } | null>(null)
const viewMenuModel = computed<OnmsMenuItem[]>(() => [
  { label: 'New', command: onNew },
  { label: 'Save As', disabled: store.isSaving, command: onSaveAs },
  { label: 'Rename', disabled: !store.currentView, command: onRename },
  { separator: true },
  { label: 'Delete', disabled: !canDelete.value, class: 'view-item-danger', command: onDelete }
])

const sourceMenuRef = ref<{ toggle: (event: Event) => void } | null>(null)
const sourceMenuModel = computed<OnmsMenuItem[]>(() => {
  const item = (slug: string, label: string): OnmsMenuItem => ({
    label,
    class: slug === sourceSlug.value ? 'source-item-active' : undefined,
    command: () => goToSource(slug)
  })
  // Headings split on how the topology came to exist. A heading with nothing
  // under it is dropped rather than rendered empty, since the container list is
  // whatever the server happens to serve.
  const group = (g: SourceGroup) => store.topologySources
    .filter(s => s.group === g)
    .map(s => item(s.slug, s.label))
  const heading = (label: string, items: OnmsMenuItem[]) =>
    items.length > 0 ? [{ label, items }] : []
  return [
    item(CUSTOM_SOURCE_SLUG, 'Custom Topologies'),
    ...heading('Discovered Topologies', group('discovered')),
    ...heading('Derived Topologies', group('derived'))
  ]
})

const discoveredHint = computed<string>(() => {
  if (store.isDiscoveredLoading) {
    return 'Loading…'
  }
  if (store.discoveredError) {
    return 'Load failed'
  }
  return 'read-only'
})

// A discovered source that loaded successfully but has no vertices.
const discoveredEmpty = computed<boolean>(
  () =>
    isDiscovered.value &&
    !store.isDiscoveredLoading &&
    !store.discoveredError &&
    !!store.discoveredGraph &&
    store.discoveredGraph.nodes.length === 0
)

// --- Large-graph gate -------------------------------------------------------
// Fetching a big discovered graph is cheap (the server serves a cached,
// pre-built graph; ~0.8 MB per 2000 nodes); LAYING IT OUT and rendering it is
// the expensive, client-side part. Above this node count we hold the render
// and let the user either focus on a neighborhood (rendering just the focus
// subgraph, which is fast at any inventory size) or explicitly opt in.
const discoveredNodeCount = computed<number>(() => store.discoveredNodeCount)
const isLargeGraphGated = computed<boolean>(() => store.isLargeGraphGated)
const renderAllAnyway = () => {
  store.acceptRenderAll()
  renderDiscovered()
}

// The gate's default way in: the most-connected vertex, so the user gets a
// useful neighborhood without having to guess a name to search for. Degree is
// a single pass over links; it's the layout the gate is deferring, not the
// fetch, so the graph is already in hand.
const suggestedAnchor = computed<{ id: string, label: string } | null>(() => {
  const graph = store.discoveredGraph
  if (!graph) {
    return null
  }
  const id = highestDegreeVertexId(graph)
  const node = graph.nodes.find(n => n.id === id)
  return id && node ? { id, label: node.label } : null
})

const focusSuggestedAnchor = () => {
  if (suggestedAnchor.value) {
    navFocus(suggestedAnchor.value.id, SZL_DEFAULT)
  }
}

// Right-click a node -> context menu of node-data cross-links (Node Details,
// Resource Graphs, Events, Alarms), plus "Set as focus point" in discovered
// views. Built per-click for the targeted node.
const nodeMenuRef = ref<{ show: (event: Event) => void } | null>(null)
const nodeMenuItems = ref<OnmsMenuItem[]>([])

const onNodeContextMenu = (payload: { event: MouseEvent; nodeId: number | null; nodeKey: string }) => {
  const { event, nodeId, nodeKey } = payload
  const items: OnmsMenuItem[] = []
  if (nodeId != null) {
    const graphsHref = router.resolve(pickerLocation(String(nodeId))).href
    for (const link of nodeActionLinks(nodeId, router.resolve(nodeDetailsRoute(nodeId)).href, graphsHref)) {
      items.push({ label: link.label, command: () => window.open(link.url, '_blank', 'noopener') })
    }
  }
  if (isDiscovered.value) {
    if (items.length) {
      items.push({ separator: true })
    }
    // Through the URL like every other way of focusing, or a reload loses it.
    const focused = store.focusNodeIds
    items.push({ label: 'Set as focus point', command: () => navFocus(nodeKey, store.semanticZoomLevel) })
    if (focused.length > 0 && !focused.includes(nodeKey)) {
      items.push({ label: 'Add to focus', command: () => navFocus([...focused, nodeKey], store.semanticZoomLevel) })
    }
    if (focused.length > 1 && focused.includes(nodeKey)) {
      items.push({
        label: 'Remove from focus',
        command: () => navFocus(focused.filter(id => id !== nodeKey), store.semanticZoomLevel)
      })
    }
  }
  if (items.length === 0) {
    return
  }
  nodeMenuItems.value = items
  nodeMenuRef.value?.show(event)
}

// Load whatever the route's :source points at -- the custom catalog or a
// discovered topology. Re-runs whenever the source changes.
const loadSource = async (): Promise<void> => {
  const option = sourceForSlug(store.topologySources, sourceSlug.value)
  if (!option) {
    // Unknown source -> fall back to custom.
    router.replace({ name: 'Topology', params: { source: CUSTOM_SOURCE_SLUG }})
    return
  }
  if (option.kind === 'discovered') {
    // Discovered topologies are read-only; force View mode and load the graph
    // for the selected variant (or the group's default).
    store.setEditMode(false)
    const gs = graphSourceFor(option, variantKey.value)
    const graph = gs ? await store.loadDiscoveredSource(gs) : false
    if (graph && store.discoveredGraph) {
      applyRouteFocus() // restore focus/SZL from the URL before the first render
      renderDiscovered()
      store.refreshStatus()
    } else {
      showToast({
        message: `Could not load ${option.label}.`,
        severity: 'error',
        timeout: 5000
      })
    }
    return
  }
  // Custom source: clear any discovered graph, load the catalog + the ?view=.
  // force=true so the custom view re-renders even when currentView already names
  // it (the canvas was showing a discovered graph until now).
  store.clearDiscovered()
  await store.refreshCatalog()
  await loadFromRoute(true)
}

// Discovered graph structure only changes when enlinkd rescans, which defaults
// to daily, so it is refetched on demand rather than polled. Reusing loadSource
// keeps focus and SZL, which live in the URL and are reapplied there.
// Custom views keep the status-only label: their structure is user-authored,
// so there is nothing to refetch.
const refreshLabel = computed<string>(() => (isDiscovered.value ? 'Refresh Graph' : 'Refresh status'))

const onRefresh = async (): Promise<void> => {
  if (isDiscovered.value) {
    await loadSource()
    return
  }
  await store.refreshStatus()
}

onMounted(async () => {
  await store.loadGraphContainers()
  await loadSource()
})

// React to source or variant changes (selector, deep link, back/forward).
// One watcher over both so a group switch (which changes the slug and clears
// the variant in the same tick) reloads only once. loadSource handles the
// custom vs discovered branch; ?view= changes on custom are handled separately.
watch([sourceSlug, variantKey], () => loadSource())

// --- Discovered-view focus + Semantic Zoom Level ---------------------------

// Render the discovered graph, reduced to the focus nodes + SZL hops when a
// focus is set (else the whole graph). Re-runs the auto-layout each time.
const renderDiscovered = () => {
  if (!store.discoveredGraph) {
    return
  }
  // Gated: clear the canvas (a previous variant may still be mounted) and let
  // the overlay take over. Focusing or "Render all" re-enters below.
  if (isLargeGraphGated.value) {
    canvasRef.value?.loadDiscoveredGraph({ ...store.discoveredGraph, nodes: [], links: [] })
    return
  }
  // Empty when the focus is not in this graph; the notice explains why.
  canvasRef.value?.loadDiscoveredGraph(store.renderedGraph ?? store.discoveredGraph)
}

// Focus + SZL live in the URL (?focus=<canvasId>&szl=<hops>, focus repeated for
// each focus node) so a focused discovered view is shareable/bookmarkable, like
// ?view= and ?variant=. The URL is the source of truth: the controls navigate,
// a watcher mirrors the query into the store, and the store drives the render below.
const SZL_DEFAULT = 2 // matches the store's initial semanticZoomLevel
// ?nodes=<id>,<id> is the same focus by OpenNMS node id, resolved against the loaded graph:
// what links from other pages and a focus carried between topologies write, as neither
// knows the graph's canvas ids.
const routeFocus = computed<string[]>(() => {
  const strings = (value: unknown) => [value].flat().filter((f): f is string => typeof f === 'string' && f.length > 0)
  const nodeIds = strings(route.query.nodes).flatMap(list => list.split(',')).filter(id => /^\d+$/.test(id))
  return [...strings(route.query.focus), ...focusIdsForNodes(store.discoveredGraph, nodeIds.map(Number))]
})
const hasFocus = computed<boolean>(() => store.focusNodeIds.length > 0)
const routeSzl = computed<number | null>(() => {
  const s = route.query.szl
  if (typeof s !== 'string') {
    return null
  }
  const n = Number(s)
  return Number.isFinite(n) ? n : null
})

// Mirror the URL focus/SZL into the store. Idempotent: the store setters no-op
// on an unchanged value, so this can't loop with the navigation below.
const applyRouteFocus = () => {
  store.setFocusNodes(routeFocus.value)
  store.setSemanticZoomLevel(routeSzl.value ?? SZL_DEFAULT)
}

// Navigate focus/SZL into the URL. szl only travels alongside a focus (it has
// no effect without one). replace (not push) keeps back/forward uncluttered.
const navFocus = (focus: string | readonly string[] | null, szl: number) => {
  const query: Record<string, string | string[]> = { ...(route.query as Record<string, string | string[]>) }
  delete query.nodes // folded into focus from here on
  const ids = [focus ?? []].flat()
  if (ids.length > 0) {
    // One id stays a plain ?focus=<id> rather than a one-element list.
    query.focus = ids.length === 1 ? ids[0] : ids
    query.szl = String(szl)
  } else {
    delete query.focus
    delete query.szl
  }
  router.replace({ name: 'Topology', params: { source: sourceSlug.value }, query })
}

// The selected nodes of the graph on screen: what the Focus action would focus.
const selectedFocusable = computed<string[]>(() => {
  const nodeIds = new Set(store.renderedGraph?.nodes.map(n => n.id) ?? [])
  return store.selectedIds.filter(id => nodeIds.has(id))
})
const focusOnSelection = () => {
  if (selectedFocusable.value.length > 0) {
    navFocus(selectedFocusable.value, store.semanticZoomLevel)
  }
}
const showAll = () => navFocus(null, store.semanticZoomLevel)

// Export the current map as a PNG. The file name reflects the open view
// (custom) or the source/variant (discovered); the canvas appends ".png".
// Node-size slider <-> store (clamped in the store setter).
const appearanceRef = ref<{ toggle: (event: Event) => void } | null>(null)
const appearanceOpen = ref(false)
const toggleAppearance = (event: Event) => {
  appearanceOpen.value = !appearanceOpen.value
  appearanceRef.value?.toggle(event)
}

// Explore-panel row -> select that node on the canvas (or clear to "show all").
const onExploreSelect = (placedId: string | null) => {
  if (placedId) {
    store.selectOnly(placedId)
  } else {
    store.clearSelection()
  }
}

const onExport = () => {
  const base = isDiscovered.value
    ? `topology-${sourceSlug.value}${variantKey.value ? '-' + variantKey.value : ''}`
    : `topology-${store.currentView?.name ?? 'view'}`
  void Promise.resolve(canvasRef.value?.exportImage(base.replace(/[^\w.-]+/g, '-'))).then((result) => {
    if (result === 'map-omitted' || result === 'map-partial') {
      showToast({
        message: result === 'map-omitted'
          ? 'Exported without the map: its tiles could not be copied from the tile server.'
          : 'Exported with part of the map missing: some tiles could not be copied from the tile server.',
        severity: 'warn',
        timeout: 6000
      })
    }
  })
}
const stepSzl = (delta: number) =>
  navFocus(store.focusNodeIds, Math.max(0, Math.min(10, store.semanticZoomLevel + delta)))

// --- Search -> focus -------------------------------------------------------
// Find a node by label or node id in a large discovered graph and focus it.
// Purely client-side over the already-loaded full graph (store.discoveredGraph
// is the whole graph; the focus reduction happens only at render). Selecting a
// result focuses it via the same URL navigation, so the focused view stays
// shareable.
const SEARCH_LIMIT = 12
const searchModel = ref<SearchMatch | string>('')
const searchSuggestions = ref<SearchMatch[]>([])

// Which node set the store's category map was loaded for, so a repeat search
// does not refetch and a changed set does. Keyed on the ids rather than on the
// source: keying on the view meant a node added afterwards never got its
// categories, and two unsaved views shared one key. Cleared on failure so a
// transient error is retried rather than cached as "loaded".
let categoriesLoadedFor: string | null = null

// Monotonic, so a slow query's results cannot land on top of a newer one's.
let searchGeneration = 0

// A custom view's nodes live in the canvas's own graph, not the store, which
// only tracks their ids; serialize is the existing way to read them out. Cheap
// enough per keystroke at the size a hand-built view reaches.
const searchableNodes = (): CanvasNode[] =>
  isDiscovered.value
    ? store.discoveredGraph?.nodes ?? []
    : canvasRef.value?.serialize().nodes ?? []

// One key per graph so switching source or view refetches, and a repeat search
// on the same graph does not.
const categoryCacheKey = (ids: number[]): string => ids.join(',')

// The in-flight fetch, so keystrokes arriving while one is running await it
// rather than starting their own. The previous version claimed the cache key
// before awaiting, which deduped but cached a failure forever.
let categoriesInFlight: { key: string, promise: Promise<void> } | null = null

const loadCategories = async (nodes: CanvasNode[]): Promise<void> => {
  const ids = nodes.map(n => n.nodeId).filter((id): id is number => id != null)
  const key = categoryCacheKey(ids)
  if (categoriesLoadedFor === key) {
    return
  }
  if (categoriesInFlight?.key === key) {
    return categoriesInFlight.promise
  }
  const promise = store.loadNodeCategories(ids)
    .then(() => {
      categoriesLoadedFor = key
    })
    .catch(() => {
      categoriesLoadedFor = null // retry next time rather than cache the failure
    })
    .finally(() => {
      if (categoriesInFlight?.key === key) {
        categoriesInFlight = null
      }
    })
  categoriesInFlight = { key, promise }
  return promise
}

// What the box reads while several nodes are focused ("core-01 + 2 more"), and those nodes.
// Opening the box on that text lists them: searching for it would find nothing.
let focusSummary: { text: string, matches: SearchMatch[] } | null = null

const onSearchComplete = async (query: string) => {
  const generation = ++searchGeneration
  if (focusSummary !== null && query === focusSummary.text) {
    searchSuggestions.value = focusSummary.matches
    return
  }
  const nodes = searchableNodes()
  // Show node hits immediately; categories fill in when the fetch lands.
  searchSuggestions.value = searchTopology(nodes, store.nodeCategories, query, SEARCH_LIMIT)
  await loadCategories(nodes)
  // A newer keystroke started while this fetch was in flight, so its results,
  // not these, are what the box is showing.
  if (generation !== searchGeneration) {
    return
  }
  searchSuggestions.value = searchTopology(nodes, store.nodeCategories, query, SEARCH_LIMIT)
}

// The seam types the selected option as unknown (it has no view of the
// suggestion shape); these come straight from searchSuggestions.
const onSearchSelect = (selected: unknown) => {
  const match = selected as SearchMatch | undefined
  if (match?.kind === 'category') {
    // Selecting the members highlights them on the canvas and narrows the
    // Explore panel; focus stays where it was, since a category is not a place.
    store.selectMany(match.canvasIds)
    searchModel.value = ''
    return
  }
  const id = match?.node.id
  if (id) {
    if (isDiscovered.value) {
      // The field is left alone: the focus watcher below fills it with the
      // focused node, which is what makes the hop count mean something.
      navFocus(id, store.semanticZoomLevel)
      return
    }
    // No focus/SZL on a custom view: every node is already placed, so finding
    // one means selecting it and bringing the camera to it.
    store.selectOnly(id)
    canvasRef.value?.centerOnNode(id)
  }
  searchModel.value = ''
}

/**
 * Show whatever is focused, so the hop stepper reads as "2 hops from this node".
 * Driven from the focus, not the select handler, so it holds however it was set.
 */
watch(
  [() => store.focusNodeIds, () => store.discoveredGraph],
  ([focusIds]) => {
    const focusId = focusIds[0]
    focusSummary = null
    if (!isDiscovered.value || !focusId) {
      searchModel.value = ''
      return
    }
    const nodes = searchableNodes()
    const node = nodes.find(n => n.id === focusId)
    // Fall back to the id: better than an empty box implying no focus at all.
    const first = node?.label ?? focusId
    if (focusIds.length === 1) {
      searchModel.value = first
      return
    }
    const text = `${first} + ${focusIds.length - 1} more`
    const focused = nodes.filter(n => focusIds.includes(n.id))
    focusSummary = { text, matches: focused.map(n => ({ kind: 'node' as const, label: n.label, node: n })) }
    searchModel.value = text
  },
  { immediate: true }
)

// URL focus/SZL changed (a control click, a deep link, or back/forward) -> store.
watch([routeFocus, routeSzl], () => {
  if (isDiscovered.value) {
    applyRouteFocus()
  }
})

// Re-render the focused subgraph when focus or the zoom level changes.
watch(
  () => [store.focusNodeIds, store.semanticZoomLevel],
  () => {
    if (isDiscovered.value) {
      renderDiscovered()
    }
  }
)

// React to ?view= changes -- custom source only (discovered has no views).
// The loadFromRoute guard makes our own syncRouteToView writes no-ops here.
watch(
  () => route.query.view,
  () => {
    if (!isDiscovered.value) {
      loadFromRoute()
    }
  }
)

// Status auto-refresh: poll in View mode, frozen in Edit mode (so the
// canvas doesn't repaint while arranging). The manual "Refresh status"
// button works in either mode.
const STATUS_INTERVAL_MS = 30000
let statusTimer: ReturnType<typeof setInterval> | null = null

const stopPolling = () => {
  if (statusTimer !== null) {
    clearInterval(statusTimer)
    statusTimer = null
  }
}

watch(
  () => store.isEditMode,
  (editMode) => {
    stopPolling()
    if (!editMode) {
      // Entering View mode: drop any in-flight edge-draw (an Edit-only tool),
      // then refresh status now and on an interval.
      store.setLinkDrawMode(false)
      store.refreshStatus()
      statusTimer = setInterval(() => store.refreshStatus(), STATUS_INTERVAL_MS)
    }
  },
  { immediate: true }
)

onBeforeUnmount(stopPolling)

const canSave = computed<boolean>(
  () => !!store.currentView && !store.isSaving && (store.currentView?.name?.trim().length ?? 0) > 0
)

// Delete acts on a saved view, but never the seeded 'Default' baseline.
const canDelete = computed<boolean>(
  () => !!store.currentView?.id && store.currentView?.name !== 'Default'
)

// The chooser's selection mirrors the open view; picking another loads it.
const currentViewId = computed<string | null>({
  get: () => store.currentView?.id ?? null,
  set: (id) => {
    if (id && id !== store.currentView?.id) {
      void confirmDiscard().then((ok) => {
        if (ok) {
          openIntoCanvas(id)
        }
      })
    }
  }
})

// --- Unsaved changes ---------------------------------------------------------
// The view as it would be saved, minus the viewport, which is not a change.
// Compared as a string against what was last loaded or saved, on every
// canvas command and store-side edit, a beat after the last one.
const snapshotNow = (): string => {
  const canvas = canvasRef.value?.serialize()
  return JSON.stringify({
    name: store.currentView?.name ?? null,
    nodes: canvas?.nodes ?? [],
    links: canvas?.links ?? [],
    labels: store.labels,
    shapes: store.shapes,
    background: store.background ?? null,
    style: store.viewStyle ?? null
  })
}

const savedSnapshot = ref<string | null>(null)
const liveSnapshot = ref<string | null>(null)

const markSaved = () => {
  savedSnapshot.value = snapshotNow()
  liveSnapshot.value = savedSnapshot.value
}

// A different view in the store is a new baseline: opened, created or saved
// under a new name. A rename keeps the id and so stays a change. Runs after
// the synchronous load that follows an open, so the canvas is already there.
watch(
  () => [store.currentView?.id ?? null, store.currentView === null] as const,
  () => markSaved()
)

let snapshotTimer: ReturnType<typeof setTimeout> | null = null
watch(
  [
    () => canvasRef.value?.changeVersion,
    () => store.labels,
    () => store.shapes,
    () => store.background,
    () => store.viewStyle,
    () => store.currentView?.name
  ],
  () => {
    if (snapshotTimer) {
      clearTimeout(snapshotTimer)
    }
    snapshotTimer = setTimeout(() => {
      snapshotTimer = null
      liveSnapshot.value = snapshotNow()
    }, 150)
  },
  { deep: true }
)

// Picking a label, link or box while the palette is showing lands on its
// details, since those are edited there. Picking a node does not: while
// placing nodes, every nudge of one selects it, and the palette must stay.
// A collapsed panel stays collapsed and the rail shows a dot instead.
watch(
  () => store.selectedIds,
  (ids) => {
    if (ids.length > 0 && store.sidePanel === 'palette' && ids.some(id => !id.startsWith(PLACED_PREFIX))) {
      store.setSidePanel('details')
    }
  }
)

const isDirty = computed<boolean>(
  () => !isDiscovered.value && savedSnapshot.value !== null && liveSnapshot.value !== savedSnapshot.value
)

// The guards cannot wait for the debounce: an edit made a moment before a
// view pick or a tab close must still count.
const isDirtyNow = (): boolean =>
  !isDiscovered.value && savedSnapshot.value !== null && snapshotNow() !== savedSnapshot.value

// Resolves true when it is fine to drop the open view: nothing unsaved, or
// the user chose Discard in the dialog. One question at a time; a second
// caller while it is open gets the same answer.
const discardDialogVisible = ref(false)
let discardResolvers: Array<(ok: boolean) => void> = []

const confirmDiscard = (): Promise<boolean> => {
  if (!isDirtyNow()) {
    return Promise.resolve(true)
  }
  discardDialogVisible.value = true
  return new Promise(resolve => discardResolvers.push(resolve))
}

const answerDiscard = (ok: boolean) => {
  discardDialogVisible.value = false
  const resolvers = discardResolvers
  discardResolvers = []
  resolvers.forEach(resolve => resolve(ok))
}

onBeforeRouteLeave(() => confirmDiscard())
// A source change stays on this route, so the leave guard never sees it;
// browser back and forward arrive this way.
onBeforeRouteUpdate((to, from) => (to.params.source === from.params.source ? true : confirmDiscard()))

const onBeforeUnload = (event: BeforeUnloadEvent) => {
  if (isDirtyNow()) {
    event.preventDefault()
    event.returnValue = ''
  }
}
onMounted(() => window.addEventListener('beforeunload', onBeforeUnload))
onBeforeUnmount(() => window.removeEventListener('beforeunload', onBeforeUnload))

const saveCurrent = async (): Promise<boolean> => {
  const snapshot = canvasRef.value?.serialize()
  if (!snapshot) {
    return false
  }
  const ok = await store.saveCurrentView(snapshot)
  if (ok) {
    markSaved()
  }
  showToast(
    ok
      ? { message: `View "${store.currentView?.name}" saved`, severity: 'success', timeout: 3000 }
      : { message: 'Could not save the view.', severity: 'error', timeout: 5000 }
  )
  return ok
}

// Reflect the open view into the URL as ?view=<name> (bookmarkable). Guarded
// so it only writes when the value actually changes.
const syncRouteToView = () => {
  const name = store.currentView?.name
  const source = (route.params.source as string) || 'custom'
  if (name && route.query.view !== name) {
    router.replace({ name: 'Topology', params: { source }, query: { ...route.query, view: name }})
  }
}

// Load whatever ?view= names (or Default). The "already showing it" short-circuit
// avoids reloading on our own syncRouteToView writes -- but it must be bypassed
// when arriving from a discovered source, where currentView still names the last
// custom view even though the canvas is showing the discovered graph. Callers on
// a source switch pass force=true so the custom view actually re-renders.
const loadFromRoute = async (force = false): Promise<void> => {
  const wanted = (route.query.view as string) || 'Default'
  if (!force && store.currentView?.id && store.currentView.name === wanted) {
    return
  }
  const match = store.catalog.find(v => v.name === wanted)
  if (match) {
    await openIntoCanvas(match.id)
  } else {
    if (wanted !== 'Default') {
      showToast({ message: `View "${wanted}" not found`, severity: 'warn', timeout: 4000 })
    }
    await loadDefault()
  }
}

// Load a saved view by id into the canvas. No toast (used by the chooser,
// the initial route load, and after a delete).
const openIntoCanvas = async (id: string): Promise<boolean> => {
  const view = await store.openView(id)
  if (!view) {
    showToast({ message: 'Could not load the view.', severity: 'error', timeout: 5000 })
    return false
  }
  canvasRef.value?.loadView(view)
  markSaved()
  syncRouteToView()
  return true
}

// Land on the seeded 'Default' view if present, else a blank canvas.
const loadDefault = async (): Promise<void> => {
  const def = store.catalog.find(v => v.name === 'Default')
  if (def) {
    await openIntoCanvas(def.id)
  } else {
    store.newView()
    if (store.currentView) {
      canvasRef.value?.loadView(store.currentView)
    }
    markSaved()
    syncRouteToView()
  }
}

const onSave = () => saveCurrent()

// New, Save As and Rename all ask for one view name under the same rules, so
// they share a single dialog. The mode decides the wording, what the field is
// seeded with, and what the answer does.
type NameDialogMode = 'new' | 'saveAs' | 'rename' | 'adoptDiscovered'

const nameDialogVisible = ref(false)
const nameDialogMode = ref<NameDialogMode>('new')

const nameDialogConfig = computed(() => {
  const current = store.currentView?.name ?? ''
  switch (nameDialogMode.value) {
    case 'saveAs':
      return { title: 'Save view as', actionLabel: 'Save', initialName: current }
    case 'rename':
      return { title: 'Rename view', actionLabel: 'Rename', initialName: current }
    case 'adoptDiscovered':
      return {
        title: 'Copy into a custom view',
        actionLabel: 'Save',
        initialName: currentSourceShort.value
      }
    default:
      return { title: 'New view', actionLabel: 'Create', initialName: '' }
  }
})

// View names are unique in the catalog, and the dialog blocks a known collision
// rather than letting a doomed request through. Save As must create a new entry,
// so the open view's own name is a conflict; Rename may keep it, where an
// unchanged name is a no-op.
const nameDialogTaken = computed(() => {
  const names = store.catalog.map(v => v.name)
  return nameDialogMode.value === 'rename'
    ? names.filter(name => name !== store.currentView?.name)
    : names
})

const openNameDialog = (mode: NameDialogMode) => {
  nameDialogMode.value = mode
  nameDialogVisible.value = true
}

const onNew = async () => {
  if (await confirmDiscard()) {
    openNameDialog('new')
  }
}

const onSaveAsCustom = () => openNameDialog('adoptDiscovered')

const onSaveAs = () => {
  if (store.currentView) {
    openNameDialog('saveAs')
  }
}

const onRename = () => {
  if (store.currentView) {
    openNameDialog('rename')
  }
}

const onNameSubmit = async (name: string) => {
  switch (nameDialogMode.value) {
    case 'saveAs':
      await saveViewAs(name)
      break
    case 'rename':
      await renameCurrentView(name)
      break
    case 'adoptDiscovered':
      await saveDiscoveredAsCustom(name)
      break
    default:
      await createView(name)
  }
}

const createView = async (name: string) => {
  store.newView()
  store.renameCurrent(name)
  store.setEditMode(true)
  if (store.currentView) {
    canvasRef.value?.loadView(store.currentView)
  }
  markSaved()
  await saveCurrent()
  syncRouteToView()
}

/**
 * Keep the discovered graph as it stands as an editable view. What is on screen
 * is what is kept: a discovered container here runs to thousands of vertices,
 * and the focused subgraph is both what the operator means and what a canvas
 * can carry.
 */
const saveDiscoveredAsCustom = async (name: string) => {
  const snapshot = canvasRef.value?.serialize()
  if (!snapshot) {
    return
  }
  const ok = await store.saveDiscoveredAsView(name, snapshot)
  showToast(
    ok
      ? { message: `View "${name}" saved`, severity: 'success', timeout: 3000 }
      : { message: 'Could not save the view; the name may already be in use.', severity: 'error', timeout: 5000 }
  )
  if (ok) {
    // Straight into the copy, in Edit mode with the palette up: this is only
    // ever pressed by someone who wants to start moving things. Set here
    // rather than by setEditMode's rule, which does not run on a discovered source.
    store.setEditMode(true)
    store.setSidePanel('palette')
    router.push({
      name: 'Topology',
      params: { source: CUSTOM_SOURCE_SLUG },
      query: { view: name }
    })
  }
}

const saveViewAs = async (name: string) => {
  const snapshot = canvasRef.value?.serialize()
  if (!snapshot) {
    return
  }
  // Non-destructive: the open view is replaced only if the save succeeds. The
  // catalog can be stale, so a name that looked free here may still be taken.
  const ok = await store.saveCurrentViewAs(name, snapshot)
  showToast(
    ok
      ? { message: `View "${name}" saved`, severity: 'success', timeout: 3000 }
      : { message: 'Could not save the view; the name may already be in use.', severity: 'error', timeout: 5000 }
  )
  if (ok) {
    markSaved()
    syncRouteToView()
  }
}

const renameCurrentView = async (name: string) => {
  const cur = store.currentView
  if (!cur || name === cur.name) {
    return
  }
  if (cur.id) {
    const ok = await store.renameView(cur.id, name)
    showToast(
      ok
        ? { message: `View renamed to "${name}"`, severity: 'success', timeout: 3000 }
        : { message: `Could not rename view "${cur.name}"`, severity: 'error', timeout: 5000 }
    )
  } else {
    // Unsaved view: just set the name locally (persisted on the next save).
    store.renameCurrent(name)
  }
  syncRouteToView()
}

// Delete confirmation is a rendered dialog rather than an imperative service
// call, so the view being deleted is held here between opening the dialog and
// the user answering it.
const deleteDialogVisible = ref(false)
const pendingDelete = ref<{ id: string, name: string } | null>(null)

const onDelete = () => {
  const cur = store.currentView
  if (!cur?.id) {
    return
  }
  pendingDelete.value = { id: cur.id, name: cur.name }
  deleteDialogVisible.value = true
}

const cancelDelete = () => {
  deleteDialogVisible.value = false
  pendingDelete.value = null
}

const confirmDelete = async () => {
  const target = pendingDelete.value
  deleteDialogVisible.value = false
  pendingDelete.value = null
  if (!target) {
    return
  }
  const ok = await store.removeView(target.id)
  showToast(
    ok
      ? { message: `View "${target.name}" deleted`, severity: 'success', timeout: 3000 }
      : { message: `Could not delete view "${target.name}"`, severity: 'error', timeout: 5000 }
  )
  if (ok) {
    await loadDefault()
  }
}
</script>

<style scoped>
.topology-page {
  display: flex;
  flex-direction: column;
  gap: 1rem;
  padding: 1rem;
  /* Fill the layout's main grid row, which App.vue sizes for this route. No
     viewport arithmetic: the previous calc(100vh - 104px) had to match the
     footer's rendered height, and pushed the footer off screen once the footer
     grew past the 44px the constant left it. */
  flex: 1 1 auto;
  min-height: 0;
}

.topology-toolbar {
  flex: 0 0 auto;
  /* Layout the PrimeVue Toolbar used to supply: its start and end groups sit
     at either end of a wrapping row. */
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  padding: 0.5rem 0.75rem;
  background: var(--p-content-background);
  border: 1px solid var(--p-content-border-color);
  border-radius: var(--p-content-border-radius);
  /* Ambient mode cue: a colored top accent reinforces the segmented
     View/Edit control so the current context is obvious at a glance. */
  border-top: 3px solid transparent;
}

.topology-page {
  /* Mode accents, shared with the rail's Edit item. */
  --topology-edit-accent: #f59e0b;
  --topology-edit-accent-text: #1f1300;
  --topology-view-accent: #00bfcb;
}

.topology-page.is-edit .topology-toolbar {
  border-top-color: var(--topology-edit-accent);
}

.topology-page.is-view .topology-toolbar {
  border-top-color: var(--topology-view-accent);
}

/* Unsaved work outranks the mode cue, in either mode. */
.topology-page.is-dirty .topology-toolbar {
  border-top-color: var(--onms-error, #a5021f);
}

.toolbar-divider {
  align-self: stretch;
  width: 1px;
  margin: 0.25rem 0.25rem;
  background: var(--onms-border-on-surface);
}

/* Visually hidden, still announced. */
.unsaved-badge {
  position: absolute;
  width: 1px;
  height: 1px;
  margin: -1px;
  padding: 0;
  overflow: hidden;
  clip: rect(0 0 0 0);
  white-space: nowrap;
  border: 0;
}

.topology-title {
  font-size: 1.25rem;
  font-weight: 600;
}

.toolbar-start {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

.source-button {
  white-space: nowrap;
}

.source-button :deep(.p-button-label) {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
}

.variant-chooser {
  min-width: 12rem;
}

/* Mark the active source in the menu. */
:deep(.source-item-active) > .p-tieredmenu-item-link,
:deep(.source-item-active) > .p-menuitem-link {
  font-weight: 700;
}

.view-chooser {
  min-width: 12rem;
}

/* The glass sits inside the field's left padding; the placeholder does the
   rest, so the word "Search" is not spent twice. */
.topology-search-field {
  position: relative;
  display: inline-flex;
  align-items: center;
}

.topology-search-icon {
  position: absolute;
  left: 0.6rem;
  font-size: 1.1rem;
  color: var(--onms-secondary-text-on-surface);
  pointer-events: none;
  z-index: 1;
}

.topology-search :deep(.p-autocomplete-input) {
  min-width: 11rem;
  padding-left: 2.2rem;
}

.discovered-hint {
  font-size: 0.85rem;
  font-style: italic;
  color: var(--onms-secondary-text-on-surface);
}

.toolbar-controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.75rem;
}

.szl-control {
  display: flex;
  align-items: center;
  gap: 0.4rem;
}

.szl-value {
  min-width: 3.5rem;
  text-align: center;
  font-variant-numeric: tabular-nums;
}

.topology-body {
  flex: 1 1 auto;
  display: flex;
  gap: 0.75rem;
  min-height: 400px;
  min-height: 0;
}

/* Wraps the canvas so the discovered empty-state can overlay it. */
.topology-canvas-wrap {
  flex: 1 1 auto;
  min-width: 0;
  position: relative;
  display: flex;
}

.topology-canvas-pane {
  flex: 1 1 auto;
  min-width: 0;
}

.discovered-empty {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 0.25rem;
  pointer-events: none;
  text-align: center;
  color: var(--onms-secondary-text-on-surface);
}

/* The notice carries a button, unlike the plain empty message. */
.focus-missing {
  pointer-events: auto;
}

.discovered-empty-hint {
  font-size: 0.85rem;
}

.search-option {
  display: flex;
  flex-direction: column;
  line-height: 1.25;
}

.search-option-detail {
  font-size: 0.8em;
  color: var(--onms-secondary-text-on-surface);
}

.large-graph-gate-actions {
  display: flex;
  gap: 0.5rem;
  flex-wrap: wrap;
  justify-content: center;
}

.large-graph-gate {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 0.5rem;
  text-align: center;
  color: var(--onms-secondary-text-on-surface);
  background: var(--onms-surface);
}

</style>
