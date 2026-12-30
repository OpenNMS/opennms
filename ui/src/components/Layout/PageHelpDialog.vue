<template>
  <OnmsDialog
    :visible="visible"
    modal
    :header="`About ${(section ?? page)?.title ?? pageTitle}`"
    :width="width ?? 'min(47.5rem, 95vw)'"
    data-test="page-help-dialog"
    @update:visible="(value: boolean) => emit('update:visible', value)"
  >
    <div
      v-if="page && section"
      class="about-stack"
      data-test="page-help-stack"
    >
      <OnmsTogglePanel
        v-model:collapsed="pageCollapsed"
        :header="`About ${page.title}`"
        data-test="page-help-page-panel"
      >
        <div class="about-content">
          <component
            :is="page.component"
            v-bind="page.props"
          />
        </div>
      </OnmsTogglePanel>
      <div class="about-content">
        <component
          :is="section.component"
          v-bind="section.props"
        />
      </div>
    </div>
    <div
      v-else-if="section ?? page"
      class="about-content"
    >
      <component
        :is="(section ?? page)!.component"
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
// the page's, the page help sits in a collapsed panel on top so it stays reachable
// (headed by its own title, as the page's `i` names it), and the section help goes below it. Each keeps its own help row, so a help's
// side-by-side `.help-section` columns still work.
const props = defineProps<{
  visible: boolean
  pageTitle: string
  page?: PageHelpEntry
  section?: PageHelpEntry
  // narrower for help with a single column, such as one field's
  width?: string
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
// the page panel on top, the section help under it, both full width
.about-stack {
  display: flex;
  flex-direction: column;
  gap: 1.5rem;
}

.about-content {
  display: flex;
  gap: 2.5rem;
  flex-wrap: wrap;

  :deep(.help-section) {
    flex: 1;
    min-width: 20rem;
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
