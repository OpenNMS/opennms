<template>
  <div class="manage-categories-container">
    <PageHeader title="Surveillance Categories" flush>
      <template #controls>
        <OnmsButton
          label="Add New Category"
          icon="pi pi-plus"
          data-test="add-category-button"
          @click="openEditor(null)"
        />
      </template>
    </PageHeader>
    <CategoriesTable @edit="openEditor" />
    <CategoryEditorDialog
      v-model:visible="showEditor"
      :category="categoryToEdit"
    />
    <NodeCategoriesDialog
      :visible="nodeId !== null"
      :nodeId="nodeId"
      @update:visible="(value: boolean) => { if (!value) closeNodeDialog() }"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, markRaw, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { OnmsButton, useOnmsToast } from '@opennms/onms-ui'

import PageHeader from '@/components/Layout/PageHeader.vue'
import CategoriesAbout from '@/components/ManageCategories/CategoriesAbout.vue'
import CategoriesTable from '@/components/ManageCategories/CategoriesTable.vue'
import CategoryEditorDialog from '@/components/ManageCategories/CategoryEditorDialog.vue'
import NodeCategoriesDialog from '@/components/ManageCategories/NodeCategoriesDialog.vue'
import { useCategoryAdminStore } from '@/stores/categoryAdminStore'
import { providePageHelp } from '@/composables/usePageHelp'
import { AdminCategory } from '@/types/categoryAdmin'

const store = useCategoryAdminStore()
const route = useRoute()
const router = useRouter()

// the editor dialog, for a new category (null) or one from the table
const showEditor = ref(false)
const categoryToEdit = ref<AdminCategory | null>(null)

const openEditor = (category: AdminCategory | null) => {
  categoryToEdit.value = category
  showEditor.value = true
}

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
