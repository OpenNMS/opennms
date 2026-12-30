<template>
  <DetailsMenubar
    :items="items"
    :available-width="availableWidth"
    :label="label"
  />
</template>

<script setup lang="ts">
import { computed, PropType } from 'vue'
import { useRouter } from 'vue-router'
import { OnmsMenuItem } from '@opennms/onms-ui'
import { DetailsLinkGroup, DetailsLinkItem } from '@/components/Nodes/detailsLinkGroups'
import DetailsMenubar from '@/components/Nodes/DetailsMenubar.vue'

// An interface page's menus. Every attribute (class, style, data-test) passes to DetailsMenubar.
const props = defineProps({
  baseHref: {
    required: true,
    type: String
  },
  groups: {
    required: true,
    type: Array as PropType<DetailsLinkGroup[]>
  },
  // See DetailsMenubar.
  availableWidth: {
    required: false,
    type: Number as PropType<number | null>,
    default: undefined
  },
  // The nav's accessible name, such as 'Interface links'.
  label: {
    required: true,
    type: String
  }
})

const emit = defineEmits<{
  /** An item with no target of its own, by name, for the page to handle. */
  action: [name: string]
}>()

const router = useRouter()

const commandFor = ({ name, link, to }: DetailsLinkItem): (() => void) => {
  if (to) {
    return () => router.push(to)
  }
  if (link) {
    return () => window.location.assign(`${props.baseHref}${link}`)
  }

  return () => emit('action', name)
}

const items = computed<OnmsMenuItem[]>(() =>
  props.groups.map(group => ({
    label: group.label,
    items: group.items.map(item => ({ label: item.label, command: commandFor(item) }))
  })))

defineExpose({ items })
</script>
