<template>
  <div class="manage-categories-container">
    <PageHeader title="Surveillance Categories" flush>
      <template #controls>
        <OnmsButton
          label="Add New Category"
          icon="pi pi-plus"
          data-test="add-category-button"
          @click="table?.openCreate()"
        />
      </template>
    </PageHeader>
    <CategoriesTable ref="table" />
    <NodeCategoriesDialog
      :visible="nodeId !== null"
      :nodeId="nodeId"
      @update:visible="(value: boolean) => { if (!value) closeNodeDialog() }"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, markRaw, onMounted, useTemplateRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { OnmsButton, useOnmsToast } from '@opennms/onms-ui'

import PageHeader from '@/components/Layout/PageHeader.vue'
import CategoriesAbout from '@/components/ManageCategories/CategoriesAbout.vue'
import CategoriesTable from '@/components/ManageCategories/CategoriesTable.vue'
import NodeCategoriesDialog from '@/components/ManageCategories/NodeCategoriesDialog.vue'
import { useCategoryAdminStore } from '@/stores/categoryAdminStore'
import { providePageHelp } from '@/composables/usePageHelp'

const store = useCategoryAdminStore()
const table = useTemplateRef<InstanceType<typeof CategoriesTable>>('table')
const route = useRoute()
const router = useRouter()

// ?node=<id> is the node page's entry point: edit one node's memberships
const nodeId = computed<number | null>(() => {
  const raw = route.query.node
  return typeof raw === 'string' && /^\d+$/.test(raw) ? Number(raw) : null
})

const closeNodeDialog = () => {
  const { node: _node, ...rest } = route.query
  router.replace({ query: rest })
}

providePageHelp({ title: 'Surveillance Categories', component: markRaw(CategoriesAbout) })

const { showToast } = useOnmsToast()

onMounted(async () => {
  if (!(await store.getCategories())) {
    showToast({ message: 'Failed to load surveillance categories.', severity: 'error' })
  }
})
</script>

<style lang="scss" scoped>
.manage-categories-container {
  display: flex;
  flex-direction: column;
  gap: 1rem;
  padding: 1.25rem;
}
</style>
