<template>
  <DetailsMenubar
    :items="items"
    :available-width="availableWidth"
    label="Interface links"
    data-test="ip-interface-links"
  />
</template>

<script setup lang="ts">
import { computed, PropType } from 'vue'
import { useRouter } from 'vue-router'
import { OnmsMenuItem } from '@opennms/onms-ui'
import DetailsMenubar from '@/components/Nodes/DetailsMenubar.vue'
import {
  createIpInterfaceLinkGroups,
  IP_INTERFACE_DELETE_ITEM,
  IP_INTERFACE_INFO_ITEM,
  IpInterfaceLinkContext,
  IpInterfaceLinkItem
} from './ipInterfaceLinkGroups'

// The IP Interface page's menus. Every attribute (class, style) passes to DetailsMenubar.
const props = defineProps({
  baseHref: {
    required: true,
    type: String
  },
  context: {
    required: true,
    type: Object as PropType<IpInterfaceLinkContext>
  },
  // See DetailsMenubar.
  availableWidth: {
    required: false,
    type: Number as PropType<number | null>,
    default: undefined
  }
})

const emit = defineEmits<{
  info: []
  delete: []
}>()

const router = useRouter()

const commandFor = (item: IpInterfaceLinkItem): (() => void) => {
  if (item.name === IP_INTERFACE_INFO_ITEM) {
    return () => emit('info')
  }
  if (item.name === IP_INTERFACE_DELETE_ITEM) {
    return () => emit('delete')
  }
  if (item.to) {
    const to = item.to

    return () => router.push(to)
  }

  return () => window.location.assign(`${props.baseHref}${item.link}`)
}

const items = computed<OnmsMenuItem[]>(() =>
  createIpInterfaceLinkGroups(props.context).map(group => ({
    label: group.label,
    items: group.items.map(item => ({ label: item.label, command: commandFor(item) }))
  })))

defineExpose({ items })
</script>
