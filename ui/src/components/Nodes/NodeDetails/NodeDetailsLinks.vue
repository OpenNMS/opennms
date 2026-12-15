<template>
  <DetailsMenubar
    :items="items"
    :available-width="availableWidth"
    label="Node links"
    data-test="node-details-links"
  >
    <AssetEditConfirmDialog
      :visible="!!pendingAssetHref"
      :foreignSource="node.foreignSource"
      @ok="onAssetEditConfirmed"
      @cancel="pendingAssetHref = undefined"
    />
  </DetailsMenubar>
</template>

<script setup lang="ts">
import { computed, PropType, ref } from 'vue'
import { OnmsMenuItem } from '@opennms/onms-ui'
import DetailsMenubar from '@/components/Nodes/DetailsMenubar.vue'
import useRole from '@/composables/useRole'
import { Node } from '@/types/index'
import AssetEditConfirmDialog from '@/components/Nodes/AssetEditConfirmDialog.vue'
import { createLinkGroups, INFO_ITEM, needsAssetEditConfirm } from '@/components/Nodes/nodeActionLinks'
import { buildServiceLinks, NodeLinkService } from '@/lib/nodeServiceLinks'

// Every attribute (class, style, data-*) passes to DetailsMenubar, which puts each in its place.
// The node's links, grouped under top-level menus in a row beneath the header. The same links as
// the title row's actions menu (NodeActionsDropdown), from the same nodeActionLinks, so the two
// cannot disagree; that menu is to be retired once this has settled.
const props = defineProps({
  baseHref: {
    required: true,
    type: String
  },
  node: {
    required: true,
    type: Object as PropType<Node>
  },
  // As for NodeActionsDropdown: data the node payload does not carry, which the page fetches.
  snmpPrimaryIpAddress: {
    required: false,
    type: String,
    default: undefined
  },
  existsInRequisition: {
    required: false,
    type: Boolean,
    default: false
  },
  // The node's remote-access and web services, for the Services menu.
  services: {
    required: false,
    type: Array as PropType<NodeLinkService[]>,
    default: () => []
  },
  triggerNodeInfo: {
    required: false,
    type: Function as PropType<() => void>,
    default: undefined
  },
  // The room, in pixels, the page has for the menus. Narrower than they need, they collapse to the
  // hamburger button. null: the page has not measured it yet, so the menus wait for it. Left out,
  // the menubar decides by the viewport width instead.
  availableWidth: {
    required: false,
    type: Number as PropType<number | null>,
    default: undefined
  }
})

const { adminRole, provisionRole, readOnlyRole } = useRole()

// The asset editor waits for the confirmation dialog when the node is from a requisition.
const pendingAssetHref = ref<string | undefined>(undefined)

const navigate = (name: string, href: string) => {
  if (name === 'assets' && needsAssetEditConfirm(props.node, readOnlyRole.value)) {
    pendingAssetHref.value = href

    return
  }

  window.location.assign(href)
}

const onAssetEditConfirmed = () => {
  const href = pendingAssetHref.value
  pendingAssetHref.value = undefined

  if (href) {
    window.location.assign(href)
  }
}

// Real links rather than commands, so they can be opened in a new tab or copied like any other
// link; the web pages open in a new tab of their own accord.
const servicesMenu = computed<OnmsMenuItem | undefined>(() => {
  const links = buildServiceLinks(props.services)

  return links.length > 0
    ? { label: 'Services', items: links.map(link => ({ label: link.label, url: link.url, ...(link.newTab ? { target: '_blank' } : {}) })) }
    : undefined
})

const groupMenus = computed<OnmsMenuItem[]>(() =>
  createLinkGroups(props.node, {
    snmpPrimaryIpAddress: props.snmpPrimaryIpAddress,
    isAdmin: adminRole.value,
    canEditRequisitions: provisionRole.value,
    existsInRequisition: props.existsInRequisition
  })
    .map(group => ({
      label: group.label,
      items: group.items
        // Info needs a handler to open the dialog; without one there is nothing to offer.
        .filter(item => item.name !== INFO_ITEM || props.triggerNodeInfo)
        .map(item => ({
          label: item.label,
          command: item.name === INFO_ITEM
            ? () => props.triggerNodeInfo?.()
            : () => navigate(item.name, `${props.baseHref}${item.link}`)
        }))
    }))
    .filter(group => group.items.length > 0))

// Services sits just before Admin, or last when there is no Admin menu.
const items = computed<OnmsMenuItem[]>(() => {
  const menus = [...groupMenus.value]

  if (servicesMenu.value) {
    const admin = menus.findIndex(menu => menu.label === 'Admin')
    menus.splice(admin === -1 ? menus.length : admin, 0, servicesMenu.value)
  }

  return menus
})

defineExpose({ items })
</script>
