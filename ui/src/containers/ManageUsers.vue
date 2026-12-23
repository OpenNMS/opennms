<template>
  <div class="manage-users-container">
    <PageHeader title="Manage Users" flush>
      <template v-if="store.editMode === AdminEditMode.Table" #controls>
        <OnmsButton
          label="Add New User"
          icon="pi pi-plus"
          data-test="add-user-button"
          @click="store.openUserEditor(null)"
        />
      </template>
    </PageHeader>
    <!-- hidden, not removed, while the editor is open: the table keeps its filter, page and sort.
         The wrapper carries the v-show: the table has several root nodes, and v-show does nothing on those -->
    <div
      v-show="store.editMode === AdminEditMode.Table"
      data-test="users-table-wrapper"
    >
      <UsersTable />
    </div>
    <UserEditorPanel
      v-if="store.editMode !== AdminEditMode.Table"
      :user="store.currentUser"
      @close="store.closeUserEditor()"
    />
  </div>
</template>

<script setup lang="ts">
import { markRaw, onMounted, onUnmounted } from 'vue'
import { OnmsButton } from '@opennms/onms-ui'

import UserEditorPanel from '@/components/ManageUsers/UserEditorPanel.vue'
import UsersTable from '@/components/ManageUsers/UsersTable.vue'
import UsersAbout from '@/components/ManageUsers/UsersAbout.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { providePageHelp } from '@/composables/usePageHelp'
import { useUserAdminStore } from '@/stores/userAdminStore'
import { AdminEditMode } from '@/types/adminWrite'

const { withSpinner, report } = useActionFeedback()
const store = useUserAdminStore()

providePageHelp({ title: 'Users', component: markRaw(UsersAbout) })

onMounted(async () => {
  report(await withSpinner(() => store.populate()))
})

// the editor panel replaces the table on this route; leaving the page closes it
onUnmounted(() => {
  store.closeUserEditor()
})
</script>

<style lang="scss" scoped>
.manage-users-container {
  display: flex;
  flex-direction: column;
  gap: 1rem;
  padding: 1.25rem;
}
</style>
