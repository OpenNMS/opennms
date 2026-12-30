<template>
  <div class="snmp-config-definitions-tab">
    <div class="main-section">
      <!-- the editor brings its own Back and heading, at the top of the tab -->
      <template v-if="displayTable">
        <h3>SNMP Configuration Definitions</h3>
        <div class="info-section">
          <span>SNMP definitions display how IP addresses, ranges, or patterns are currently configured.</span>
        </div>
      </template>

      <SnmpConfigDefinitionsTable v-if="displayTable" />

      <div
        v-else
        class="snmp-config-definition-details"
      >
        <SnmpConfigDefinitionBasicInformation
          :isCreate="store.definitionCreateEditMode === SnmpConfigEditMode.Create"
          :definition="store.currentDefinition ?? null"
          backLabel="Definitions"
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
import { SnmpConfigFormErrors, SnmpDefinition } from '@/types/snmpConfig'
import SnmpConfigDefinitionsTable from './SnmpConfigDefinitionsTable.vue'
import SnmpConfigDefinitionBasicInformation from './SnmpConfigDefinitionBasicInformation.vue'
import { DEFINITION_DETAILS_HELP, DEFINITIONS_HELP } from './snmpConfigHelp'

const snackbar = useSnackbar()
const store = useSnmpConfigStore()

const displayTable = computed(() => {
  return store.definitionCreateEditMode === SnmpConfigEditMode.Table
})

// the open definition editor has its own help
// whether this tab is the one shown, from the tab's owner: its help shows only then
const props = defineProps<{
  active: boolean
}>()

usePageHelp(() => displayTable.value ? DEFINITIONS_HELP : DEFINITION_DETAILS_HELP, {
  active: () => props.active
})

const handleBackButtonClick = () => {
  store.setDefinitionCreateEditMode(SnmpConfigEditMode.Table)
  store.resetCurrentDefinition()
}

const onValidationError = (errors: SnmpConfigFormErrors) => {
  const invalidRange = errors.invalidRangeConfig || errors.mixingRangeWithIpMatch || errors.duplicateRangeItem

  if (invalidRange) {
    snackbar.showSnackBar({
      msg: 'Cannot add range. ' + invalidRange,
      error: true
    })

    return
  }

  snackbar.showSnackBar({ msg: 'Please fix invalid values.', error: true })
}

const onSave = async (definition: SnmpDefinition) => {
  const resp = await store.saveDefinition(definition)

  if (resp.success) {
    snackbar.showSnackBar({ msg: 'Configuration saved successfully' })
  } else {
    snackbar.showSnackBar({ msg: `Save failed: ${resp.message}`, error: true })
  }

  // get latest config values after save
  await store.populateSnmpConfig()

  store.setDefinitionCreateEditMode(SnmpConfigEditMode.Table)
}
</script>

<style scoped lang="scss">
@use '@/styles/onms-tokens' as variables;
@use '@/styles/onms-typography' as *;
@use '@/styles/vars.scss';

.snmp-config-definitions-tab {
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
    padding: 1.5em;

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
