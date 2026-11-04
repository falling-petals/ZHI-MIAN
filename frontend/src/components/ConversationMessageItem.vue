<script setup lang="ts">
import { Check, Copy, Pencil } from 'lucide-vue-next'
import { ref } from 'vue'
import type { ConversationMessage } from '../stores/conversation'
import MarkdownMessage from './MarkdownMessage.vue'

const props = defineProps<{ message: ConversationMessage; editable?: boolean; messageKey: string }>()
const emit = defineEmits<{ edit: [message: ConversationMessage] }>()
const copied = ref(false)

async function copyMessage() {
  if (navigator.clipboard?.writeText) {
    await navigator.clipboard.writeText(props.message.content)
  } else {
    const textarea = document.createElement('textarea')
    textarea.value = props.message.content
    textarea.style.position = 'fixed'
    textarea.style.opacity = '0'
    document.body.appendChild(textarea)
    textarea.select()
    document.execCommand('copy')
    textarea.remove()
  }
  copied.value = true
  window.setTimeout(() => { copied.value = false }, 1400)
}
</script>

<template>
  <article :data-message-key="messageKey" :class="message.role === 'USER' ? 'user-message' : 'agent-message'">
    <p>{{ message.role === 'USER' ? '我' : '智面' }}</p>
    <div class="message-bubble">
      <div v-if="message.role === 'USER'" class="user-message-content">{{ message.content }}</div>
      <MarkdownMessage v-else :content="message.content" />
    </div>
    <div class="message-actions">
      <button data-test="copy-message" class="message-action" type="button" :aria-label="copied ? '已复制' : '复制消息'" :title="copied ? '已复制' : '复制消息'" @click="copyMessage">
        <Check v-if="copied" :size="15" /><Copy v-else :size="15" />
      </button>
      <button v-if="editable" data-test="edit-message" class="message-action" type="button" aria-label="编辑消息" title="编辑消息" @click="emit('edit', message)"><Pencil :size="15" /></button>
    </div>
  </article>
</template>
