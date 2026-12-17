<template>
  <div class="help-page">
    <div>
      <PageHeader :title="title" />
      <p class="page-subtitle">{{ subtitle }}</p>
    </div>

    <slot />

    <section v-for="section in sections" :key="section.title" class="help-section" data-test="help-section">
      <h2 class="section-title">{{ section.title }}</h2>
      <div class="tile-grid">
        <ResourceTile v-for="link in section.links" :key="link.href" :link="link" />
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import PageHeader from '@/components/Layout/PageHeader.vue'
import ResourceTile from '@/components/Help/ResourceTile.vue'
import { HelpSection } from '@/types/help'

defineProps<{
  title: string
  subtitle: string
  sections: HelpSection[]
}>()

</script>

<style scoped lang="scss">
.help-page {
  display: flex;
  flex-direction: column;
  gap: 2rem;
  padding: 1.25rem 1.25rem 2rem 1.25rem;
  max-width: 72rem;
}
.page-subtitle {
  margin: -0.5rem 0 0 0;
  color: var(--p-text-muted-color);
  max-width: 48rem;
}
.section-title {
  margin: 0 0 0.75rem 0;
  font-size: 0.8rem;
  font-weight: 600;
  letter-spacing: 0.06em;
  text-transform: uppercase;
  color: var(--p-text-muted-color);
}
.tile-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(18rem, 1fr));
  gap: 1rem;
}
</style>
