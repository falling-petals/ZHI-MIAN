<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ChevronDown, ClipboardList, FileText, LoaderCircle, LogOut, MessageSquareText, RefreshCw, Sparkles, UserRound, X } from 'lucide-vue-next'
import type { ConversationSummary } from '../types/api'

const props = defineProps<{
  open: boolean
  username: string
  conversations: ConversationSummary[]
  loading?: boolean
  loadingMore?: boolean
  hasMore?: boolean
  error?: string
  appendError?: string
}>()
const emit = defineEmits<{ close: []; logout: []; retry: []; loadMore: [] }>()
const firstLink = ref<HTMLElement | { $el?: HTMLElement } | null>(null)
const isMobile = ref(true)

function updateViewport() {
  isMobile.value = typeof window.matchMedia !== 'undefined'
    ? window.matchMedia('(max-width: 1024px)').matches
    : true
}

function focusFirstLink() {
  if (props.open && isMobile.value) void nextTick(() => {
    const link = firstLink.value
    const element = link && '$el' in link ? link.$el : link
    if (element && 'focus' in element) element.focus()
  })
}

function onConversationScroll(event: Event) {
  const target = event.currentTarget as HTMLElement
  if (target.scrollHeight - target.scrollTop - target.clientHeight <= 80) emit('loadMore')
}

watch(() => props.open, focusFirstLink)
onMounted(() => {
  updateViewport()
  window.addEventListener('resize', updateViewport)
  focusFirstLink()
})
onBeforeUnmount(() => window.removeEventListener('resize', updateViewport))
</script>

<template>
  <aside class="conversation-sidebar" :class="{ 'is-open': open }" :inert="isMobile && !open" aria-label="主导航">
    <div class="sidebar-header">
      <RouterLink ref="firstLink" class="sidebar-brand" to="/prepare" @click="emit('close')"><span class="brand-mark" aria-hidden="true"><Sparkles :size="17" /></span><span>智面</span></RouterLink>
      <button class="icon-button sidebar-close" type="button" aria-label="关闭导航" title="关闭导航" @click="emit('close')"><X :size="20" /></button>
    </div>
    <nav class="sidebar-nav" aria-label="工作区">
      <RouterLink to="/prepare" @click="emit('close')"><MessageSquareText :size="19" />智面助手</RouterLink>
      <RouterLink to="/interviews" @click="emit('close')"><ClipboardList :size="19" />面试记录</RouterLink>
      <RouterLink to="/resumes" @click="emit('close')"><FileText :size="19" />我的简历</RouterLink>
    </nav>
    <section class="recent-conversations" aria-label="全部会话" @scroll.passive="onConversationScroll">
      <p>全部会话</p>
      <div v-if="loading && !conversations.length" class="conversation-history-state" role="status"><LoaderCircle class="is-spinning" :size="16" />正在加载会话</div>
      <div v-else-if="error && !conversations.length" class="conversation-history-state is-error" role="alert">
        <span>会话加载失败</span>
        <button type="button" @click="emit('retry')"><RefreshCw :size="15" />重新加载</button>
      </div>
      <template v-else>
        <RouterLink v-for="conversation in conversations" :key="conversation.id" :to="`/conversations/${conversation.id}`" @click="emit('close')">{{ conversation.title }}</RouterLink>
        <div v-if="loadingMore" class="conversation-history-state" role="status"><LoaderCircle class="is-spinning" :size="15" />正在加载更多</div>
        <div v-else-if="appendError" class="conversation-history-state is-error" role="alert">
          <span>后续会话加载失败</span>
          <button type="button" @click="emit('loadMore')"><RefreshCw :size="15" />重新加载</button>
        </div>
        <div v-else-if="hasMore" class="conversation-history-state">
          <button type="button" @click="emit('loadMore')"><ChevronDown :size="15" />加载更多</button>
        </div>
        <div v-else-if="conversations.length && !hasMore" class="conversation-history-state">已加载全部会话</div>
        <div v-else-if="!conversations.length" class="conversation-history-state">暂无会话</div>
      </template>
    </section>
    <div class="sidebar-account">
      <span class="account-avatar" aria-hidden="true"><UserRound :size="18" /></span>
      <span class="account-name">{{ username || '我的账户' }}</span>
      <button class="icon-button" type="button" aria-label="退出登录" title="退出登录" @click="emit('logout')"><LogOut :size="19" /></button>
    </div>
  </aside>
</template>
