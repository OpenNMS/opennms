<template>
  <div class="key-value-list-editor">
    <div class="rows">
      <div
        v-for="(entry, index) in modelValue"
        :key="index"
        class="row"
      >
        <FormField :label="keyLabel" :for="`${idPrefix}-key-${index}`" :error="errorAt(index)">
          <OnmsInputText
            :modelValue="entry.key"
            :inputId="`${idPrefix}-key-${index}`"
            :disabled="isLocked(entry.key)"
            :data-test="`${idPrefix}-key-${index}`"
            fluid
            @update:modelValue="onUpdate(index, 'key', $event)"
          />
        </FormField>
        <FormField label="Value" :for="`${idPrefix}-value-${index}`">
          <OnmsInputText
            :modelValue="entry.value"
            :inputId="`${idPrefix}-value-${index}`"
            :data-test="`${idPrefix}-value-${index}`"
            fluid
            @update:modelValue="onUpdate(index, 'value', $event)"
          />
        </FormField>
        <OnmsIconButton
          :icon="DeleteIcon"
          severity="danger"
          :tooltip="`Remove ${itemLabel}`"
          :aria-label="`Remove ${itemLabel}`"
          :disabled="isLocked(entry.key)"
          :data-test="`${idPrefix}-remove-${index}`"
          @click="onRemove(index)"
        />
      </div>
    </div>

    <p v-if="!modelValue.length" class="empty">No {{ itemLabel }}s configured.</p>
    <small v-if="error" class="field-error" role="alert">{{ error }}</small>

    <OnmsButton variant="text" :data-test="`${idPrefix}-add`" @click="onAdd">Add {{ itemLabel }}</OnmsButton>
  </div>
</template>

<script setup lang="ts">
import FormField from '@/components/Common/FormField.vue'
import { OnmsButton, OnmsIconButton, OnmsInputText } from '@opennms/onms-ui'
import DeleteIcon from '@opennms/onms-ui/icons/action/Delete.vue'

interface KeyValue {
  key: string
  value: string
}

// Edits a list of key/value pairs: threshd service parameters, XML collector request parameters and headers.
const props = withDefaults(defineProps<{
  modelValue: KeyValue[]
  idPrefix: string
  itemLabel?: string
  keyLabel?: string
  // Entries edited by a dedicated field elsewhere in the form; shown here but not editable twice.
  lockedKeys?: string[]
  // Checks a single row; its message shows under the row's key.
  validateEntry?: (key: string, value: string) => string | undefined
  // A message about the list as a whole, e.g. a duplicate key.
  error?: string
}>(), {
  itemLabel: 'parameter',
  keyLabel: 'Key',
  lockedKeys: () => [],
  validateEntry: undefined,
  error: undefined
})

const emit = defineEmits<{
  'update:modelValue': [value: KeyValue[]]
}>()

const isLocked = (key: string) => props.lockedKeys.includes(key)

// A locked row is validated by the field that edits it.
const errorAt = (index: number) => {
  const entry = props.modelValue[index]
  return isLocked(entry.key) || !props.validateEntry ? undefined : props.validateEntry(entry.key, entry.value)
}

const onUpdate = (index: number, field: 'key' | 'value', value: unknown) => {
  emit('update:modelValue', props.modelValue.map((entry, i) => (i === index ? { ...entry, [field]: String(value ?? '') } : entry)))
}

const onAdd = () => {
  emit('update:modelValue', [...props.modelValue, { key: '', value: '' }])
}

const onRemove = (index: number) => {
  emit('update:modelValue', props.modelValue.filter((_, i) => i !== index))
}
</script>

<style lang="scss" scoped>
.key-value-list-editor {
  .rows {
    display: flex;
    flex-direction: column;
    gap: 0.5em;
    margin-bottom: 0.5em;
  }

  // Top-aligned, so a row error under the key does not push the other fields out of line.
  .row {
    display: flex;
    align-items: flex-start;
    gap: 0.75em;
  }

  .empty {
    color: var(--p-text-muted-color);
    margin: 0 0 0.5em 0;
  }

  .field-error {
    display: block;
    font-size: 0.875rem;
    color: var(--p-red-500);
  }
}
</style>
