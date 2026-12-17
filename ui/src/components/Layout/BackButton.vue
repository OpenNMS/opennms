<template>
  <OnmsButton
    v-onms-tooltip="`Back to ${label}`"
    variant="text"
    class="back-button"
    :aria-label="`Back to ${label}`"
    data-test="back-button"
    @click="onClick"
  >
    <OnmsIcon
      :icon="ChevronLeft"
      size="1.25rem"
    />
    <span class="back-button-label">{{ label }}</span>
  </OnmsButton>
</template>

<script setup lang="ts">
import { useRouter, type RouteLocationRaw } from 'vue-router'
import { OnmsButton, OnmsIcon } from '@opennms/onms-ui'
import ChevronLeft from '@opennms/onms-ui/icons/navigation/ChevronLeft.vue'

// A "Back to <label>" link. With `to` it navigates there; otherwise it emits
// `click` so the owner (e.g. an in-tab editor) can close itself.
const props = defineProps<{
  label: string
  to?: RouteLocationRaw
}>()

const emit = defineEmits<{
  click: []
}>()

// in-tab editors use Back without `to`, and their tests mount them without a router,
// so only a navigating Back looks the router up (a Back keeps or lacks `to` for its lifetime)
const router = props.to ? useRouter() : undefined

const onClick = () => {
  if (props.to) {
    router?.push(props.to)
  } else {
    emit('click')
  }
}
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

// a long label (e.g. a threshold group name) truncates; the tooltip and aria-label carry the full name
.back-button-label {
  max-width: 20em;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
