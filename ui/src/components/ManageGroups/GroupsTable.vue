<template>
  <TableCard class="groups-table">
    <OnmsSearchInput
      v-if="store.groups.length"
      v-model="filter"
      class="groups-filter"
      placeholder="Filter groups"
      aria-label="Filter groups"
      data-test="groups-filter"
    />

    <OnmsTable
      v-if="store.groups.length"
      v-model:first="first"
      :value="filteredGroups"
      paginator
      dataKey="name"
      :rows="10"
      :rowsPerPageOptions="[10, 20, 50, 100]"
      class="data-table"
      data-test="groups-table"
    >
      <OnmsColumn
        field="name"
        header="Group Name"
        sortable
      >
        <template #body="{ data }">
          <div class="group-name-cell">
            <span class="group-name">{{ data.name }}</span>
            <OnmsTag
              v-if="isProtected(data.name)"
              value="system"
              severity="secondary"
              v-onms-tooltip.top="'System group: cannot be deleted or renamed'"
            />
          </div>
        </template>
      </OnmsColumn>
      <OnmsColumn
        field="comments"
        header="Comments"
        sortable
      >
        <template #body="{ data }">
          <span
            v-if="data.comments"
            class="comments"
            v-onms-tooltip.top="data.comments"
            data-test="group-comments"
          >{{ data.comments }}</span>
        </template>
      </OnmsColumn>
      <OnmsColumn header="Members">
        <template #body="{ data }">
          <span class="members">{{ (data.users ?? []).join(', ') || '--' }}</span>
        </template>
      </OnmsColumn>
      <OnmsColumn
        header="Actions"
        class="actions-column"
      >
        <template #body="{ data }">
          <div class="action-container">
            <OnmsIconButton
              :icon="Edit"
              :title="`Edit ${data.name}`"
              :aria-label="`Edit ${data.name}`"
              class="row-action"
              data-test="edit-group-button"
              @click="openEditor(data)"
            />
            <OnmsIconButton
              :icon="Delete"
              severity="danger"
              :disabled="isProtected(data.name)"
              :title="`Delete ${data.name}`"
              :aria-label="`Delete ${data.name}`"
              class="row-action"
              data-test="delete-group-button"
              @click="askDelete(data)"
            />
            <OnmsIconButton
              :icon="MoreVert"
              title="More actions"
              :aria-label="`More actions for ${data.name}`"
              class="row-action"
              data-test="group-actions-menu-button"
              @click="toggleRowMenu($event, data)"
            />
          </div>
        </template>
      </OnmsColumn>
      <template #empty>
        <EmptyList
          :content="noMatchContent"
          data-test="no-match"
        />
      </template>
    </OnmsTable>

    <OnmsMenu
      ref="rowMenu"
      :items="rowMenuItems"
    />

    <div v-if="!store.groups.length">
      <EmptyList
        :content="emptyListContent"
        data-test="empty-list"
      />
    </div>
  </TableCard>

  <GroupRenameDialog
    v-model:visible="showRename"
    :groupName="actionGroupName"
    :version="actionVersion"
  />
  <OnmsConfirmationDialog
    :visible="showDeleteConfirmation"
    title="Delete Group"
    actionButtonText="Delete"
    @ok="confirmDelete"
    @cancel="cancelDelete"
  >
    <template #content>
      <p>
        Are you sure you want to delete the group <strong>{{ groupToDelete?.name }}</strong>?
        A group that an on-call role or a destination path refers to cannot be deleted. This action cannot be undone.
      </p>
    </template>
  </OnmsConfirmationDialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import { OnmsColumn, OnmsConfirmationDialog, OnmsIconButton, OnmsMenu, OnmsMenuItem, OnmsSearchInput, OnmsTable, OnmsTag } from '@opennms/onms-ui'

import EmptyList from '@/components/Common/EmptyList.vue'
import TableCard from '@/components/Common/TableCard.vue'
import GroupRenameDialog from '@/components/ManageGroups/GroupRenameDialog.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import useAdminWriteFeedback from '@/composables/useAdminWriteFeedback'
import Delete from '@opennms/onms-ui/icons/action/Delete.vue'
import Edit from '@opennms/onms-ui/icons/action/Edit.vue'
import MoreVert from '@opennms/onms-ui/icons/navigation/MoreVert.vue'
import { useGroupAdminStore } from '@/stores/groupAdminStore'
import { ManagedGroup, PROTECTED_GROUP_NAMES } from '@/types/groupAdmin'

const store = useGroupAdminStore()
const { withSpinner } = useActionFeedback()
const { reportWrite } = useAdminWriteFeedback()

const showRename = ref(false)
const actionGroupName = ref('')
const actionVersion = ref(0)
const showDeleteConfirmation = ref(false)
const groupToDelete = ref<ManagedGroup | null>(null)

const emptyListContent = {
  msg: 'No groups found.'
}

// the table only shows while there are groups, so an empty table means the filter matched none
const noMatchContent = {
  msg: 'No groups match the filter.'
}

const filter = ref('')
const first = ref(0)

// client-side: name, comments and member ids, ignoring case; the paginator goes back to page 1
const filteredGroups = computed(() => {
  const term = (filter.value ?? '').trim().toLowerCase()
  if (!term) {
    return store.groups
  }
  return store.groups.filter(g => [g.name, g.comments, ...(g.users ?? [])]
    .some(v => (v ?? '').toLowerCase().includes(term)))
})
watch(filter, () => {
  first.value = 0
})

const isProtected = (name: string) => PROTECTED_GROUP_NAMES.includes(name)

// the editor panel replaces this table (see ManageGroups)
const openEditor = (group: ManagedGroup | null) => store.openGroupEditor(group)

const openRename = (group: ManagedGroup) => {
  actionGroupName.value = group.name
  actionVersion.value = group.version
  showRename.value = true
}

const askDelete = (group: ManagedGroup) => {
  groupToDelete.value = group
  showDeleteConfirmation.value = true
}

// Secondary row actions live in a single shared overflow menu (Edit and Delete
// stay inline); the target is captured on open so one menu serves every row.
const rowMenu = ref()
const rowMenuTarget = ref<ManagedGroup | null>(null)
const rowMenuItems = computed<OnmsMenuItem[]>(() => {
  const target = rowMenuTarget.value
  if (!target) {
    return []
  }
  return [
    { label: 'Rename', disabled: isProtected(target.name), command: () => openRename(target) }
  ]
})

const toggleRowMenu = (event: Event, group: ManagedGroup) => {
  rowMenuTarget.value = group
  rowMenu.value?.toggle(event)
}

const confirmDelete = async () => {
  const group = groupToDelete.value
  if (group) {
    const result = await withSpinner(() => store.deleteGroup(group.name, group.version))
    // no banner here: a failure, stale or not, is a snackbar; the confirmation closes either way
    reportWrite(result, `Group '${group.name}' deleted.`)
  }
  showDeleteConfirmation.value = false
  groupToDelete.value = null
}

const cancelDelete = () => {
  showDeleteConfirmation.value = false
  groupToDelete.value = null
}
</script>

<style lang="scss" scoped>
.groups-table {
  padding: 25px;
}

.group-name {
  font-weight: 600;
}

// headers stay on one line
.groups-table :deep(thead th) {
  white-space: nowrap;
}

// the name and its tag stay on one line
.group-name-cell {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  white-space: nowrap;
}

.members {
  font-size: 0.875rem;
  color: var(--p-text-muted-color);
}

// a long comment is cut off at about 30 characters; the tooltip has all of it
.comments {
  display: inline-block;
  max-width: 30ch;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: bottom;
}

.groups-filter {
  display: block;
  margin-bottom: 0.75rem;
  max-width: 24rem;
}

// the three row actions stay on one line, in a column no wider than they need
.groups-table :deep(.actions-column) {
  width: 1%;
}

.action-container {
  display: flex;
}

.row-action {
  width: 2.25rem;
  height: 2.25rem;
  padding: 0;
}
</style>
