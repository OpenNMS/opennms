<template>
  <div class="group-header">
    <!-- the group name is the page title, in the page header -->
    <div class="left">
      <p class="subtitle" data-test="threshold-group-repository">{{ group.rrdRepository }}</p>
      <OnmsIconButton
        :icon="InfoIcon"
        iconSize="1.2em"
        class="info-icon-button"
        title="About threshold groups"
        aria-label="About threshold groups"
        data-test="threshold-group-info-icon"
        @click="isHelpVisible = true"
      />
      <OnmsTag v-if="group.readOnly" value="Read only" data-test="threshold-group-readonly" />
      <!-- in .left, not as a third flex item, which would keep the buttons off the right edge -->
      <ThresholdHelpDialog
        :visible="isHelpVisible"
        title="Threshold groups"
        :text="GROUP_HELP"
        @close="isHelpVisible = false"
      />
    </div>

    <div class="right">
      <OnmsButton
        variant="outlined"
        data-test="threshold-group-edit"
        :disabled="group.readOnly"
        @click="emit('edit')"
      >
        Edit group
      </OnmsButton>
      <OnmsButton
        variant="outlined"
        severity="danger"
        data-test="threshold-group-delete"
        :disabled="group.readOnly"
        @click="emit('delete')"
      >
        Delete group
      </OnmsButton>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import ThresholdHelpDialog from '@/components/ThresholdConfiguration/Common/ThresholdHelpDialog.vue'
import { GROUP_HELP } from '@/lib/thresholdHelpText'
import type { ThresholdGroup } from '@/types/thresholdConfig'
import { OnmsButton, OnmsIconButton, OnmsTag } from '@opennms/onms-ui'
import InfoIcon from '@opennms/onms-ui/icons/action/Info.vue'

defineProps<{
  group: ThresholdGroup
}>()

const emit = defineEmits<{
  edit: []
  delete: []
}>()

const isHelpVisible = ref(false)
</script>

<style lang="scss" scoped>
@use '@/components/ThresholdConfiguration/Common/info-icon-button' as *;

.info-icon-button {
  @include info-icon-button;
}

.group-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1em;
  margin-bottom: 1.25em;

  .left {
    display: flex;
    align-items: center;
    gap: 0.5em;
  }

  .subtitle {
    margin: 0;
    color: var(--p-text-muted-color);
  }

  .right {
    display: flex;
    gap: 0.5em;
  }
}
</style>
