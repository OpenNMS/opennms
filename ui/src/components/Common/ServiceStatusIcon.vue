<!--
  A monitored service's status as polling finds it (src/lib/serviceStatus.ts): up a check in a ring,
  down an X in a ring, unknown a dash in a ring, drawn in the status's color. A status comes from
  outages, not alarms, so it has symbols of its own and borrows only the severity colors: up is
  Normal's green, down Critical's red, unknown grey. Show an alarm's severity with SeverityIcon.

  The icon is an image with a name ("Down"); `label` names it otherwise. Hide it from assistive
  technology (aria-hidden) where the text beside it already says the status.
-->
<template>
  <span
    class="service-status-icon"
    :class="`service-status-icon--${size}`"
    :style="{ color: `var(${serviceStatusColorVar(status)})` }"
    role="img"
    :aria-label="label ?? serviceStatusName(status)"
    :data-status="status"
  >
    <OnmsIcon :icon="ICONS[status]" />
  </span>
</template>

<script setup lang="ts">
import { OnmsIcon } from '@opennms/onms-ui'
import Cancel from '@opennms/onms-ui/icons/action/Cancel.vue'
import Available from '@opennms/onms-ui/icons/status/Available.vue'
import Unavailable from '@opennms/onms-ui/icons/status/Unavailable.vue'
import { ServiceStatus, serviceStatusColorVar, serviceStatusName } from '@/lib/serviceStatus'

const ICONS: Record<ServiceStatus, object> = {
  up: Available,
  down: Cancel,
  unknown: Unavailable
}

withDefaults(defineProps<{
  status: ServiceStatus
  size?: 'small' | 'medium' | 'large'
  label?: string
}>(), {
  size: 'medium',
  label: undefined
})
</script>

<style lang="scss" scoped>
// Sized as SeverityIcon is, so the two line up wherever both show.
.service-status-icon {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: var(--service-status-icon-size);
  height: var(--service-status-icon-size);
  vertical-align: middle;

  :deep(.onms-icon) {
    font-size: var(--service-status-icon-size);
    vertical-align: 0;
  }
}

.service-status-icon--small {
  --service-status-icon-size: 20px;
}

.service-status-icon--medium {
  --service-status-icon-size: 24px;
}

.service-status-icon--large {
  --service-status-icon-size: 32px;
}
</style>
