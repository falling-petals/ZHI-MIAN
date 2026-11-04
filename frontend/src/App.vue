<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { Menu } from 'lucide-vue-next'
import { useRouter } from 'vue-router'
import ConversationSidebar from './components/ConversationSidebar.vue'
import { useAuthStore } from './stores/auth'
import { useConversationStore } from './stores/conversation'

const auth = useAuthStore()
const conversation = useConversationStore()
const router = useRouter()
const drawerOpen = ref(false)
const menuButton = ref<HTMLButtonElement | null>(null)

async function logout() {
  drawerOpen.value = false
  auth.clearSession()
  await router.push('/login')
}

function closeDrawer() {
  drawerOpen.value = false
  if (typeof window.matchMedia === 'undefined' || window.matchMedia('(max-width: 1024px)').matches) {
    void nextTick(() => menuButton.value?.focus())
  }
}
function onKeydown(event: KeyboardEvent) { if (event.key === 'Escape' && drawerOpen.value) closeDrawer() }
onMounted(() => {
  window.addEventListener('keydown', onKeydown)
})
watch(() => auth.isAuthenticated, (isAuthenticated) => {
  if (isAuthenticated) {
    void conversation.loadConversationSummaries()
  } else {
    conversation.resetForAuth()
  }
}, { immediate: true })
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <div class="app-shell" :class="{ 'has-sidebar': auth.isAuthenticated }">
    <template v-if="auth.isAuthenticated">
      <button ref="menuButton" class="icon-button mobile-menu" type="button" aria-label="打开导航" title="打开导航" @click="drawerOpen = true"><Menu :size="21" /></button>
      <button v-if="drawerOpen" class="sidebar-overlay" type="button" aria-label="关闭导航" @click="closeDrawer"></button>
      <ConversationSidebar
        :open="drawerOpen"
        :username="auth.username"
        :conversations="conversation.conversationSummaries"
        :loading="conversation.conversationSummaryLoading"
        :loading-more="conversation.conversationSummaryLoadingMore"
        :has-more="conversation.conversationSummaryHasMore"
        :error="conversation.conversationSummaryError"
        :append-error="conversation.conversationSummaryAppendError"
        @close="closeDrawer"
        @logout="logout"
        @retry="conversation.loadConversationSummaries"
        @load-more="conversation.loadMoreConversationSummaries"
      />
    </template>
    <div class="app-main" :inert="drawerOpen ? true : undefined" :aria-hidden="drawerOpen ? 'true' : undefined">
      <RouterView />
    </div>
  </div>
</template>
