<template>
  <div class="help-section snmp-definition-details-help">
    <p>The SNMP Configuration UI allows you to manage SNMP definitions. SNMP definitions are used to specify the SNMP settings that should be applied to nodes based on their IP address or other criteria.</p>

    <p>The top section, <strong>Configuration applies to these IP Ranges</strong>, shows badges with each specific IP, IP range or IPLIKE expression that is being viewed or edited.</p>

    <p><strong>NOTE:</strong> The same detail view is used whether you arrived via <strong>Lookup by IP</strong> or via <strong>Manage Definitions</strong>.</p>

    <p>In the case of a lookup, there will be only one badge for the specific IP address that was looked up. In the case of editing, either on this screen or the <strong>Manage Definitions</strong> screen, there may be multiple badges for the various IP addresses, IP ranges or IPLIKE expressions that are being edited.</p>

    <p>In the input fields below, you can add a single IP address, specify a first and last IP address of a range, or specify an IPLIKE expression. Then click <strong>Add</strong>, and a new badge will appear in the top section.</p>

    <p>Click the <strong>X</strong> on a badge to remove that item from the configuration being edited.</p>

    <p>You may then edit all the other parameters as needed, and click <strong>Save</strong> to save the configuration, which will now apply to all the IP addresses, ranges or IPLIKE expressions specified in the badges.</p>

    <p><strong>NOTE:</strong> OpenNMS will optimize the application of these configurations to the specified IP addresses, ranges, or IPLIKE expressions, for
    example by consolidating overlapping ranges.</p>

    <h4>Secure Credentials Vault (SCV) Support</h4>

    <p>For secure parameters such as read/write community strings or SNMP v3 authentication and privacy credentials, you can choose to store these in the OpenNMS Secure Credentials Vault. This allows you to keep sensitive information secure while still allowing OpenNMS to access it when needed.</p>

    <p>Click on the SCV icon next to those fields to open the SCV drawer which allows you to select a credential from the vault. This will enter a reference to that credential in the field, which OpenNMS will resolve to the actual credential value when it needs to use it. A typical expression looks like <code>${scv:snmp-read-community}</code>, where <code>snmp-read-community</code> is the name of the credential stored in the vault. Note, you can also enter the reference expression directly into the field without using the SCV drawer, as long as you use the correct syntax.</p>
  </div>
</template>

<style scoped lang="scss">
.snmp-definition-details-help {
  h4 {
    margin: 1rem 0 0.5rem;
  }

  code {
    background-color: var(--p-content-background);
    padding: 0.2em 0.4em;
    border-radius: 0.25rem;
    font-family: monospace;
  }
}
</style>
