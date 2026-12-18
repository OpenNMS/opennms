<template>
  <Panel
    :header="header"
    toggleable
    :collapsed="collapsed"
    :pt="headerPt as never"
    class="onms-toggle-panel"
    @update:collapsed="emit('update:collapsed', $event)"
  >
    <template
      v-if="$slots.header"
      #header
    >
      <slot name="header" />
    </template>
    <slot />
  </Panel>
</template>

<script setup lang="ts">
import Panel from 'primevue/panel'

// Seam component (NMS-20368): promotes the TogglePanel unsafePt workaround to a real component.
// A Panel that toggles when clicking anywhere in the header, not just the chevron.
const props = defineProps<{
  header?: string
  collapsed: boolean
}>()

const emit = defineEmits<{
  'update:collapsed': [value: boolean]
}>()

// The built-in toggle button manages its own click, so ignore clicks that
// originate from it to avoid double-toggling.
//
// Use composedPath() rather than event.target.closest(): the toggle button's
// icon swaps (Plus <-> Minus) when it toggles, which can detach the clicked
// node from the DOM before this bubbled handler runs. A detached node's
// closest() returns null, so the guard would miss it and fire a second,
// unwanted toggle (rapid expand-then-collapse). composedPath is captured at
// dispatch time and stays stable through propagation.
const onHeaderClick = (event: MouseEvent) => {
  const fromToggleButton = event.composedPath().some(
    el => el instanceof Element &&
      (el.classList.contains('p-panel-header-actions') || el.classList.contains('p-panel-toggle-button'))
  )
  if (fromToggleButton) {
    return
  }
  emit('update:collapsed', !props.collapsed)
}

const headerPt = { header: { onClick: onHeaderClick, style: { cursor: 'pointer' }}}
</script>

<style lang="scss" scoped>
.onms-toggle-panel {
  // shade the header to match the DataTable header (auto-switches in dark mode)
  :deep(.p-panel-header) {
    background: var(--p-datatable-header-cell-background);
  }
}
</style>
