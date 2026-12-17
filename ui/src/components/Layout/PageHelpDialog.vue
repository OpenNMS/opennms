<template>
  <OnmsDialog
    :visible="visible"
    modal
    :header="`About ${(section ?? page)?.title ?? pageTitle}`"
    width="min(47.5rem, 95vw)"
    data-test="page-help-dialog"
    @update:visible="(value: boolean) => emit('update:visible', value)"
  >
    <div class="about-content">
      <template v-if="page && section">
        <OnmsTogglePanel
          v-model:collapsed="pageCollapsed"
          :header="`About ${pageTitle}`"
          data-test="page-help-page-panel"
        >
          <component
            :is="page.component"
            v-bind="page.props"
          />
        </OnmsTogglePanel>
        <component
          :is="section.component"
          v-bind="section.props"
        />
      </template>
      <component
        :is="(section ?? page)!.component"
        v-else-if="section ?? page"
        v-bind="(section ?? page)!.props"
      />
    </div>
  </OnmsDialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { OnmsDialog, OnmsTogglePanel } from '@opennms/onms-ui'
import type { PageHelpEntry } from '@/types'

// The page's help dialog. When a tab supplies its own `section` help alongside
// the page's, the page help sits in a collapsed panel on top so it stays reachable.
const props = defineProps<{
  visible: boolean
  pageTitle: string
  page?: PageHelpEntry
  section?: PageHelpEntry
}>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
}>()

const pageCollapsed = ref(true)

watch(() => props.visible, (visible) => {
  if (visible) {
    pageCollapsed.value = true
  }
})
</script>

<style scoped lang="scss">
.about-content {
  display: flex;
  gap: 2.5rem;
  flex-wrap: wrap;

  :deep(.help-section) {
    flex: 1;
    min-width: 320px;
  }

  :deep(.section-title) {
    font-size: 1rem;
    font-weight: 600;
    margin-bottom: 0.5rem;
  }

  :deep(p) {
    margin: 0 0 0.75rem 0;
    font-size: 0.9rem;
    line-height: 1.5;
  }
}
</style>
