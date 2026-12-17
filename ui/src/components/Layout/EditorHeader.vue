<template>
  <div
    class="editor-header"
    data-test="editor-header"
  >
    <BackButton
      :label="backLabel"
      @click="emit('back')"
    />
    <h2
      class="editor-title"
      data-test="editor-title"
    >
      <slot>{{ title }}</slot>
    </h2>
  </div>
</template>

<script setup lang="ts">
import BackButton from '@/components/Layout/BackButton.vue'

// The top of an editor shown inside a tab or in place of a table: Back to the list it came from,
// right above the form's own heading, so every in-page editor puts both in the same place.
defineProps<{
  backLabel: string
  title?: string
}>()

const emit = defineEmits<{
  back: []
}>()
</script>

<style scoped lang="scss">
.editor-header {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 0.25rem;
  margin-bottom: 1rem;
}

.editor-title {
  margin: 0;
  font-size: 1.1rem;
  font-weight: 600;
  color: var(--p-text-color);
  overflow-wrap: anywhere;
}
</style>
