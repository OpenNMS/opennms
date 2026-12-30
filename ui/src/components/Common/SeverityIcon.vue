<!--
  An alarm severity as a symbol on a colored circle: Warning a "!", Minor one chevron, Major two,
  Critical an "X", Normal an "i", Cleared a ring, and Indeterminate or any other severity a "?". So a
  severity is told by its symbol alone, without its color. The colors are the
  --onms-severity-<key>-bg/-fg theme tokens: Indeterminate is blue, and Cleared and any other
  severity grey.

  The icon is an image with a name ("Major severity"), as it is often the only sign of the
  severity; `label` names it otherwise.
-->
<template>
  <span
    class="severity-icon"
    :class="[`severity-icon--${key}`, `severity-icon--${size}`]"
    role="img"
    :aria-label="label ?? `${severityName(severity)} severity`"
  >
    <OnmsIcon :icon="icon" />
  </span>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { OnmsIcon } from '@opennms/onms-ui'
import Cleared from '@opennms/onms-ui/icons/severity/Cleared.vue'
import Critical from '@opennms/onms-ui/icons/severity/Critical.vue'
import Major from '@opennms/onms-ui/icons/severity/Major.vue'
import Minor from '@opennms/onms-ui/icons/severity/Minor.vue'
import None from '@opennms/onms-ui/icons/severity/None.vue'
import Normal from '@opennms/onms-ui/icons/severity/Normal.vue'
import Warning from '@opennms/onms-ui/icons/severity/Warning.vue'
import { isClearedSeverity, severityKey, SeverityKey, severityName } from '@/lib/severity'

const ICONS: Record<SeverityKey, object> = {
  critical: Critical,
  major: Major,
  minor: Minor,
  warning: Warning,
  normal: Normal,
  indeterminate: None,
  none: None
}

const props = withDefaults(defineProps<{
  // An OnmsSeverity name, in any case.
  severity?: string | null
  size?: 'small' | 'medium' | 'large'
  label?: string
}>(), {
  severity: undefined,
  size: 'medium',
  label: undefined
})

const key = computed<SeverityKey>(() => severityKey(props.severity))

// Cleared has the grey of `none`, but a symbol of its own.
const icon = computed<object>(() => (isClearedSeverity(props.severity) ? Cleared : ICONS[key.value]))
</script>

<style lang="scss" scoped>
.severity-icon {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: var(--severity-icon-size);
  height: var(--severity-icon-size);
  border-radius: 50%;
  vertical-align: middle;

  // OnmsIcon is 1em square: the size of the circle, which the symbols are drawn to sit within.
  :deep(.onms-icon) {
    font-size: var(--severity-icon-size);
    vertical-align: 0;
  }
}

.severity-icon--small {
  --severity-icon-size: 20px;
}

.severity-icon--medium {
  --severity-icon-size: 24px;
}

.severity-icon--large {
  --severity-icon-size: 32px;
}

@each $key in critical, major, minor, warning, normal, indeterminate, none {
  .severity-icon--#{$key} {
    background: var(--onms-severity-#{$key}-bg);
    color: var(--onms-severity-#{$key}-fg);
  }
}
</style>
