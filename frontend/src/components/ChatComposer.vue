<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { BriefcaseBusiness, FileText, Plus, SendHorizontal, Square, X } from 'lucide-vue-next'
import type { ConversationAttachment } from '../types/api'

const props = defineProps<{ disabled?: boolean; streaming?: boolean; draft?: string; editing?: boolean; attachments?: ConversationAttachment[] }>()
const emit = defineEmits<{ submit: [message: string]; stop: []; attachment: []; cancelEdit: []; removeAttachment: [kind: ConversationAttachment['kind']] }>()
const message = ref('')
const canSend = computed(() => !props.disabled && !props.streaming && message.value.trim().length > 0)

watch(() => props.draft, (draft) => { message.value = draft ?? '' }, { immediate: true })

function submit() {
  const value = message.value.trim()
  if (!value || !canSend.value) return
  emit('submit', value)
  message.value = ''
}

function onKeydown(event: KeyboardEvent) {
  if (event.isComposing || event.keyCode === 229 || event.key !== 'Enter' || event.shiftKey) return
  event.preventDefault()
  submit()
}
</script>

<template>
  <form class="chat-composer" @submit.prevent="submit">
    <div v-if="editing" class="composer-editing">
      <span>正在编辑最近一条消息</span>
      <button class="icon-button" type="button" aria-label="取消编辑" title="取消编辑" @click="emit('cancelEdit')"><X :size="17" /></button>
    </div>
    <div v-if="attachments?.length" class="composer-attachments" aria-label="已添加资料">
      <span v-for="item in attachments" :key="item.kind" class="attachment-chip">
        <FileText v-if="item.kind === 'RESUME'" :size="15" /><BriefcaseBusiness v-else :size="15" />
        <span>{{ item.name }}</span>
        <button type="button" :aria-label="`移除 ${item.name}`" :title="`移除 ${item.name}`" @click="emit('removeAttachment', item.kind)"><X :size="14" /></button>
      </span>
    </div>
    <label class="sr-only" for="conversation-message">准备内容</label>
    <textarea id="conversation-message" v-model="message" rows="2" :disabled="disabled || streaming" :placeholder="editing ? '修改这条消息' : '向智面提问'" @keydown="onKeydown"></textarea>
    <div class="composer-actions">
      <button class="icon-button attachment-button" type="button" :disabled="disabled || streaming" aria-label="上传 JD / 简历" title="上传 JD / 简历" @click="emit('attachment')"><Plus :size="18" />上传 JD / 简历</button>
      <span class="composer-spacer"></span>
      <button v-if="streaming" class="icon-button stop-button" type="button" aria-label="停止生成" title="停止生成" @click="emit('stop')"><Square :size="17" /></button>
      <button v-else class="icon-button send-button" type="submit" :disabled="!canSend" aria-label="发送消息" title="发送消息"><SendHorizontal :size="20" /></button>
    </div>
  </form>
</template>
