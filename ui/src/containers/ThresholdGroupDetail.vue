<template>
  <div class="threshold-group-detail">
    <div class="onms-row">
      <div class="onms-col-12">
        <BreadCrumbs :items="breadcrumbs" />
      </div>
    </div>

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
import BreadCrumbs from '@/components/Layout/BreadCrumbs.vue'
import EmptyList from '@/components/Common/EmptyList.vue'
import ThresholdDefinitionTable from '@/components/ThresholdConfiguration/Group/ThresholdDefinitionTable.vue'
import ThresholdGroupHeader from '@/components/ThresholdConfiguration/Group/ThresholdGroupHeader.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { groupEditPath, nameFromParam } from '@/lib/thresholdRoutes'
import { ThresholdDefinitionKind } from '@/lib/thresholdValidator'
import { useMenuStore } from '@/stores/menuStore'
import { useThresholdGroupStore } from '@/stores/thresholdGroupStore'
import { BreadCrumb } from '@/types'
import { OnmsConfirmationDialog } from '@opennms/onms-ui'

const route = useRoute()
const router = useRouter()
const menuStore = useMenuStore()
const store = useThresholdGroupStore()
const { report } = useActionFeedback()

const isDeleteConfirmVisible = ref(false)

const groupName = computed(() => nameFromParam(route.params.name))
// Only once the route's group has loaded: not for a group that doesn't exist, nor the last one shown.
usePageTitle(() => store.currentGroup?.name === groupName.value ? groupName.value : null)
const homeUrl = computed<string>(() => menuStore.mainMenu?.homeUrl)

const breadcrumbs = computed<BreadCrumb[]>(() => ([
  { label: 'Home', to: homeUrl.value, isAbsoluteLink: true },
  { label: 'Threshold Configuration', to: '/threshold-config' },
  { label: groupName.value, to: '#', position: 'last' }
]))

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
    router.push('/threshold-config')
  }
}
</script>

<style lang="scss" scoped>
.threshold-group-detail {
  padding: 1.5em;

  .tables {
    display: flex;
    flex-direction: column;
    gap: 1.5em;
  }
}
</style>
