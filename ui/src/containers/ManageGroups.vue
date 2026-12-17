<template>
  <div class="manage-groups-container">
    <PageHeader title="Manage Groups" flush>
      <template v-if="store.editMode === AdminEditMode.Table" #controls>
        <OnmsButton
          label="Add New Group"
          icon="pi pi-plus"
          data-test="add-group-button"
          @click="store.openGroupEditor(null)"
        />
      </template>
    </PageHeader>
    <!-- hidden, not removed, while the editor is open: the table keeps its filter, page and sort.
         The wrapper carries the v-show: the table has several root nodes, and v-show does nothing on those -->
    <div
      v-show="store.editMode === AdminEditMode.Table"
      data-test="groups-table-wrapper"
    >
      <GroupsTable />
    </div>
    <GroupEditorPanel
      v-if="store.editMode !== AdminEditMode.Table"
      :group="store.currentGroup"
      @close="store.closeGroupEditor()"
    />
  </div>
</template>

<script setup lang="ts">
import { markRaw, onMounted, onUnmounted } from 'vue'
import { OnmsButton } from '@opennms/onms-ui'

import GroupEditorPanel from '@/components/ManageGroups/GroupEditorPanel.vue'
import GroupsTable from '@/components/ManageGroups/GroupsTable.vue'
import GroupsAbout from '@/components/ManageGroups/GroupsAbout.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { providePageHelp } from '@/composables/usePageHelp'
import { useGroupAdminStore } from '@/stores/groupAdminStore'
import { AdminEditMode } from '@/types/adminWrite'

const { withSpinner, report } = useActionFeedback()
const store = useGroupAdminStore()

providePageHelp({ title: 'Groups', component: markRaw(GroupsAbout) })

onMounted(async () => {
  report(await withSpinner(() => store.populate()))
})

// the editor panel replaces the table on this route; leaving the page closes it
onUnmounted(() => {
  store.closeGroupEditor()
})
</script>

<style lang="scss" scoped>
.manage-groups-container {
  display: flex;
  flex-direction: column;
  gap: 1rem;
  padding: 1.25rem;
}
</style>
