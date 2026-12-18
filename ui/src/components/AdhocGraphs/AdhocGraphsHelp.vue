<template>
  <div class="adhoc-graphs-help">
    <p>Build a graph from any combination of datasources, across any number of nodes, without a pre-defined graph definition.</p>
    <div class="section-title">Filters</div>
    <p>Each column is a filter. Whatever all three match is in the graph, so a graph can be described rather than clicked together: nodes matching a rule, their interfaces matching a pattern, and one or two attributes of each.</p>
    <p><strong>Nodes</strong> takes a label fragment, or an OpenNMS filter rule such as <code>catincRouters &amp; location='Default'</code>, the same expression a Grafana <code>nodeFilter()</code> variable takes. <strong>Resources</strong> and <strong>Datasources</strong> take plain text or a wildcard pattern: <code>interfaceSnmp[eth*]</code>, <code>ifHC*Octets</code>.</p>
    <p>Selecting items in a column narrows it to those items; clear the selection to go back to everything the filter matches. A column with an empty filter and nothing selected contributes nothing, so nothing is graphed by accident.</p>
    <div class="section-title">Expressions</div>
    <p>Expressions are evaluated server-side with JEXL. Reference a source series by its label &mdash; for example <code>ifHCInOctets_eth0 * 8</code> to convert octets to bits &mdash; and the result is plotted as a series of its own.</p>
    <p>Labels are JEXL identifiers, so they may contain only letters, digits and underscores, and must be unique across the graph.</p>
    <p>Turn on <strong>Hide raw</strong> for a source to keep it out of the graph while still feeding an expression. It only takes effect when some expression actually references that source.</p>
    <div class="section-title">Sharing</div>
    <p>The filters, selections, expressions, time range and render options live in the page URL, so a graph can be bookmarked or pasted to a colleague. Use the link button to copy it. A link is re-evaluated when it is opened, so a graph of "all production routers" picks up routers added since.</p>
  </div>
</template>

<script setup lang="ts">
</script>

<style scoped lang="scss">
.adhoc-graphs-help {
  .section-title {
    margin-top: 1rem;
  }
}
</style>
