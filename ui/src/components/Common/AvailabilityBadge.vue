<!--
  An availability figure. With a level it is a fixed-width chip, its text in that level's colour on a
  light tint of it; without one it is plain text, for a status label or a figure the thresholds
  cannot class.
-->
<template>
  <span
    class="availability-badge"
    :class="level ? `availability-badge--${level}` : undefined"
    :data-test="level ? 'availability-badge' : undefined"
    :data-level="level"
  >{{ text }}</span>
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
    // edges line up down a panel; a solid pill as wide as its text left them ragged.
    min-width: 5.5rem;
    padding: 0.0625rem 0.5rem;
    border-radius: 0.25rem;
    text-align: right;
    font-weight: 600;
    color: var(--availability-text);
    // Mixed over the surface rather than transparent, so the chip is the same colour, and its text
    // has the same contrast, on a Dashboard row that has a severity tint of its own. The ratios
    // are in onms-theme.scss and checked in tests/styles/severityTokens.test.ts.
    background: color-mix(in srgb, var(--availability-tint) var(--onms-availability-chip-tint), var(--onms-surface));
  }

  &--normal {
    --availability-text: var(--onms-availability-normal-text);
    --availability-tint: var(--onms-severity-normal-bg);
  }

  &--warning {
    --availability-text: var(--onms-availability-warning-text);
    --availability-tint: var(--onms-severity-warning-bg);
  }

  &--critical {
    --availability-text: var(--onms-availability-critical-text);
    --availability-tint: var(--onms-severity-critical-bg);
  }
}
</style>
