<template>
  <div
    class="node-details-banner"
    :class="[`node-details-banner--${severity}`, { 'node-details-banner--no-strip': !strip }]"
  >
    <slot />
  </div>
</template>

<script setup lang="ts">
import { SeverityKey } from '@/lib/severity'

// A full-width strip for notices at the top of a details page -- the node's status, scheduled
// outages in effect, an interface's service state -- tinted by severity, as the legacy page's severity rows were.
// A service state takes the severity colors its status borrows (SERVICE_STATUS_COLORS).
// `none` is the neutral, untinted look, for while there is nothing to say yet.
//
// `strip` is the thick, severity-coloured left edge. A box that only borrows the banner's look,
// with no severity of its own to signal, turns it off and keeps just the tint.

withDefaults(defineProps<{
  severity?: SeverityKey
  strip?: boolean
}>(), {
  severity: 'none',
  strip: true
})
</script>

<style lang="scss" scoped>
@use '@/styles/onms-color-utils' as utils;

.node-details-banner {
  border: 1px solid var(--p-content-border-color);
  border-left-width: 6px;
  border-radius: 5px;
  padding: 0.75em 1em;
  margin-bottom: 15px;
  background: var(--p-content-background);

  // Slotted content, so :deep -- the links belong to the component using the banner.
  :deep(a) {
    color: inherit;
    text-decoration: underline;
  }
}

// The severity icons' colors (SeverityIcon), so a banner and its icon always agree.
@each $name in indeterminate, normal, warning, minor, major, critical {
  .node-details-banner--#{$name} {
    border-left-color: var(--onms-severity-#{$name}-bg);
    background: utils.alpha(--onms-severity-#{$name}-bg, 0.2);
  }
}

// After the tints, so it wins over their border-left-color at the same specificity.
.node-details-banner--no-strip {
  border-left-width: 1px;
  border-left-color: var(--p-content-border-color);
}
</style>
