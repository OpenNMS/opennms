<template>
  <OnmsTag
    :value="up ? upLabel : downLabel"
    :severity="up ? 'success' : 'danger'"
  />
</template>

<script setup lang="ts">
import { OnmsTag } from '@opennms/onms-ui'

// The state of a session, which is not an alarm severity: it is shown as a labelled tag
withDefaults(defineProps<{
  up: boolean
  upLabel?: string
  downLabel?: string
}>(), {
  upLabel: 'Up',
  downLabel: 'Down'
})
</script>
