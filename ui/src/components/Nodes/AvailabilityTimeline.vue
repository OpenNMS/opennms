<!--
  The availability timeline table.

  A native table with a fixed layout and a shared <colgroup> is what keeps the time axis in the
  header and the strip in every row on one x-origin and one width, across every interface group,
  without measuring anything or duplicating a grid definition.
-->
<template>
  <table
    class="availability-timeline"
    :aria-label="`Availability by service, ${rangeLabel}`"
    data-test="availability-timeline"
  >
    <colgroup>
      <col class="col-label">
      <col>
      <col class="col-pct">
    </colgroup>

    <thead>
      <tr>
        <th
          scope="col"
          class="col-label"
        >
          Service
        </th>
        <th scope="col">
          <div
            class="axis"
            data-test="timeline-axis"
          >
            <span
              v-for="tick of ticks"
              :key="tick.epoch"
              class="axis__tick"
              :class="tickEdgeClass(tick)"
              :style="{ left: `${tick.pct}%` }"
            >{{ tick.label }}</span>
          </div>
        </th>
        <th
          scope="col"
          class="col-pct"
        >
          Availability
        </th>
      </tr>
    </thead>

    <tbody
      v-for="group of model.interfaces"
      :key="group.ipInterfaceId"
      data-test="timeline-interface-group"
    >
      <tr class="interface-row">
        <th
          scope="rowgroup"
          class="col-label"
        >
          <!-- A 0.0.0.0 interface by its id: the address names none of the node's 0.0.0.0 interfaces. -->
          <router-link
            v-if="interfaceRoute(group)"
            :to="interfaceRoute(group)!"
            :title="group.ipAddress"
          >{{ group.ipAddress }}</router-link>
          <span v-else>{{ group.ipAddress }}</span>
        </th>
        <!-- No strip: the axis above spans this column for every row beneath it. -->
        <td />
        <td class="col-pct">
          <AvailabilityBadge
            :text="interfaceAvailabilityText(group)"
            :level="interfaceAvailabilityClass(group, model.thresholds)"
          />
        </td>
      </tr>

      <AvailabilityTimelineRow
        v-for="row of group.services"
        :key="row.ifServiceId"
        :row="row"
        :ticks="ticks"
        :base-href="baseHref"
        :node-id="nodeId"
        :unmonitored-pct="model.unmonitoredPct"
        :thresholds="model.thresholds"
      />
    </tbody>
  </table>
</template>

<script setup lang="ts">
import AvailabilityBadge from '@/components/Common/AvailabilityBadge.vue'
import AvailabilityTimelineRow from './AvailabilityTimelineRow.vue'
import { ipInterfaceRouteWithId } from './utils'
import { interfaceAvailabilityClass, interfaceAvailabilityText, TimelineInterfaceGroup, TimelineModel } from '@/components/Nodes/availabilityTimelineModel'
import { tickEdgeClass, TimelineTick } from './availabilityTimelineAxis'

const props = defineProps<{
  model: TimelineModel
  ticks: TimelineTick[]
  baseHref: string
  nodeId: string | number
  /** Names the window in the table's accessible name, e.g. 'Last day'. */
  rangeLabel: string
}>()

const interfaceRoute = (group: TimelineInterfaceGroup) => ipInterfaceRouteWithId(props.nodeId, group.ipAddress, group.ipInterfaceId)
</script>

<style lang="scss" scoped>
@use '@/styles/onms-tokens' as variables;

// Scoped, though the strip geometry and colour tokens declared here are consumed by
// AvailabilityTimelineRow. Scoping narrows the selector to this component's own elements; it does
// not stop a custom property inheriting, and the row's <tr> is a descendant of this table.
.availability-timeline {
  width: 100%;
  // Honours the colgroup exactly, so a long IPv6 address cannot squeeze the strip column.
  table-layout: fixed;
  border-collapse: collapse;
  font-variant-numeric: tabular-nums;

  // One place owns the strip geometry, so the axis, the gridlines and the bars cannot drift apart.
  --timeline-strip-height: 1rem;
  --timeline-radius: 2px;
  // The interpolation is required. Sass treats a declaration whose name starts with -- as a custom
  // property and leaves its value as plain CSS, so `var(variables.$success)` would be emitted
  // verbatim -- a name Sass never resolves and the browser cannot match.
  //
  // The three fills and the gridline come from theme-independent tokens, so a strip looks the same
  // in both themes. The axis label is ordinary text on the card, so it stays themed.
  --timeline-up: var(#{variables.$timeline-available});
  --timeline-down: var(#{variables.$timeline-outage});
  --timeline-unmonitored: var(#{variables.$timeline-unmonitored});
  --timeline-gridline: var(#{variables.$timeline-gridline});
  --timeline-edge: var(#{variables.$timeline-edge});
  --timeline-focus: var(#{variables.$timeline-focus});
  --timeline-axis-text: var(#{variables.$secondary-text-on-surface});

  th,
  td {
    padding: 0.25rem 0.5rem;
    vertical-align: middle;
  }

  .col-label {
    width: 10rem;
    text-align: left;
  }

  .col-pct {
    // Wide enough for the longest status label ('Remotely Monitored', about 130px at 14px) on one
    // line: wrapping one made its row taller than the rest and broke the alignment of the strips
    // down the panel. Interfaces and services both show these labels.
    width: 9rem;
    text-align: right;
    white-space: nowrap;
  }

  thead th {
    font-weight: normal;
    font-size: 0.75rem;
    color: var(--timeline-axis-text);
  }

  // No side padding, so the interface lines up with its services beneath it (their rows have none:
  // the th/td padding above is scoped to this component and does not reach AvailabilityTimelineRow).
  // The header row keeps it.
  .interface-row > th,
  .interface-row > td {
    padding-left: 0;
    padding-right: 0;
  }

  .interface-row > th {
    font-weight: 600;
    overflow: hidden;

    a {
      display: block;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
  }
}

.axis {
  position: relative;
  height: 1.25rem;
}

.axis__tick {
  position: absolute;
  bottom: 0;
  transform: translateX(-50%);
  white-space: nowrap;
  font-size: 0.75rem;
  color: var(--timeline-axis-text);

  // Centred on its tick, so the outermost labels would hang outside the column. Anchor them in
  // rather than let them be clipped.
  &--first {
    transform: none;
  }

  &--last {
    transform: translateX(-100%);
  }
}
</style>
