<template>
  <OnmsDrawer
    v-model:visible="drawerVisible"
    header="Advanced Node Filters"
    width="60em"
    data-test="left-drawer"
  >
    <div class="node-filters-drawer-custom-padding">
      <section>
        <h3>Advanced Filters</h3>
      </section>
      <div class="info-section">
        <span>Choose one or more attributes to find matching nodes.</span>
        <OnmsIconButton
          :icon="InfoIcon"
          iconSize="1rem"
          class="onms-local-help"
          tooltip="About Advanced Filters"
          aria-label="About Advanced Filters"
          data-test="advanced-filters-info-icon"
          @click="isHelpVisible = true"
        />
      </div>
      <h4 class="title">Categories</h4>
      <div class="category-row">
        <FormField
          label="Categories"
          hint="You may select up to two category groups to filter nodes by"
          class="category-field"
          data-test="categories-multiselect"
        >
          <OnmsMultiSelect
            v-model="selectedFilters.categories"
            :options="categoryOptions"
            optionLabel="_text"
            dataKey="_value"
            filter
            display="chip"
            placeholder="Select categories"
            @update:modelValue="(items) => updateFilter('categories', items as IAutocompleteItemType[])"
          />
        </FormField>
        <OnmsIconButton
          v-if="!showSecondCategories"
          class="category-add-btn"
          :icon="AddIcon"
          aria-label="Add category group"
          @click="showSecondCategories = true"
        />
      </div>
      <div v-if="showSecondCategories" class="category-row">
        <FormField
          label="Additional Categories"
          class="category-field"
          data-test="categories2-multiselect"
        >
          <OnmsMultiSelect
            v-model="selectedFilters.categories2"
            :options="categoryOptions"
            optionLabel="_text"
            dataKey="_value"
            filter
            display="chip"
            placeholder="Select categories"
            @update:modelValue="(items) => updateFilter('categories2', items as IAutocompleteItemType[])"
          />
        </FormField>
        <OnmsIconButton
          class="category-add-btn"
          :icon="DeleteIcon"
          aria-label="Remove category group"
          @click="removeSecondCategories"
        />
      </div>
      <hr />
      <div class="spacer-large"></div>
      <div class="onms-row">
        <div class="onms-col-6">
          <FormField label="Monitoring Locations" data-test="locations-multiselect">
            <OnmsMultiSelect
              v-model="selectedFilters.locations"
              :options="locationOptions"
              optionLabel="_text"
              dataKey="_value"
              filter
              display="chip"
              placeholder="Select locations"
              @update:modelValue="(items) => updateFilter('locations', items as IAutocompleteItemType[])"
            />
          </FormField>
        </div>
        <div class="onms-col-6">
          <FormField label="Monitored Services" data-test="services-multiselect">
            <OnmsMultiSelect
              v-model="selectedFilters.services"
              :options="serviceOptions"
              optionLabel="_text"
              dataKey="_value"
              filter
              display="chip"
              placeholder="Select services"
              @update:modelValue="(items) => updateFilter('services', items as IAutocompleteItemType[])"
            />
          </FormField>
        </div>
      </div>
      <div class="onms-row">
        <div class="onms-col-6">
          <FormField
            label="IP Address / Pattern"
            :error="errors.ipAddress"
            data-test="ip-field"
          >
            <OnmsInputText
              class="filter-input"
              v-model="selectedFilters.ipAddress"
              :invalid="!!errors.ipAddress"
              data-test="ip-input"
            />
          </FormField>
        </div>
        <div class="onms-col-6">
          <FormField label="MAC Address" data-test="mac-field">
            <OnmsInputText
              class="filter-input"
              v-model="selectedFilters.macAddress"
              data-test="mac-input"
            />
          </FormField>
        </div>
      </div>
      <div class="onms-row">
        <div class="onms-col-6">
          <FormField label="Topology (CDP/LLDP)" data-test="topology-field">
            <OnmsInputText
              class="filter-input"
              v-model="selectedFilters.topology"
              data-test="topology-input"
            />
          </FormField>
        </div>
      </div>
      <div class="spacer-large"></div>
      <FormField label="Flows" data-test="flows-filter">
        <div
          class="flow-toggles"
          role="group"
          aria-label="Flows"
        >
          <OnmsToggleButton
            v-for="option in FLOW_FILTERS"
            :key="option.value"
            :modelValue="selectedFilters.flows.includes(option.value)"
            :label="option.label"
            :onIcon="CheckCircleIcon"
            :offIcon="RemoveIcon"
            :data-test="`flow-toggle-${option.value}`"
            @update:modelValue="(on: boolean) => selectedFilters.flows = toggleFlowFilter(selectedFilters.flows, option.value, on)"
          />
        </div>
      </FormField>
      <div class="spacer-medium"></div>
      <div class="onms-row">
        <div class="onms-col-12 toggle-row" data-test="down-only">
          <label for="down-only">Down nodes only (nodes with a down aggregate status)</label>
          <OnmsToggleSwitch
            v-model="selectedFilters.nodesWithDownAggregateStatus"
            inputId="down-only"
          />
        </div>
      </div>
      <div class="onms-row">
        <div class="onms-col-12 toggle-row" data-test="with-outages">
          <label for="with-outages">Nodes with current outages</label>
          <OnmsToggleSwitch
            v-model="selectedFilters.nodesWithOutages"
            inputId="with-outages"
          />
        </div>
      </div>
      <div class="onms-row">
        <div class="onms-col-12 toggle-row" data-test="with-assets">
          <label for="with-assets">Nodes with asset info only</label>
          <OnmsToggleSwitch
            v-model="selectedFilters.nodesWithAssets"
            inputId="with-assets"
          />
        </div>
      </div>
      <div class="spacer-medium"></div>
      <hr />
      <div class="spacer-medium"></div>
      <div>
        <h4 class="title">Asset Fields</h4>
        <div class="spacer-medium"></div>
        <AssetFilterPanel ref="assetFilterPanelRef" />
      </div>
      <div class="spacer-medium"></div>
      <hr />
      <div class="spacer-medium"></div>
      <div>
        <h4 class="title">Extended Search</h4>
        <div class="spacer-medium"></div>
        <ExtendedSearchPanel ref="extendedSearchPanelRef" />
      </div>
      <PageHelpDialog
        v-model:visible="isHelpVisible"
        page-title="Advanced Filters"
        :page="filtersHelp"
      />
    </div>
    <template #footer>
      <div class="footer">
        <OnmsButton
          :disabled="isApplyDisabled"
          @click="applySelectedFilters"
        >
          Apply Filters
        </OnmsButton>
        <OnmsButton
          variant="outlined"
          @click="clearDrawerFilters"
        >
          Clear Filters
        </OnmsButton>
        <OnmsButton
          variant="outlined"
          @click="nodeListStore.closeInstancesDrawerModal()"
        >
          Close
        </OnmsButton>
      </div>
    </template>
  </OnmsDrawer>
</template>

<script lang="ts" setup>
import { computed, markRaw, reactive, ref, watch, watchEffect } from 'vue'
import { isIP } from 'is-ip'
import { isIplikePattern } from '@/lib/nodeQueryStringParser'
import { IAutocompleteItemType, PageHelpEntry } from '@/types/index'
import { OnmsButton, OnmsDrawer, OnmsIconButton, OnmsInputText, OnmsMultiSelect, OnmsToggleButton, OnmsToggleSwitch } from '@opennms/onms-ui'
import AddIcon from '@opennms/onms-ui/icons/action/Add.vue'
import CheckCircleIcon from '@opennms/onms-ui/icons/action/CheckCircle.vue'
import DeleteIcon from '@opennms/onms-ui/icons/action/Delete.vue'
import InfoIcon from '@opennms/onms-ui/icons/action/Info.vue'
import RemoveIcon from '@opennms/onms-ui/icons/action/Remove.vue'
import FormField from '@/components/Common/FormField.vue'
import PageHelpDialog from '@/components/Layout/PageHelpDialog.vue'
import ExtendedSearchPanel from './ExtendedSearchPanel.vue'
import NodeAdvancedFiltersHelp from './NodeAdvancedFiltersHelp.vue'
import AssetFilterPanel from './AssetFilterPanel.vue'
import { FLOW_FILTERS, FlowFilter, normalizeFlowFilters, toggleFlowFilter } from '@/lib/nodeFlowFilter'
import { useNodeListStore } from '@/stores/nodeListStore'

interface DrawerErrors {
  ipAddress?: string
}

type ExtendedSearchPanelInstance = InstanceType<typeof ExtendedSearchPanel>
type AssetFilterPanelInstance = InstanceType<typeof AssetFilterPanel>

const isHelpVisible = ref(false)

// shown in the page help dialog, so it looks like the page's own help
const filtersHelp: PageHelpEntry = { title: 'Advanced Filters', component: markRaw(NodeAdvancedFiltersHelp) }
const errors = ref<DrawerErrors>({})
const isApplyDisabled = ref(false)

const nodeListStore = useNodeListStore()
const extendedSearchPanelRef = ref<ExtendedSearchPanelInstance | null>(null)
const assetFilterPanelRef = ref<AssetFilterPanelInstance | null>(null)
const showSecondCategories = ref(false)
const selectedFilters = reactive({
  categories: [] as IAutocompleteItemType[],
  categories2: [] as IAutocompleteItemType[],
  flows: [] as FlowFilter[],
  locations: [] as IAutocompleteItemType[],
  services: [] as IAutocompleteItemType[],
  ipAddress: '',
  macAddress: '',
  topology: '',
  nodesWithDownAggregateStatus: false,
  nodesWithAssets: false,
  nodesWithOutages: false
})

const drawerVisible = computed({
  get: () => nodeListStore.drawerState.visible,
  set: (val: boolean) => {
    if (!val) {
      nodeListStore.closeInstancesDrawerModal()
    }
  }
})

// Full option lists for each MultiSelect (the same lists the old @search
// handlers filtered over). MultiSelect performs its own client-side filtering.
const categoryOptions = computed<IAutocompleteItemType[]>(() => {
  const categoriesArray = Array.isArray(nodeListStore.categories)
    ? nodeListStore.categories
    : []
  return categoriesArray.map(c => ({ _text: c.name, _value: c.id } as IAutocompleteItemType))
})

const locationOptions = computed<IAutocompleteItemType[]>(() =>
  nodeListStore.monitoringLocations.map(location => ({
    _text: location.name,
    _value: location.name,
    name: location.name
  } as IAutocompleteItemType))
)

const serviceOptions = computed<IAutocompleteItemType[]>(() =>
  nodeListStore.allServiceTypes.map(s => ({ _value: s.id, _text: s.name } as IAutocompleteItemType))
)

const updateFilter = (key: keyof typeof selectedFilters, items: IAutocompleteItemType[]) => {
  selectedFilters[key as 'categories' | 'categories2' | 'locations' | 'services'] = items
}

const removeSecondCategories = () => {
  showSecondCategories.value = false
  selectedFilters.categories2 = []
}

const validate = (): DrawerErrors => {
  const errs: DrawerErrors = {}
  const ip = selectedFilters.ipAddress
  if (ip && !isIP(ip) && !isIplikePattern(ip)) {
    errs.ipAddress = 'Enter a valid IPv4/IPv6 address or iplike pattern (e.g. 192.168.1.*, 10.0.0.1-255, 10.9.1-3.*, 192.168.0,1.*, 2001:db8:*:*:*:*:*:*)'
  }
  return errs
}

watchEffect(() => {
  errors.value = validate()
  isApplyDisabled.value = Object.keys(errors.value).length > 0
})

const applySelectedFilters = () => {
  nodeListStore.updateSelectedCategories(selectedFilters.categories)
  nodeListStore.updateSelectedCategories2(showSecondCategories.value ? selectedFilters.categories2 : [])
  nodeListStore.updateSelectedFlows(selectedFilters.flows)
  nodeListStore.updateSelectedMonitoringLocations(selectedFilters.locations)
  nodeListStore.updateSelectedServices(selectedFilters.services)
  nodeListStore.setFilterWithIpAddress(selectedFilters.ipAddress)
  nodeListStore.setFilterWithMacAddress(selectedFilters.macAddress)
  nodeListStore.setFilterWithDownAggregateStatus(selectedFilters.nodesWithDownAggregateStatus)
  nodeListStore.setFilterWithNodesWithAssets(selectedFilters.nodesWithAssets)
  nodeListStore.setFilterWithNodesWithOutages(selectedFilters.nodesWithOutages)
  nodeListStore.setFilterWithTopology(selectedFilters.topology)
  assetFilterPanelRef.value?.applyToStore()
  extendedSearchPanelRef.value?.applyToStore()
  nodeListStore.closeInstancesDrawerModal()
}

const clearDrawerFilters = async () => {
  await nodeListStore.clearAllFiltersAndSelections()
  selectedFilters.categories = []
  selectedFilters.categories2 = []
  selectedFilters.flows = []
  selectedFilters.locations = []
  selectedFilters.services = []
  selectedFilters.ipAddress = ''
  selectedFilters.macAddress = ''
  selectedFilters.topology = ''
  selectedFilters.nodesWithDownAggregateStatus = false
  selectedFilters.nodesWithAssets = false
  selectedFilters.nodesWithOutages = false
  showSecondCategories.value = false
  assetFilterPanelRef.value?.resetFromStore()
  extendedSearchPanelRef.value?.resetFromStore()
}

watch(() => nodeListStore.drawerState.visible, (visible) => {
  if (visible) {
    selectedFilters.categories = [...nodeListStore.selectedCategories]
    selectedFilters.categories2 = [...nodeListStore.selectedCategories2]
    showSecondCategories.value = nodeListStore.selectedCategories2.length > 0
    selectedFilters.flows = normalizeFlowFilters(nodeListStore.queryFilter.selectedFlows)
    selectedFilters.locations = [...nodeListStore.selectedMonitoringLocations]
    selectedFilters.services = [...nodeListStore.selectedServices]
    selectedFilters.ipAddress = nodeListStore.queryFilter.ipAddress ?? ''
    selectedFilters.macAddress = nodeListStore.queryFilter.macAddress ?? ''
    selectedFilters.topology = nodeListStore.queryFilter.topology ?? ''
    selectedFilters.nodesWithDownAggregateStatus = nodeListStore.queryFilter.nodesWithDownAggregateStatus ?? false
    selectedFilters.nodesWithAssets = nodeListStore.queryFilter.nodesWithAssets ?? false
    selectedFilters.nodesWithOutages = nodeListStore.queryFilter.nodesWithOutages ?? false
    assetFilterPanelRef.value?.resetFromStore()
    extendedSearchPanelRef.value?.resetFromStore()
  }
})

defineExpose({
  selectedFilters,
  isApplyDisabled,
  drawerVisible,
  showSecondCategories
})
</script>

<style lang="scss" scoped>
@use '@/styles/onms-tokens' as variables;
@use '@/styles/onms-typography' as *;

// No height/overflow here on purpose: PrimeVue's own `.p-drawer-content` is the
// drawer's scroll container. A second scroller nested inside it drew its own
// scrollbar next to the page's (NMS-20182).
.node-filters-drawer-custom-padding {
  padding: 20px;

  // The onms grid `gap` only spaces columns, so consecutive filter rows were
  // cramped vertically. Give each stacked row/group breathing room.
  .onms-row,
  .category-row {
    margin-bottom: 1.5rem;
  }
}

.spacer-large {
  margin-bottom: 2rem;
}

.spacer-medium {
  margin-bottom: 1.25rem;
}

.footer {
  display: flex;
  gap: 0.5rem;
  padding-top: 20px;
}

.filter-input {
  display: block;
  width: 100%;
}

// One button per flow choice, in a row that wraps on a narrow drawer.
.flow-toggles {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;

  // Off: the same gray as the button's text. On: the success green.
  :deep(.onms-toggle-button-icon--off) {
    color: var(--p-togglebutton-color);
  }

  :deep(.onms-toggle-button-icon--on) {
    color: var(--onms-success);
  }
}

// Label on the left, ToggleSwitch pushed to the right edge. Both rows are
// full-width (onms-col-12), so the switches line up vertically across rows.
.toggle-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.category-row {
  display: flex;
  align-items: flex-start;
  gap: 0.5rem;
}

.category-field {
  flex: 1;
}

.category-add-btn {
  flex-shrink: 0;
  // Line the icon button up with the MultiSelect (drop it below the FormField
  // label) and size it to match the control rather than the tiny default glyph.
  margin-top: 1.25rem;
  height: 3rem;
  width: 3rem;
}

.info-section {
  margin-bottom: 1em;

  .label {
    color: var(variables.$primary-text-on-surface);
  }

}
</style>
