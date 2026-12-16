<template>
  <NodeDetailsBanner
    :severity="status ? SERVICE_STATUS_COLORS[status.status] : 'none'"
    role="status"
    data-test="ip-interface-status"
  >
    <!-- The icons are hidden from assistive technology: the message says the status. -->
    <template v-if="status">
      <ServiceStatusIcon
        :status="status.status"
        class="ip-interface-status-icon"
        aria-hidden="true"
        data-test="ip-interface-status-icon"
      />
      <strong class="ip-interface-status-message">{{ status.message }}</strong>
    </template>
    <template v-else-if="loadFailed">
      <ServiceStatusIcon
        status="unknown"
        class="ip-interface-status-icon"
        aria-hidden="true"
        data-test="ip-interface-status-icon"
      />
      <span>Interface status is unavailable.</span>
    </template>
    <span v-else>Checking interface status&hellip;</span>
  </NodeDetailsBanner>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import API from '@/services/index'
import useVisiblePolling from '@/composables/useVisiblePolling'
import ServiceStatusIcon from '@/components/Common/ServiceStatusIcon.vue'
import NodeDetailsBanner from '@/components/Nodes/NodeDetailsBanner.vue'
import { SERVICE_STATUS_COLORS } from '@/lib/serviceStatus'
import { IpInterfaceService } from '@/types'
import { computeIpInterfaceStatus, IpInterfaceStatus } from './ipInterfaceStatus'

const POLL_INTERVAL_MS = 60_000

// The state of the interface's monitored services, refreshed while the page is in view. It comes
// from outages, so it shows a service status, tinted with that status's severity color.
const props = defineProps<{
  nodeId: string
  /** The address as stored, scope included. */
  ipAddress: string
  isManaged: string | null
}>()

// For the address in `servicesFor`: a refresh replaces them only when it succeeds, so a failed
// one keeps what is on screen.
const services = ref<IpInterfaceService[]>()
const servicesFor = ref<string>()
const loadFailed = ref(false)
let requestId = 0

const key = () => `${props.nodeId}|${props.ipAddress}`

const status = computed<IpInterfaceStatus | undefined>(() =>
  computeIpInterfaceStatus(props.isManaged, servicesFor.value === key() ? services.value : undefined))

const fetchStatus = async () => {
  const id = ++requestId
  const forKey = key()
  const result = await API.getIpInterfaceServices(props.nodeId, props.ipAddress)

  // An answer for an address the page has since left, or overtaken by a later request.
  if (id !== requestId) {
    return
  }

  if (result.success && result.payload) {
    services.value = result.payload
    servicesFor.value = forKey
    loadFailed.value = false
  } else if (servicesFor.value !== forKey) {
    loadFailed.value = true
  }
}

useVisiblePolling(fetchStatus, POLL_INTERVAL_MS)

watch(key, () => {
  loadFailed.value = false
  fetchStatus()
}, { immediate: true })

defineExpose({ fetchStatus })
</script>

<style lang="scss" scoped>
.ip-interface-status-icon {
  margin-right: 0.5rem;
}

.ip-interface-status-message {
  vertical-align: middle;
}
</style>
