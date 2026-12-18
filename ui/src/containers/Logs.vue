<template>
  <div class="logs-page">
    <PageHeader title="Logs" />
    <div class="onms-row">
      <div class="onms-col-12">
        <div class="card">
          <div class="onms-row">
            <div class="onms-col-3">
              <Logs />
            </div>
            <div :class="`onms-col-9`">
              <Editor />
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted } from 'vue'

import Editor from '@/components/Logs/Editor.vue'
import Logs from '@/components/Logs/Logs.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import { useLogStore } from '@/stores/logStore'

const logStore = useLogStore()

onMounted(() => logStore.getLogs())
</script>

<style scoped lang="scss">
@import '@/styles/onms-typography';
@import '@/styles/onms-elevation';

.logs-page {
  padding: 1.25rem;
}

.card {
  @include onms-elevation(2);
  background: var(--p-content-background);
  padding: 15px;
  position: relative;
}
</style>
