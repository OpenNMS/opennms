<template>
  <div class="help-section snmp-config-defaults-help">
    <h4>View and set "global" default values for SNMP configuration parameters.</h4>
    <p>These are the default values that are used unless you have specifically configured a different value for a profile or definition.</p>
    <p>The Parameter column lists the various SNMP configuration parameters.</p>
    <p>The System Default Value column shows the built-in default values.</p>
    <p>The User Defined Overrides column allows you to specify custom default values that will override the system defaults when creating new definitions or profiles.</p>
    <p>To change a default value, enter an override value in the User Defined Overrides column and click Save.</p>
    <p>To clear an individual override and revert back to using the system default for that parameter, either clear the value in the User Defined Overrides column for that parameter, or else set it to the system default value and click Save.</p>
    <p>To reset all overrides and return to using the system defaults, click the "Reset to System Defaults" button and then click Save to apply the reset.</p>
  </div>
</template>

<style scoped lang="scss">
.snmp-config-defaults-help h4 {
  margin: 0 0 0.75rem;
}
</style>
