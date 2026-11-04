<script setup lang="ts">
import { ref } from 'vue'
import { polishText, type PolishInput } from '../../api/resume'

const props = defineProps<{
  modelValue: string
  fieldType: PolishInput['fieldType']
  label: string
  maxlength?: number
  context?: { targetRole?: string; skills?: string[] }
}>()
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()

const suggestion = ref('')
const polishing = ref(false)
const failed = ref(false)

async function requestPolish() {
  polishing.value = true
  failed.value = false
  try {
    const result = await polishText({
      fieldType: props.fieldType,
      text: props.modelValue,
      context: props.context,
    })
    suggestion.value = result.polishedText
  } catch {
    failed.value = true
  } finally {
    polishing.value = false
  }
}

function apply() {
  emit('update:modelValue', suggestion.value)
  suggestion.value = ''
}
</script>

<template>
  <label class="polishable-field">
    <span>{{ label }}</span>
    <textarea
      :value="modelValue"
      :maxlength="maxlength ?? 2000"
      @input="emit('update:modelValue', ($event.target as HTMLTextAreaElement).value)"
    ></textarea>
    <div class="polish-actions">
      <button
        type="button"
        class="polish-button"
        :disabled="!modelValue.trim() || polishing"
        @click="requestPolish"
      >
        {{ polishing ? '润色中…' : '✨ AI 润色' }}
      </button>
    </div>
    <p v-if="failed" class="polish-error">润色暂不可用，请稍后再试</p>
    <div v-if="suggestion" class="polish-suggestion">
      <p class="polish-suggestion-note">AI 建议（基于你写的内容改写，不新增经历）</p>
      <p>{{ suggestion }}</p>
      <div class="polish-suggestion-actions">
        <button type="button" class="polish-apply" @click="apply">采用</button>
        <button type="button" class="polish-dismiss" @click="suggestion = ''">放弃</button>
        <button type="button" class="polish-retry" :disabled="polishing" @click="requestPolish">
          重新生成
        </button>
      </div>
    </div>
  </label>
</template>
