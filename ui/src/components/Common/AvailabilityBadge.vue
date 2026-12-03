<!--
  An availability figure. With a level it is a fixed-width chip, its text in that level's colour on a
  light tint of it; without one it is plain text, for a status label or a figure the thresholds
  cannot class.

  The level is also given in text that only assistive technology reads, so the colour is not the
  only thing that says it.
-->
<template>
  <span
    class="availability-badge"
    :class="level ? `availability-badge--${level}` : undefined"
    :data-test="level ? 'availability-badge' : undefined"
    :data-level="level"
  >{{ text }}<span
    v-if="level"
    class="visually-hidden"
    data-test="availability-level"
  > ({{ level }})</span></span>
</template>

<script setup lang="ts">
import { AvailabilityClass } from '@/types/availability'

defineProps<{
  text: string
  level?: AvailabilityClass
}>()
</script>

<style lang="scss" scoped>
.availability-badge {
  font-variant-numeric: tabular-nums;

  &--normal,
  &--warning,
  &--critical {
    display: inline-block;
    box-sizing: border-box;
    // One width for every figure up to "99.999%", right-aligned like the column, so the chips'
    // edges line up down a panel; a solid pill as wide as its text left them ragged. A minimum,
    // so a wider figure grows the chip rather than being cut off.
    min-width: 5.5rem;
    padding: 0.0625rem 0.5rem;
    border-radius: 0.25rem;
    text-align: right;
    font-weight: 600;
  }

  // The colours, chip included, are tokens in onms-theme.scss, where the contrast test reads them.
  &--normal {
    color: var(--onms-availability-normal-text);
    background: var(--onms-availability-normal-chip);
  }

  &--warning {
    color: var(--onms-availability-warning-text);
    background: var(--onms-availability-warning-chip);
  }

  &--critical {
    color: var(--onms-availability-critical-text);
    background: var(--onms-availability-critical-chip);
  }
}

.visually-hidden {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
  white-space: nowrap;
}
</style>
