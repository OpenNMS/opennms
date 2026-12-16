<template>
  <div
    ref="summaryRow"
    class="details-summary"
  >
    <!-- The expander and the badges are measured as one, for the width the menus have left. -->
    <div
      ref="summaryStart"
      class="details-summary-start"
    >
      <slot name="start" />
    </div>
    <div class="details-summary-menus">
      <slot
        name="menus"
        :availableWidth="availableWidth"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, useTemplateRef } from 'vue'
import { useElementSize } from '@vueuse/core'

// The summary row of a details page (Node Details, IP Interface): the expander and badges on the
// left and the menus on the right. When the two do not fit side by side, the menus collapse to the
// hamburger button (DetailsMenubar), which wraps onto a row of its own, still on the right, only if
// the badges fill the row by themselves.

defineSlots<{
  start?: () => unknown
  menus?: (props: { availableWidth: number | null }) => unknown
}>()

// What the row leaves for the menus once the badges have their natural width. The badges are not
// squeezed while there is room for both, so their width is the width they need. null until the
// row is measured, so the menus wait for it rather than guess.
const summaryRow = useTemplateRef<HTMLElement>('summaryRow')
const { width: rowWidth } = useElementSize(summaryRow)
const { width: startWidth } = useElementSize(useTemplateRef('summaryStart'), undefined, { box: 'border-box' })

const availableWidth = computed<number | null>(() => {
  if (!summaryRow.value || rowWidth.value === 0) {
    return null
  }

  const gap = parseFloat(getComputedStyle(summaryRow.value).columnGap) || 0

  return rowWidth.value - startWidth.value - gap
})
</script>

<style lang="scss" scoped>
.details-summary {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem 1rem;
  margin-bottom: 1rem;
}

.details-summary-start {
  display: flex;
  align-items: center;
  gap: 0.25rem;

  // The expander's icon in line with the left edge of the panels below, rather than indented by
  // the button's padding. Its hover background reaches past that edge.
  > :slotted(:first-child) {
    margin-left: -1rem;
  }
}

// The menus at the right edge, wrapped or not.
.details-summary-menus {
  margin-left: auto;
}
</style>
