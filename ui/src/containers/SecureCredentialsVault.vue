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
