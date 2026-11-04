<script setup lang="ts">
import { BriefcaseBusiness, FilePenLine, MessagesSquare } from 'lucide-vue-next'
import ChatComposer from './ChatComposer.vue'
import type { ConversationAttachment, ConversationWorkflow } from '../types/api'

defineProps<{ disabled?: boolean; streaming?: boolean; attachments?: ConversationAttachment[] }>()
const emit = defineEmits<{ submit: [message: string]; capability: [workflow: ConversationWorkflow, prompt: string]; stop: []; attachment: []; removeAttachment: [kind: ConversationAttachment['kind']] }>()

const capabilities = [
  { title: '模拟面试', description: '一轮一问，跟随回答自然追问', icon: MessagesSquare, workflow: 'INTERVIEW' as const, prompt: '我想开始一场模拟面试，请结合我的目标岗位和真实经历进行。' },
  { title: '岗位调研', description: '梳理要求、关键词与准备重点', icon: BriefcaseBusiness, workflow: 'RESEARCH' as const, prompt: '请帮我调研目标岗位的招聘要求和核心能力。' },
  { title: '简历优化', description: '只依据真实经历给出可执行建议', icon: FilePenLine, workflow: 'RESUME_OPTIMIZATION' as const, prompt: '请基于我的真实简历给出可执行的优化建议。' },
]

const suggestions = [
  '我想准备 Java 后端开发的一面',
  '帮我调研数据分析师岗位',
  '根据我的经历练习自我介绍',
]
</script>

<template>
  <section class="conversation-hero" aria-labelledby="conversation-hero-title">
    <h1 id="conversation-hero-title"><span>告诉</span><span class="hero-brand">智面</span><span>你想面试的岗位</span></h1>
    <div class="hero-composer"><ChatComposer :disabled="disabled" :streaming="streaming" :attachments="attachments" @submit="emit('submit', $event)" @stop="emit('stop')" @attachment="emit('attachment')" @remove-attachment="emit('removeAttachment', $event)" /></div>
    <div class="hero-suggestions" aria-label="常用问题"><button v-for="suggestion in suggestions" :key="suggestion" type="button" @click="emit('submit', suggestion)">{{ suggestion }}</button></div>
    <div class="capability-grid" aria-label="智面能力"><button v-for="capability in capabilities" :key="capability.title" data-test="capability" type="button" @click="emit('capability', capability.workflow, capability.prompt)"><component :is="capability.icon" :size="20" aria-hidden="true" /><span><strong>{{ capability.title }}</strong><small>{{ capability.description }}</small></span></button></div>
  </section>
</template>
