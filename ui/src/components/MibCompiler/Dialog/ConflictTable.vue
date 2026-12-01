<template>
  <div class="conflict-table">
    <table>
      <thead>
        <tr>
          <th scope="col">
            UEI
          </th>
          <th scope="col">
            Existing definitions
          </th>
        </tr>
      </thead>
      <tbody>
        <tr
          v-for="item in items"
          :key="item.uei"
          data-test="conflict-row"
        >
          <td>
            <code>{{ item.uei }}</code>
          </td>
          <td>
            <span
              v-for="source in item.sources"
              :key="`${source.name} ${source.uei ?? ''}`"
              class="source"
              data-test="conflict-source"
            >
              {{ source.name }}
              <span
                v-if="source.uei && source.uei !== item.uei"
                class="existing-uei"
                data-test="existing-uei"
              >as <code>{{ source.uei }}</code></span>
              <OnmsTag
                v-if="(source.priority ?? 0) > 0"
                :value="`priority ${source.priority}`"
                severity="info"
                data-test="priority-tag"
              />
              <OnmsTag
                v-if="source.partial"
                value="some traps"
                severity="warn"
                data-test="partial-tag"
              />
              <OnmsTag
                v-if="!source.enabled"
                value="disabled"
                severity="info"
                data-test="disabled-tag"
              />
            </span>
          </td>
        </tr>
      </tbody>
    </table>
    <p
      v-if="hasPartialMatches"
      class="partial-hint"
      data-test="partial-matches-hint"
    >
      A definition tagged <em>some traps</em> also needs certain varbinds, a host or a community, for example,
      so it matches only some instances of the trap.
    </p>
  </div>
</template>

<script lang="ts" setup>
import { computed } from 'vue'
import { OnmsTag } from '@opennms/onms-ui'
import { MibEventConflict } from '@/types/mibCompiler'

const props = defineProps<{
  items: MibEventConflict[]
}>()

const hasPartialMatches = computed(() => props.items.some(item => item.sources.some(source => source.partial)))
</script>

<style lang="scss" scoped>
.conflict-table {
  max-height: 12em;
  overflow-y: auto;
  margin: 0 0 1em;

  table {
    width: 100%;
    border-collapse: collapse;
  }

  th,
  td {
    text-align: left;
    vertical-align: top;
    padding: 0.25em 0.5em;
  }

  td:first-child {
    word-break: break-all;
  }

  // one existing definition per line: its source, and its UEI when that differs
  .source {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.25em;
  }

  .existing-uei {
    word-break: break-all;
  }

  .partial-hint {
    margin: 0.5em 0 0;
  }
}
</style>
