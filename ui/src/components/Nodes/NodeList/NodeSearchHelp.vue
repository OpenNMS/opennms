<template>
  <div
    class="help-section"
    data-test="node-search-help"
  >
    <div class="section-title">Search by name or IP address</div>
    <p>You may search by node name or exact IP address here.</p>
    <p>Searching by name is case-insensitive and matches partial names.</p>
    <p>You can use <code>*</code> as a multiple-character wildcard within your search text. For example, searching on <code>serv</code> would find serv, Service, Reserved, NTSERV, UserVortex, etc., and <code>ser*ice</code> would find Service.</p>
    <p>For more advanced search options, please open the Advanced Filters drawer.</p>
    <div class="section-title">Show / Hide Interfaces</div>
    <p>Clicking on the Show Interfaces button will toggle the display (expandable row) of network interfaces for each node in the list that has more than 1 interface &mdash; or, when filtering by MAC address or SNMP interface attributes, at least 1 matching interface.</p>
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
