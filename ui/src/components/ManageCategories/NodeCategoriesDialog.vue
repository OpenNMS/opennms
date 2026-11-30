<template>
  <OnmsDialog
    :visible="visible"
    :header="node ? `Categories of ${node.label}` : 'Node Categories'"
    class="node-categories-dialog"
    width="min(640px, 95vw)"
    data-test="node-categories-dialog"
    @update:visible="onVisible"
  >
    <p v-if="loadError" class="empty" data-test="node-load-error">
      Could not load node {{ nodeId }}. It may have been deleted.
    </p>

    <template v-else-if="node">
      <p class="hint">
        Node <router-link :to="nodeDetailsRoute(node.id)" data-test="node-link">{{ node.label }}</router-link> (ID {{ node.id }}) is in
        {{ memberCount }} of {{ categories.length }} categories. Each switch applies immediately.
      </p>

      <template v-if="node.requisitioned">
        <p class="warn" data-test="requisitioned-warning">
          This node is managed by the requisition <em>{{ node.foreignSource }}</em>. Category changes made here
          are rolled back on its next synchronization or rescan; change the requisition or its foreign-source
          policy for a permanent edit.
        </p>
        <label class="allow-req" data-test="allow-requisitioned">
          <OnmsCheckbox v-model="allowRequisitioned" binary />
          <span>Edit anyway</span>
        </label>
      </template>

      <OnmsTable
        :value="rows"
        :loading="loading"
        dataKey="name"
        scrollable
        scrollHeight="400px"
        class="data-table"
        data-test="node-categories-table"
      >
        <template #empty>
          <div class="empty" data-test="categories-empty">No surveillance categories exist yet.</div>
        </template>
        <OnmsColumn field="name" header="Category" />
        <OnmsColumn header="Member" style="width: 8rem">
          <template #body="{ data }">
            <OnmsToggleSwitch
              :modelValue="data.isMember"
              :disabled="locked || busy.has(data.name)"
              :aria-label="`${data.isMember ? 'Remove from' : 'Add to'} ${data.name}`"
              :data-test="`category-toggle-${data.name}`"
              @update:modelValue="(value: boolean) => toggle(data, value)"
            />
          </template>
        </OnmsColumn>
      </OnmsTable>
    </template>

    <template #footer>
      <OnmsButton label="Close" data-test="close-button" @click="onVisible(false)" />
    </template>
  </OnmsDialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import {
  OnmsButton,
  OnmsCheckbox,
  OnmsColumn,
  OnmsDialog,
  OnmsTable,
  OnmsToggleSwitch,
  useOnmsToast
} from '@opennms/onms-ui'

import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import API from '@/services'
import { useCategoryAdminStore } from '@/stores/categoryAdminStore'
import { Category } from '@/types'

interface NodeInfo {
  id: number
  label: string
  foreignSource: string | null
  requisitioned: boolean
}

interface CategoryRow {
  name: string
  isMember: boolean
}

const props = defineProps<{
  visible: boolean
  nodeId: number | null
}>()

const emit = defineEmits(['update:visible'])

const { showToast } = useOnmsToast()
const store = useCategoryAdminStore()

const node = ref<NodeInfo | null>(null)
const memberIds = ref<Set<number>>(new Set())
const loading = ref(false)
const loadError = ref(false)
const allowRequisitioned = ref(false)
const busy = ref<Set<string>>(new Set())
let loadToken = 0

const categories = computed(() => store.categories)
const rows = computed<CategoryRow[]>(() =>
  categories.value
    .map(c => ({ name: c.name, isMember: c.id !== undefined && memberIds.value.has(Number(c.id)) }))
    .sort((a, b) => a.name.localeCompare(b.name))
)
const memberCount = computed(() => rows.value.filter(r => r.isMember).length)
const locked = computed(() => !!node.value?.requisitioned && !allowRequisitioned.value)

const load = async () => {
  if (props.nodeId === null) {
    return
  }
  const token = ++loadToken
  loading.value = true
  loadError.value = false
  const resp = await API.getNodeById(String(props.nodeId))
  if (token !== loadToken) {
    return
  }
  loading.value = false
  if (!resp) {
    node.value = null
    loadError.value = true
    return
  }
  node.value = {
    id: Number(resp.id),
    label: resp.label ?? `Node ${resp.id}`,
    foreignSource: resp.foreignSource ?? null,
    requisitioned: !!resp.foreignSource
  }
  memberIds.value = new Set((resp.categories ?? []).map((c: Category) => Number(c.id)))
}

watch(
  () => props.visible,
  (isVisible) => {
    if (isVisible) {
      node.value = null
      allowRequisitioned.value = false
      load()
    }
  },
  { immediate: true }
)

const toggle = async (row: CategoryRow, target: boolean) => {
  const id = categories.value.find(c => c.name === row.name)?.id
  if (!node.value || id === undefined || locked.value || busy.value.has(row.name)) {
    return
  }
  const nodeId = node.value.id
  busy.value = new Set(busy.value).add(row.name)
  const ok = target
    ? await API.addNodeToCategory(row.name, nodeId)
    : await API.removeNodeFromCategory(row.name, nodeId)
  const next = new Set(busy.value)
  next.delete(row.name)
  busy.value = next
  if (ok) {
    const members = new Set(memberIds.value)
    if (target) {
      members.add(Number(id))
    } else {
      members.delete(Number(id))
    }
    memberIds.value = members
  } else {
    showToast({ message: `Failed to ${target ? 'add the node to' : 'remove the node from'} '${row.name}'.`, severity: 'error' })
    await load()
  }
}

const onVisible = (value: boolean) => emit('update:visible', value)
</script>

<style lang="scss" scoped>
.hint {
  margin: 0 0 0.75rem 0;
  font-size: 0.875rem;
  color: var(--p-text-muted-color);
}

.warn {
  margin: 0 0 0.5rem 0;
  padding: 0.5rem 0.75rem;
  font-size: 0.85rem;
  border-radius: 4px;
  background: var(--p-yellow-50, #fffbeb);
  border: 1px solid var(--p-yellow-200, #fde68a);
  color: var(--p-yellow-800, #854d0e);
}

.allow-req {
  display: flex;
  align-items: center;
  gap: 0.4rem;
  margin-bottom: 0.75rem;
  font-size: 0.875rem;
}

.empty {
  padding: 1.5rem;
  text-align: center;
  color: var(--p-text-muted-color);
}
</style>
