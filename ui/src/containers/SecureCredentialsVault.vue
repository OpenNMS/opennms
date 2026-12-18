<template>
  <div class="scv-page">
    <PageHeader title="Secure Credentials Vault" />
    <div class="scv-container">
      <div class="list"><SCVListVue /></div>
      <div class="form"><SCVFormVue /></div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted } from 'vue'

import SCVListVue from '@/components/SCV/SCVList.vue'
import SCVFormVue from '@/components/SCV/SCVForm.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { useScvStore } from '@/stores/scvStore'

const scvStore = useScvStore()
const { withSpinner, report } = useActionFeedback()

onMounted(async () => {
  report(await withSpinner(() => scvStore.load()))
})
</script>

<style lang="scss" scoped>
.scv-page {
  padding: 1.25rem;
}

.scv-container {
  // The height the app shell leaves for page content, shared by the list and the form, or the
  // page pushes the footer past the bottom of the window and clips it: the masthead
  // (--onms-header-height) off the top, the footer band (--onms-footer-height) off the bottom,
  // then this page's header (--onms-page-header-height), the page's 1.25rem of padding above
  // and below (2.5rem) and this container's 2px of padding above and below (0.25rem).
  --scv-content-height: calc(100vh - var(--onms-header-height, 3.75rem) - var(--onms-footer-height, 41px) - var(--onms-page-header-height, 3rem) - 2.5rem - 0.25rem);
  padding: 2px;
  margin-left: 2px;
  display: flex;
  flex-grow: 1;
  gap: 2px;

  .list {
    min-width: 200px;
    max-width: 350px;
  }
  .form {
    width: 600px;
  }
}
</style>
