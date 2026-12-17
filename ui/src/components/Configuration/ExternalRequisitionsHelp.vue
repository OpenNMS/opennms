<template>
  <div
    v-for="(column, index) in columns"
    :key="index"
    class="help-section"
    data-test="external-requisitions-help-section"
  >
    <template
      v-for="entry in column"
      :key="entry.title"
    >
      <div class="section-title">{{ entry.title }}</div>
      <p>
        {{ entry.text }}
        <a
          :href="entry.link"
          target="_blank"
          rel="noopener"
        >Read the full article</a>
      </p>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import { EXTERNAL_SOURCE_HELP, ExternalSourceHelpTopic } from './copy/externalSourceHelp'

// The help for External Requisitions: every external source type (the page help), or with
// `topic` only that one (the requisition form's help for the selected source).
const props = defineProps<{
  topic?: ExternalSourceHelpTopic
}>()

const columns = computed<ExternalSourceHelpTopic[][]>(() => props.topic ? [[props.topic]] : EXTERNAL_SOURCE_HELP)
</script>
