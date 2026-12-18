<template>
  <header
    ref="headerRef"
    :class="['page-header', { 'page-header-flush': flush }]"
    data-test="page-header"
  >
    <div
      v-if="hasBar"
      class="page-header-bar"
    >
      <div class="page-header-bar-left">
        <BackButton
          v-if="back"
          :label="back.label"
          :to="back.to"
        />
        <span
          v-if="back && hasCrumbs"
          class="page-header-divider"
          aria-hidden="true"
        />
        <nav
          v-if="hasCrumbs"
          aria-label="Breadcrumb"
          data-test="page-trail"
          class="page-trail"
        >
          <ol
            ref="trailRef"
            :class="{ 'trail-shrink': shrinkable }"
          >
            <template
              v-for="(item, index) in trailItems"
              :key="index"
            >
              <li>
                <OnmsIcon
                  v-if="index > 0"
                  class="crumb-separator"
                  :icon="ChevronRight"
                  size="0.875rem"
                  aria-hidden="true"
                />
                <button
                  v-if="item.kind === 'fold'"
                  v-onms-tooltip="foldLabels(item.hidden)"
                  type="button"
                  class="crumb crumb-fold"
                  aria-haspopup="menu"
                  :aria-expanded="foldMenuOpen"
                  :aria-label="`${item.hidden.length} more: ${foldLabels(item.hidden)}`"
                  data-test="page-trail-fold"
                  @click="openFoldMenu($event, item.hidden)"
                >…</button>
                <span
                  v-else-if="item.current"
                  v-onms-tooltip="truncated.has(item.crumb.label) ? item.crumb.label : undefined"
                  class="crumb crumb-current"
                  aria-current="page"
                >{{ item.crumb.label }}</span>
                <router-link
                  v-else-if="item.crumb.to"
                  v-onms-tooltip="truncated.has(item.crumb.label) ? item.crumb.label : undefined"
                  class="crumb crumb-link"
                  :to="item.crumb.to"
                >{{ item.crumb.label }}</router-link>
                <a
                  v-else-if="item.crumb.href"
                  v-onms-tooltip="truncated.has(item.crumb.label) ? item.crumb.label : undefined"
                  class="crumb crumb-link"
                  :href="item.crumb.href"
                >{{ item.crumb.label }}</a>
                <span
                  v-else
                  v-onms-tooltip="truncated.has(item.crumb.label) ? item.crumb.label : undefined"
                  class="crumb crumb-text"
                >{{ item.crumb.label }}</span>
              </li>
            </template>
          </ol>
        </nav>
        <OnmsMenu
          v-if="hasCrumbs"
          ref="foldMenu"
          :items="foldMenuItems"
          data-test="page-trail-fold-menu"
          @show="foldMenuOpen = true"
          @hide="foldMenuOpen = false"
        >
          <!-- real links, as in the trail, so a hidden crumb opens in a new tab too -->
          <template #item="{ item, props: itemProps }">
            <router-link
              v-if="item.to"
              v-slot="{ href, navigate }"
              :to="item.to"
              custom
            >
              <a
                :href="href"
                v-bind="itemProps.action"
                @click="navigate"
              ><span v-bind="itemProps.label">{{ item.label }}</span></a>
            </router-link>
            <a
              v-else
              :href="item.url"
              v-bind="itemProps.action"
            ><span v-bind="itemProps.label">{{ item.label }}</span></a>
          </template>
        </OnmsMenu>
      </div>
      <div
        v-if="hasHelp"
        class="page-toolstrip"
        data-test="page-toolstrip"
      >
        <HelpButton />
      </div>
    </div>
    <div class="page-header-title-row">
      <h1
        class="page-header-title"
        data-test="page-title"
      >
        <slot name="title">{{ title }}</slot>
      </h1>
      <div
        v-if="$slots.controls || helpOnTitleRow"
        class="page-header-controls"
      >
        <slot name="controls" />
        <template v-if="helpOnTitleRow">
          <span
            v-if="$slots.controls"
            class="page-header-divider"
            aria-hidden="true"
          />
          <div
            class="page-toolstrip"
            data-test="page-toolstrip"
          >
            <HelpButton />
          </div>
        </template>
      </div>
    </div>
    <div
      v-if="subtitle || $slots.subtitle"
      class="page-header-subtitle"
      data-test="page-subtitle"
    >
      <slot name="subtitle">{{ subtitle }}</slot>
    </div>
    <PageHelpDialog
      v-if="hasHelp"
      v-model:visible="helpVisible"
      :page-title="title ?? ''"
      :page="help?.page.value"
      :section="help?.section.value"
    />
  </header>
</template>

<script setup lang="ts">
import { computed, h, nextTick, onBeforeUnmount, ref, useTemplateRef, watch } from 'vue'
import { useResizeObserver } from '@vueuse/core'
import { OnmsIcon, OnmsIconButton, OnmsMenu } from '@opennms/onms-ui'
import type { OnmsMenuItem } from '@opennms/onms-ui'
import InfoIcon from '@opennms/onms-ui/icons/action/Info.vue'
import ChevronRight from '@opennms/onms-ui/icons/navigation/ChevronRight.vue'
import BackButton from '@/components/Layout/BackButton.vue'
import PageHelpDialog from '@/components/Layout/PageHelpDialog.vue'
import { injectPageHelp } from '@/composables/usePageHelp'
import { MAX_UNFOLDABLE_CRUMBS, buildTrail } from '@/lib/pageHeader'
import type { PageBack, PageCrumb } from '@/types'

// The page's header: an optional slim bar (Back + breadcrumb trail + help toolstrip),
// then the page title with its controls, then an optional one-line subtitle.
// Help comes from the page's `providePageHelp`.
const props = defineProps<{
  title?: string
  crumbs?: PageCrumb[]
  back?: PageBack
  // a short description of the page, under the title
  subtitle?: string
  // no bottom margin, for a page that spaces its children with a flex gap
  flush?: boolean
}>()

// The header's rendered height, bottom margin included, published on the page element (the
// header's parent) as --onms-page-header-height. A full-height layout subtracts that variable
// from the viewport, so it follows the header whatever the header holds.
const HEIGHT_VAR = '--onms-page-header-height'
const headerRef = ref<HTMLElement>()
let page: HTMLElement | null = null

const publishHeight = () => {
  const el = headerRef.value
  page = el?.parentElement ?? null
  if (!el || !page) {
    return
  }
  const margin = parseFloat(getComputedStyle(el).marginBottom) || 0
  page.style.setProperty(HEIGHT_VAR, `${el.getBoundingClientRect().height + margin}px`)
}

useResizeObserver(headerRef, publishHeight)

onBeforeUnmount(() => {
  page?.style.removeProperty(HEIGHT_VAR)
})

const hasCrumbs = computed(() => (props.crumbs?.length ?? 0) > 0)
const hasBar = computed(() => !!props.back || hasCrumbs.value)

const help = injectPageHelp()
const helpEntry = computed(() => help?.section.value ?? help?.page.value)
const hasHelp = computed(() => !!helpEntry.value)
const helpLabel = computed(() => `About ${helpEntry.value?.title ?? ''}`)
const helpVisible = ref(false)
// with a bar the help sits on the bar; without one it shares the title row
const helpOnTitleRow = computed(() => hasHelp.value && !hasBar.value)

// the one help button, rendered on the bar or on the title row
const HelpButton = () => h(OnmsIconButton, {
  icon: InfoIcon,
  'aria-label': helpLabel.value,
  tooltip: helpLabel.value,
  tooltipPosition: 'left',
  'data-test': 'page-help-button',
  onClick: () => {
    helpVisible.value = true
  }
})

// a dialog left open when the help goes away must not reopen by itself when help comes back
watch(hasHelp, (has) => {
  if (!has) {
    helpVisible.value = false
  }
})

// the folded crumbs, read out by the fold's tooltip and accessible name
const foldLabels = (hidden: PageCrumb[]) => hidden.map(c => c.label).join(' › ')

// The fold opens a menu of the crumbs it hides, so they stay reachable, by keyboard too. Each crumb
// with a route or an href is a link, as in the trail; one with neither is listed but disabled, as it
// is plain text in the trail.
const foldMenu = useTemplateRef<InstanceType<typeof OnmsMenu>>('foldMenu')
const foldMenuItems = ref<OnmsMenuItem[]>([])
const foldMenuOpen = ref(false)

const openFoldMenu = (event: Event, hidden: PageCrumb[]) => {
  foldMenuItems.value = hidden.map((crumb): OnmsMenuItem => {
    if (crumb.to) {
      return { label: crumb.label, to: crumb.to }
    }
    return crumb.href ? { label: crumb.label, url: crumb.href } : { label: crumb.label, disabled: true }
  })
  foldMenu.value?.toggle(event)
}

const trailRef = ref<HTMLElement>()
const folded = ref(false)
const trailItems = computed(() => buildTrail(props.crumbs ?? [], folded.value))

// Once the trail cannot fold any further (too few crumbs to fold, or already folded), its crumbs
// shrink to share the width, each cut off with an ellipsis and its full label as a tooltip.
// An unfolded trail that can still fold keeps its crumbs whole, so its overflow can be measured.
const shrinkable = computed(() => folded.value || (props.crumbs?.length ?? 0) <= MAX_UNFOLDABLE_CRUMBS)

// the full trail's width, measured while it was last unfolded
let fullWidth = 0

// the labels of the crumbs cut off by their width, which show their full label as a tooltip
const truncated = ref(new Set<string>())

const measureTruncation = () => {
  const crumbs = trailRef.value?.querySelectorAll<HTMLElement>('.crumb:not(.crumb-fold)') ?? []
  const labels = new Set<string>()
  crumbs.forEach((el) => {
    if (el.scrollWidth > el.clientWidth) {
      labels.add(el.textContent ?? '')
    }
  })
  if (labels.size !== truncated.value.size || [...labels].some(label => !truncated.value.has(label))) {
    truncated.value = labels
  }
}

// fold the middle crumbs only when the full trail does not fit, and unfold when it fits again
const checkFit = () => {
  const el = trailRef.value
  if (!el) {
    return
  }
  if (!folded.value) {
    fullWidth = el.scrollWidth
    if (fullWidth > el.clientWidth) {
      folded.value = true
    }
  } else if (el.clientWidth >= fullWidth) {
    folded.value = false
  }
  measureTruncation()
}

// folding changes which crumbs render, so measure them again once they have
watch(folded, async () => {
  await nextTick()
  measureTruncation()
})

useResizeObserver(trailRef, checkFit)

// compared by content: pages often pass an inline array literal, which is a new array on every render
const crumbsKey = computed(() => JSON.stringify((props.crumbs ?? []).map(c => [c.label, c.to, c.href])))

// the observed box does not change when only the crumb content does, so re-measure after rendering
watch(crumbsKey, async () => {
  folded.value = false
  await nextTick()
  checkFit()
})
</script>

<style scoped lang="scss">
@import '@/styles/onms-typography';

.page-header {
  margin-bottom: 1rem;
}

.page-header-flush {
  margin-bottom: 0;
}

.page-header-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
  min-height: 2rem;
}

.page-header-bar-left {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  min-width: 0;
  flex: 1;
}

.page-header-divider {
  align-self: stretch;
  width: 1px;
  margin: 0.25rem 0;
  background: var(--onms-border-on-surface);
  flex-shrink: 0;
}

.page-trail {
  min-width: 0;
  flex: 1;

  ol {
    display: flex;
    align-items: center;
    flex-wrap: nowrap;
    overflow: hidden;
    margin: 0;
    padding: 0;
    list-style: none;
    font-size: 0.78rem;
    color: var(--onms-secondary-text-on-surface);
  }

  li {
    display: flex;
    align-items: center;
    flex-shrink: 0;
    min-width: 0;
  }

  .trail-shrink li {
    flex-shrink: 1;
  }
}

.crumb {
  max-width: 14em;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.crumb-link {
  color: var(--onms-clickable-normal);
  text-decoration: none;

  &:hover {
    text-decoration: underline;
  }
}

.crumb-current,
.crumb-text {
  color: var(--onms-secondary-text-on-surface);
}

.crumb-fold {
  padding: 0 0.25rem;
  border: 0;
  border-radius: var(--p-button-border-radius, 6px);
  background: none;
  font: inherit;
  color: var(--onms-clickable-normal);
  cursor: pointer;

  &:hover {
    background: var(--p-button-text-primary-hover-background);
  }

  &:focus-visible {
    outline: 1px solid var(--onms-clickable-normal);
    outline-offset: 1px;
  }
}

.crumb-separator {
  flex-shrink: 0;
  margin: 0 0.125rem;
  color: var(--onms-secondary-text-on-surface);
}

.page-header-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
}

.page-header-title {
  @include onms-headline2;
  min-width: 0;
  margin: 0;
  overflow-wrap: anywhere;
}

.page-header-controls {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  flex-shrink: 0;
}

.page-header-subtitle {
  max-width: 48rem;
  margin-top: 0.25rem;
  color: var(--p-text-muted-color);
}

.page-toolstrip {
  display: flex;
  align-items: center;
  flex-shrink: 0;
}

// no bar: the toolstrip shares the title row. As tall as a title line, the icon button (2.625rem)
// overhangs it evenly, so it neither pushes the title down nor makes the header taller than
// --onms-page-header-height. On the bar the toolstrip keeps its natural height and the bar grows.
.page-header-title-row .page-toolstrip {
  height: 2rem;
}
</style>
