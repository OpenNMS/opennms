<template>
  <div class="threshold-groups-tab">
    <p class="intro">
      A threshold group collects the thresholds evaluated against one RRD repository. It takes effect once
      a threshd package applies it.
    </p>

    <ThresholdGroupsTable />
  </div>
</template>

<script setup lang="ts">
import { markRaw } from 'vue'
import ThresholdGroupsTable from '@/components/ThresholdConfiguration/ThresholdGroupsTable.vue'
import ThresholdHelpText from '@/components/ThresholdConfiguration/Common/ThresholdHelpText.vue'
import usePageHelp from '@/composables/usePageHelp'
import { GROUP_HELP } from '@/lib/thresholdHelpText'

const props = defineProps<{
  // whether this is the selected tab: hidden tabs stay mounted
  active: boolean
}>()

usePageHelp(
  { title: 'Threshold Groups', component: markRaw(ThresholdHelpText), props: { text: GROUP_HELP }},
  { active: () => props.active }
)
</script>

<style lang="scss" scoped>
.threshold-groups-tab {
  .intro {
    margin: 0 0 1em 0;
  }
}
</style>
