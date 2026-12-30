<template>
  <div class="help-section snmpv3-users-help">
    <p>Configure SNMPv3 user settings.</p>
    <p><strong>Note</strong> that the settings here apply to the OpenNMS core system as well as to any Minions or other distributed components.</p>
    <p class="help-heading"><strong>Credentials</strong></p>
    <p>Credentials for SNMPv3 users have the following requirements:</p>
    <ul>
      <li>Authentication Passphrase: at least 8 characters</li>
      <li>Privacy Passphrase: at least 8 characters</li>
    </ul>
    <p>Note that credentials are <em>masked</em>, displayed as a series of '*' characters, and cannot be viewed in the UI once set.</p>
    <p>If you want to change a credential, you may enter a new one. Note that new credentials must not begin with a '*' character.</p>
    <p>We strongly suggest that you use an SCV (Secure Credentials Vault) expression for storing credentials securely, rather than entering them directly.</p>
  </div>
</template>

<style scoped lang="scss">
.snmpv3-users-help {
  .help-heading {
    margin-top: 1rem;
  }

  ul {
    margin: 0 0 0.75rem 0;
  }
}
</style>
