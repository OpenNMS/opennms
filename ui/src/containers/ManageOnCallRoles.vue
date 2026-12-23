<template>
  <div class="manage-oncall-roles-container">
    <PageHeader title="Manage On-Call Roles" flush>
      <template v-if="store.editMode === AdminEditMode.Table" #controls>
        <OnmsButton
          label="Add New On-Call Role"
          icon="pi pi-plus"
          data-test="add-oncall-role-button"
          @click="store.openRoleEditor(null)"
        />
      </template>
    </PageHeader>
    <!-- hidden, not removed, while the editor is open: the table keeps its filter, page and sort.
         The wrapper carries the v-show: the table has several root nodes, and v-show does nothing on those -->
    <div
      v-show="store.editMode === AdminEditMode.Table"
      data-test="oncall-roles-table-wrapper"
    >
      <OnCallRolesTable />
    </div>
    <OnCallRoleEditorPanel
      v-if="store.editMode !== AdminEditMode.Table"
      :role="store.currentRole"
      @close="store.closeRoleEditor()"
    />
  </div>
</template>

<script setup lang="ts">
import { markRaw, onMounted, onUnmounted } from 'vue'
import { OnmsButton } from '@opennms/onms-ui'

import OnCallRoleEditorPanel from '@/components/OnCallRoles/OnCallRoleEditorPanel.vue'
import OnCallRolesTable from '@/components/OnCallRoles/OnCallRolesTable.vue'
import OnCallRolesAbout from '@/components/OnCallRoles/OnCallRolesAbout.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { providePageHelp } from '@/composables/usePageHelp'
import { useOnCallRoleAdminStore } from '@/stores/onCallRoleAdminStore'
import { AdminEditMode } from '@/types/adminWrite'

const { withSpinner, report } = useActionFeedback()
const store = useOnCallRoleAdminStore()

providePageHelp({ title: 'On-Call Roles', component: markRaw(OnCallRolesAbout) })

onMounted(async () => {
  report(await withSpinner(() => store.populate()))
})

// the editor panel replaces the table on this route; leaving the page closes it
onUnmounted(() => {
  store.closeRoleEditor()
})
</script>

<style lang="scss" scoped>
.manage-oncall-roles-container {
  display: flex;
  flex-direction: column;
  gap: 1rem;
  padding: 1.25rem;
}
</style>
