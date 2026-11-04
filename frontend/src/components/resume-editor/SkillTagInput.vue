<script setup lang="ts">
import { ref } from 'vue'

const props = defineProps<{ modelValue: string[] }>()
const emit = defineEmits<{ 'update:modelValue': [value: string[]] }>()
const draft = ref('')

function addTag() {
  const value = draft.value.trim().slice(0, 50)
  if (!value) return
  if (props.modelValue.includes(value)) {
    draft.value = ''
    return
  }
  if (props.modelValue.length >= 30) return
  emit('update:modelValue', [...props.modelValue, value])
  draft.value = ''
}

function removeTag(index: number) {
  emit('update:modelValue', props.modelValue.filter((_, itemIndex) => itemIndex !== index))
}
</script>

<template>
  <div class="skill-tag-input">
    <span v-for="(tag, index) in modelValue" :key="tag" class="skill-tag">
      {{ tag }}
      <button
        type="button"
        class="skill-tag-remove"
        :aria-label="`删除 ${tag}`"
        @click="removeTag(index)"
      >
        ×
      </button>
    </span>
    <input
      v-model="draft"
      type="text"
      placeholder="输入技能，回车添加"
      maxlength="50"
      @keydown.enter.prevent="addTag"
      @blur="addTag"
    >
  </div>
</template>
