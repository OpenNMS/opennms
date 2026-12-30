<template>
  <div class="help-section">
    <p v-for="(paragraph, index) in paragraphs" :key="index" class="help-paragraph">{{ paragraph }}</p>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{
  text: string
}>()

// The help copy is stored as prose with blank lines between paragraphs; split so it renders as such
// rather than as one wall of text.
const paragraphs = computed(() => props.text.split(/\n\s*\n/).map(paragraph => paragraph.replace(/\s+/g, ' ').trim()))
</script>

<style lang="scss" scoped>
.help-paragraph {
  margin: 0 0 1em 0;
  line-height: 1.5;
}
</style>
