<template>
  <div class="threshold-edit-page">
    <PageHeader
      :title="title"
      :back="back"
      :crumbs="crumbs"
    />
    <div
      v-if="notFoundMessage"
      class="not-found-container"
      data-test="threshold-edit-not-found"
    >
      <p>{{ notFoundMessage }}</p>
      <OnmsButton
        label="Go Back"
        data-test="threshold-edit-not-found-back"
        @click="emit('back')"
      />
    </div>
    <div
      v-else
      class="main-content"
    >
      <div class="basic-info">
        <div
          class="section-content"
          :class="{ wide }"
        >
          <h3>{{ sectionTitle }}</h3>
          <slot />
          <div class="spacer"></div>
          <div class="action-container">
            <OnmsButton
              variant="outlined"
              label="Cancel"
              data-test="threshold-edit-cancel"
              @click="emit('cancel')"
            />
            <OnmsButton
              :label="saveLabel"
              :disabled="saveDisabled"
              data-test="threshold-edit-save"
              @click="emit('save')"
            />
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import PageHeader from '@/components/Layout/PageHeader.vue'
import type { PageBack, PageCrumb } from '@/types'
import { OnmsButton } from '@opennms/onms-ui'

// Page shell shared by the threshold create/edit pages: the page header (Back to the parent, and the trail when
// the page has a grandparent), then the form. `back` is emitted only by the not-found state's Go Back.
defineProps<{
  title: string
  back: PageBack
  crumbs?: PageCrumb[]
  sectionTitle: string
  saveLabel: string
  saveDisabled?: boolean
  wide?: boolean
  notFoundMessage?: string
}>()

const emit = defineEmits<{
  back: []
  cancel: []
  save: []
}>()
</script>

<style scoped lang="scss">
@use '@/styles/onms-typography' as *;

.threshold-edit-page {
  padding: 1.25rem;
}

.main-content {
  padding: 1.875rem;

  border-radius: 8px;
  background: var(--p-content-background);

  .basic-info {
    border-width: 1px;
    border-style: solid;
    border-color: var(--p-content-border-color);
    padding: 10px;
    border-radius: 8px;

    .section-content {
      width: 50%;

      &.wide {
        width: 100%;
      }
    }
  }

  .spacer,
  :slotted(.spacer) {
    min-height: 0.5em;
  }

  .action-container {
    display: flex;
    justify-content: flex-end;
    gap: 10px;
  }
}

.not-found-container {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 25px;

  p {
    @include onms-headline3;
    margin: 0;
  }
}
</style>
