<template>
  <div class="threshold-group-detail">
    <PageHeader
      :title="heading"
      :crumbs="detailCrumbs('group', heading)"
    />

    <template v-if="store.currentGroup">
      <ThresholdGroupHeader
        :group="store.currentGroup"
        @edit="router.push(groupEditPath(groupName))"
        @delete="isDeleteConfirmVisible = true"
      />

      <div class="tables">
        <ThresholdDefinitionTable
          :kind="ThresholdDefinitionKind.Threshold"
          :readOnly="!!store.currentGroup.readOnly"
        />
        <ThresholdDefinitionTable
          :kind="ThresholdDefinitionKind.Expression"
          :readOnly="!!store.currentGroup.readOnly"
        />
      </div>

      <OnmsConfirmationDialog
        v-if="isDeleteConfirmVisible"
        :visible="true"
        title="Delete this threshold group?"
        actionButtonText="Delete"
        data-test="threshold-group-detail-delete-confirm"
        @ok="onDeleteGroup"
        @cancel="isDeleteConfirmVisible = false"
      >
        <template #content>
          <p>'{{ groupName }}' and all of its thresholds will be removed.</p>
        </template>
      </OnmsConfirmationDialog>
    </template>

    <EmptyList
      v-else-if="!store.isLoading"
      :content="{ msg: `No threshold group named '${groupName}' exists.` }"
      data-test="threshold-group-not-found"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import usePageTitle from '@/composables/usePageTitle'
import EmptyList from '@/components/Common/EmptyList.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import ThresholdDefinitionTable from '@/components/ThresholdConfiguration/Group/ThresholdDefinitionTable.vue'
import ThresholdGroupHeader from '@/components/ThresholdConfiguration/Group/ThresholdGroupHeader.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { GROUPS_TAB_LOCATION, detailCrumbs, groupEditPath, nameFromParam } from '@/lib/thresholdRoutes'
import { ThresholdDefinitionKind } from '@/lib/thresholdValidator'
import { useThresholdGroupStore } from '@/stores/thresholdGroupStore'
import { OnmsConfirmationDialog } from '@opennms/onms-ui'

const route = useRoute()
const router = useRouter()
const store = useThresholdGroupStore()
const { report } = useActionFeedback()

const isDeleteConfirmVisible = ref(false)

const groupName = computed(() => nameFromParam(route.params.name))
// Only once the route's group has loaded: not for a group that doesn't exist, nor the last one shown.
// the route's name only once its group has loaded, so not while loading or for a group that doesn't exist
const loadedName = computed(() => store.currentGroup?.name === groupName.value ? groupName.value : null)
const heading = computed(() => loadedName.value ?? 'Threshold Group')
usePageTitle(() => loadedName.value)

const load = async () => {
  const [group] = await Promise.all([store.fetchGroup(groupName.value), store.fetchGroups()])

  store.fetchMetadata()

  report(group)
}

onMounted(load)

watch(groupName, load)

const onDeleteGroup = async () => {
  isDeleteConfirmVisible.value = false

  const result = await store.deleteGroup(groupName.value, store.currentGroup?.version)

  if (report(result, 'Threshold group deleted.')) {
    router.push(GROUPS_TAB_LOCATION)
  }
}
</script>

<style lang="scss" scoped>
.threshold-group-detail {
  padding: 1.25rem;

  .tables {
    display: flex;
    flex-direction: column;
    gap: 1.5em;
  }
}
</style>
