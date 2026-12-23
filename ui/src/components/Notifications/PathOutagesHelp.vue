<template>
  <div class="path-outages-help">
    <p>
      Define a critical path for a group of nodes so that node-down notifications are suppressed
      when the critical path is unreachable. The rule selects the nodes; leaving the IP address
      blank clears the critical path for the matching nodes.
    </p>
    <div class="help-heading">About Critical Paths and Filter Rules</div>
    <div class="help-section">
      <div class="section-title">Critical Path IP Address</div>
      <p>
        Enter the critical path IP address in xxx.xxx.xxx.xxx or
        xxxx:xxxx:xxxx:xxxx:xxxx:xxxx:xxxx:xxxx format. Or leave it blank to clear previously
        set paths for the nodes matching the rule. The critical path service is typically ICMP,
        and at this time ICMP is the only critical path service supported.
      </p>
    </div>
    <div class="help-section">
      <div class="section-title">Node Filter Rule</div>
      <p>
        Filtering on TCP/IP address uses a very flexible format, allowing you to separate the
        four octets (fields) of a TCP/IP address into specific searches. An asterisk (*) in
        place of any octet matches any value for that octet. Ranges are indicated by two
        numbers separated by a dash (-), and commas are used for list demarcation.
      </p>
      <p>The following examples are all valid and yield the set of addresses from 192.168.0.0 through 192.168.3.255:</p>
      <ul>
        <li><code>192.168.0-3.*</code></li>
        <li><code>192.168.0-3.0-255</code></li>
        <li><code>192.168.0,1,2,3.*</code></li>
      </ul>
      <p>
        To use a rule based on TCP/IP addresses as described above, enter
        <code>IPADDR IPLIKE *.*.*.*</code> substituting your desired address fields for
        <code>*.*.*.*</code>. Otherwise, you may enter any valid rule.
      </p>
    </div>
  </div>
</template>

<style scoped lang="scss">
.path-outages-help {
  .help-heading {
    font-size: 1rem;
    font-weight: 600;
    margin: 1rem 0 0.75rem 0;
  }

  .help-section {
    margin-bottom: 0.5rem;
  }

  ul {
    margin: 0 0 0.75rem 0;
    font-size: 0.9rem;
    line-height: 1.5;
  }
}
</style>
