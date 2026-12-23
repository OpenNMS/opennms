<template>
  <!--
    A navigating Back is a link, so it can be opened in a new tab and is announced as a link.
    Named through `component :is`, router-link is looked up only when it renders, so an in-tab
    editor's Back (no `to`) needs no router.
  -->
  <component
    :is="'router-link'"
    v-if="to"
    v-onms-tooltip="`Back to ${label}`"
    :to="to"
    class="back-button back-link"
    :aria-label="`Back to ${label}`"
    data-test="back-button"
  >
    <OnmsIcon
      :icon="ChevronLeft"
      size="1.25rem"
    />
    <span class="back-button-label">{{ label }}</span>
  </component>
  <OnmsButton
    v-else
    v-onms-tooltip="`Back to ${label}`"
    variant="text"
    class="back-button"
    :aria-label="`Back to ${label}`"
    data-test="back-button"
    @click="emit('click')"
  >
    <OnmsIcon
      :icon="ChevronLeft"
      size="1.25rem"
    />
    <span class="back-button-label">{{ label }}</span>
  </OnmsButton>
</template>

<script setup lang="ts">
import type { RouteLocationRaw } from 'vue-router'
import { OnmsButton, OnmsIcon } from '@opennms/onms-ui'
import ChevronLeft from '@opennms/onms-ui/icons/navigation/ChevronLeft.vue'

// A "Back to <label>" control. With `to` it is a link there; otherwise it is a
// button that emits `click`, so the owner (e.g. an in-tab editor) can close itself.
defineProps<{
  label: string
  to?: RouteLocationRaw
}>()

const emit = defineEmits<{
  click: []
}>()
</script>

<style scoped lang="scss">
// mixed case like the breadcrumb trail, not the global uppercase button label
.back-button {
  font-size: 0.8125rem;
  font-weight: 600;
  text-transform: none;
  letter-spacing: normal;
  color: var(--onms-clickable-normal);
  gap: 0.25rem;
  padding-left: 0;
  min-width: 0;
}

// the link takes the text button's box, so both forms look the same
.back-link {
  display: inline-flex;
  align-items: center;
  padding: var(--p-button-padding-y, 0.5rem) var(--p-button-padding-x, 0.75rem) var(--p-button-padding-y, 0.5rem) 0;
  border: 1px solid transparent;
  border-radius: var(--p-button-border-radius, 6px);
  line-height: normal;
  text-decoration: none;
  transition: background 0.2s;

  &:hover {
    background: var(--p-button-text-primary-hover-background);
  }

  &:active {
    background: var(--p-button-text-primary-active-background);
  }

  &:focus-visible {
    outline: 1px solid var(--onms-clickable-normal);
    outline-offset: 2px;
  }
}

// a long label (e.g. a threshold group name) truncates; the tooltip and aria-label carry the full name
.back-button-label {
  max-width: 20em;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
