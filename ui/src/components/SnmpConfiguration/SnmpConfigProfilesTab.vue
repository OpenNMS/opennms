<template>
  <div class="snmp-config-profiles-tab">
    <div class="main-section">
      <!-- the editor brings its own Back and heading, at the top of the tab -->
      <h3 v-if="displayTable">SNMP Configuration Profiles</h3>
      <div v-if="displayTable" class="info-section">
        <span>SNMP profiles provide sets of SNMP configuration that can be applied to devices matching specific filter criteria.</span>
      </div>
      <SnmpConfigProfilesTable
        v-if="displayTable"
        @deleteProfile="onDeleteProfile"
      />

      <div
        v-else
        class="snmp-config-profile-details"
      >
        <SnmpConfigProfileBasicInformation
          :isCreate="store.snmpProfileEditMode === SnmpConfigEditMode.Create"
          :profileLabel="store.profileLabel"
          @cancel="handleBackButtonClick"
          @save="onSave"
          @validationError="onValidationError"
        />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import usePageHelp from '@/composables/usePageHelp'
import useSnackbar from '@/composables/useSnackbar'
import { SnmpConfigEditMode, useSnmpConfigStore } from '@/stores/snmpConfigStore'
import { SnmpProfile, SnmpProfileFormErrors } from '@/types/snmpConfig'
import SnmpConfigProfilesTable from './SnmpConfigProfilesTable.vue'
import SnmpConfigProfileBasicInformation from './SnmpConfigProfileBasicInformation.vue'
import { PROFILES_HELP } from './snmpConfigHelp'

const snackbar = useSnackbar()
const store = useSnmpConfigStore()

// the profile editor has no help of its own, so this stays while it is open
// whether this tab is the one shown, from the tab's owner: its help shows only then
const props = defineProps<{
  active: boolean
}>()

usePageHelp(PROFILES_HELP, { active: () => props.active })

const displayTable = computed(() => {
  return store.snmpProfileEditMode === SnmpConfigEditMode.Table
})

const handleBackButtonClick = () => {
  store.setSnmpProfileEditMode(SnmpConfigEditMode.Table)
}

// eslint-disable-next-line @typescript-eslint/no-unused-vars
const onValidationError = (errors: SnmpProfileFormErrors) => {
  snackbar.showSnackBar({ msg: 'Please fix invalid values.', error: true })
}

const onSave = async (profile: SnmpProfile) => {
  const resp = await store.saveProfile(profile)

  if (resp.success) {
    snackbar.showSnackBar({ msg: 'Profile saved successfully' })
  } else {
    snackbar.showSnackBar({ msg: `Save failed: ${resp.message}`, error: true })
  }

  // get latest config values after save
  await store.populateSnmpConfig()

  store.setSnmpProfileEditMode(SnmpConfigEditMode.Table)
}

const onDeleteProfile = async (label: string) => {
  const resp = await store.deleteProfile(label)

  if (resp.success) {
    snackbar.showSnackBar({ msg: 'Profile deleted successfully' })
  } else {
    snackbar.showSnackBar({ msg: `Delete failed: ${resp.message}`, error: true })
  }

  // get latest config values after delete
  await store.populateSnmpConfig()
}
</script>

<style scoped lang="scss">
@use '@/styles/onms-tokens' as variables;
@use '@/styles/onms-typography' as *;
@use '@/styles/vars.scss';

.snmp-config-profiles-tab {
  background: var(variables.$surface);
  width: 100%;
  padding: 0;
  border-radius: 5px;
  margin-top: 0;
  border: 1px solid var(variables.$border-on-surface);

  .main-section {
    display: flex;
    flex-direction: column;
    gap: 0;
    padding: 20px;

    .info-section {
      margin-bottom: 1em;

      .label {
        color: var(variables.$primary-text-on-surface);
      }

    }

    .snmp-config-details {
      border-radius: 5px;
      padding: 20px;
      width: 80%;

      .section-content {
        display: flex;
        flex-direction: column;
        gap: 20px;
      }
    }

    .large-spacer {
      min-height: 1em;
    }
  }
}
</style>
