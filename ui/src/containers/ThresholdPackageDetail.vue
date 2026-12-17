<template>
  <div class="threshd-package-detail">
    <PageHeader
      :title="heading"
      :crumbs="detailCrumbs('package', heading)"
    >
      <template
        v-if="store.currentPackage"
        #controls
      >
        <OnmsButton data-test="threshd-package-save" :disabled="hasErrors(errors)" @click="onSave">
          Save package
        </OnmsButton>
      </template>
    </PageHeader>

    <template v-if="store.currentPackage">
      <div class="sections">
        <PackageBasicsForm v-model="store.currentPackage" :errors="errors" />
        <PackageAddressEditor v-model="store.currentPackage" />
        <PackageServicesTable />
      </div>
    </template>

    <EmptyList
      v-else-if="!store.isLoading"
      :content="{ msg: `No threshd package named '${packageName}' exists.` }"
      data-test="threshd-package-not-found"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import usePageTitle from '@/composables/usePageTitle'
import EmptyList from '@/components/Common/EmptyList.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import PackageAddressEditor from '@/components/ThresholdConfiguration/Package/PackageAddressEditor.vue'
import PackageBasicsForm from '@/components/ThresholdConfiguration/Package/PackageBasicsForm.vue'
import PackageServicesTable from '@/components/ThresholdConfiguration/Package/PackageServicesTable.vue'
import useActionFeedback from '@/composables/useActionFeedback'
import { detailCrumbs, isServicePageOf, nameFromParam, packageLocation } from '@/lib/thresholdRoutes'
import { hasErrors, validateThreshdPackage } from '@/lib/thresholdValidator'
import { useThreshdConfigurationStore } from '@/stores/threshdConfigurationStore'
import { useThresholdGroupStore } from '@/stores/thresholdGroupStore'
import { OnmsButton } from '@opennms/onms-ui'

const route = useRoute()
const router = useRouter()
const store = useThreshdConfigurationStore()
const groupStore = useThresholdGroupStore()
const { report } = useActionFeedback()

const packageName = computed(() => nameFromParam(route.params.name))
// Only once the route's package has loaded: not for a package that doesn't exist, nor the last one shown.
// the route's name only once its package has loaded, so not while loading or for a package that doesn't exist
const loadedName = computed(() => store.currentPackage && store.loadedPackageName === packageName.value ? packageName.value : null)
const heading = computed(() => loadedName.value ?? 'Threshold Package')
usePageTitle(() => loadedName.value)

const errors = computed(() =>
  store.currentPackage
    ? validateThreshdPackage(store.currentPackage, store.packageNames, false)
    : {}
)

const load = async () => {
  // Back from the service page the package is still loaded, possibly with edits that are not saved yet.
  if (store.loadedPackageName === packageName.value && store.currentPackage) {
    await groupStore.fetchGroups()
    return
  }

  // The group names drive the threshold group picker on each service.
  const [pkg] = await Promise.all([store.fetchPackage(packageName.value), groupStore.fetchGroups()])

  report(pkg)
}

onMounted(load)

// A save already refetched the package under its new name, so only load when navigating elsewhere.
watch(packageName, (name) => {
  if (name !== store.loadedPackageName) {
    load()
  }
})

// Any save can rename the package, including a service save while a name edit is pending.
watch(() => store.loadedPackageName, (name) => {
  if (name && name !== packageName.value) {
    router.replace(packageLocation(name))
  }
})

// Unsaved edits survive a trip to this package's service page and back; anywhere else they are dropped.
onBeforeRouteLeave((to) => {
  if (!isServicePageOf(to, store.loadedPackageName)) {
    store.clearCurrentPackage()
  }
})

const onSave = async () => {
  const result = await store.saveCurrentPackage()

  report(result, 'Threshd package saved.')
}
</script>

<style lang="scss" scoped>
.threshd-package-detail {
  padding: 1.25rem;

  .sections {
    display: flex;
    flex-direction: column;
    gap: 1.5em;
  }
}
</style>
