<template>
  <div class="threshold-config-container">
    <PageHeader title="Threshold Configuration" />
    <div class="tab-container">
      <ThresholdConfigTabContainer />
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted } from 'vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import ThresholdConfigTabContainer from '@/components/ThresholdConfiguration/ThresholdConfigTabContainer.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { providePageHelp } from '@/composables/usePageHelp'
import { useThreshdConfigurationStore } from '@/stores/threshdConfigurationStore'
import { useThresholdGroupStore } from '@/stores/thresholdGroupStore'

const groupStore = useThresholdGroupStore()
const threshdStore = useThreshdConfigurationStore()
const { report } = useActionFeedback()

// no page help: the Groups and Packages tabs register their own
providePageHelp()

onMounted(async () => {
  // The two configurations are independent, so one failing should not hide the other.
  const [groups, threshd] = await Promise.all([
    groupStore.fetchGroups(),
    threshdStore.fetchConfiguration()
  ])

  groupStore.fetchMetadata()

  const failure = [groups, threshd].find(result => !result.success)

  if (failure) {
    report(failure)
  }
})
</script>

<style lang="scss" scoped>
.threshold-config-container {
  padding: 1.25rem;

  .tab-container {
    padding: 0;
  }
}
</style>
