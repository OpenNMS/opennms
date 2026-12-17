<template>
  <header
    class="page-header"
    data-test="page-header"
  >
    <template v-if="hasBar">
      <div class="page-header-bar">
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
            <ol ref="trailRef">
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
                  <span
                    v-if="item.kind === 'fold'"
                    v-onms-tooltip="foldLabels(item.hidden)"
                    class="crumb crumb-fold"
                    role="img"
                    :aria-label="`${item.hidden.length} more: ${foldLabels(item.hidden)}`"
                  >…</span>
                  <span
                    v-else-if="item.current"
                    v-onms-tooltip="crumbTooltip(item.crumb.label)"
                    class="crumb crumb-current"
                    aria-current="page"
                  >{{ item.crumb.label }}</span>
                  <router-link
                    v-else-if="item.crumb.to"
                    v-onms-tooltip="crumbTooltip(item.crumb.label)"
                    class="crumb crumb-link"
                    :to="item.crumb.to"
                  >{{ item.crumb.label }}</router-link>
                  <a
                    v-else-if="item.crumb.href"
                    v-onms-tooltip="crumbTooltip(item.crumb.label)"
                    class="crumb crumb-link"
                    :href="item.crumb.href"
                  >{{ item.crumb.label }}</a>
                  <span
                    v-else
                    v-onms-tooltip="crumbTooltip(item.crumb.label)"
                    class="crumb crumb-text"
                  >{{ item.crumb.label }}</span>
                </li>
              </template>
            </ol>
          </nav>
        </div>
        <div
          v-if="hasHelp"
          class="page-toolstrip"
          data-test="page-toolstrip"
        >
          <OnmsIconButton
            :icon="InfoIcon"
            :aria-label="helpLabel"
            :tooltip="helpLabel"
            tooltip-position="left"
            data-test="page-help-button"
            @click="helpVisible = true"
          />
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
          v-if="$slots.controls"
          class="page-header-controls"
        >
          <slot name="controls" />
        </div>
      </div>
    </template>
    <div
      v-else
      class="page-header-title-row"
    >
      <h1
        class="page-header-title"
        data-test="page-title"
      >
        <slot name="title">{{ title }}</slot>
      </h1>
      <div
        v-if="$slots.controls || hasHelp"
        class="page-header-controls"
      >
        <slot name="controls" />
        <span
          v-if="$slots.controls && hasHelp"
          class="page-header-divider"
          aria-hidden="true"
        />
        <div
          v-if="hasHelp"
          class="page-toolstrip"
          data-test="page-toolstrip"
        >
          <OnmsIconButton
            :icon="InfoIcon"
            :aria-label="helpLabel"
            :tooltip="helpLabel"
            tooltip-position="left"
            data-test="page-help-button"
            @click="helpVisible = true"
          />
        </div>
      </div>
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
import { computed, nextTick, ref, watch } from 'vue'
import { useResizeObserver } from '@vueuse/core'
import { OnmsIcon, OnmsIconButton } from '@opennms/onms-ui'
import InfoIcon from '@opennms/onms-ui/icons/action/Info.vue'
import ChevronRight from '@opennms/onms-ui/icons/navigation/ChevronRight.vue'
import BackButton from '@/components/Layout/BackButton.vue'
import PageHelpDialog from '@/components/Layout/PageHelpDialog.vue'
import { injectPageHelp } from '@/composables/usePageHelp'
import { buildTrail, crumbTooltip } from '@/lib/pageHeader'
import type { PageBack, PageCrumb } from '@/types'

// The page's header: an optional slim bar (Back + breadcrumb trail + help toolstrip),
// then the page title with its controls. Help comes from the page's `providePageHelp`.
const props = defineProps<{
  title?: string
  crumbs?: PageCrumb[]
  back?: PageBack
}>()

const hasCrumbs = computed(() => (props.crumbs?.length ?? 0) > 0)
const hasBar = computed(() => !!props.back || hasCrumbs.value)

const help = injectPageHelp()
const helpEntry = computed(() => help?.section.value ?? help?.page.value)
const hasHelp = computed(() => !!helpEntry.value)
const helpLabel = computed(() => `About ${helpEntry.value?.title ?? ''}`)
const helpVisible = ref(false)

// the folded crumbs, read out by the fold's tooltip and accessible name
const foldLabels = (hidden: PageCrumb[]) => hidden.map(c => c.label).join(' › ')

const trailRef = ref<HTMLElement>()
const folded = ref(false)
const trailItems = computed(() => buildTrail(props.crumbs ?? [], folded.value))

// the full trail's width, measured while it was last unfolded
let fullWidth = 0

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
}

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
.crumb-text,
.crumb-fold {
  color: var(--onms-secondary-text-on-surface);
}

.crumb-separator {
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
