<template>
  <div class="onms-ip-interface-lookup">
    <PageHeader title="IP Interface" />
    <p v-if="state === 'loading'">Looking up IP interface {{ ipInterfaceId }}…</p>
    <InterfaceLookupMessage
      v-else
      testId="ip-interface"
      :heading="message.heading"
      :detail="message.detail"
      :failed="state === 'error'"
      @retry="lookUp"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { until } from '@vueuse/core'
import PageHeader from '@/components/Layout/PageHeader.vue'
import InterfaceLookupMessage from '@/components/Nodes/InterfaceLookupMessage.vue'
import { noAddressIfIndex } from '@/components/Nodes/utils'
import { parsePositiveIntegerId } from '@/lib/ids'
import { ipInterfaceRoute } from '@/lib/ipInterfaceRoute'
import { snmpInterfaceLink } from '@/lib/linkUtils'
import API from '@/services'
import { useMenuStore } from '@/stores/menuStore'

// An IP interface by its database id, as the legacy page's ?ipinterfaceid= took it: replaced with
// the node-and-address page once found, so that is the address bar's and the history's URL.
//
// A 0.0.0.0 interface is replaced with its SNMP interface page instead, by ifIndex: the address
// route would show the node's first 0.0.0.0 interface, which may be another. That page is a legacy
// one, so it waits for the menu's baseHref; without one, or without an ifIndex, the address route
// is all there is.
const props = defineProps<{
  ipInterfaceId: string
}>()

const router = useRouter()
const menuStore = useMenuStore()

const state = ref<'loading' | 'invalid' | 'notFound' | 'error'>('loading')

const message = computed(() => {
  switch (state.value) {
    case 'invalid':
      return { heading: 'Invalid IP Interface ID', detail: `'${props.ipInterfaceId}' is not a valid IP interface ID.` }
    case 'notFound':
      return { heading: 'IP Interface Not Found', detail: `No IP interface '${props.ipInterfaceId}' exists.` }
  }

  return { heading: 'IP Interface Lookup Failed', detail: `IP interface '${props.ipInterfaceId}' could not be loaded. Try again later.` }
})

let requestId = 0

const lookUp = async () => {
  const id = ++requestId
  const ipInterfaceId = parsePositiveIntegerId(props.ipInterfaceId)

  if (!ipInterfaceId) {
    state.value = 'invalid'
    return
  }

  state.value = 'loading'
  const result = await API.getIpInterfaceById(ipInterfaceId)

  if (id !== requestId) {
    return
  }

  if (!result.success) {
    state.value = 'error'
  } else if (!result.payload) {
    state.value = 'notFound'
  } else {
    const { nodeId, ipAddress, ifIndex } = result.payload
    const snmpIfIndex = noAddressIfIndex(ipAddress, ifIndex)

    if (snmpIfIndex !== undefined) {
      await until(() => menuStore.mainMenuLoaded).toBe(true)
      const baseHref = menuStore.mainMenu.baseHref

      if (id !== requestId) {
        return
      }
      if (baseHref) {
        window.location.replace(snmpInterfaceLink(baseHref, nodeId, snmpIfIndex))
        return
      }
    }

    router.replace(ipInterfaceRoute(nodeId, ipAddress))
  }
}

watch(() => props.ipInterfaceId, lookUp, { immediate: true })

// A lookup still pending when the page closes must not move the user from wherever they went.
onBeforeUnmount(() => {
  requestId++
})
</script>

<style lang="scss" scoped>
.onms-ip-interface-lookup {
  padding: 1.25rem;
}
</style>
