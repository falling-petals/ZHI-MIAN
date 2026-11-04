import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const mocks = vi.hoisted(() => ({
  push: vi.fn(),
  auth: { isAuthenticated: true, username: 'student', clearSession: vi.fn() },
  loadConversationSummaries: vi.fn(),
  loadMoreConversationSummaries: vi.fn(),
  resetForAuth: vi.fn(),
}))

vi.mock('vue-router', () => ({ useRouter: () => ({ push: mocks.push }) }))
vi.mock('./stores/auth', async () => {
  const { reactive } = await import('vue')
  mocks.auth = reactive(mocks.auth)
  return { useAuthStore: () => mocks.auth }
})
vi.mock('./stores/conversation', () => ({
  useConversationStore: () => ({
    conversationSummaries: [
      { id: 12, title: '最新会话', status: 'ACTIVE', createdAt: '2026-07-23T10:00:00' },
      { id: 11, title: '较早会话', status: 'ACTIVE', createdAt: '2026-07-22T10:00:00' },
    ],
    loadConversationSummaries: mocks.loadConversationSummaries,
    loadMoreConversationSummaries: mocks.loadMoreConversationSummaries,
    conversationSummaryLoading: false,
    conversationSummaryLoadingMore: false,
    conversationSummaryHasMore: false,
    conversationSummaryError: '',
    conversationSummaryAppendError: '',
    resetForAuth: mocks.resetForAuth,
  }),
}))

import App from './App.vue'

describe('App mobile navigation drawer', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mocks.auth.isAuthenticated = true
    vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: true })))
    document.body.innerHTML = ''
  })

  it('loads summaries after authentication and clears conversation state on logout', async () => {
    mocks.auth.isAuthenticated = false
    const wrapper = mount(App, {
      global: {
        stubs: {
          RouterView: { template: '<main />' },
          RouterLink: { props: ['to'], template: '<a :href="to"><slot /></a>' },
        },
      },
    })
    await flushPromises()

    expect(mocks.resetForAuth).toHaveBeenCalledOnce()
    mocks.auth.isAuthenticated = true
    await flushPromises()
    expect(mocks.loadConversationSummaries).toHaveBeenCalledOnce()

    mocks.auth.isAuthenticated = false
    await flushPromises()
    expect(mocks.resetForAuth).toHaveBeenCalledTimes(2)
    wrapper.unmount()
  })

  it('makes main content inert, moves focus into the drawer, and restores menu focus on close', async () => {
    const wrapper = mount(App, {
      attachTo: document.body,
      global: {
        stubs: {
          RouterView: { template: '<main><button class="main-action">Main action</button></main>' },
          RouterLink: { props: ['to'], template: '<a :href="to"><slot /></a>' },
        },
      },
    })
    const main = wrapper.get('.app-main')
    const sidebar = wrapper.get('.conversation-sidebar')

    expect(main.attributes('inert')).toBeUndefined()
    expect(main.attributes('aria-hidden')).toBeUndefined()
    expect(sidebar.attributes('inert')).toBeDefined()

    await wrapper.get('.mobile-menu').trigger('click')
    await flushPromises()

    expect(main.attributes('inert')).toBeDefined()
    expect(main.attributes('aria-hidden')).toBe('true')
    expect(sidebar.attributes('inert')).toBe('false')
    expect(document.activeElement).toBe(wrapper.get('.sidebar-brand').element)

    await wrapper.get('.sidebar-close').trigger('click')
    await flushPromises()

    expect(main.attributes('inert')).toBeUndefined()
    expect(main.attributes('aria-hidden')).toBeUndefined()
    expect(sidebar.attributes('inert')).toBeDefined()
    expect(document.activeElement).toBe(wrapper.get('.mobile-menu').element)
    wrapper.unmount()
  })
})
