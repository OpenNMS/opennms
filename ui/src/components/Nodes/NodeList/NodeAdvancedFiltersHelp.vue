<template>
  <div
    class="help-section"
    data-test="node-advanced-filters-help"
  >
    <p>Use the advanced filters to find nodes that match specific criteria.</p>
    <p>You can filter by categories, monitoring locations, monitored services, IP address, MAC address, topology, flow type, down status, asset fields, current outages and multiple extended search parameters.</p>
    <div class="section-title">Categories</div>
    <p>You may select up to two category groups to filter nodes by. Each category group can contain multiple categories "unioned" together.</p>
    <p>Category groups are then "intersected" with each other to refine the search results.</p>
    <div class="section-title">Monitoring Location / Monitored Service</div>
    <p>To search by Monitoring Location or Monitored Service, click the down arrow and select the location or service you would like to search for.</p>
    <div class="section-title">IP Address / IPLIKE</div>
    <p>Searching by TCP/IP address uses a very flexible search format, allowing you to separate the four or eight (in case of IPv6) fields of a TCP/IP address into specific searches.</p>
    <p>An asterisk (*) in place of any octet matches any value for that octet.</p>
    <p>Ranges are indicated by two numbers separated by a dash (-), and commas (,) are used for list demarcation.</p>
    <p>For example, the following search fields are all valid:</p>
    <ul>
      <li><code>10.0.*.*</code> (multiple wildcards)</li>
      <li><code>10.0.0.1-255</code> (range in last octet)</li>
      <li><code>10.0.0-255.1-255</code> (range in third and fourth octets)</li>
      <li><code>10.9.1-3.*</code> (range in third octet with wildcard in last octet)</li>
      <li><code>192.168.0,1.*</code> (comma list in third octet, wildcard in last octet)</li>
      <li><code>192.168.1,2,3-255.*</code> (comma + range combination, with wildcard in last octet)</li>
      <li><code>2001:0-ffff:*:*:*:*:*:*</code> (IPv6 range and wildcards)</li>
      <li><code>fc00,fe80:*:*:*:*:*:*:*</code> (IPv6 comma and wildcards)</li>
    </ul>
    <div class="section-title">MAC Address</div>
    <p>Searching by MAC Address allows you to find interfaces with hardware (MAC) addresses matching the search string. This is a case-insensitive partial string match. For example, you can find all interfaces with a specified manufacturer's code by entering the first 6 characters of the mac address. Octet separators (dash or colon) are optional.</p>
    <div class="section-title">Topology</div>
    <p>Searching by Topology allows you to find nodes which have CDP or LLDP neighbors matching the search string. This is a case-insensitive partial string match against the neighbor's system name, system description, and interface name.</p>
    <div class="section-title">Flows</div>
    <p>Filtering by Flows allows you to find nodes by the flow data they have. Ingress finds nodes with ingress flows, and Egress finds nodes with egress flows. Turn on both to find nodes with either kind. Ingress + Egress finds nodes with both kinds, and No Flow Data finds nodes with neither. With none of them on, flows do not filter the list.</p>
    <div class="section-title">Down nodes only</div>
    <p>Limits results to nodes with a down aggregate status, i.e. nodes that have at least one active monitored service currently in outage.</p>
    <div class="section-title">Nodes with current outages</div>
    <p>Limits results to nodes that have one or more services currently in outage.</p>
    <div class="section-title">Nodes with asset info only</div>
    <p>Limits results to nodes that have at least one non-empty asset-record field.</p>
    <div class="section-title">Asset Fields</div>
    <p>Filter by one or more node asset-record fields (such as Building, Region, or Rack). Choose an asset field, enter a value, and click Add. Each added field is an exact match, and multiple asset fields are intersected (a node must match all of them).</p>
    <p>Enable "Featured Fields Only" to display a short list of featured asset fields. Disable it to choose from all possible fields.</p>
    <div class="section-title">Extended Search</div>
    <p>Extended search allows you to perform more complex queries across multiple fields and criteria, including requisition, asset, and SNMP fields.</p>
    <p>Choose a search type, then a search term, and click Add to add it as a filter. You may add multiple filters.</p>
    <p>This is a case-insensitive partial string match against the selected field.</p>
  </div>
</template>

<script setup lang="ts">
</script>

<style lang="scss" scoped>
// one column: space each topic from the one above it
.section-title:not(:first-child) {
  margin-top: 1.25rem;
}
</style>
