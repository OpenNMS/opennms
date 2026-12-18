<template>
  <div class="threshd-packages-tab">
    <p class="intro">
      A threshd package selects interfaces with a filter and names the threshold groups applied to them.
    </p>

    <ThresholdPackagesTable />
  </div>
</template>

<script setup lang="ts">
import { markRaw } from 'vue'
import ThresholdPackagesTable from '@/components/ThresholdConfiguration/ThresholdPackagesTable.vue'
import ThresholdHelpText from '@/components/ThresholdConfiguration/Common/ThresholdHelpText.vue'
import usePageHelp from '@/composables/usePageHelp'
import { PACKAGE_HELP } from '@/lib/thresholdHelpText'

const props = defineProps<{
  // whether this is the selected tab: hidden tabs stay mounted
  active: boolean
}>()

usePageHelp(
  { title: 'Threshd Packages', component: markRaw(ThresholdHelpText), props: { text: PACKAGE_HELP }},
  { active: () => props.active }
)
</script>

<style lang="scss" scoped>
.threshd-packages-tab {
  display: flex;
  flex-direction: column;
  gap: 1em;

  .intro {
    margin: 0;
  }
}
</style>
