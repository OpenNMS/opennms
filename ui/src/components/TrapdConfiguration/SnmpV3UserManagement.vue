<template>
  <TableCard
    class="snmp-v3-user-management"
    data-test="snmpv3-user-management"
    v-if="!store.createUserDrawerState.visible"
  >
    <div class="header">
      <div class="section-left">
        <h3>SNMPv3 User Management</h3>
      </div>
      <div class="section-right">
        <OnmsButton
          data-test="add-user-button"
          label="Add User"
          @click="store.openCreateUserDrawer(CreateEditMode.Create, -1)"
        />
      </div>
    </div>
    <div class="info-section">
      <span>Configure SNMPv3 user settings.</span>
    </div>
    <div class="table-container">
      <OnmsTable
        :value="tableRecords"
        aria-label="SNMPv3 Users Table"
      >
        <OnmsColumn
          field="securityName"
          header="Security Name"
          sortable
        />
        <OnmsColumn
          field="securityLevel"
          header="Security Level"
          sortable
        >
          <template #body="{ data }">
            {{ displaySecurityLevel(data.securityLevel) }}
          </template>
        </OnmsColumn>
        <OnmsColumn
          field="authProtocol"
          header="Authentication Protocol"
          sortable
        />
        <OnmsColumn
          field="privacyProtocol"
          header="Privacy Protocol"
          sortable
        />
        <OnmsColumn header="Action">
          <template #body="{ data }">
            <div class="action-container">
              <OnmsIconButton
                aria-label="Edit User"
                data-test="edit-user-button"
                :icon="Edit"
                @click="store.openCreateUserDrawer(CreateEditMode.Edit, userIndex(data))"
              />
              <OnmsIconButton
                aria-label="Delete User"
                data-test="delete-user-button"
                :icon="Delete"
                @click="openDeleteUserDialog(userIndex(data))"
              />
            </div>
          </template>
        </OnmsColumn>
        <template #empty>
          <EmptyList :content="{ msg: 'No SNMPv3 users found' }" />
        </template>
      </OnmsTable>
    </div>
    <DeleteUserConfirmationDialog
      :index="deleteUserIndex"
      :visible="deleteDialogVisible"
      @close="cancelDeleteUser"
      @confirm="confirmDeleteUser"
    />
  </TableCard>
</template>

<script setup lang="ts">
import { markRaw, ref, watch } from 'vue'

import { OnmsButton, OnmsColumn, OnmsIconButton, OnmsTable } from '@opennms/onms-ui'
import Delete from '@opennms/onms-ui/icons/action/Delete.vue'
import Edit from '@opennms/onms-ui/icons/action/Edit.vue'
import usePageHelp from '@/composables/usePageHelp'
import useSnackbar from '@/composables/useSnackbar'
import { updateTrapdConfiguration } from '@/services/trapdConfigurationService'
import { useTrapdConfigStore } from '@/stores/trapdConfigStore'
import { CreateEditMode } from '@/types'
import { SnmpV3User, TrapConfig } from '@/types/trapConfig'
import EmptyList from '../Common/EmptyList.vue'
import TableCard from '../Common/TableCard.vue'
import DeleteUserConfirmationDialog from './Dialog/DeleteUserConfirmationDialog.vue'
import SnmpV3UsersHelp from './SnmpV3UsersHelp.vue'
import { SECURITY_LEVEL_OPTIONS } from '@/lib/trapdValidator'

const store = useTrapdConfigStore()
const { showSnackBar } = useSnackbar()
const tableRecords = ref<SnmpV3User[]>([])
const deleteUserIndex = ref<number | null>(null)
const deleteDialogVisible = ref<boolean>(false)
const isDeleting = ref(false)

// The root v-if only hides the table while the user editor is open: this component stays mounted,
// so its help stays in the page header then (the editor has no help of its own)
// whether this tab is the one shown, from the tab's owner: its help shows only then
const props = defineProps<{
  active: boolean
}>()

usePageHelp({ title: 'SNMPv3 User Management', component: markRaw(SnmpV3UsersHelp) }, { active: () => props.active })

// Resolve a row back to its index in the store's user list. DataTable may
// reorder rows when sorting, so we can't rely on the rendered row index.
const userIndex = (user: SnmpV3User) => store.snmpV3Users.indexOf(user)

const openDeleteUserDialog = (index: number) => {
  deleteUserIndex.value = index
  deleteDialogVisible.value = true
}

const cancelDeleteUser = () => {
  deleteUserIndex.value = null
  deleteDialogVisible.value = false
}

const displaySecurityLevel = (level: number) => {
  const index = level - 1

  if (index < 0 || index > 2) {
    return '--'
  }

  return SECURITY_LEVEL_OPTIONS[index]._text
}

const confirmDeleteUser = async () => {
  if (deleteUserIndex.value === null || isDeleting.value) {
    cancelDeleteUser()
    return
  }

  if (!store.snmpV3Users[deleteUserIndex.value]) {
    showSnackBar({ msg: 'SNMPv3 user not found.', error: true })
    cancelDeleteUser()
    return
  }

  try {
    isDeleting.value = true
    const payload: TrapConfig = { ...store.trapdConfig }
    payload.snmpv3User = payload.snmpv3User.filter((_, idx) => idx !== deleteUserIndex.value)
    await updateTrapdConfiguration(payload)
    await store.fetchTrapConfig()
    cancelDeleteUser()
    showSnackBar({ msg: 'SNMPv3 user deleted successfully.' })
  } catch (err) {
    const msg = err instanceof Error ? err.message : 'Failed to delete SNMPv3 user.'
    showSnackBar({ msg, error: true })
  } finally {
    isDeleting.value = false
  }
}

watch(
  () => store.snmpV3Users, () => {
    tableRecords.value = store.snmpV3Users || []
  }, { immediate: true, deep: true }
)
</script>

<style lang="scss" scoped>
@use '@/styles/onms-typography' as *;

.snmp-v3-user-management {
  margin-top: 10px;
  padding: 25px;
  border: 1px solid var(--p-content-border-color);

  .header {
    display: flex;
    justify-content: space-between;
    margin-bottom: 20px;

    .section-left {
      h3 {
        @include onms-headline3;
        color: var(--p-text-color);
      }

      p {
        @include onms-body-large;
        color: var(--p-text-muted-color);
      }
    }
  }

  .info-section {
    margin-bottom: 1em;

    .label {
      color: var(--p-text-color);
    }
  }

  .spacer {
    height: 0.5em;
  }

  .table-container {
    .action-container {
      display: flex;
      align-items: center;
      gap: 5px;
    }
  }
}
</style>
